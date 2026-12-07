package com.popcon.recommend.service;

import com.popcon.common.constant.Policy;
import com.popcon.event.domain.Category;
import com.popcon.recommend.domain.RecommendCandidate;
import com.popcon.recommend.domain.TournamentBracket.Pick;
import com.popcon.recommend.dto.TournamentDtos.TournamentView;
import com.popcon.recommend.mapper.MemberTasteMapper;
import com.popcon.recommend.mapper.TasteTournamentMapper;
import com.popcon.recommend.mapper.TasteTournamentMapper.NewTournament;
import com.popcon.recommend.mapper.TasteTournamentMapper.TournamentRow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Random;

import static com.popcon.recommend.domain.RecommendFixtures.event;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [R-08][R-09] 취향 월드컵 서비스 */
class TasteTournamentServiceTest {

    private static final long MEMBER = 7L;
    private static final long TOURNAMENT = 99L;
    private static final List<Long> SEEDS = List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L);

    private TasteTournamentMapper mapper;
    private MemberTasteMapper tasteMapper;
    private TasteTournamentService service;

    @BeforeEach
    void setUp() {
        mapper = mock(TasteTournamentMapper.class);
        tasteMapper = mock(MemberTasteMapper.class);
        Clock clock = Clock.fixed(Instant.parse("2026-11-29T01:00:00Z"), Policy.ZONE);
        service = new TasteTournamentService(mapper, tasteMapper, clock, new Random(3));
        when(mapper.findCards(any())).thenAnswer(inv -> {
            Collection<Long> ids = inv.getArgument(0);
            return ids.stream().map(id -> card(id)).toList();
        });
    }

    static RecommendCandidate card(long id) {
        RecommendCandidate c = event(id, id % 2 == 0 ? Category.EXHIBITION : Category.PERFORMANCE, 10, 0);
        c.setStartDate(LocalDate.of(2026, 11, 20));
        c.setEndDate(LocalDate.of(2026, 12, 20));
        c.setSidoCode("11");
        return c;
    }

    @Test
    void 새_판은_진행_중이던_판을_그만두고_실제_행사로_대진을_만든다() {
        List<RecommendCandidate> pool = new ArrayList<>();
        for (long i = 1; i <= 12; i++) pool.add(card(i));
        when(mapper.findPool(eq(LocalDate.of(2026, 11, 29)), anyInt())).thenReturn(pool);
        doAnswer(inv -> {
            inv.<NewTournament>getArgument(0).tournamentId = TOURNAMENT;
            return 1;
        }).when(mapper).insertTournament(any());
        when(mapper.findPicks(TOURNAMENT)).thenReturn(List.of());

        TournamentView view = service.start(MEMBER, 8);

        // 회원 행을 먼저 잠가서 동시에 두 번 시작해도 진행 중인 판이 둘 생기지 않는다
        var order = inOrder(mapper);
        order.verify(mapper).lockMember(MEMBER);
        order.verify(mapper).abandonInProgress(MEMBER);
        order.verify(mapper).insertTournament(any());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Long>> seeds = ArgumentCaptor.forClass(List.class);
        order.verify(mapper).insertEntries(eq(TOURNAMENT), seeds.capture());
        assertThat(seeds.getValue()).hasSize(8).doesNotHaveDuplicates();
        assertThat(view.roundSize()).isEqualTo(8);
        assertThat(view.matchNo()).isEqualTo(1);
        assertThat(view.roundLabel()).isEqualTo("8강");
        assertThat(view.left()).isNotNull();
        assertThat(view.right()).isNotNull();
        assertThat(view.totalPicks()).isEqualTo(7);
    }

    @Test
    void 후보가_모자라면_시작하지_않는다() {
        when(mapper.findPool(any(), anyInt())).thenReturn(List.of(card(1), card(2)));

        RecommendException e = catchThrowableOfType(RecommendException.class, () -> service.start(MEMBER, 8));

        assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        verify(mapper, never()).abandonInProgress(anyLong());
        verify(mapper, never()).insertTournament(any());
    }

    @Test
    void 강_수는_8_또는_16만_받고_그_밖의_값은_400() {
        for (int size : new int[] {0, 4, 7, 32, -8}) {
            RecommendException e = catchThrowableOfType(RecommendException.class, () -> service.start(MEMBER, size));
            assertThat(e).as("size=" + size).isNotNull();
            assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        }
        verify(mapper, never()).findPool(any(), anyInt());
        verify(mapper, never()).insertTournament(any());

        // 안 보내면 기본값(8강)
        when(mapper.findPool(any(), anyInt())).thenReturn(List.of());
        catchThrowableOfType(RecommendException.class, () -> service.start(MEMBER, null));
        verify(mapper).findPool(any(), eq(Policy.TASTE_TOURNAMENT_DEFAULT_SIZE * TasteTournamentService.POOL_FACTOR));
    }

    @Test
    void 선택도_회원_행을_판_행보다_먼저_잠근다() {
        when(mapper.lockById(TOURNAMENT)).thenReturn(new TournamentRow(TOURNAMENT, 1L, 8, "IN_PROGRESS", null));

        catchThrowableOfType(RecommendException.class, () -> service.pick(MEMBER, TOURNAMENT, 8, 1, 1L));

        var order = inOrder(mapper);
        order.verify(mapper).lockMember(MEMBER);
        order.verify(mapper).lockById(TOURNAMENT);
    }

    @Test
    void 남의_판에는_고를_수_없다() {
        when(mapper.lockById(TOURNAMENT)).thenReturn(new TournamentRow(TOURNAMENT, 1L, 8, "IN_PROGRESS", null));

        RecommendException e = catchThrowableOfType(RecommendException.class,
                () -> service.pick(MEMBER, TOURNAMENT, 8, 1, 1L));

        assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        verify(mapper, never()).insertPick(anyLong(), anyInt(), anyInt(), anyLong(), anyLong(), anyLong());
    }

    @Test
    void 지금_경기가_아니면_409() {
        when(mapper.lockById(TOURNAMENT)).thenReturn(new TournamentRow(TOURNAMENT, MEMBER, 8, "IN_PROGRESS", null));
        when(mapper.findEntries(TOURNAMENT)).thenReturn(SEEDS);
        when(mapper.findPicks(TOURNAMENT)).thenReturn(List.of());

        RecommendException e = catchThrowableOfType(RecommendException.class,
                () -> service.pick(MEMBER, TOURNAMENT, 8, 2, 3L));

        assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void 결승을_고르면_끝나고_고른_행사의_취향_점수가_오른다() {
        // 결승 직전까지: 8강 왼쪽(1,3,5,7) → 4강 1, 5 → 결승 1 vs 5
        List<Pick> picks = new ArrayList<>(List.of(
                new Pick(8, 1, 1, 2, 1), new Pick(8, 2, 3, 4, 3), new Pick(8, 3, 5, 6, 5), new Pick(8, 4, 7, 8, 7),
                new Pick(4, 1, 1, 3, 1), new Pick(4, 2, 5, 7, 5)));
        when(mapper.lockById(TOURNAMENT)).thenReturn(new TournamentRow(TOURNAMENT, MEMBER, 8, "IN_PROGRESS", null));
        when(mapper.findEntries(TOURNAMENT)).thenReturn(SEEDS);
        when(mapper.findPicks(TOURNAMENT)).thenReturn(picks);
        when(mapper.complete(eq(TOURNAMENT), eq(5L), any())).thenReturn(1);
        when(tasteMapper.findByMember(MEMBER)).thenReturn(List.of(
                new MemberTasteMapper.TasteRow("CATEGORY", "PERFORMANCE", new BigDecimal("10.000"))));

        TournamentView view = service.pick(MEMBER, TOURNAMENT, 2, 1, 5L);

        assertThat(view.status()).isEqualTo("COMPLETED");
        assertThat(view.winner().id()).isEqualTo(5L);
        assertThat(view.topCategories()).extracting(s -> s.label()).containsExactly("공연");
        verify(mapper).insertPick(TOURNAMENT, 2, 1, 1L, 5L, 5L);
        // 고른 행사 7번(1,3,5,7,1,5,5)은 모두 홀수 = 공연: 7 × 1점 + 우승 보너스 3점
        verify(tasteMapper).addScore(MEMBER, "CATEGORY", "PERFORMANCE", BigDecimal.valueOf(10.0));
        verify(tasteMapper).addScore(MEMBER, "REGION", "11", BigDecimal.valueOf(10.0));
    }

    @Test
    void 이미_끝난_판은_고를_수_없다() {
        when(mapper.lockById(TOURNAMENT)).thenReturn(new TournamentRow(TOURNAMENT, MEMBER, 8, "COMPLETED", 3L));

        RecommendException e = catchThrowableOfType(RecommendException.class,
                () -> service.pick(MEMBER, TOURNAMENT, 2, 1, 3L));

        assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        verify(tasteMapper, never()).addScore(anyLong(), any(), any(), any());
    }
}
