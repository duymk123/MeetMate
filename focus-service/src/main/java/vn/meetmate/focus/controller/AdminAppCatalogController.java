package vn.meetmate.focus.controller;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.focus.common.Actor;
import vn.meetmate.focus.dto.request.CatalogItemRequest;
import vn.meetmate.focus.dto.response.AppCatalog;
import vn.meetmate.focus.dto.response.CatalogItem;
import vn.meetmate.focus.service.AdminAppCatalogService;
import vn.meetmate.focus.service.AppCatalogService;

/**
 * UC-ADM-03: chỉ ADMIN (SecurityConfig). itemKey trên đường dẫn không gắn ràng buộc: làm vậy Spring chuyển lỗi của
 * body sang HandlerMethodValidationException và mất fieldErrors. Khóa sai dạng trả 404 ở service.
 */
@RestController
@RequestMapping("/api/v1/admin/focus/app-catalog/items")
public class AdminAppCatalogController {
    private final AppCatalogService catalogs;
    private final AdminAppCatalogService admin;

    public AdminAppCatalogController(AppCatalogService catalogs, AdminAppCatalogService admin) {
        this.catalogs = catalogs;
        this.admin = admin;
    }

    @GetMapping
    public AppCatalog list() {
        return catalogs.catalog();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CatalogItem create(@AuthenticationPrincipal Actor actor, @Valid @RequestBody CatalogItemRequest request) {
        return admin.create(actor, request);
    }

    @PutMapping("/{itemKey}")
    public CatalogItem update(@AuthenticationPrincipal Actor actor, @PathVariable String itemKey,
                              @Valid @RequestBody CatalogItemRequest request) {
        return admin.update(actor, itemKey, request);
    }

    @DeleteMapping("/{itemKey}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Actor actor, @PathVariable String itemKey) {
        admin.delete(actor, itemKey);
    }
}
