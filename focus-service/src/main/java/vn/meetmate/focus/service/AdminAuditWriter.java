package vn.meetmate.focus.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.focus.entity.AdminAuditLog;
import vn.meetmate.focus.repository.AdminAuditLogRepository;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Ghi admin_audit_logs trong cùng transaction với thay đổi cấu hình (BR-ADM-03): admin nào, đổi gì, giá trị cũ, giá trị
 * mới, lúc nào. details chỉ giữ phần đã đổi; thêm mục thì không có before, xóa mục thì không có after.
 */
@Component
public class AdminAuditWriter {
    private final AdminAuditLogRepository logs;
    private final ObjectMapper mapper;
    private final Clock clock;

    public AdminAuditWriter(AdminAuditLogRepository logs, ObjectMapper mapper, Clock clock) {
        this.logs = logs;
        this.mapper = mapper;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void write(UUID adminId, String action, String targetKey, Map<String, Object> before,
                      Map<String, Object> after) {
        Map<String, Object> details = new LinkedHashMap<>();
        if (before != null) {
            details.put("before", before);
        }
        if (after != null) {
            details.put("after", after);
        }
        AdminAuditLog log = new AdminAuditLog();
        log.setId(UUID.randomUUID());
        log.setAdminId(adminId);
        log.setAction(action);
        log.setTargetKey(targetKey);
        log.setCreatedAt(clock.instant().truncatedTo(ChronoUnit.MICROS));
        try {
            log.setDetails(mapper.writeValueAsString(details));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Cannot serialize audit details", error);
        }
        logs.save(log);
    }
}
