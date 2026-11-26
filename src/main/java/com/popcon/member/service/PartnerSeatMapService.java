package com.popcon.member.service;

import com.popcon.common.constant.Policy;
import com.popcon.event.ai.SeatMapAnalysis;
import com.popcon.event.ai.SeatMapAnalyzer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * 관계자 행사 등록: 좌석 배치도 사진으로 구역 초안 만들기.
 * 호출 제한(회원당 분당 N회)을 걸고, 모델이 준 값을 화면에서 쓸 수 있는 범위로 맞춘다. DB는 건드리지 않는다.
 * TODO(확인 필요): 기능설계서에 없는 보조 기능. 팀 확인 후 기능 ID를 정한다.
 */
@Service
public class PartnerSeatMapService {

    private static final Logger log = LoggerFactory.getLogger(PartnerSeatMapService.class);
    private static final String RATE_PREFIX = "ai-seatmap:rate:";
    private static final int MAX_SECTIONS = 30;
    private static final int MAX_ROWS = 40;
    private static final int MAX_SEATS_PER_ROW = 60;
    private static final int MAX_ROW_SEATS = 120;
    private static final int MAX_CURVE = 180;
    private static final int NAME_MAX = 30;
    private static final int MAX_CAPACITY = 20_000;
    private static final int MAX_TABLE_SEATS = 12;
    private static final java.util.Set<String> KINDS = java.util.Set.of("SEATS", "STANDING", "TABLE");

    private final SeatMapAnalyzer analyzer;
    private final StringRedisTemplate redis;

    public PartnerSeatMapService(SeatMapAnalyzer analyzer, StringRedisTemplate redis) {
        this.analyzer = analyzer;
        this.redis = redis;
    }

    public SeatMapAnalysis analyze(Long memberId, String imageBase64, String mediaType) {
        if (!analyzer.isEnabled()) {
            throw new AdminActionException(HttpStatus.SERVICE_UNAVAILABLE, "사진 분석을 쓸 수 없어요. 관리자에게 AI 설정을 확인해 달라고 해 주세요.");
        }
        if (!SeatMapAnalyzer.isSupportedMediaType(mediaType)) {
            throw new AdminActionException(HttpStatus.BAD_REQUEST, "JPG, PNG, WEBP 사진만 올릴 수 있어요.");
        }
        if (imageBase64 == null || imageBase64.isBlank() || imageBase64.length() > Policy.AI_SEAT_MAP_MAX_IMAGE_CHARS) {
            throw new AdminActionException(HttpStatus.BAD_REQUEST, "사진이 비어 있거나 너무 커요.");
        }
        checkRate(memberId);
        SeatMapAnalysis result = analyzer.analyze(imageBase64, mediaType)
                .orElseThrow(() -> new AdminActionException(HttpStatus.BAD_GATEWAY, "사진을 읽지 못했어요. 잠시 후 다시 시도해 주세요."));
        return sanitize(result);
    }

    private void checkRate(Long memberId) {
        try {
            String key = RATE_PREFIX + memberId + ":" + (System.currentTimeMillis() / 60_000);
            Long count = redis.opsForValue().increment(key);
            if (count != null && count == 1) {
                redis.expire(key, Duration.ofMinutes(2));
            }
            if (count != null && count > Policy.AI_SEAT_MAP_PER_MINUTE) {
                throw new AdminActionException(HttpStatus.TOO_MANY_REQUESTS, "사진 분석은 1분에 "
                        + Policy.AI_SEAT_MAP_PER_MINUTE + "번까지 할 수 있어요. 잠시 후 다시 시도해 주세요.");
            }
        } catch (AdminActionException e) {
            throw e;
        } catch (RuntimeException e) {
            log.warn("[T] 좌석 배치도 사진: 호출 제한 확인 실패 (Redis) - {}", e.toString());
        }
    }

    /** 모델 값을 화면 편집기의 범위로 맞춘다 */
    static SeatMapAnalysis sanitize(SeatMapAnalysis raw) {
        List<SeatMapAnalysis.Section> sections = raw.sections() == null ? List.of() : raw.sections().stream()
                .filter(Objects::nonNull)
                .limit(MAX_SECTIONS)
                .map(s -> new SeatMapAnalysis.Section(
                        s.kind() != null && KINDS.contains(s.kind()) ? s.kind() : "SEATS",
                        text(s.name(), "구역"),
                        text(s.gradeName(), "일반석"),
                        clamp(s.rows(), 1, MAX_ROWS),
                        clamp(s.seatsPerRow(), 1, MAX_SEATS_PER_ROW),
                        s.rowSeats() == null ? List.of() : s.rowSeats().stream()
                                .limit(MAX_ROWS)
                                .map(n -> n == null ? 0 : clamp(n, 0, MAX_ROW_SEATS))
                                .toList(),
                        ratio(s.centerX()),
                        ratio(s.centerY()),
                        ratio(s.width()),
                        ratio(s.height()),
                        clamp(s.capacity(), 0, MAX_CAPACITY),
                        clamp(s.tableSeats(), 0, MAX_TABLE_SEATS),
                        Math.floorMod(s.rotation(), 360),
                        clamp(s.curve(), -MAX_CURVE, MAX_CURVE),
                        s.fan()))
                .toList();
        SeatMapAnalysis.Stage stage = raw.stage();
        SeatMapAnalysis.Stage safeStage = stage == null || !stage.found()
                ? new SeatMapAnalysis.Stage(false, 0, 0, 0, 0)
                : new SeatMapAnalysis.Stage(true,
                        Math.min(ratio(stage.left()), ratio(stage.right())),
                        Math.min(ratio(stage.top()), ratio(stage.bottom())),
                        Math.max(ratio(stage.left()), ratio(stage.right())),
                        Math.max(ratio(stage.top()), ratio(stage.bottom())));
        String note = raw.note() == null ? "" : raw.note().trim();
        return new SeatMapAnalysis(sections, safeStage, note.length() > 200 ? note.substring(0, 200) : note);
    }

    private static int clamp(int value, int min, int max) {
        return Math.min(Math.max(value, min), max);
    }

    private static double ratio(double value) {
        return Double.isFinite(value) ? Math.min(Math.max(value, 0), 1) : 0.5;
    }

    private static String text(String value, String fallback) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.isEmpty()) {
            return fallback;
        }
        return trimmed.length() > NAME_MAX ? trimmed.substring(0, NAME_MAX) : trimmed;
    }
}
