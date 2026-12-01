package com.popcon.ticketing.seatmap.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.popcon.ticketing.repository.TicketingRegistrationRepository;
import com.popcon.ticketing.seatmap.ai.SeatMapChatReading;
import com.popcon.ticketing.seatmap.ai.SeatMapDesigner;
import com.popcon.ticketing.seatmap.dto.SeatMapAnalysisResponse;
import com.popcon.ticketing.seatmap.dto.SeatMapChatRequest;
import com.popcon.ticketing.seatmap.dto.SeatMapChatResponse;
import com.popcon.ticketing.seatmap.dto.SeatMapChatResponse.GradePrice;
import com.popcon.ticketing.seatmap.dto.SeatMapChatResponse.RowRise;
import com.popcon.ticketing.seatmap.dto.SeatMapChatResponse.Tilt;
import com.popcon.ticketing.seatmap.repository.SeatMapAiRateRepository;
import com.popcon.ticketing.seatmap.service.SeatMapAnalysisException.Reason;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * [T-02] 관계자가 AI와 대화하며 좌석 배치도를 만든다. 대화와 지금 배치도를 받아 답과 바뀐 배치도를 돌려준다.
 * DB에는 저장하지 않는다. 트랜잭션을 걸지 않는다 (Claude 호출 동안 DB 연결을 잡고 있지 않게).
 */
@Service
public class SeatMapChatService {
    /** 모델에 보내는 대화는 최근 것만. 그 앞의 내용은 지금 배치도에 이미 반영돼 있다 */
    static final int MAX_TURNS = 20;
    static final int USER_TEXT_MAX = 1000;
    static final int REPLY_MAX = 1000;
    static final int MAX_PRICES = 20;
    static final double MAX_ROW_RISE = 2;
    static final int MAX_TILT = 180;
    static final int MAX_PROBLEMS = 10;
    static final int PROBLEM_MAX = 200;
    /** 편집기 격자(최대 999칸)에서 나올 수 있는 좌석 한 칸 크기 범위 */
    static final double MIN_SEAT_UNIT = 0.001;
    static final double MAX_SEAT_UNIT = 0.1;
    static final double DEFAULT_SEAT_UNIT = 0.025;
    static final String EMPTY_REPLY = "배치도를 만들었어요. 화면에서 확인해 주세요.";

    private final TicketingRegistrationRepository organizers;
    private final SeatMapAiRateRepository rate;
    private final SeatMapDesigner designer;
    private final ObjectMapper json;

    public SeatMapChatService(TicketingRegistrationRepository organizers, SeatMapAiRateRepository rate,
                              SeatMapDesigner designer, ObjectMapper json) {
        this.organizers = organizers;
        this.rate = rate;
        this.designer = designer;
        this.json = json;
    }

    public SeatMapChatResponse chat(Long memberId, SeatMapChatRequest request) {
        if (memberId == null || !organizers.isActiveOrganizer(memberId)) {
            throw new SeatMapAnalysisException(Reason.NOT_ORGANIZER);
        }
        if (!designer.isEnabled()) {
            throw new SeatMapAnalysisException(Reason.DISABLED);
        }
        List<SeatMapDesigner.Turn> turns = turns(request == null ? null : request.messages());
        if (turns.isEmpty() || !turns.get(turns.size() - 1).fromUser()) {
            throw new SeatMapAnalysisException(Reason.CHAT_INVALID);
        }
        // 형식 검사를 통과한 요청만 센다. 실패한 Claude 호출도 비용이 들어 횟수에 넣는다
        if (!rate.tryAcquireChat(memberId, System.currentTimeMillis())) {
            throw new SeatMapAnalysisException(Reason.CHAT_RATE_LIMITED);
        }
        SeatMapChatReading reading = designer
                .reply(turns.subList(0, turns.size() - 1), turns.get(turns.size() - 1).text(),
                        currentLayout(request), seatUnit(request.seatUnit()))
                .orElseThrow(() -> new SeatMapAnalysisException(Reason.CHAT_FAILED));

        SeatMapAnalysisResponse layout = reading.changed() ? SeatMapNormalizer.normalize(reading.layout()) : null;
        return new SeatMapChatResponse(
                clip(reading.reply(), REPLY_MAX, EMPTY_REPLY),
                layout != null && layout.seatMap() ? layout : null,
                prices(reading.prices()),
                (reading.rises() == null ? List.<SeatMapChatReading.RowRise>of() : reading.rises()).stream()
                        .filter(Objects::nonNull)
                        .map(rise -> rowRise(rise.floor(), rise.name(), rise.rowRise()))
                        .filter(Objects::nonNull)
                        .limit(SeatMapNormalizer.MAX_SECTIONS)
                        .toList(),
                (reading.tilts() == null ? List.<SeatMapChatReading.Tilt>of() : reading.tilts()).stream()
                        .filter(Objects::nonNull)
                        .map(tilt -> tilt(tilt.floor(), tilt.name(), tilt.rotation(), tilt.curve()))
                        .filter(Objects::nonNull)
                        .limit(SeatMapNormalizer.MAX_SECTIONS)
                        .toList());
    }

