package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;

/**
 * [T-16] 회전 QR 코드. QR 내용 = "PC1.{티켓ID}.{코드}", 코드 = HMAC-SHA256(티켓 비밀키, "티켓ID:30초 구간 번호") 앞부분.
 * 화면을 캡처해도 구간이 바뀌면 쓸 수 없다. 검표는 현재·직전 구간까지 허용한다 (휴대폰과 서버 시계 차, 찍는 시간).
 */
public final class TicketQrCodec {
    private static final String PREFIX = "PC1";
    private static final int CODE_BYTES = 9;

    private TicketQrCodec() {
    }

    public record Parsed(long ticketId, String code) {}

    public static long window(long epochMillis) {
        return epochMillis / (Policy.QR_WINDOW_SECONDS * 1000L);
    }

    public static long windowEndsAt(long epochMillis) {
        return (window(epochMillis) + 1) * Policy.QR_WINDOW_SECONDS * 1000L;
    }

    public static String payload(long ticketId, String secretHex, long epochMillis) {
        return PREFIX + "." + ticketId + "." + code(ticketId, secretHex, window(epochMillis));
    }

    /** 형식이 틀리면 null */
    public static Parsed parse(String payload) {
        if (payload == null) return null;
        String[] parts = payload.trim().split("\\.");
        if (parts.length != 3 || !PREFIX.equals(parts[0])) return null;
        try {
            return new Parsed(Long.parseLong(parts[1]), parts[2]);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static boolean matches(Parsed parsed, String secretHex, long epochMillis) {
        long now = window(epochMillis);
        return same(parsed.code(), code(parsed.ticketId(), secretHex, now))
                || same(parsed.code(), code(parsed.ticketId(), secretHex, now - 1));
    }

    private static boolean same(String given, String expected) {
        return MessageDigest.isEqual(given.getBytes(StandardCharsets.US_ASCII), expected.getBytes(StandardCharsets.US_ASCII));
    }

    private static String code(long ticketId, String secretHex, long window) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(HexFormat.of().parseHex(secretHex), "HmacSHA256"));
            byte[] digest = mac.doFinal((ticketId + ":" + window).getBytes(StandardCharsets.US_ASCII));
            byte[] head = new byte[CODE_BYTES];
            System.arraycopy(digest, 0, head, 0, CODE_BYTES);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(head);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
