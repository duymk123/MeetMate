package vn.meetmate.focus.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.meetmate.focus.entity.FocusSettings;

import java.util.Optional;

public interface FocusSettingsRepository extends JpaRepository<FocusSettings, String> {

    /** Admin sửa cấu hình: khóa dòng để so version và ghi nhật ký theo đúng giá trị đang lưu. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from FocusSettings s where s.configKey = :key")
    Optional<FocusSettings> findByIdForUpdate(@Param("key") String key);
}
