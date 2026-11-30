package com.popcon.upload.domain;

import java.time.YearMonth;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * [공통] 이미지 업로드로 저장한 파일 하나. 공개 주소는 /uploads/images/yyyy/MM/uuid.확장자 이고,
 * 이 모양이 아닌 경로는 만들 수도 읽을 수도 없다 (서버가 정한 이름만 쓰므로 ../ 같은 경로가 끼어들 수 없다).
 */
public record UploadedImage(YearMonth month, UUID id, ImageType type) {

    public static final String URL_PREFIX = "/uploads/images/";

    private static final Pattern URL = Pattern.compile(
            "^/uploads/images/(\\d{4})/(0[1-9]|1[0-2])/"
                    + "([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})\\.(jpg|png|webp)$");

    public static Optional<UploadedImage> parseUrl(String url) {
        if (url == null) {
            return Optional.empty();
        }
        Matcher matcher = URL.matcher(url);
        if (!matcher.matches()) {
            return Optional.empty();
        }
        return ImageType.fromExtension(matcher.group(4)).map(type -> new UploadedImage(
                YearMonth.of(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2))),
                UUID.fromString(matcher.group(3)), type));
    }

    /** 저장소 안의 상대 경로 (yyyy/MM/uuid.확장자) */
    public String relativePath() {
        return String.format(Locale.ROOT, "%04d/%02d/%s.%s", month.getYear(), month.getMonthValue(), id, type.extension());
    }

    public String url() {
        return URL_PREFIX + relativePath();
    }
}
