package com.popcon.review.service;

import com.popcon.common.dto.PageRequest;
import com.popcon.event.domain.Event;
import com.popcon.event.mapper.EventMapper;
import com.popcon.member.mapper.MemberMapper;
import com.popcon.review.domain.Review;
import com.popcon.review.dto.ReviewRow;
import com.popcon.review.dto.ReviewSummary;
import com.popcon.review.mapper.ReviewMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [C] 리뷰 작성 조건과 회원·행사당 1건 */
class ReviewServiceTest {

    private static final long EVENT_ID = 10L;
    private static final long MEMBER_ID = 5L;
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-29T03:00:00Z"), ZoneId.of("Asia/Seoul"));
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 29);
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 29, 12, 0);

    private ReviewMapper reviewMapper;
    private EventMapper eventMapper;
    private MemberMapper memberMapper;
    private ReviewService service;

    @BeforeEach
    void setUp() {
        reviewMapper = mock(ReviewMapper.class);
        eventMapper = mock(EventMapper.class);
        memberMapper = mock(MemberMapper.class);
        service = new ReviewService(reviewMapper, eventMapper, memberMapper, CLOCK);
        when(memberMapper.findStatusById(anyLong())).thenReturn("ACTIVE");
        // MyBatis는 행이 없으면 null (Mockito 기본값 0L이 아님)
        when(reviewMapper.findUsedTicketId(anyLong(), anyLong())).thenReturn(null);
    }

    @Test
    void 입장한_티켓이_있으면_관람_인증_리뷰를_쓴다() {
        event(TODAY.plusDays(1), TODAY.plusDays(10), 99L);
        when(reviewMapper.findUsedTicketId(MEMBER_ID, EVENT_ID)).thenReturn(77L);
        when(reviewMapper.findByMemberAndEvent(MEMBER_ID, EVENT_ID))
                .thenReturn(null)
                .thenReturn(new Review(1L, EVENT_ID, MEMBER_ID, 77L, 5, "최고", "VISIBLE"));
        LocalDateTime at = LocalDateTime.of(2026, 11, 29, 11, 59);
        when(reviewMapper.findRowById(1L)).thenReturn(new ReviewRow(1L, MEMBER_ID, "나", 5, "최고", true, at, at));

        ReviewService.ReviewView view = service.write(EVENT_ID, MEMBER_ID, 5, "  최고  ");

        verify(reviewMapper).insert(EVENT_ID, MEMBER_ID, 77L, 5, "최고");
        assertThat(view.verified()).isTrue();
        assertThat(view.mine()).isTrue();
        // 목록과 같은 모양: 닉네임과 DB 작성 시각이 들어 있다
        assertThat(view.nickname()).isEqualTo("나");
        assertThat(view.createdAt()).isEqualTo(at);
    }

    @Test
    void 확정_예매가_있어도_행사_당일_회차가_끝나기_전이면_못_쓴다() {
        // 행사는 오늘 시작했지만 산 회차가 아직 끝나지 않았다 (날짜만 보고 허용하던 문제)
        event(TODAY, TODAY.plusDays(10), null);
        when(reviewMapper.countEndedBookings(MEMBER_ID, EVENT_ID, NOW)).thenReturn(0L);

        ReviewService.Eligibility eligibility = service.eligibility(EVENT_ID, MEMBER_ID);
        assertThat(eligibility.canWrite()).isFalse();
        assertThat(eligibility.reason()).isEqualTo(ReviewService.NOT_YET);
        assertThatThrownBy(() -> service.write(EVENT_ID, MEMBER_ID, 4, "기대돼요"))
                .isInstanceOfSatisfying(ReviewException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(e.getMessage()).isEqualTo(ReviewService.NOT_YET);
                });
    }

    @Test
    void 예매한_회차가_끝나면_쓸_수_있고_입장_확인이_없으면_관람_인증은_아니다() {
        event(TODAY.minusDays(1), TODAY.plusDays(10), null);
        when(reviewMapper.countEndedBookings(MEMBER_ID, EVENT_ID, NOW)).thenReturn(1L);

        ReviewService.Eligibility eligibility = service.eligibility(EVENT_ID, MEMBER_ID);
        assertThat(eligibility.canWrite()).isTrue();
        // 저장되는 리뷰도 ticket_id가 없어 verified=false다. 둘이 같아야 한다
        assertThat(eligibility.verified()).isFalse();

        when(reviewMapper.findByMemberAndEvent(MEMBER_ID, EVENT_ID))
                .thenReturn(null)
                .thenReturn(new Review(1L, EVENT_ID, MEMBER_ID, null, 4, "좋았어요", "VISIBLE"));
        when(reviewMapper.findRowById(1L)).thenReturn(new ReviewRow(1L, MEMBER_ID, "나", 4, "좋았어요", false, NOW, NOW));
        assertThat(service.write(EVENT_ID, MEMBER_ID, 4, "좋았어요").verified()).isEqualTo(eligibility.verified());
        verify(reviewMapper).insert(EVENT_ID, MEMBER_ID, null, 4, "좋았어요");
    }

    @Test
    void 정지_회원은_작성_가능_여부가_false다() {
        event(TODAY.minusDays(10), TODAY.minusDays(1), null);
        when(memberMapper.findStatusById(MEMBER_ID)).thenReturn("SUSPENDED");

        ReviewService.Eligibility eligibility = service.eligibility(EVENT_ID, MEMBER_ID);
        assertThat(eligibility.canWrite()).isFalse();
        assertThat(eligibility.reason()).isEqualTo(ReviewService.SUSPENDED_REASON);
    }

    @Test
    void 관리자가_숨긴_리뷰가_있으면_다시_쓸_수_없다() {
        event(TODAY.minusDays(10), TODAY.minusDays(1), null);
        when(reviewMapper.findByMemberAndEvent(MEMBER_ID, EVENT_ID))
                .thenReturn(new Review(1L, EVENT_ID, MEMBER_ID, null, 3, "보통", "HIDDEN"));

        assertThat(service.eligibility(EVENT_ID, MEMBER_ID).canWrite()).isFalse();
        assertThatThrownBy(() -> service.write(EVENT_ID, MEMBER_ID, 5, "다시"))
                .isInstanceOfSatisfying(ReviewException.class,
                        e -> assertThat(e.getMessage()).isEqualTo(ReviewService.HIDDEN_REASON));
        verify(reviewMapper, never()).revive(anyLong(), anyLong(), any(), anyInt(), anyString());
    }

    @Test
    void 끝난_행사는_누구나_쓰지만_관람_인증은_없다() {
        event(TODAY.minusDays(10), TODAY.minusDays(1), null);
        ReviewService.Eligibility eligibility = service.eligibility(EVENT_ID, MEMBER_ID);
        assertThat(eligibility.canWrite()).isTrue();
        assertThat(eligibility.verified()).isFalse();
    }

    @Test
    void 등록한_관계자는_자기_행사에_리뷰를_쓸_수_없다() {
        event(TODAY.minusDays(10), TODAY.minusDays(1), MEMBER_ID);
        assertThatThrownBy(() -> service.write(EVENT_ID, MEMBER_ID, 5, "우리 행사 최고"))
                .isInstanceOfSatisfying(ReviewException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(reviewMapper, never()).insert(anyLong(), anyLong(), any(), anyInt(), anyString());
    }

    @Test
    void 이미_쓴_리뷰가_있으면_409_지운_리뷰는_다시_살린다() {
        event(TODAY.minusDays(10), TODAY.minusDays(1), null);
        when(reviewMapper.findByMemberAndEvent(MEMBER_ID, EVENT_ID))
                .thenReturn(new Review(1L, EVENT_ID, MEMBER_ID, null, 3, "보통", "VISIBLE"));
        assertThatThrownBy(() -> service.write(EVENT_ID, MEMBER_ID, 5, "다시"))
                .isInstanceOfSatisfying(ReviewException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));

        when(reviewMapper.findByMemberAndEvent(MEMBER_ID, EVENT_ID))
                .thenReturn(new Review(1L, EVENT_ID, MEMBER_ID, null, 3, "보통", "DELETED"))
                .thenReturn(new Review(1L, EVENT_ID, MEMBER_ID, null, 5, "다시", "VISIBLE"));
        when(reviewMapper.revive(1L, MEMBER_ID, null, 5, "다시")).thenReturn(1);
        when(reviewMapper.findRowById(1L)).thenReturn(new ReviewRow(1L, MEMBER_ID, "나", 5, "다시", false, NOW, NOW));
        assertThat(service.write(EVENT_ID, MEMBER_ID, 5, "다시").rating()).isEqualTo(5);
    }

    @Test
    void 동시에_두_번_써도_UNIQUE_위반은_409로_바꾼다() {
        event(TODAY.minusDays(10), TODAY.minusDays(1), null);
        doThrow(new DuplicateKeyException("uk_review_member_event"))
                .when(reviewMapper).insert(eq(EVENT_ID), eq(MEMBER_ID), any(), anyInt(), anyString());
        assertThatThrownBy(() -> service.write(EVENT_ID, MEMBER_ID, 5, "좋아요"))
                .isInstanceOfSatisfying(ReviewException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void 별점과_내용을_검사한다() {
        event(TODAY.minusDays(10), TODAY.minusDays(1), null);
        assertThatThrownBy(() -> service.write(EVENT_ID, MEMBER_ID, 6, "내용"))
                .isInstanceOf(ReviewException.class);
        assertThatThrownBy(() -> service.write(EVENT_ID, MEMBER_ID, 3, "   "))
                .isInstanceOf(ReviewException.class);
        assertThatThrownBy(() -> service.write(EVENT_ID, MEMBER_ID, 3, "가".repeat(2001)))
                .isInstanceOf(ReviewException.class);
    }

    @Test
    void 남의_리뷰는_고칠_수_없다() {
        when(reviewMapper.findById(1L)).thenReturn(new Review(1L, EVENT_ID, 999L, null, 3, "남의 글", "VISIBLE"));
        assertThatThrownBy(() -> service.update(EVENT_ID, 1L, MEMBER_ID, 5, "바꿈"))
                .isInstanceOfSatisfying(ReviewException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        assertThatThrownBy(() -> service.update(EVENT_ID, 1L, MEMBER_ID, 5, "바꿈"))
                .hasMessage("내가 쓴 리뷰만 고칠 수 있어요.");
        assertThatThrownBy(() -> service.delete(EVENT_ID, 1L, MEMBER_ID))
                .isInstanceOfSatisfying(ReviewException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(e.getMessage()).isEqualTo("내가 쓴 리뷰만 지울 수 있어요.");
                });
        verify(reviewMapper, never()).softDelete(anyLong(), anyLong());
    }

    @Test
    void 목록은_평균을_소수_첫째_자리로_내_리뷰를_표시한다() {
        event(TODAY.minusDays(1), TODAY.plusDays(10), null);
        when(reviewMapper.summarize(EVENT_ID)).thenReturn(new ReviewSummary(2L, 4.25));
        LocalDateTime at = LocalDateTime.of(2026, 11, 28, 10, 0);
        when(reviewMapper.findVisiblePage(EVENT_ID, 0, 10)).thenReturn(List.of(
                new ReviewRow(1L, MEMBER_ID, "나", 5, "좋아요", true, at, at),
                new ReviewRow(2L, 6L, "남", 4, "괜찮아요", false, at, at.plusMinutes(5))));

        ReviewService.ReviewPage page = service.list(EVENT_ID, MEMBER_ID, new PageRequest(1, 10));

        assertThat(page.reviewCount()).isEqualTo(2);
        assertThat(page.averageRating()).isEqualTo(4.3);
        assertThat(page.page().getContent()).extracting(ReviewService.ReviewView::mine).containsExactly(true, false);
        assertThat(page.page().getContent()).extracting(ReviewService.ReviewView::edited).containsExactly(false, true);
    }

    @Test
    void 숨김_반려_등_공개되지_않은_행사의_리뷰_목록은_404() {
        // EventMapper.findById는 공개(또는 종료) 행사가 아니면 null
        when(eventMapper.findById(EVENT_ID)).thenReturn(null);

        assertThatThrownBy(() -> service.list(EVENT_ID, null, new PageRequest(1, 10)))
                .isInstanceOfSatisfying(ReviewException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(reviewMapper, never()).summarize(anyLong());
        verify(reviewMapper, never()).findVisiblePage(anyLong(), anyInt(), anyInt());
    }

    private void event(LocalDate start, LocalDate end, Long owner) {
        Event event = new Event();
        event.setEventId(EVENT_ID);
        event.setStartDate(start);
        event.setEndDate(end);
        event.setOwnerMemberId(owner);
        when(eventMapper.findById(EVENT_ID)).thenReturn(event);
    }
}
