package com.aomap.gateway;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthGatewayFilterTest {

    @Test
    void shareTileUrlsArePublicAndTheRestOfGeoStaysAuthenticated() {
        assertTrue(AuthGatewayFilter.isPublic("/api/v1/tiles/shares/abc~def/tilejson.json"));
        assertTrue(AuthGatewayFilter.isPublic("/api/v1/tiles/shares/abc~def/6/52/24.pbf"));
        assertTrue(AuthGatewayFilter.isPublic("/api/v1/shares/project-token/open"));
        assertTrue(AuthGatewayFilter.isPublic("/api/v1/auth/login"));
        assertFalse(AuthGatewayFilter.isPublic("/api/v1/tiles/shares"));
        assertFalse(AuthGatewayFilter.isPublic("/api/v1/tiles/highway/6/52/24.pbf"));
        assertFalse(AuthGatewayFilter.isPublic("/api/v1/geo/tiles/shares"));
        assertFalse(AuthGatewayFilter.isPublic("/api/v1/geo/layers"));
        assertFalse(AuthGatewayFilter.isPublic("/api/v1/tiles/share/abc/tilejson.json"));
    }
}
