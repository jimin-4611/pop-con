package com.popcon.entry.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** [P] 입장권 조회 결과. 모두 컬럼 순서 = 생성자 순서 */
public final class EntryRows {

    private EntryRows() {
    }

    /** 행사 상세의 권종 목록 (entry_ticket_type + event_schedule) */
    public record TicketTypeRow(Long ticketTypeId, Long scheduleId, String name, Integer price, Integer totalQty,
                                Integer remaining, Integer maxPerMember, LocalDateTime saleStartsAt,
                                LocalDateTime saleEndsAt, String status, Integer roundNo,
                                LocalDateTime scheduleStartsAt, LocalDateTime scheduleEndsAt,
                                String scheduleStatus) {
    }

    /** 선점 직전 판정에 필요한 권종·행사·회차 값 */
    public record SaleTarget(Long ticketTypeId, Long eventId, Long scheduleId, String typeName, Integer price,
                             Integer maxPerMember, String typeStatus, LocalDateTime saleStartsAt,
                             LocalDateTime saleEndsAt, String eventTitle, String eventStatus, String saleType,
                             Long ownerMemberId, LocalDateTime bookingOpensAt, LocalDateTime bookingClosesAt,
                             LocalDateTime scheduleStartsAt, String scheduleStatus) {
    }

    /**
     * entry_hold 한 건 + 표시용 행사·권종 값.
     * admissionStartsAt: 취소 기한 기준 시각 (회차 시작, 회차가 없는 권종은 행사 시작일 0시).
     * paidAmount: 승인된 결제 금액 (결제 없이 확정했거나 무료면 null), refundStatus: 환불 요청 상태 (없으면 null)
     */
    public record Hold(Long holdId, Long ticketTypeId, Long memberId, Integer qty, Integer unitPrice, String status,
                       LocalDateTime expiresAt, LocalDateTime confirmedAt, Long eventId, String eventTitle,
                       String typeName, LocalDateTime scheduleStartsAt, LocalDateTime createdAt,
                       LocalDateTime admissionStartsAt, Integer paidAmount, String refundStatus) {
    }

    /** 만료 처리 대상 */
    public record ExpiredHold(Long holdId, Long ticketTypeId, Integer qty) {
    }

    /** [P] 관계자 "내 행사" 한 줄 */
    public record PartnerEventRow(Long eventId, String title, String category, String saleType, String status,
                                  LocalDate startDate, LocalDate endDate, String posterUrl, String rejectReason,
                                  LocalDateTime createdAt, LocalDateTime approvedAt, Long ticketingId,
                                  Integer scheduleCount, Integer totalQty, Integer soldQty) {
    }

    /** [P] 관리자 일반예매 행사 심사 목록 한 줄 */
    public record EntryReviewRow(Long eventId, String title, String category, String status, String organizer,
                                 String venue, String address, String description, String posterUrl,
                                 LocalDate startDate, LocalDate endDate, LocalDateTime bookingOpensAt,
                                 LocalDateTime bookingClosesAt, Integer minPrice, Integer maxPerMember,
                                 Integer scheduleCount, Integer totalQty, LocalDateTime createdAt,
                                 LocalDateTime approvedAt, String rejectReason) {
    }
}
