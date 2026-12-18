package vn.meetmate.focus.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.focus.dto.response.CatalogCheckResult;
import vn.meetmate.focus.service.AppCatalogService;

import java.util.List;

/** REST nội bộ, chỉ team-service gọi (x-allowed-callers, luật trong SecurityConfig). */
@RestController
public class InternalAppCatalogController {
    private final AppCatalogService catalogs;

    public InternalAppCatalogController(AppCatalogService catalogs) {
        this.catalogs = catalogs;
    }

    /** NEN-FOCUS-01: keys dạng a,b,c hoặc lặp tham số, tối đa 50 khóa. */
    @GetMapping("/internal/app-catalog/items")
    public CatalogCheckResult check(@RequestParam List<String> keys) {
        return catalogs.check(keys);
    }
}
