package com.aomap.geo.share;

import com.aomap.common.auth.AuthTokens;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShareTokenTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef";

    @Test
    void roundTripKeepsLayersRegionsAndBbox() {
        double[] box = new double[] {117.1, 31.2, 117.6, 31.9};
        ShareSpec spec = new ShareSpec(List.of("Anhui", "zhejiang"), List.of("highway", "building"), "bbox", box, box, future());
        String token = ShareTokens.sign(SECRET, spec);
        ShareSpec parsed = ShareTokens.parse(SECRET, token, Instant.ofEpochSecond(spec.expiresAt() - 10));
        assertEquals(List.of("anhui", "zhejiang"), parsed.regions());
        assertEquals(List.of("highway", "building"), parsed.layers());
        assertEquals(List.of("building", "highway"), ShareSpec.layersOf(List.of("highway", "building")));
        assertEquals("bbox", parsed.scope());
        assertArrayEquals(box, parsed.bbox(), 1e-9);
        assertTrue(token.contains("~"));
        assertThrows(Exception.class, () -> AuthTokens.parse(SECRET, token));
    }

    @Test
    void tamperExpiryAndWrongSecretAreRejected() {
        ShareSpec spec = spec();
        String token = ShareTokens.sign(SECRET, spec);
        assertThrows(ShareAccessException.class, () -> ShareTokens.parse(SECRET + "x", token));
        assertEquals("分享链接无效", assertThrows(ShareAccessException.class, () -> ShareTokens.parse(SECRET, token + "a")).getMessage());
        String flipped = token.substring(0, token.length() - 1) + (token.endsWith("a") ? "b" : "a");
        assertEquals("分享链接无效", assertThrows(ShareAccessException.class, () -> ShareTokens.parse(SECRET, flipped)).getMessage());

        ShareSpec expired = new ShareSpec(List.of("anhui"), List.of("highway"), "regions", null, RegionBounds.union(List.of("anhui")), Instant.now().minusSeconds(5).getEpochSecond());
        String old = ShareTokens.sign(SECRET, expired);
        assertEquals("分享已过期", assertThrows(ShareAccessException.class, () -> ShareTokens.parse(SECRET, old)).getMessage());
    }

    @Test
    void emptyLayerSelectionCannotBeSigned() {
        assertEquals("请选择要分享的图层", assertThrows(IllegalArgumentException.class, () -> ShareSpec.layersOf(List.of())).getMessage());
        assertEquals("请选择要分享的图层", assertThrows(IllegalArgumentException.class, () -> ShareSpec.layersOf(List.of("  ", ","))).getMessage());
        assertTrue(assertThrows(IllegalArgumentException.class, () -> ShareSpec.layersOf(List.of("roads"))).getMessage().contains("未知图层"));
        assertEquals(List.of("building", "highway"), ShareSpec.layersOf(List.of("highway,building")));
        assertEquals("有效期须在 1 到 90 天之间", assertThrows(IllegalArgumentException.class, () -> ShareSpec.daysOf(0)).getMessage());
        assertEquals(7, ShareSpec.daysOf(null));
    }

    private static ShareSpec spec() {
        double[] bounds = RegionBounds.union(List.of("anhui"));
        return new ShareSpec(List.of("anhui"), List.of("highway"), "regions", null, bounds, future());
    }

    private static long future() {
        return Instant.now().plusSeconds(3600).getEpochSecond();
    }
}
