package com.popcon.notification.service;

import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.mapper.NotificationLookupMapper;
import com.popcon.notification.mapper.NotificationLookupMapper.EventBrief;
import org.springframework.stereotype.Service;

/**
 * [N-03] 다른 파트의 일(예매 확정, 양도, 관계자 심사, 티켓팅 심사)이 끝났을 때 남기는 알림 문구를 한곳에 모았다.
 * 각 서비스의 {@code @Transactional} 메서드 안에서 부른다. 저장은 {@link NotificationService#notifyAfterCommit}이
 * 커밋 뒤에 한다 (공통 규칙 9). 롤백되면 알림도 남지 않는다.
 *
 * <p>예매·양도 알림은 회차로 나눠 파는 행사면 "「제목」 n회차"로 어느 회차인지 적는다. 심사 알림은 행사 전체라 제목만.
 * <p>링크는 React 화면 경로(/popspot/?tab=...)다.
 * TODO(확인 필요): 알림 문구·링크와 기능 ID(N-03)는 기능설계서 N 파트와 맞출 것.
 */
@Service
public class ActivityNotifier {

    static final String LINK_MY_TICKETS = "/popspot/?tab=my-tickets";
    static final String LINK_PARTNER = "/popspot/?tab=partner";
    static final String LINK_TICKETING = "/popspot/?tab=ticketing";

    private final NotificationService notifications;
    private final NotificationLookupMapper lookup;

    public ActivityNotifier(NotificationService notifications, NotificationLookupMapper lookup) {
        this.notifications = notifications;
        this.lookup = lookup;
    }

    /** [T-08] 결제 승인으로 예매가 확정됨 */
    public void bookingConfirmed(long memberId, long eventId, int seatCount) {
        notifications.notifyAfterCommit(memberId, NotificationType.BOOKING_CONFIRMED, "예매가 확정됐어요",
                eventName(lookup.findEventBrief(eventId)) + " " + seatCount + "매 예매가 확정됐어요. 내 티켓에서 입장 QR을 확인하세요.",
                LINK_MY_TICKETS);
    }

    /** [T-10] 좌석 예매 취소 (전체·일부). 환불 금액이 있으면 같이 적는다 */
    public void bookingCancelled(long memberId, long eventId, int seatCount, int refundAmount) {
        notifications.notifyAfterCommit(memberId, NotificationType.BOOKING_CANCELLED, "예매가 취소됐어요",
                eventName(lookup.findEventBrief(eventId)) + " " + seatCount + "매 예매가 취소됐어요."
                        + (refundAmount > 0 ? " 결제한 " + String.format("%,d", refundAmount) + "원은 환불돼요." : ""),
                LINK_MY_TICKETS);
    }

    /** [T-21] 받는 사람에게: 양도 요청 도착 */
    public void transferRequested(long recipientId, long ticketId) {
        notifications.notifyAfterCommit(recipientId, NotificationType.TICKET_TRANSFER, "티켓 양도 요청이 도착했어요",
                eventName(lookup.findEventBriefByTicket(ticketId)) + " 티켓을 양도받을 수 있어요. 수락 기한 안에 결제하면 내 티켓이 돼요.",
                LINK_MY_TICKETS);
    }

    /** [T-21] 보낸 사람에게: 받는 사람이 거절함 */
    public void transferDeclined(long senderId, long ticketId) {
        notifications.notifyAfterCommit(senderId, NotificationType.TICKET_TRANSFER, "양도 요청이 거절됐어요",
                eventName(lookup.findEventBriefByTicket(ticketId)) + " 티켓은 그대로 내 티켓에 남아 있어요.", LINK_MY_TICKETS);
    }

    /** [T-21] 양도 성사: 보낸 사람·받는 사람 모두 */
    public void transferCompleted(long senderId, long recipientId, long eventId) {
        String title = eventName(lookup.findEventBrief(eventId));
        notifications.notifyAfterCommit(senderId, NotificationType.TICKET_TRANSFER, "티켓 양도가 완료됐어요",
                title + " 티켓 양도가 끝났어요. 결제 금액은 환불 처리돼요.", LINK_MY_TICKETS);
        notifications.notifyAfterCommit(recipientId, NotificationType.TICKET_TRANSFER, "양도받은 티켓이 발급됐어요",
                title + " 티켓이 내 티켓에 들어왔어요.", LINK_MY_TICKETS);
    }

    /** [A-03] 관계자 전환 신청 승인 */
    public void partnerApproved(long memberId) {
        notifications.notifyAfterCommit(memberId, NotificationType.PARTNER_REQUEST, "관계자 신청이 승인됐어요",
                "다시 로그인하면 관계자 센터에서 행사를 등록할 수 있어요.", LINK_PARTNER);
    }

    /** [A-03] 관계자 전환 신청 반려 */
    public void partnerRejected(long memberId, String reason) {
        notifications.notifyAfterCommit(memberId, NotificationType.PARTNER_REQUEST, "관계자 신청이 반려됐어요",
                "사유: " + reason, LINK_PARTNER);
    }

    /** 관리자 티켓팅 심사 승인: 행사를 올린 관계자에게 */
    public void ticketingApproved(long eventId) {
        EventBrief event = lookup.findEventBrief(eventId);
        if (event == null || event.ownerMemberId() == null) return;
        notifications.notifyAfterCommit(event.ownerMemberId(), NotificationType.EVENT_REVIEW, "티켓팅 등록이 승인됐어요",
                quote(event.title()) + " 티켓팅이 공개됐어요.", LINK_TICKETING);
    }

    /** 관리자 티켓팅 심사 반려: 행사를 올린 관계자에게 */
    public void ticketingRejected(long eventId, String reason) {
        EventBrief event = lookup.findEventBrief(eventId);
        if (event == null || event.ownerMemberId() == null) return;
        notifications.notifyAfterCommit(event.ownerMemberId(), NotificationType.EVENT_REVIEW, "티켓팅 등록이 반려됐어요",
                quote(event.title()) + " 심사가 반려됐어요. 사유: " + reason, LINK_PARTNER);
    }

    /** 「행사 이름」, 회차가 있으면 「행사 이름」 n회차. 행사를 못 찾으면 "행사" */
    static String eventName(EventBrief event) {
        if (event == null) return quote(null);
        return EventLabel.withRound(quote(event.title()), event.roundNo());
    }

    /** 「행사 이름」. 이름을 못 찾으면 "행사" */
    static String quote(String title) {
        return title == null || title.isBlank() ? "행사" : "「" + title.strip() + "」";
    }
}
