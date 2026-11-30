package com.popcon.common.util;

/**
 * LIKE 검색어 이스케이프. 사용자가 쓴 %, _ 가 와일드카드로 동작하지 않게 한다 ('100%' 검색이 모든 행에 걸리지 않게).
 * Mapper XML에서 {@code <bind name="..." value="@com.popcon.common.util.SqlLike@escape(keyword)"/>}로 쓰고
 * LIKE 뒤에 {@code ESCAPE '!'}를 붙인다. 백슬래시는 sql_mode(NO_BACKSLASH_ESCAPES)에 따라 뜻이 달라져 '!'를 쓴다.
 */
public final class SqlLike {
    public static final char ESCAPE = '!';

    private SqlLike() {
    }

    public static String escape(String value) {
        if (value == null) return null;
        StringBuilder out = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == ESCAPE || c == '%' || c == '_') out.append(ESCAPE);
            out.append(c);
        }
        return out.toString();
    }
}
