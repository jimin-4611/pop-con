package com.popcon.upload.domain;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/**
 * [공통] 이미지 업로드: 포스터·대표 이미지·로고·상품·숙소 사진처럼 화면 img src로 그대로 쓰이는 주소의 단일 규칙.
 * 외부 http(s) 주소 또는 우리가 저장한 업로드 경로만 받는다 (javascript:, data:, //다른사이트 등 차단).
 * 사람이 이동하는 링크(구매 페이지 등)는 이 규칙을 쓰지 않고 http(s)만 받는다.
 */
public final class ImageUrls {

    private ImageUrls() {
    }

    public static boolean isAllowed(String url) {
        return isAbsoluteHttp(url) || isUploaded(url);
    }

    public static boolean isUploaded(String url) {
        return UploadedImage.parseUrl(url).isPresent();
    }

    /** event.poster_source 값 (UPLOAD / API_URL / NONE). 포스터는 isAllowed를 통과한 값이어야 한다 */
    public static String posterSource(String posterUrl) {
        if (posterUrl == null) {
            return "NONE";
        }
        return isUploaded(posterUrl) ? "UPLOAD" : "API_URL";
    }

    public static boolean isAbsoluteHttp(String url) {
        if (url == null || url.chars().anyMatch(c -> c <= 0x20 || c == 0x7f)) {
            return false;
        }
        try {
            URI uri = new URI(url);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            return (scheme.equals("http") || scheme.equals("https")) && uri.getHost() != null && !uri.getHost().isBlank();
        } catch (URISyntaxException e) {
            return false;
        }
    }
}
