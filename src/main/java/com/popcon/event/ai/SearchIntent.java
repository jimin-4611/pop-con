package com.popcon.event.ai;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

/**
 * [S] 행사 찾기 질문을 Claude가 풀어낸 검색 조건 (AI 어시스턴트 구조화 출력의 일부).
 * 모델이 준 값은 그대로 믿지 않고 EventAiSearchService가 허용 목록으로 다시 검증한다.
 * 해당 없음은 빈 문자열 / -1 로 받는다 (모든 필드가 필수인 스키마라서).
 */
public record SearchIntent(
        @JsonPropertyDescription("행사 카테고리. PERFORMANCE(공연·뮤지컬·콘서트·연극), MOVIE(영화), EXHIBITION(전시), "
                + "POPUP(팝업스토어), COLLAB_CAFE(콜라보카페), FESTIVAL(축제) 중 하나. 특정할 수 없으면 빈 문자열.")
        String category,

        @JsonPropertyDescription("행사 제목·주최사·장소명에 그대로 들어 있을 고유명사 한 개 (예: 지브리, 침착맨, 샤롯데씨어터). "
                + "'아이랑', '데이트', '재밌는' 같은 일반 표현이나 지역·카테고리·날짜 단어는 넣지 않는다. 없으면 빈 문자열.")
        String keyword,

        @JsonPropertyDescription("관계자가 행사에 붙인 소개 태그로 찾을 짧은 핵심 단어 한 개. 행사의 대상·분위기·특징을 말할 때 쓴다 "
                + "(예: '아이랑 갈 만한' → 아이, '데이트하기 좋은' → 데이트, 포토존, 굿즈, 반려동물). 태그 일부만 맞아도 찾으므로 "
                + "조사·어미를 뗀 짧은 말로 쓰고 #은 붙이지 않는다. 고유명사·지역·카테고리·날짜·가격 단어는 넣지 않는다. "
                + "'#데이트', '데이트 태그'처럼 태그를 직접 말하면 그 말을 넣는다. 없으면 빈 문자열.")
        String tag,

        @JsonPropertyDescription("시·도 코드. 시스템 프롬프트의 시·도 목록에 있는 코드만 쓴다. 지역 언급이 없으면 빈 문자열.")
        String sidoCode,

        @JsonPropertyDescription("시·군·구의 정식 이름 (예: 성동구, 수원시). 동네 이름은 속한 시·군·구로 바꾼다 "
                + "(성수 → 성동구, 홍대 → 마포구, 잠실 → 송파구). 없으면 빈 문자열.")
        String sigunguName,

        @JsonPropertyDescription("시·도 목록에 없는 지역을 말했을 때, 장소 주소에 들어 있을 지역 이름 한 단어 "
                + "(예: 부산, 대구, 수원, 제주, 도쿄). 이 값이 있으면 그 지역으로 걸러진다. "
                + "시·도 목록에 있는 지역이거나 지역 언급이 없으면 빈 문자열.")
        String regionText,

        @JsonPropertyDescription("찾는 기간의 시작일 yyyy-MM-dd. 날짜 언급이 없으면 빈 문자열.")
        String dateFrom,

        @JsonPropertyDescription("찾는 기간의 종료일 yyyy-MM-dd. 날짜 언급이 없으면 빈 문자열.")
        String dateTo,

        @JsonPropertyDescription("가격 상한(원). 무료면 0, '2만원 이하'면 20000. 가격 언급이 없으면 -1.")
        int maxPrice,

        @JsonPropertyDescription("정렬. POPULAR(인기순), ENDING(곧 끝나는 순), LATEST(최신순). 언급이 없으면 POPULAR.")
        String sort,

        @JsonPropertyDescription("어떤 조건으로 찾았는지 사용자에게 보여 줄 한국어 한 문장 (40자 이내).")
        String summary) {
}
