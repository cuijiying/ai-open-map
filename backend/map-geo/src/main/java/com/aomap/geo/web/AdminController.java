package com.aomap.geo.web;

import com.aomap.common.api.ApiResult;
import com.aomap.geo.admin.AdminCatalog;
import com.aomap.geo.admin.AdminService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AdminController {

    private final AdminService admins;

    public AdminController(AdminService admins) {
        this.admins = admins;
    }

    /**
     * 已选省份里实际发布的省、市、县区划面。没有的级别会标明不可用，不返回编造的名单。
     */
    @GetMapping("/api/v1/geo/admins")
    public ApiResult<AdminCatalog> admins(@RequestParam(required = false) String regions) {
        return ApiResult.ok(admins.catalog(regions));
    }
}
