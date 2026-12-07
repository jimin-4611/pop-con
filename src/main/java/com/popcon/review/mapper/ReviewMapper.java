package com.popcon.review.mapper;

import com.popcon.review.domain.Review;
import com.popcon.review.dto.ReviewRow;
import com.popcon.review.dto.ReviewSummary;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** [C] 행사 리뷰 (review). 수정·삭제는 작성자(member_id) 조건을 SQL에 같이 건다 */
@Mapper
public interface ReviewMapper {

    List<ReviewRow> findVisiblePage(@Param("eventId") long eventId, @Param("offset") int offset,
                                    @Param("size") int size);

    ReviewSummary summarize(@Param("eventId") long eventId);

    Review findById(@Param("reviewId") long reviewId);

    Review findByMemberAndEvent(@Param("memberId") long memberId, @Param("eventId") long eventId);

    /** 입장 처리(USED)된 이 회원의 티켓 하나. 없으면 null */
    Long findUsedTicketId(@Param("memberId") long memberId, @Param("eventId") long eventId);

    /** 확정된 예매(사용 가능·사용한 티켓 + 결제 완료된 입장권 구매) 중 그 회차가 now까지 끝난 것의 수 */
    long countEndedBookings(@Param("memberId") long memberId, @Param("eventId") long eventId,
                            @Param("now") LocalDateTime now);

    /** 응답용 한 줄 (닉네임 포함). 없으면 null */
    ReviewRow findRowById(@Param("reviewId") long reviewId);

    int insert(@Param("eventId") long eventId, @Param("memberId") long memberId, @Param("ticketId") Long ticketId,
               @Param("rating") int rating, @Param("content") String content);

    /** 작성자가 지운(DELETED) 리뷰를 다시 쓴다 (회원·행사당 1건 UNIQUE) */
    int revive(@Param("reviewId") long reviewId, @Param("memberId") long memberId, @Param("ticketId") Long ticketId,
               @Param("rating") int rating, @Param("content") String content);

    int update(@Param("reviewId") long reviewId, @Param("memberId") long memberId,
               @Param("rating") int rating, @Param("content") String content);

    int softDelete(@Param("reviewId") long reviewId, @Param("memberId") long memberId);

    int increaseReportCount(@Param("reviewId") long reviewId);

    /** 관리자 숨김. 보이는 리뷰와 작성자가 지운 리뷰 (지운 뒤 다시 써서 숨김을 피하지 못하게) */
    int hide(@Param("reviewId") long reviewId);
}