    /** 빈 말은 버리고, 최근 MAX_TURNS개만, 사용자 말로 시작하게 맞춘다 */
    static List<SeatMapDesigner.Turn> turns(List<SeatMapChatRequest.Turn> raw) {
        List<SeatMapDesigner.Turn> all = new ArrayList<>();
        for (SeatMapChatRequest.Turn turn : raw == null ? List.<SeatMapChatRequest.Turn>of() : raw) {
            if (turn == null) {
                continue;
            }
            boolean fromUser = "user".equals(turn.role());
            if (!fromUser && !"assistant".equals(turn.role())) {
                continue;
            }
            String text = clip(turn.text(), fromUser ? USER_TEXT_MAX : REPLY_MAX, "");
            if (!text.isEmpty()) {
                all.add(new SeatMapDesigner.Turn(fromUser, text));
            }
        }
        List<SeatMapDesigner.Turn> recent = all.subList(Math.max(0, all.size() - MAX_TURNS), all.size());
        int start = 0;
        while (start < recent.size() && !recent.get(start).fromUser()) {
            start++;
        }
        return List.copyOf(recent.subList(start, recent.size()));
    }

    /** 화면이 보낸 배치도도 사진 분석 결과처럼 범위를 맞춘 뒤 모델에 보낸다. 구역이 없으면 빈 문자열 */
    private String currentLayout(SeatMapChatRequest request) {
        SeatMapAnalysisResponse current = SeatMapNormalizer.normalize(request.current());
        if (!current.seatMap()) {
            return "";
        }
        try {
            return json.writeValueAsString(current) + "\n" + seatCounts(current.sections())
                    + "\n" + tilts(request.tilts()) + "\n" + rowRises(request.rises()) + problems(request.problems());
        } catch (JsonProcessingException e) {
            return "";
        }
    }

    /** 모델이 열마다 좌석 수를 직접 더하다 틀리지 않게, 계산한 좌석 수를 함께 적어 준다 */
    static String seatCounts(List<SeatMapAnalysisResponse.Section> sections) {
        Map<String, Integer> floors = new LinkedHashMap<>();
        StringBuilder each = new StringBuilder();
        int total = 0;
        for (SeatMapAnalysisResponse.Section section : sections) {
            int seats = section.seatCount();
            total += seats;
            if (!section.floor().isEmpty()) {
                floors.merge(section.floor(), seats, Integer::sum);
            }
            each.append(each.isEmpty() ? "" : ", ")
                    .append((section.floor() + " " + section.name()).trim()).append(' ').append(seats).append("석");
        }
        StringBuilder text = new StringBuilder("좌석 수(계산한 값): 전체 ").append(total).append("석");
        floors.forEach((floor, seats) -> text.append(", ").append(floor).append(' ').append(seats).append("석"));
        return text.append(" / 구역별: ").append(each).toString();
    }

    /** 화면이 보낸 기울기·굴곡을 모델에 알려 줄 한 줄로 */
    static String tilts(List<SeatMapChatRequest.Tilt> raw) {
        List<String> parts = (raw == null ? List.<SeatMapChatRequest.Tilt>of() : raw).stream()
                .filter(Objects::nonNull)
                .map(tilt -> tilt(tilt.floor(), tilt.name(), tilt.rotation(), tilt.curve()))
                .filter(tilt -> tilt != null && (tilt.rotation() != 0 || tilt.curve() != 0))
                .limit(SeatMapNormalizer.MAX_SECTIONS)
                .map(tilt -> (tilt.floor() + " " + tilt.name()).trim() + " rotation " + tilt.rotation() + " curve " + tilt.curve())
                .toList();
        return "기울기·굴곡: " + (parts.isEmpty() ? "모든 구역 0 (반듯함)" : String.join(", ", parts) + " (적지 않은 구역은 0)");
    }

