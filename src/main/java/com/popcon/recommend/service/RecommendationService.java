package com.popcon.recommend.service;

import com.popcon.common.constant.Policy;
import com.popcon.event.dto.EventFormats;
import com.popcon.event.dto.EventSummaryResponse;
import com.popcon.recommend.domain.CoursePlanner;
import com.popcon.recommend.domain.CoursePlanner.Point;
import com.popcon.recommend.domain.RecommendCandidate;
import com.popcon.recommend.domain.RecommendationPlanner;
import com.popcon.recommend.domain.TasteProfile;
import com.popcon.recommend.domain.TasteWeights;
import com.popcon.recommend.dto.RecommendationDtos.CourseResponse;
import com.popcon.recommend.dto.RecommendationDtos.CourseStop;
import com.popcon.recommend.dto.RecommendationDtos.RecommendationResponse;
import com.popcon.recommend.dto.RecommendationDtos.RecommendedEvent;
import com.popcon.recommend.mapper.MemberTasteMapper;
import com.popcon.recommend.mapper.MemberTasteMapper.TasteRow;
import com.popcon.recommend.mapper.PreferenceMapper;
import com.popcon.recommend.mapper.PreferenceMapper.PreferenceRow;
import com.popcon.recommend.mapper.RecommendationMapper;
import com.popcon.recommend.mapper.RecommendationMapper.CourseBase;
import com.popcon.recommend.mapper.RecommendationMapper.TasteSignal;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * [R-01] 회원 맞춤 추천과 [R-06] 주변 코스 추천.
 * <ul>
 *   <li>취향 = 직접 고른 관심사(member_preference) + 월드컵 결과(member_taste) + 찜·확정 예매·관람 기록의 카테고리·장르</li>
 *   <li>대상: 오늘부터 {@link Policy#RECOMMEND_WINDOW_DAYS}일 안에 열리는(진행 중 포함) 보이는 행사.
 *       이미 찜·예매한 행사와 자기가 등록한 행사는 뺀다.</li>
 *   <li>[R-05] {@link Policy#RECOMMEND_DISCOVERY_EVERY}개마다 1개는 발견 슬롯</li>
 * </ul>
 * 계산 결과는 저장하지 않는다 (매번 계산). TODO(확인 필요): 회원·행사가 많아지면 member_taste에 행동 점수를 모아 두는 배치로 바꾼다.
 */
@Service
public class RecommendationService {

    private final RecommendationMapper mapper;
    private final PreferenceMapper preferenceMapper;
    private final MemberTasteMapper tasteMapper;
    private final Clock clock;

    @Autowired
    public RecommendationService(RecommendationMapper mapper, PreferenceMapper preferenceMapper,
                                 MemberTasteMapper tasteMapper) {
        this(mapper, preferenceMapper, tasteMapper, Clock.system(Policy.ZONE));
    }

    RecommendationService(RecommendationMapper mapper, PreferenceMapper preferenceMapper,
                          MemberTasteMapper tasteMapper, Clock clock) {
        this.mapper = mapper;
        this.preferenceMapper = preferenceMapper;
        this.tasteMapper = tasteMapper;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public RecommendationResponse recommend(long memberId, int limit) {
        int size = limit < 1 || limit > Policy.RECOMMEND_MAX_ITEMS ? Policy.RECOMMEND_MAX_ITEMS : limit;
        LocalDate today = LocalDate.now(clock);
        LocalDate until = today.plusDays(Policy.RECOMMEND_WINDOW_DAYS);
        TasteProfile profile = profile(memberId);
        List<RecommendCandidate> candidates = mapper.findCandidates(memberId, today, until,
                Policy.RECOMMEND_CANDIDATE_LIMIT);
        List<RecommendedEvent> items = RecommendationPlanner
                .plan(candidates, profile, size, Policy.RECOMMEND_DISCOVERY_EVERY).stream()
                .map(p -> new RecommendedEvent(summary(p.event(), today), p.slot().name(), p.reason()))
                .toList();
        return new RecommendationResponse(items, !profile.isEmpty(), today, until);
    }

    /** 관심사 + 월드컵 점수 + 행동 신호를 합친 취향 */
    TasteProfile profile(long memberId) {
        TasteProfile profile = new TasteProfile();
        for (PreferenceRow row : preferenceMapper.findByMember(memberId)) {
            switch (row.prefType()) {
                case PreferenceService.CATEGORY -> profile.add(TasteProfile.CATEGORY, row.prefValue(),
                        TasteWeights.PREFERENCE_CATEGORY);
                case PreferenceService.REGION -> profile.add(TasteProfile.REGION, row.prefValue(),
                        TasteWeights.PREFERENCE_REGION);
                case "GENRE" -> profile.add(TasteProfile.GENRE, row.prefValue(), TasteWeights.PREFERENCE_GENRE);
                default -> { }
            }
        }
        for (TasteRow row : tasteMapper.findByMember(memberId)) {
            profile.add(row.tasteType(), row.tasteKey(), row.score().doubleValue() * TasteWeights.TASTE_SCORE);
        }
        for (TasteSignal signal : mapper.findSignals(memberId)) {
            profile.add(signal.tasteType(), signal.tasteKey(), signal.cnt() * signalWeight(signal));
        }
        return profile;
    }

    static double signalWeight(TasteSignal signal) {
        boolean category = TasteProfile.CATEGORY.equals(signal.tasteType());
        return switch (signal.source()) {
            case "WISH" -> category ? TasteWeights.WISH_CATEGORY : TasteWeights.WISH_GENRE;
            case "BOOK" -> category ? TasteWeights.BOOK_CATEGORY : TasteWeights.BOOK_GENRE;
            case "VIEW" -> category ? TasteWeights.VIEW_CATEGORY : TasteWeights.VIEW_GENRE;
            default -> 0;
        };
    }

    /** [R-06] 이 행사 장소 반경 2km 안, 추천 기간 안에 열리는 다른 행사로 짠 도보 코스 (비회원 공개) */
    @Transactional(readOnly = true)
    public CourseResponse course(long eventId) {
        CourseBase base = mapper.findCourseBase(eventId);
        if (base == null) throw new RecommendException(HttpStatus.NOT_FOUND, "행사를 찾을 수 없어요.");
        int radius = Policy.COURSE_RADIUS_METERS;
        if (base.lat() == null || base.lng() == null) {
            return new CourseResponse(eventId, base.title(), base.venueName(), false, radius, List.of());
        }
        LocalDate today = LocalDate.now(clock);
        double lat = base.lat().doubleValue();
        double lng = base.lng().doubleValue();
        // 같은 장소의 행사도 나올 수 있게 넉넉히 받고, 순서는 CoursePlanner가 정한다
        List<RecommendCandidate> nearby = mapper.findNearby(eventId, lat, lng, CoursePlanner.latDelta(radius),
                CoursePlanner.lngDelta(radius, lat), radius, today, today.plusDays(Policy.RECOMMEND_WINDOW_DAYS),
                Policy.COURSE_MAX_SPOTS * 3);
        List<Spot> spots = nearby.stream()
                .filter(c -> c.getVenueLat() != null && c.getVenueLng() != null)
                .map(Spot::new)
                .toList();
        List<CourseStop> stops = new ArrayList<>();
        for (CoursePlanner.Stop<Spot> stop : CoursePlanner.order(new Point(lat, lng), spots, Policy.COURSE_MAX_SPOTS)) {
            stops.add(new CourseStop(stops.size() + 1, summary(stop.item().candidate, today), stop.legMeters(),
                    walkMinutes(stop.legMeters())));
        }
        return new CourseResponse(eventId, base.title(), base.venueName(), true, radius, stops);
    }

    static int walkMinutes(int meters) {
        return Math.max(1, (int) Math.ceil(meters / (double) Policy.COURSE_WALK_METERS_PER_MINUTE));
    }

    private static EventSummaryResponse summary(RecommendCandidate c, LocalDate today) {
        c.setBadge(EventFormats.badge(c.getStartDate(), c.getEndDate(), today));
        return EventSummaryResponse.from(c);
    }

    private record Spot(RecommendCandidate candidate) implements CoursePlanner.Located {
        @Override
        public Point point() {
            return new Point(candidate.getVenueLat().doubleValue(), candidate.getVenueLng().doubleValue());
        }
    }
}
