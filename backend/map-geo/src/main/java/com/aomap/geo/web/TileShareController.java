package com.aomap.geo.web;

import com.aomap.common.api.ApiResult;
import com.aomap.geo.share.ShareAccessException;
import com.aomap.geo.share.ShareLink;
import com.aomap.geo.share.ShareTileService;
import com.aomap.geo.share.TileJsonDocument;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;

@RestController
public class TileShareController {

    private static final MediaType MVT = MediaType.parseMediaType("application/vnd.mapbox-vector-tile");

    private final ShareTileService shares;

    public TileShareController(ShareTileService shares) {
        this.shares = shares;
    }

    @PostMapping("/api/v1/geo/tiles/shares")
    public ApiResult<ShareLink> create(@RequestBody(required = false) ShareBody body) {
        ShareBody request = body == null ? new ShareBody(null, null, null, null, null, null, null, null) : body;
        return ApiResult.ok(shares.create(
                request.regions(),
                request.layers() == null ? List.of() : request.layers(),
                request.scope(),
                request.minLon(),
                request.minLat(),
                request.maxLon(),
                request.maxLat(),
                request.days()
        ));
    }

    @GetMapping("/api/v1/tiles/shares/{token}/tilejson.json")
    public ResponseEntity<TileJsonDocument> tilejson(@PathVariable String token, HttpServletRequest request) {
        String base = shares.publicBase(
                null,
                request.getHeader("X-Forwarded-Proto"),
                request.getHeader("X-Forwarded-Host"),
                request.getHeader("Host"),
                request.getScheme(),
                request.getServerName(),
                request.getServerPort()
        );
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePrivate())
                .body(shares.tilejson(token, base));
    }

    @GetMapping("/api/v1/tiles/shares/{token}/{z}/{x}/{y}.pbf")
    public ResponseEntity<byte[]> tile(@PathVariable String token, @PathVariable int z,
                                       @PathVariable int x, @PathVariable int y) {
        return ResponseEntity.ok()
                .contentType(MVT)
                .cacheControl(CacheControl.maxAge(z <= 11 ? Duration.ofMinutes(10) : Duration.ofMinutes(30)).cachePrivate())
                .body(shares.tile(token, z, x, y));
    }

    @ExceptionHandler(ShareAccessException.class)
    public ResponseEntity<ApiResult<Void>> denied(ShareAccessException ex) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .contentType(MediaType.APPLICATION_JSON)
                .body(ApiResult.fail(ex.getMessage()));
    }

    public record ShareBody(
            String regions,
            List<String> layers,
            String scope,
            Double minLon,
            Double minLat,
            Double maxLon,
            Double maxLat,
            Integer days
    ) {
    }
}
