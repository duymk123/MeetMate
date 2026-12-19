package vn.meetmate.focus.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.meetmate.focus.entity.WarningDispute;

import java.util.UUID;

public interface WarningDisputeRepository extends JpaRepository<WarningDispute, UUID> {
}
