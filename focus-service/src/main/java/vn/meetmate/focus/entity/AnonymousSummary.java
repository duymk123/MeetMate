package vn.meetmate.focus.entity;

import com.fasterxml.jackson.annotation.JsonInclude;
import vn.meetmate.focus.common.SignalType;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Số liệu không tên còn lại của cuộc họp sau khi xóa dữ liệu từng người (BR-FOCUS-05). Lưu nguyên dạng này ở
 * focus_reports.anonymous_summary.
 *
 * @param averageFocusRatio trung bình của từng người, null khi không có ai được giám sát
 * @param warningCounts     không tính cảnh báo DISMISSED và DISPUTED chưa xử lý (UC-FOCUS-08 A1)
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AnonymousSummary(int monitoredParticipants, BigDecimal averageFocusRatio,
                               Map<SignalType, Integer> warningCounts) {
}
