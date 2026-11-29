package com.popcon.review.domain;

/** [C] review 테이블 한 줄 (판정·수정에 필요한 컬럼). 컬럼 순서 = 생성자 순서 */
public record Review(Long reviewId, Long eventId, Long memberId, Long ticketId, Integer rating, String content,
                     String status) {

    public static final String VISIBLE = "VISIBLE";
    public static final String HIDDEN = "HIDDEN";
    public static final String DELETED = "DELETED";

    public boolean isVisible() {
        return VISIBLE.equals(status);
    }
}
