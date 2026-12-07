package com.popcon.recommend.service;

import com.popcon.common.constant.Policy;
import com.popcon.event.domain.Category;
import com.popcon.event.dto.EventFormats;
import com.popcon.event.dto.EventSummaryResponse;
import com.popcon.recommend.domain.RecommendCandidate;
import com.popcon.recommend.domain.TasteProfile;
import com.popcon.recommend.domain.TasteWeights;
import com.popcon.recommend.domain.TournamentBracket;
import com.popcon.recommend.domain.TournamentBracket.Pick;
import com.popcon.recommend.domain.TournamentBracket.State;
import com.popcon.recommend.domain.TournamentSeeds;
import com.popcon.recommend.dto.TournamentDtos.TasteScore;
import com.popcon.recommend.dto.TournamentDtos.TournamentView;
import com.popcon.recommend.mapper.MemberTasteMapper;
import com.popcon.recommend.mapper.TasteTournamentMapper;
import com.popcon.recommend.mapper.TasteTournamentMapper.NewTournament;
import com.popcon.recommend.mapper.TasteTournamentMapper.TournamentRow;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * [R-08] 취향 월드컵 (서버가 대진·진행을 관리), [R-09] 결과.
 * <ul>
 *   <li>후보: 실제 진행 중·예정 행사 중 인기 행사를 카테고리별로 돌아가며 뽑는다 (8강 또는 16강).</li>
 *   <li>새 판을 시작하면 진행 중이던 판은 ABANDONED. 회원 행을 먼저 잠가 동시에 두 번 시작해도 진행 중인 판은 하나다.</li>
 *   <li>선택할 때 판 행을 잠근다 (FOR UPDATE). 같은 경기 두 번 저장은 uk_taste_pick_match가 막는다.</li>
 *   <li>잠금 순서: member → taste_tournament. 선택도 회원 행부터 잡는다 (결승에서 member_taste를 처음 넣을 때
 *       외래 키 검사로 회원 행에 공유 잠금이 걸려, 새 판 시작과 순서가 엇갈리지 않게).</li>
 *   <li>결승까지 끝나면 고른 행사들의 카테고리·장르·시·도 점수를 member_taste에 더한다 (추천 R-01에 반영).</li>
 * </ul>
 */
@Service
public class TasteTournamentService {

    static final String IN_PROGRESS = "IN_PROGRESS";
    static final String COMPLETED = "COMPLETED";
    /** 후보 묶음 크기 = 강 수 × 이 값 (카테고리를 섞을 여유) */
    static final int POOL_FACTOR = 6;
    static final int TOP_CATEGORY_COUNT = 3;
    /** 고를 수 있는 강 수 (DDL chk_taste_tournament_size: 8 / 16). 그 밖의 값은 400 */
    static final Set<Integer> SIZES = Set.of(8, 16);

    private final TasteTournamentMapper mapper;
    private final MemberTasteMapper tasteMapper;
    private final Clock clock;
    private final Random random;

    @Autowired
    public TasteTournamentService(TasteTournamentMapper mapper, MemberTasteMapper tasteMapper) {
        this(mapper, tasteMapper, Clock.system(Policy.ZONE), new Random());
    }

    TasteTournamentService(TasteTournamentMapper mapper, MemberTasteMapper tasteMapper, Clock clock, Random random) {
        this.mapper = mapper;
        this.tasteMapper = tasteMapper;
        this.clock = clock;
        this.random = random;
    }

    /** 진행 중인 판. 없으면 null */
    @Transactional(readOnly = true)
    public TournamentView current(long memberId) {
        TournamentRow row = mapper.findInProgress(memberId);
        return row == null ? null : view(row, memberId);
    }

    @Transactional
    public TournamentView start(long memberId, Integer requestedSize) {
        if (requestedSize != null && !SIZES.contains(requestedSize)) {
            throw new RecommendException(HttpStatus.BAD_REQUEST, "월드컵은 8강 또는 16강으로만 시작할 수 있어요.");
        }
        int size = requestedSize == null ? Policy.TASTE_TOURNAMENT_DEFAULT_SIZE : requestedSize;
        List<RecommendCandidate> pool = mapper.findPool(LocalDate.now(clock), size * POOL_FACTOR);
        List<Long> seeds = TournamentSeeds.pick(pool, size, random);
        if (seeds.isEmpty()) {
            throw new RecommendException(HttpStatus.CONFLICT,
                    "월드컵을 열 행사가 아직 " + size + "개가 안 돼요. 행사가 더 모이면 다시 해 주세요.");
        }
        mapper.lockMember(memberId);
        mapper.abandonInProgress(memberId);
        NewTournament tournament = new NewTournament(memberId, size);
        mapper.insertTournament(tournament);
        mapper.insertEntries(tournament.tournamentId, seeds);
        return view(new TournamentRow(tournament.tournamentId, memberId, size, IN_PROGRESS, null), seeds, List.of(),
                memberId);
    }

