package vn.meetmate.focus.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.meetmate.focus.entity.AppCatalogItem;

import java.util.List;

/** Ghi danh mục ứng dụng (UC-ADM-03). Bên gọi đã khóa danh mục bằng AppCatalogQueries.lockCatalog. */
public interface AppCatalogItemRepository extends JpaRepository<AppCatalogItem, String> {

    List<AppCatalogItem> findByActiveTrue();
}
