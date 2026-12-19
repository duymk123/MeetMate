package vn.meetmate.meeting.service;

import vn.meetmate.meeting.messaging.event.ProcessingFailed;
import vn.meetmate.meeting.messaging.event.ProcessingProgressed;
import vn.meetmate.meeting.messaging.event.SummaryGenerated;

/**
 * UC-SUM-01 phía meeting-service: nhận kết quả của ai-service. Mỗi message claim processed_events trong cùng
 * transaction với thay đổi; cuộc họp không có hoặc chưa ENDED là message sai hợp đồng (InvalidEventException).
 */
public interface AiResultService {

    /** Ghi trạng thái job khi sequence lớn hơn bản đã lưu. @return true khi đổi trạng thái */
    boolean progressed(ProcessingProgressed event);

    /** FAILED kèm lý do; INSUFFICIENT_CONTENT thì tạo biên bản DRAFT rỗng nếu chưa có (UC-SUM-01 A2). */
    boolean failed(ProcessingFailed event);

    /** Lần đầu tạo minutes DRAFT; lần sau thêm phiên bản, giữ trạng thái. @return true khi thêm phiên bản */
    boolean summaryGenerated(SummaryGenerated event);
}
