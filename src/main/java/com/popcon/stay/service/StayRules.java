package com.popcon.stay.service;

import com.popcon.common.constant.Policy;
import org.springframework.http.HttpStatus;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Set;

/** [B] 입력값 검사와 날짜 규칙 */
final class StayRules {

    static final Set<String> STAY_TYPES = Set.of("HOTEL", "MOTEL", "GUESTHOUSE", "PENSION", "ETC");
    static final int URL_MAX = 500;

    private StayRules() {
    }

    static String optionalText(String value, int max, String label) {
        if (value == null) return null;
        String trimmed = value.trim();
        if (trimmed.isEmpty()) return null;
        if (trimmed.length() > max) throw bad(label + "은(는) " + max + "자까지 쓸 수 있어요.");
        return trimmed;
    }

    static String requiredText(String value, int max, String label) {
        String text = optionalText(value, max, label);
        if (text == null) throw bad(label + "을(를) 입력해 주세요.");
        return text;
    }

    static int requiredInt(Integer value, int min, int max, String label) {
        if (value == null) throw bad(label + "을(를) 입력해 주세요.");
        if (value < min || value > max) throw bad(label + "은(는) " + min + "~" + max + " 사이여야 해요.");
        return value;
    }

    /** 사진 주소: http/https만 (화면 img src로 그대로 쓰인다) */
    static String imageUrl(String value) {
        String url = optionalText(value, URL_MAX, "사진 주소");
        if (url == null) return null;
        boolean ok = url.chars().noneMatch(c -> c < 0x20 || c == 0x7f || c == ' ');
        if (ok) {
            try {
                URI uri = new URI(url);
                String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
                ok = (scheme.equals("http") || scheme.equals("https")) && uri.getHost() != null;
            } catch (URISyntaxException e) {
                ok = false;
            }
        }
        if (!ok) throw bad("사진 주소는 http:// 또는 https:// 로 시작해야 해요.");
        return url;
    }

    /** 연락처: 숫자만 남겨 9~11자리 */
    static String phone(String value, boolean required) {
        String digits = value == null ? "" : value.replaceAll("[^0-9]", "");
        if (digits.isEmpty()) {
            if (required) throw bad("연락처를 입력해 주세요.");
            return null;
        }
        if (digits.length() < 9 || digits.length() > 11) throw bad("연락처를 다시 확인해 주세요.");
        return digits;
    }

    /** [B-04] 체크인·체크아웃 날짜. 박 수를 돌려준다 */
    static int nights(LocalDate checkIn, LocalDate checkOut, LocalDate today) {
        if (checkIn == null || checkOut == null) throw bad("체크인·체크아웃 날짜를 골라 주세요.");
        if (!checkOut.isAfter(checkIn)) throw bad("체크아웃은 체크인 다음 날 이후여야 해요.");
        if (checkIn.isBefore(today)) throw bad("지난 날짜는 예약할 수 없어요.");
        if (checkIn.isAfter(today.plusDays(Policy.STAY_BOOKABLE_DAYS))) {
            throw bad("오늘부터 " + Policy.STAY_BOOKABLE_DAYS + "일 안의 날짜만 예약할 수 있어요.");
        }
        long nights = ChronoUnit.DAYS.between(checkIn, checkOut);
        if (nights > Policy.STAY_MAX_NIGHTS) throw bad("한 번에 " + Policy.STAY_MAX_NIGHTS + "박까지 예약할 수 있어요.");
        return (int) nights;
    }

    /** [B-05] 확정 예약 취소 기한: 체크인 {@link Policy#STAY_CANCEL_DEADLINE_DAYS}일 전 날까지 */
    static boolean cancellable(LocalDate checkIn, LocalDate today) {
        return !today.isAfter(checkIn.minusDays(Policy.STAY_CANCEL_DEADLINE_DAYS));
    }

    static StayException bad(String message) {
        return new StayException(HttpStatus.BAD_REQUEST, message);
    }
}
