package com.popcon.ticketing.seatmap.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.repository.TicketingRegistrationRepository;
import com.popcon.ticketing.seatmap.ai.SeatMapSectionCounter;
import com.popcon.ticketing.seatmap.dto.SeatMapSectionCountResponse;
import com.popcon.ticketing.seatmap.repository.SeatMapAiRateRepository;
import com.popcon.ticketing.seatmap.service.SeatMapAnalysisException.Reason;
import com.popcon.upload.domain.ImageType;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

/**
 * [T-02] 구역 하나를 확대한 사진에서 열마다 좌석 수를 다시 센다 (사진 분석의 정확도를 올리는 두 번째 단계).
 * DB에는 저장하지 않고, Claude 호출 동안 DB 연결을 잡지 않게 트랜잭션을 걸지 않는다.
 */
@Service
public class SeatMapSectionCountService {

    private final TicketingRegistrationRepository organizers;
    private final SeatMapAiRateRepository rate;
    private final SeatMapSectionCounter counter;

    public SeatMapSectionCountService(TicketingRegistrationRepository organizers, SeatMapAiRateRepository rate,
                                      SeatMapSectionCounter counter) {
        this.organizers = organizers;
        this.rate = rate;
        this.counter = counter;
    }

    /** @param rowHint 전체 사진에서 읽은 열 수 (모르면 0) */
    public SeatMapSectionCountResponse count(Long memberId, MultipartFile image, int rowHint) {
        if (memberId == null || !organizers.isActiveOrganizer(memberId)) {
            throw new SeatMapAnalysisException(Reason.NOT_ORGANIZER);
        }
        if (!counter.isEnabled()) {
            throw new SeatMapAnalysisException(Reason.DISABLED);
        }
        if (image == null || image.isEmpty()) {
            throw new SeatMapAnalysisException(Reason.INVALID_IMAGE);
        }
        if (image.getSize() > Policy.SEAT_MAP_AI_MAX_IMAGE_BYTES) {
            throw new SeatMapAnalysisException(Reason.TOO_LARGE);
        }
        byte[] bytes;
        try {
            bytes = image.getBytes();
        } catch (IOException e) {
            throw new SeatMapAnalysisException(Reason.INVALID_IMAGE);
        }
        ImageType type = ImageType.sniff(bytes)
                .orElseThrow(() -> new SeatMapAnalysisException(Reason.INVALID_IMAGE));
        if (!rate.tryAcquireSectionCount(memberId, System.currentTimeMillis())) {
            throw new SeatMapAnalysisException(Reason.RATE_LIMITED);
        }
        int hint = Math.min(Math.max(rowHint, 0), SeatMapNormalizer.MAX_ROWS);
        return counter.count(bytes, type, hint)
                .map(reading -> {
                    List<Integer> raw = reading.rowSeats() == null ? List.<Integer>of() : reading.rowSeats();
                    return new SeatMapSectionCountResponse(raw.isEmpty() ? List.of() : SeatMapNormalizer.rowSeats(0, raw),
                            reading.counted() && !raw.isEmpty());
                })
                .orElseThrow(() -> new SeatMapAnalysisException(Reason.AI_FAILED));
    }
}
