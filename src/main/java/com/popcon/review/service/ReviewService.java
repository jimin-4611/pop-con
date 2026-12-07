package com.popcon.review.service;

import org.springframework.beans.factory.annotation.Autowired;
import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.event.domain.Event;
import com.popcon.event.mapper.EventMapper;
import com.popcon.member.mapper.MemberMapper;
import com.popcon.review.domain.Review;
import com.popcon.review.dto.ReviewRow;
import com.popcon.review.dto.ReviewSummary;
import com.popcon.review.mapper.ReviewMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * [C] 행사 리뷰 (별점 1~5 + 내용). 회원·행사당 1건.
 * 쓸 수 있는 사람 (TODO(확인 필요): 설계서의 리뷰 작성 조건과 맞출 것. 지금은 임시 규칙):
 * <ol>
 *   <li>그 행사 티켓으로 입장한(USED) 회원 → 관람 인증 리뷰 (review.ticket_id)</li>
 *   <li>확정된 예매(티켓·입장권 구매)가 있고 그 회차가 끝난 뒤 (날짜가 아니라 회차 종료 시각 기준)</li>
 *   <li>행사가 끝난 뒤(종료일 다음 날부터)에는 로그인 회원 누구나</li>
 * </ol>
 * 관람 인증(verified)은 입장한 티켓이 있을 때만이다. 작성 가능 여부(eligibility)와 저장(write)은 같은 판정(decide)을 쓴다.
 * 행사를 등록한 관계자는 자기 행사에 리뷰를 쓸 수 없다. 정지 회원은 SuspendedMemberInterceptor가 쓰기 요청을 막고,
 * 작성 가능 여부도 false로 알려 준다.
 */
@Service
public class ReviewService {

    public record ReviewView(long reviewId, String nickname, int rating, String content, boolean verified,
                             boolean mine, LocalDateTime createdAt, boolean edited) {
    }

    public record ReviewPage(long reviewCount, Double averageRating, PageResponse<ReviewView> page) {
    }

    /** reason: 쓸 수 없을 때 화면에 보여 줄 이유. myReview: 이미 쓴 리뷰 (수정·삭제용) */
    public record Eligibility(boolean canWrite, boolean verified, String reason, ReviewView myReview) {
    }

    static final String NOT_YET = "관람한 뒤(입장 확인 후) 또는 행사가 끝난 뒤에 리뷰를 쓸 수 있어요.";
    static final String SUSPENDED_REASON = "정지된 계정은 리뷰를 쓸 수 없어요.";
    static final String HIDDEN_REASON = "관리자가 숨긴 리뷰가 있어 새로 쓸 수 없어요.";

    private final ReviewMapper reviewMapper;
    private final EventMapper eventMapper;
    private final MemberMapper memberMapper;
    private final Clock clock;

    @Autowired
    public ReviewService(ReviewMapper reviewMapper, EventMapper eventMapper, MemberMapper memberMapper) {
        this(reviewMapper, eventMapper, memberMapper, Clock.system(Policy.ZONE));
    }

    ReviewService(ReviewMapper reviewMapper, EventMapper eventMapper, MemberMapper memberMapper, Clock clock) {
        this.reviewMapper = reviewMapper;
        this.eventMapper = eventMapper;
        this.memberMapper = memberMapper;
        this.clock = clock;
    }

    /** 행사 상세와 같은 기준(EventMapper.findById)으로 보이지 않는 행사면 404 */
    @Transactional(readOnly = true)
    public ReviewPage list(long eventId, Long viewerId, PageRequest page) {
        requireEvent(eventId);
        ReviewSummary summary = reviewMapper.summarize(eventId);
        long count = summary == null || summary.reviewCount() == null ? 0 : summary.reviewCount();
        List<ReviewView> rows = count == 0 || page.getOffset() >= count ? List.of()
                : reviewMapper.findVisiblePage(eventId, page.getOffset(), page.getSize()).stream()
                        .map(r -> view(r, viewerId)).toList();
        Double average = count == 0 ? null : Math.round(summary.averageRating() * 10) / 10.0;
        return new ReviewPage(count, average, new PageResponse<>(rows, count, page));
    }

    @Transactional(readOnly = true)
    public Eligibility eligibility(long eventId, Long memberId) {
        Event event = requireEvent(eventId);
        if (memberId == null) {
            return new Eligibility(false, false, "로그인하면 리뷰를 쓸 수 있어요.", null);
        }
        // 세션의 상태는 로그인 시점 값이라 DB로 다시 본다 (SuspendedMemberInterceptor와 같은 기준)
        if ("SUSPENDED".equals(memberMapper.findStatusById(memberId))) {
            return new Eligibility(false, false, SUSPENDED_REASON, null);
        }
        Review mine = reviewMapper.findByMemberAndEvent(memberId, eventId);
        if (mine != null && mine.isVisible()) {
            return new Eligibility(false, mine.ticketId() != null, "이미 리뷰를 썼어요. 수정하거나 지울 수 있어요.",
                    new ReviewView(mine.reviewId(), null, mine.rating(), mine.content(), mine.ticketId() != null,
                            true, null, false));
        }
        if (mine != null && Review.HIDDEN.equals(mine.status())) {
            return new Eligibility(false, false, HIDDEN_REASON, null);
        }
        Decision decision = decide(event, memberId);
        // 저장되는 리뷰의 verified(ticket_id 있음)와 같은 값
        return new Eligibility(decision.allowed(), decision.ticketId() != null, decision.reason(), null);
    }