    /** 이름이 없으면 null. 각도는 -MAX_TILT~MAX_TILT로 자른다 */
    private static Tilt tilt(String floor, String name, int rotation, int curve) {
        String cleanName = clip(name, SeatMapNormalizer.SECTION_NAME_MAX, "");
        if (cleanName.isEmpty()) {
            return null;
        }
        return new Tilt(clip(floor, SeatMapNormalizer.FLOOR_MAX, ""), cleanName,
                Math.min(Math.max(rotation, -MAX_TILT), MAX_TILT), Math.min(Math.max(curve, -MAX_TILT), MAX_TILT));
    }

    /** 화면이 보낸 열 단차를 모델에 알려 줄 한 줄로 */
    static String rowRises(List<SeatMapChatRequest.RowRise> raw) {
        List<String> parts = (raw == null ? List.<SeatMapChatRequest.RowRise>of() : raw).stream()
                .filter(Objects::nonNull)
                .map(rise -> rowRise(rise.floor(), rise.name(), rise.rowRise()))
                .filter(rise -> rise != null && rise.rowRise() > 0)
                .limit(SeatMapNormalizer.MAX_SECTIONS)
                .map(rise -> (rise.floor() + " " + rise.name()).trim() + " " + rise.rowRise())
                .toList();
        return "열 단차: " + (parts.isEmpty() ? "모든 구역 0 (평평함)" : String.join(", ", parts) + " (적지 않은 구역은 0)");
    }

    /** 편집기가 찾은 문제. 없으면 빈 문자열 */
    static String problems(List<String> raw) {
        List<String> lines = (raw == null ? List.<String>of() : raw).stream()
                .map(line -> clip(line, PROBLEM_MAX, "").replaceAll("\\s+", " "))
                .filter(line -> !line.isEmpty())
                .limit(MAX_PROBLEMS)
                .toList();
        return lines.isEmpty() ? "" : "\n[편집기가 찾은 문제]\n- " + String.join("\n- ", lines);
    }

    /** 이름이 없거나 숫자가 아니면 null. 높이는 0~MAX_ROW_RISE로 자르고 소수 둘째 자리까지 */
    private static RowRise rowRise(String floor, String name, double rise) {
        String cleanName = clip(name, SeatMapNormalizer.SECTION_NAME_MAX, "");
        if (cleanName.isEmpty() || !Double.isFinite(rise)) {
            return null;
        }
        double clamped = Math.min(Math.max(rise, 0), MAX_ROW_RISE);
        return new RowRise(clip(floor, SeatMapNormalizer.FLOOR_MAX, ""), cleanName, Math.round(clamped * 100) / 100.0);
    }

    private static double seatUnit(double raw) {
        return Double.isFinite(raw) && raw > 0 ? Math.min(Math.max(raw, MIN_SEAT_UNIT), MAX_SEAT_UNIT) : DEFAULT_SEAT_UNIT;
    }

    private static List<GradePrice> prices(List<SeatMapChatReading.GradePrice> raw) {
        return (raw == null ? List.<SeatMapChatReading.GradePrice>of() : raw).stream()
                .filter(Objects::nonNull)
                .filter(price -> price.price() >= 0 && !clip(price.gradeName(), SeatMapNormalizer.GRADE_MAX, "").isEmpty())
                .limit(MAX_PRICES)
                .map(price -> new GradePrice(clip(price.gradeName(), SeatMapNormalizer.GRADE_MAX, ""), price.price()))
                .toList();
    }

    private static String clip(String raw, int max, String fallback) {
        String trimmed = raw == null ? "" : raw.trim();
        if (trimmed.isEmpty()) {
            return fallback;
        }
        return trimmed.length() > max ? trimmed.substring(0, max).trim() : trimmed;
    }
}
