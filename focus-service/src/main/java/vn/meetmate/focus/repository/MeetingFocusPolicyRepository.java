package vn.meetmate.focus.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.meetmate.focus.entity.MeetingFocusPolicy;

import java.util.UUID;

public interface MeetingFocusPolicyRepository extends JpaRepository<MeetingFocusPolicy, UUID> {
}
