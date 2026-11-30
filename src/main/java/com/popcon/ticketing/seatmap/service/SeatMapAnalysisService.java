package com.popcon.ticketing.seatmap.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.repository.TicketingRegistrationRepository;
import com.popcon.ticketing.seatmap.ai.SeatMapAnalyzer;
import com.popcon.ticketing.seatmap.dto.SeatMapAnalysisResponse;
import com.popcon.ticketing.seatmap.repository.SeatMapAiRateRepository;
import com.popcon.ticketing.seatmap.service.SeatMapAnalysisException.Reason;
import com.popcon.upload.domain.ImageType;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

/**
 * [T-02] 관계자가 올린 좌석 배치도 사진을 AI로 읽어 편집기 초안용 값으로 돌려준다. DB에는 저장하지 않는다.
 * 트랜잭션을 걸지 않는다. Claude 호출(수 분 걸릴 수 있음) 동안 DB 연결을 잡고 있지 않게.
 */
@Service
public class SeatMapAnalysisService {
    private final TicketingRegistrationRepository organizers;
    private final SeatMapAiRateRepository rate;
    private final SeatMapAnalyzer analyzer;

    public SeatMapAnalysisService(TicketingRegistrationRepository organizers, SeatMapAiRateRepository rate,
                                  SeatMapAnalyzer analyzer) {
        this.organizers = organizers;
        this.rate = rate;
        this.analyzer = analyzer;
    }

    public boolean isEnabled() {
        return analyzer.isEnabled();
    }

    public SeatMapAnalysisResponse analyze(Long memberId, MultipartFile image) {
        if (memberId == null || !organizers.isActiveOrganizer(memberId)) {
            throw new SeatMapAnalysisException(Reason.NOT_ORGANIZER);
        }
        if (!analyzer.isEnabled()) {
            throw new SeatMapAnalysisException(Reason.DISABLED);
        }
        if (image == null || image.isEmpty()) {
            throw new SeatMapAnalysisException(Reason.INVALID_IMAGE);
        }
        if (image.getSize() > Policy.SEAT_MAP_AI_MAX_IMAGE_BYTES) {
            throw new SeatMapAnalysisException(Reason.TOO_LARGE);
        }
        byte[] bytes = read(image);
        ImageType type = ImageType.sniff(bytes)
                .orElseThrow(() -> new SeatMapAnalysisException(Reason.INVALID_IMAGE));
        // 형식 검사를 통과한 요청만 센다. 실패한 Claude 호출도 비용이 들어 횟수에 넣는다
        if (!rate.tryAcquire(memberId, System.currentTimeMillis())) {
            throw new SeatMapAnalysisException(Reason.RATE_LIMITED);
        }
        return analyzer.analyze(bytes, type)
                .map(SeatMapNormalizer::normalize)
                .orElseThrow(() -> new SeatMapAnalysisException(Reason.AI_FAILED));
    }

    private static byte[] read(MultipartFile image) {
        try {
            return image.getBytes();
        } catch (IOException e) {
            throw new SeatMapAnalysisException(Reason.INVALID_IMAGE);
        }
    }
}
