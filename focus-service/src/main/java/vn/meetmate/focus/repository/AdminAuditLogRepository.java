package vn.meetmate.focus.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.meetmate.focus.entity.AdminAuditLog;

import java.util.UUID;

public interface AdminAuditLogRepository extends JpaRepository<AdminAuditLog, UUID> {
}
