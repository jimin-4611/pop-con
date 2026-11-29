package com.popcon.recommend.domain;

/**
 * [R-01][R-08] 취향 점수 가중치 (한곳에 모음, AGENTS.md 2장).
 * TODO(확인 필요): 기능설계서 R 파트의 점수 규칙이 저장소에 없어 임의로 정했다. 팀 확인 후 조정.
 */
public final class TasteWeights {

    private TasteWeights() {
    }

    // 회원이 직접 고른 관심사 (member_preference)
    public static final double PREFERENCE_CATEGORY = 3.0;
    public static final double PREFERENCE_GENRE = 2.0;
    public static final double PREFERENCE_REGION = 2.0;

    // 행동: 행사 1건마다
    public static final double WISH_CATEGORY = 2.0;
    public static final double WISH_GENRE = 1.5;
    public static final double BOOK_CATEGORY = 3.0;
    public static final double BOOK_GENRE = 2.0;
    public static final double VIEW_CATEGORY = 2.0;
    public static final double VIEW_GENRE = 1.5;

    /** member_taste 점수(월드컵 결과)를 그대로 더할 때의 배율 */
    public static final double TASTE_SCORE = 1.0;

    /** 취향 월드컵: 경기마다 고른 행사 / 우승 행사 추가 점수 */
    public static final double TOURNAMENT_PICK = 1.0;
    public static final double TOURNAMENT_WINNER_BONUS = 3.0;

    /** 같은 점수일 때 인기(조회수)로 가르는 작은 가중치: log(1 + 조회수) × 이 값 */
    public static final double POPULARITY = 0.05;
}
