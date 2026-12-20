package vn.meetmate.task.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.meetmate.task.entity.TaskSource;

import java.util.UUID;

public interface TaskSourceRepository extends JpaRepository<TaskSource, UUID> {
}