    @Transactional
    public TournamentView pick(long memberId, long tournamentId, int roundSize, int matchNo, long pickedEventId) {
        mapper.lockMember(memberId);
        TournamentRow row = mapper.lockById(tournamentId);
        if (row == null || row.memberId() != memberId) {
            throw new RecommendException(HttpStatus.NOT_FOUND, "월드컵을 찾을 수 없어요.");
        }
        if (!IN_PROGRESS.equals(row.status())) {
            throw new RecommendException(HttpStatus.CONFLICT, "이미 끝난 월드컵이에요. 새로 시작해 주세요.");
        }
        List<Long> seeds = mapper.findEntries(tournamentId);
        List<Pick> picks = new ArrayList<>(mapper.findPicks(tournamentId));
        Pick pick;
        try {
            pick = TournamentBracket.validate(TournamentBracket.current(seeds, picks), roundSize, matchNo,
                    pickedEventId);
        } catch (IllegalStateException e) {
            throw new RecommendException(HttpStatus.CONFLICT, e.getMessage());
        }
        try {
            mapper.insertPick(tournamentId, pick.roundSize(), pick.matchNo(), pick.leftEventId(),
                    pick.rightEventId(), pick.pickedEventId());
        } catch (DuplicateKeyException e) {
            throw new RecommendException(HttpStatus.CONFLICT, "이미 고른 경기예요. 화면을 새로고침해 주세요.");
        }
        picks.add(pick);
        State next = TournamentBracket.current(seeds, picks);
        if (!next.finished()) {
            return view(row, seeds, picks, memberId);
        }
        if (mapper.complete(tournamentId, next.winnerEventId(), LocalDateTime.now(clock)) == 0) {
            throw new RecommendException(HttpStatus.CONFLICT, "이미 끝난 월드컵이에요.");
        }
        applyTaste(memberId, picks, next.winnerEventId());
        TournamentRow done = new TournamentRow(tournamentId, memberId, row.roundSize(), COMPLETED,
                next.winnerEventId());
        return view(done, seeds, picks, memberId);
    }

    /** 고른 행사마다 +1, 우승 행사는 보너스. 같은 키는 합쳐서 한 번에 더한다 */
    void applyTaste(long memberId, List<Pick> picks, long winnerEventId) {
        Set<Long> ids = new HashSet<>();
        picks.forEach(p -> ids.add(p.pickedEventId()));
        ids.add(winnerEventId);
        Map<Long, RecommendCandidate> cards = cards(ids);
        Map<String, Double> deltas = new LinkedHashMap<>();
        for (Pick p : picks) addDeltas(deltas, cards.get(p.pickedEventId()), TasteWeights.TOURNAMENT_PICK);
        addDeltas(deltas, cards.get(winnerEventId), TasteWeights.TOURNAMENT_WINNER_BONUS);
        deltas.forEach((key, delta) -> {
            int sep = key.indexOf(':');
            tasteMapper.addScore(memberId, key.substring(0, sep), key.substring(sep + 1), BigDecimal.valueOf(delta));
        });
    }

    static void addDeltas(Map<String, Double> deltas, RecommendCandidate c, double weight) {
        if (c == null) return; // 숨김 처리된 행사는 취향에 넣지 않는다
        if (c.getCategory() != null) deltas.merge(TasteProfile.CATEGORY + ":" + c.getCategory().name(), weight, Double::sum);
        if (c.getGenreId() != null) deltas.merge(TasteProfile.GENRE + ":" + c.getGenreId(), weight, Double::sum);
        if (c.getSidoCode() != null) deltas.merge(TasteProfile.REGION + ":" + c.getSidoCode(), weight, Double::sum);
    }

    private TournamentView view(TournamentRow row, long memberId) {
        List<Long> seeds = mapper.findEntries(row.tournamentId());
        return view(row, seeds, mapper.findPicks(row.tournamentId()), memberId);
    }

    private TournamentView view(TournamentRow row, List<Long> seeds, List<Pick> picks, long memberId) {
        State state = TournamentBracket.current(seeds, picks);
        int totalPicks = seeds.size() - 1;
        Map<Long, RecommendCandidate> cards = cards(Stream.of(state.leftEventId(), state.rightEventId(),
                state.winnerEventId()).filter(Objects::nonNull).collect(Collectors.toSet()));
        LocalDate today = LocalDate.now(clock);
        if (state.finished()) {
            return new TournamentView(row.tournamentId(), COMPLETED, row.roundSize(), 1, 0, 0, "우승",
                    picks.size(), totalPicks, null, null, null, null,
                    summary(cards.get(state.winnerEventId()), today), topCategories(memberId));
        }
        return new TournamentView(row.tournamentId(), row.status(), row.roundSize(), state.roundSize(),
                state.matchNo(), state.totalMatches(), roundLabel(state.roundSize()), picks.size(), totalPicks,
                state.leftEventId(), state.rightEventId(),
                summary(cards.get(state.leftEventId()), today), summary(cards.get(state.rightEventId()), today),
                null, List.of());
    }

    List<TasteScore> topCategories(long memberId) {
        return tasteMapper.findByMember(memberId).stream()
                .filter(r -> TasteProfile.CATEGORY.equals(r.tasteType()))
                .filter(r -> Category.fromParam(r.tasteKey()) != null)
                .sorted((a, b) -> b.score().compareTo(a.score()))
                .limit(TOP_CATEGORY_COUNT)
                .map(r -> new TasteScore(r.tasteKey(), Category.fromParam(r.tasteKey()).getLabel(),
                        r.score().doubleValue()))
                .toList();
    }

    static String roundLabel(int roundSize) {
        return roundSize == 2 ? "결승" : roundSize + "강";
    }

    private Map<Long, RecommendCandidate> cards(Set<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        return mapper.findCards(ids).stream()
                .collect(Collectors.toMap(RecommendCandidate::getEventId, Function.identity(), (a, b) -> a));
    }

    private static EventSummaryResponse summary(RecommendCandidate c, LocalDate today) {
        if (c == null) return null;
        c.setBadge(EventFormats.badge(c.getStartDate(), c.getEndDate(), today));
        return EventSummaryResponse.from(c);
    }
}
