package vn.meetmate.focus.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.focus.dto.response.AppCatalog;
import vn.meetmate.focus.service.AppCatalogService;

@RestController
public class AppCatalogController {
    private final AppCatalogService catalogs;

    public AppCatalogController(AppCatalogService catalogs) {
        this.catalogs = catalogs;
    }

    /**
     * UC-FOCUS-02, UC-TEAM-06: danh mục mới nhất. ETag là catalogVersion; If-None-Match trùng thì Spring trả 304
     * không body.
     */
    @GetMapping("/api/v1/focus/app-catalog")
    public ResponseEntity<AppCatalog> catalog() {
        AppCatalog catalog = catalogs.catalog();
        return ResponseEntity.ok().eTag("\"" + catalog.catalogVersion() + "\"").body(catalog);
    }
}
