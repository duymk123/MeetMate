package vn.meetmate.focus.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.meetmate.focus.entity.FocusReport;

import java.util.UUID;

public interface FocusReportRepository extends JpaRepository<FocusReport, UUID> {
}
