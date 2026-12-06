package com.aomap.geo.share;

import com.aomap.common.geo.Regions;
import com.aomap.geo.service.TileCache;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;

@Service
public class ShareTileService {

    private static final Logger log = LoggerFactory.getLogger(ShareTileService.class);

    private final ShareTileSource source;
    private final String secret;
    private final String configuredBase;
    private final TileCache cache;

    public ShareTileService(ShareTileSource source,
                            @Value("${auth.jwt-secret}") String secret,
                            @Value("${app.tiles.public-base-url:}") String configuredBase) {
        this(source, secret, configuredBase, new TileCache(4096, 600_000));
    }

    ShareTileService(ShareTileSource source, String secret, String configuredBase, TileCache cache) {
        if (secret == null || secret.length() < 32) {
            throw new IllegalArgumentException("登录密钥至少 32 个字符");
        }
        String base = configuredBase == null ? "" : stripSlash(configuredBase.trim());
        if (!base.isEmpty() && !base.startsWith("http://") && !base.startsWith("https://")) {
            throw new IllegalArgumentException("app.tiles.public-base-url 必须以 http:// 或 https:// 开头");
        }
        this.source = source;
        this.secret = secret;
        this.configuredBase = base;
        this.cache = cache;
    }

    public ShareLink create(String regions, Collection<String> layers, String scope,
                            Double minLon, Double minLat, Double maxLon, Double maxLat, Integer days) {
        List<String> codes = Regions.requireCodes(regions);
        List<String> wanted = ShareSpec.layersOf(layers);
        String parsedScope = ShareSpec.scopeOf(scope);
        int lifetime = ShareSpec.daysOf(days);
        double[] clip = "bbox".equals(parsedScope) ? ShareSpec.boxOf(minLon, minLat, maxLon, maxLat) : null;
        double[] extent = clip == null ? source.extent(codes) : null;
        double[] normalized = normalizeExtent(extent);
        boolean hasFeatures = clip != null || normalized != null;
        double[] bounds = clip != null ? clip : (normalized != null ? normalized : RegionBounds.union(codes));
        long expiresAt = Instant.now().plus(lifetime, ChronoUnit.DAYS).getEpochSecond();
        ShareSpec spec = new ShareSpec(codes, wanted, parsedScope, clip, bounds, expiresAt);
        String token = ShareTokens.sign(secret, spec);
        log.info("签发矢量切片分享，省份 {}，图层 {}，范围 {}，{} 天", spec.regions(), spec.layers(), spec.scope(), lifetime);
        return ShareLink.of(token, spec, hasFeatures);
    }

    public TileJsonDocument tilejson(String token, String base) {
        ShareSpec spec = ShareTokens.parse(secret, token);
        String root = publicBase(base, null, null, null, null, null, 0);
        return TileJsonDocument.of(spec, root + ShareLink.xyzTemplate(token));
    }

    public byte[] tile(String token, int z, int x, int y) {
        ShareSpec spec = ShareTokens.parse(secret, token);
        if (z < ShareSpec.MIN_ZOOM || z > ShareSpec.MAX_ZOOM) {
            return new byte[0];
        }
        int span = 1 << z;
        if (x < 0 || y < 0 || x >= span || y >= span) {
            return new byte[0];
        }
        String key = token + "/" + z + "/" + x + "/" + y;
        long now = System.currentTimeMillis();
        byte[] cached = cache.get(key, now);
        if (cached != null) {
            return cached;
        }
        byte[] body = source.mvt(spec, z, x, y);
        if (body == null) {
            body = new byte[0];
        }
        cache.put(key, body, now);
        return body;
    }

    /**
     * 优先使用配置的对外地址，其次是网关转发的协议和主机，最后才是这次请求自己的 Host。
     * 第一个参数非空时把它当作已经解析好的根地址（TileJSON 内部使用）。
     */
    public String publicBase(String configuredOrReady, String forwardedProto, String forwardedHost,
                             String hostHeader, String scheme, String serverName, int serverPort) {
        if (configuredOrReady != null && !configuredOrReady.isBlank()) {
            return stripSlash(configuredOrReady.trim());
        }
        if (!configuredBase.isEmpty()) {
            return configuredBase;
        }
        String host = hostOf(forwardedHost);
        if (host == null) {
            host = hostOf(hostHeader);
        }
        if (host == null) {
            host = serverName == null || serverName.isBlank() ? "localhost" : serverName.trim();
            if (serverPort > 0 && serverPort != 80 && serverPort != 443) {
                host = host + ":" + serverPort;
            }
        }
        String proto = tokenOf(forwardedProto);
        if (!"http".equals(proto) && !"https".equals(proto)) {
            proto = "https".equals(scheme) ? "https" : "http";
        }
        return proto + "://" + host;
    }

    static double[] normalizeExtent(double[] raw) {
        if (raw == null || raw.length != 4) {
            return null;
        }
        double minLon = raw[0];
        double minLat = raw[1];
        double maxLon = raw[2];
        double maxLat = raw[3];
        if (!Double.isFinite(minLon) || !Double.isFinite(minLat) || !Double.isFinite(maxLon) || !Double.isFinite(maxLat)) {
            return null;
        }
        if (!(minLon < maxLon) || !(minLat < maxLat)) {
            minLon -= 0.05;
            maxLon += 0.05;
            minLat -= 0.05;
            maxLat += 0.05;
        }
        minLon = Math.max(-180, minLon);
        maxLon = Math.min(180, maxLon);
        minLat = Math.max(-90, minLat);
        maxLat = Math.min(90, maxLat);
        if (!(minLon < maxLon) || !(minLat < maxLat)) {
            return null;
        }
        return new double[] {minLon, minLat, maxLon, maxLat};
    }

    private static String hostOf(String raw) {
        String token = tokenOf(raw);
        if (token == null || token.indexOf('/') >= 0 || token.indexOf('\\') >= 0 || token.indexOf('@') >= 0 || token.indexOf(' ') >= 0) {
            return null;
        }
        return token;
    }

    private static String tokenOf(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String token = raw.split(",")[0].trim();
        return token.isEmpty() ? null : token;
    }

    private static String stripSlash(String value) {
        String current = value;
        while (current.endsWith("/")) {
            current = current.substring(0, current.length() - 1);
        }
        return current;
    }
}
