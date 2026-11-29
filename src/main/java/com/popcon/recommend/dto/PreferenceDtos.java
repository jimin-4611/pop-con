package com.popcon.recommend.dto;

import java.util.List;

/** [R-02] 관심사 고르기 요청·응답 */
public final class PreferenceDtos {

    private PreferenceDtos() {
    }

    public record Option(String code, String label) {}

    /** categories: PERFORMANCE 등, regions: 시·도 코드 */
    public record PreferenceRequest(List<String> categories, List<String> regions) {}

    /** configured=false면 아직 한 번도 고르지 않았다 (가입 직후 안내 창을 띄울 때 쓴다) */
    public record PreferenceView(List<String> categories, List<String> regions, boolean configured,
                                 List<Option> categoryOptions, List<Option> regionOptions,
                                 int maxCategories, int maxRegions) {}
}