    @Transactional
    public ReviewView write(long eventId, long memberId, Integer rating, String content) {
        Event event = requireEvent(eventId);
        int r = validRating(rating);
        String text = validContent(content);
        Decision decision = decide(event, memberId);
        if (!decision.allowed()) {
            throw new ReviewException(HttpStatus.FORBIDDEN, decision.reason());
        }
        Review existing = reviewMapper.findByMemberAndEvent(memberId, eventId);
        if (existing != null) {
            if (!Review.DELETED.equals(existing.status())) {
                throw new ReviewException(HttpStatus.CONFLICT, existing.isVisible()
                        ? "이미 이 행사에 리뷰를 썼어요." : HIDDEN_REASON);
            }
            if (reviewMapper.revive(existing.reviewId(), memberId, decision.ticketId(), r, text) != 1) {
                throw new ReviewException(HttpStatus.CONFLICT, "리뷰를 저장하지 못했어요. 다시 시도해 주세요.");
            }
        } else {
            try {
                reviewMapper.insert(eventId, memberId, decision.ticketId(), r, text);
            } catch (DuplicateKeyException e) {
                // 같은 회원이 동시에 두 번 눌렀을 때 (uk_review_member_event)
                throw new ReviewException(HttpStatus.CONFLICT, "이미 이 행사에 리뷰를 썼어요.");
            }
        }
        Review saved = reviewMapper.findByMemberAndEvent(memberId, eventId);
        // 목록과 같은 모양으로 돌려준다 (닉네임·작성 시각은 DB 값)
        return view(reviewMapper.findRowById(saved.reviewId()), memberId);
    }

    @Transactional
    public void update(long eventId, long reviewId, long memberId, Integer rating, String content) {
        Review review = requireOwnVisible(eventId, reviewId, memberId, "고칠");
        if (reviewMapper.update(review.reviewId(), memberId, validRating(rating), validContent(content)) != 1) {
            throw new ReviewException(HttpStatus.CONFLICT, "리뷰를 수정하지 못했어요. 새로고침 후 다시 시도해 주세요.");
        }
    }

    @Transactional
    public void delete(long eventId, long reviewId, long memberId) {
        Review review = requireOwnVisible(eventId, reviewId, memberId, "지울");
        if (reviewMapper.softDelete(review.reviewId(), memberId) != 1) {
            throw new ReviewException(HttpStatus.CONFLICT, "리뷰를 지우지 못했어요. 새로고침 후 다시 시도해 주세요.");
        }
    }

    /** ticketId: 관람 인증 근거 티켓 (입장한 티켓이 있을 때만) */
    private record Decision(boolean allowed, Long ticketId, String reason) {
    }

    private Decision decide(Event event, long memberId) {
        if (Objects.equals(event.getOwnerMemberId(), memberId)) {
            return new Decision(false, null, "내가 등록한 행사에는 리뷰를 쓸 수 없어요.");
        }
        Long usedTicket = reviewMapper.findUsedTicketId(memberId, event.getEventId());
        if (usedTicket != null) {
            return new Decision(true, usedTicket, null);
        }
        LocalDateTime now = LocalDateTime.now(clock).withNano(0);
        if (reviewMapper.countEndedBookings(memberId, event.getEventId(), now) > 0) {
            // TODO(확인 필요): 입장권(entry_hold) 구매는 ticket 행이 없어 관람 인증(ticket_id)을 남기지 못한다
            return new Decision(true, null, null);
        }
        LocalDate today = now.toLocalDate();
        boolean ended = event.getEndDate() != null && today.isAfter(event.getEndDate());
        if (ended) {
            return new Decision(true, null, null);
        }
        return new Decision(false, null, NOT_YET);
    }

    private Event requireEvent(long eventId) {
        Event event = eventMapper.findById(eventId);
        if (event == null) {
            throw new ReviewException(HttpStatus.NOT_FOUND, "행사를 찾을 수 없어요.");
        }
        return event;
    }

    /** action: 남의 리뷰일 때 문구에 넣을 동작 ("고칠", "지울") */
    private Review requireOwnVisible(long eventId, long reviewId, long memberId, String action) {
        Review review = reviewMapper.findById(reviewId);
        if (review == null || review.eventId() != eventId || !review.isVisible()) {
            throw new ReviewException(HttpStatus.NOT_FOUND, "리뷰를 찾을 수 없어요.");
        }
        if (review.memberId() != memberId) {
            throw new ReviewException(HttpStatus.FORBIDDEN, "내가 쓴 리뷰만 " + action + " 수 있어요.");
        }
        return review;
    }

    private static int validRating(Integer rating) {
        if (rating == null || rating < 1 || rating > 5) {
            throw new ReviewException(HttpStatus.BAD_REQUEST, "별점은 1~5점으로 골라 주세요.");
        }
        return rating;
    }

    private static String validContent(String content) {
        String text = content == null ? "" : content.strip();
        if (text.isEmpty()) {
            throw new ReviewException(HttpStatus.BAD_REQUEST, "리뷰 내용을 입력해 주세요.");
        }
        if (text.length() > Policy.REVIEW_MAX_LENGTH) {
            throw new ReviewException(HttpStatus.BAD_REQUEST,
                    "리뷰는 " + Policy.REVIEW_MAX_LENGTH + "자까지 쓸 수 있어요.");
        }
        return text;
    }

    private static ReviewView view(ReviewRow row, Long viewerId) {
        boolean edited = row.updatedAt() != null && row.createdAt() != null
                && row.updatedAt().isAfter(row.createdAt().plusSeconds(1));
        return new ReviewView(row.reviewId(), row.nickname(), row.rating(), row.content(),
                Boolean.TRUE.equals(row.verified()), viewerId != null && viewerId.equals(row.memberId()),
                row.createdAt(), edited);
    }
}
