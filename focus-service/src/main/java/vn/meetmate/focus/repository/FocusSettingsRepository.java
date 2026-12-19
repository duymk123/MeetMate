package vn.meetmate.focus.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.meetmate.focus.entity.FocusSettings;

public interface FocusSettingsRepository extends JpaRepository<FocusSettings, String> {
}
