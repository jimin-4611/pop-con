package com.popcon.assistant.domain;

import java.util.Arrays;
import java.util.Optional;

/**
 * [S] AI 어시스턴트가 답과 함께 보여 줄 수 있는 화면 이동 버튼. 모델은 이 목록의 키만 고를 수 있다.
 * 실제 이동(탭·로그인 창)은 화면(frontend assistantLinks.ts)이 키로 정한다. 키를 바꾸면 화면도 같이 바꾼다.
 */
public enum AssistantLink {
    EXPLORE("둘러보기", "전체 행사 피드"),
    CALENDAR("일정 캘린더", "날짜별 행사 달력"),
    MAP("지도 탐색", "지도에서 주변 행사 찾기"),
    TICKETING("티켓팅", "예매 대기실을 거쳐 좌석을 지정해 예매하는 행사 목록 (추첨 회차 포함)"),
    GENERAL_BOOKING("일반예매", "대기실 없이 바로 예매하는 행사 목록"),
    MY_TICKETS("내 티켓", "예매한 티켓 보기·QR·취소·양도"),
    WISHLIST("찜 목록", "찜한 행사"),
    MY_INFO("내 정보", "정보 수정·비밀번호·소셜 연결·탈퇴"),
    TICKETBOOK("티켓북 & 결산", "관람 기록과 연간 결산"),
    TASTE("취향 월드컵", "문화 취향 토너먼트"),
    FUNDING("펀딩", "팬 펀딩 목록"),
    MY_FUNDINGS("내 펀딩 후원", "내가 후원한 펀딩"),
    MY_STAYS("숙소 예약", "내 숙소 예약·찜한 상품"),
    PARTNER_CENTER("관계자 센터", "승인된 관계자의 행사 등록·내 행사 관리", true),
    EVENT_REGISTRATION("행사 등록", "승인된 관계자가 새 행사를 등록하는 화면", true),
    LOGIN("로그인", "로그인 창"),
    SIGNUP("회원가입", "회원가입 창");

    private final String label;
    private final String description;
    /** 상단 메뉴처럼 승인된 관계자(ROLE_PARTNER)에게만 버튼을 보인다 */
    private final boolean partnerOnly;

    AssistantLink(String label, String description) {
        this(label, description, false);
    }

    AssistantLink(String label, String description, boolean partnerOnly) {
        this.label = label;
        this.description = description;
        this.partnerOnly = partnerOnly;
    }

    public boolean isPartnerOnly() {
        return partnerOnly;
    }

    public String getLabel() {
        return label;
    }

    public String getDescription() {
        return description;
    }

    /** 모델이 준 키. 목록에 없으면 빈 값 */
    public static Optional<AssistantLink> fromKey(String key) {
        if (key == null) {
            return Optional.empty();
        }
        String trimmed = key.trim();
        return Arrays.stream(values()).filter(link -> link.name().equals(trimmed)).findFirst();
    }
}
