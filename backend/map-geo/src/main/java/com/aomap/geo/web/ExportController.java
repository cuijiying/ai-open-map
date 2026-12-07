package com.aomap.geo.web;

import com.aomap.common.api.ApiResult;
import com.aomap.geo.export.ExportPreview;
import com.aomap.geo.export.ExportSample;
import com.aomap.geo.export.ExportService;
import com.aomap.geo.export.PreparedExport;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.List;

@RestController
public class ExportController {

    private final ExportService exports;

    public ExportController(ExportService exports) {
        this.exports = exports;
    }

    @GetMapping("/api/v1/geo/export/preview")
    public ApiResult<ExportPreview> preview(@RequestParam(required = false) String regions,
                                            @RequestParam(required = false) String layers,
                                            @RequestParam(required = false) String scope,
                                            @RequestParam(required = false) Double minLon,
                                            @RequestParam(required = false) Double minLat,
                                            @RequestParam(required = false) Double maxLon,
                                            @RequestParam(required = false) Double maxLat,
                                            @RequestParam(required = false) String admins) {
        return ApiResult.ok(exports.preview(regions, layers, scope, minLon, minLat, maxLon, maxLat, admins));
    }

    @GetMapping("/api/v1/geo/export/sample")
    public ApiResult<ExportSample> sample(@RequestParam(required = false) String regions,
                                                               @RequestParam(required = false) String layers,
                                                               @RequestParam(required = false) String scope,
                                                               @RequestParam(required = false) Double minLon,
                                                               @RequestParam(required = false) Double minLat,
                                                               @RequestParam(required = false) Double maxLon,
                                                               @RequestParam(required = false) Double maxLat,
                                                               @RequestParam(required = false) String admins) throws IOException {
        return ApiResult.ok(exports.sample(regions, layers, scope, minLon, minLat, maxLon, maxLat, admins));
    }

    /**
     * 先统计并校验，再往响应里写文件。校验失败时还没写字节，异常处理可以返回 JSON。
     */
    @PostMapping("/api/v1/geo/export")
    public void export(@RequestBody ExportBody body, HttpServletResponse response) throws IOException {
        PreparedExport prepared = exports.prepare(
                body.regions(),
                body.layers() == null ? List.of() : body.layers(),
                body.format(),
                body.scope(),
                body.minLon(),
                body.minLat(),
                body.maxLon(),
                body.maxLat(),
                body.admins() == null || body.admins().isEmpty() ? null : String.join(",", body.admins())
        );
        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType(prepared.mediaType().toString());
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + prepared.filename() + "\"");
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        exports.write(prepared, response.getOutputStream());
        response.flushBuffer();
    }

    public record ExportBody(
            String regions,
            List<String> layers,
            String format,
            String scope,
            Double minLon,
            Double minLat,
            Double maxLon,
            Double maxLat,
            List<String> admins
    ) {
    }
}
