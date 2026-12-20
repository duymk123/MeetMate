package vn.meetmate.task.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.meetmate.task.entity.TaskHistory;

import java.util.UUID;

public interface TaskHistoryRepository extends JpaRepository<TaskHistory, UUID> {
}
