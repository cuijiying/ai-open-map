package com.aomap.geo.share;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.Base64;
import java.util.List;

/**
 * 分享令牌是 HMAC，不是登录 JWT。载荷里只有图层、省份、范围和过期时间。
 */
public final class ShareTokens {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private ShareTokens() {
    }

    public static String sign(String secret, ShareSpec spec) {
        requireSecret(secret);
        Payload payload = new Payload(1, spec.layers(), spec.regions(), spec.scope(), spec.bbox(), spec.bounds(), spec.expiresAt());
        try {
            String body = ENCODER.encodeToString(JSON.writeValueAsBytes(payload));
            String signature = ENCODER.encodeToString(hmac(secret, body));
            return body + "~" + signature;
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("无法签发分享令牌");
        }
    }

    public static ShareSpec parse(String secret, String token) {
        return parse(secret, token, Instant.now());
    }

    public static ShareSpec parse(String secret, String token, Instant now) {
        requireSecret(secret);
        String[] parts = token == null ? new String[0] : token.split("~", -1);
        if (parts.length != 2 || parts[0].isEmpty() || parts[1].isEmpty()) {
            throw new ShareAccessException("分享链接无效");
        }
        byte[] actual;
        try {
            actual = DECODER.decode(parts[1]);
        } catch (RuntimeException ex) {
            throw new ShareAccessException("分享链接无效");
        }
        if (!MessageDigest.isEqual(hmac(secret, parts[0]), actual)) {
            throw new ShareAccessException("分享链接无效");
        }
        Payload payload;
        try {
            payload = JSON.readValue(DECODER.decode(parts[0]), Payload.class);
        } catch (RuntimeException | java.io.IOException ex) {
            throw new ShareAccessException("分享链接无效");
        }
        if (payload == null || payload.v() != 1 || payload.exp() <= 0) {
            throw new ShareAccessException("分享链接无效");
        }
        Instant expiry;
        try {
            expiry = Instant.ofEpochSecond(payload.exp());
        } catch (DateTimeException ex) {
            throw new ShareAccessException("分享链接无效");
        }
        if (!now.isBefore(expiry)) {
            throw new ShareAccessException("分享已过期");
        }
        try {
            return new ShareSpec(payload.regions(), payload.layers(), payload.scope(), payload.bbox(), payload.bounds(), payload.exp());
        } catch (IllegalArgumentException ex) {
            throw new ShareAccessException("分享链接无效");
        }
    }

    private static void requireSecret(String secret) {
        if (secret == null || secret.length() < 32) {
            throw new IllegalArgumentException("登录密钥至少 32 个字符");
        }
    }

    private static byte[] hmac(String secret, String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(body.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            throw new IllegalStateException("无法校验分享令牌");
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Payload(
            int v,
            List<String> layers,
            List<String> regions,
            String scope,
            double[] bbox,
            double[] bounds,
            long exp
    ) {
    }
}
