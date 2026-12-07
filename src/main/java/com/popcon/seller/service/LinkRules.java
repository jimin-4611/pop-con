package com.popcon.seller.service;

import com.popcon.upload.domain.ImageUrls;
import org.springframework.http.HttpStatus;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/** [E-01][E-02] 입력값 검사. 외부 주소는 http/https만 받는다 (javascript: 등으로 화면에서 스크립트가 돌지 않게) */
final class LinkRules {

    static final int URL_MAX = 500;

    private LinkRules() {
    }

    /** 앞뒤 공백을 지우고, 비었으면 null. 길이를 넘으면 오류 */
    static String optionalText(String value, int max, String label) {
        if (value == null) return null;
        String trimmed = value.trim();
        if (trimmed.isEmpty()) return null;
        if (trimmed.length() > max) {
            throw new SellerException(HttpStatus.BAD_REQUEST, topic(label) + " " + max + "자까지 쓸 수 있어요.");
        }
        return trimmed;
    }

    static String requiredText(String value, int max, String label) {
        String text = optionalText(value, max, label);
        if (text == null) throw new SellerException(HttpStatus.BAD_REQUEST, object(label) + " 입력해 주세요.");
        return text;
    }

    static String optionalUrl(String value, String label) {
        String url = optionalText(value, URL_MAX, label);
        if (url == null) return null;
        if (!isHttpUrl(url)) {
            throw new SellerException(HttpStatus.BAD_REQUEST, topic(label) + " http:// 또는 https:// 로 시작하는 주소여야 해요.");
        }
        return url;
    }

    /** 로고·상품 이미지: http(s) 주소 또는 우리 업로드 경로 ([공통] 이미지 업로드) */
    static String optionalImageUrl(String value, String label) {
        String url = optionalText(value, URL_MAX, label);
        if (url == null) return null;
        if (!ImageUrls.isAllowed(url)) {
            throw new SellerException(HttpStatus.BAD_REQUEST, topic(label) + " http:// 또는 https:// 주소이거나 직접 올린 이미지여야 해요.");
        }
        return url;
    }

    static String requiredUrl(String value, String label) {
        String url = optionalUrl(value, label);
        if (url == null) throw new SellerException(HttpStatus.BAD_REQUEST, object(label) + " 입력해 주세요.");
        return url;
    }

    /** "주소" → "주소는", "상품 이름" → "상품 이름은". 문구에 "은(는)"이 그대로 나가지 않게 받침으로 조사를 고른다 */
    static String topic(String label) {
        return label + (hasFinalConsonant(label) ? "은" : "는");
    }

    /** "주소" → "주소를", "상품 이름" → "상품 이름을" */
    static String object(String label) {
        return label + (hasFinalConsonant(label) ? "을" : "를");
    }

    /** 마지막 글자가 한글이면 받침 여부, 한글이 아니면 받침 있는 것으로 본다 (예: URL → URL을) */
    private static boolean hasFinalConsonant(String label) {
        if (label == null || label.isEmpty()) return true;
        char last = label.charAt(label.length() - 1);
        if (last < 0xAC00 || last > 0xD7A3) return true;
        return (last - 0xAC00) % 28 != 0;
    }

    static boolean isHttpUrl(String value) {
        if (value == null || value.chars().anyMatch(c -> c < 0x20 || c == 0x7f || c == ' ')) return false;
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            return (scheme.equals("http") || scheme.equals("https")) && uri.getHost() != null && !uri.getHost().isBlank();
        } catch (URISyntaxException e) {
            return false;
        }
    }
}
