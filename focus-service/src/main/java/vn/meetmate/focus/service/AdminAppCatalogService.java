package vn.meetmate.focus.service;

import vn.meetmate.focus.common.Actor;
import vn.meetmate.focus.dto.request.CatalogItemRequest;
import vn.meetmate.focus.dto.response.CatalogItem;

/** Admin thêm, sửa, xóa mục danh mục ứng dụng (UC-ADM-03). Mỗi lần đổi tăng phiên bản danh mục và ghi nhật ký. */
public interface AdminAppCatalogService {

    CatalogItem create(Actor admin, CatalogItemRequest request);

    CatalogItem update(Actor admin, String itemKey, CatalogItemRequest request);

    void delete(Actor admin, String itemKey);
}
