package vn.meetmate.meeting.service.impl;

import org.springframework.stereotype.Component;
import vn.meetmate.meeting.common.CaptureMode;
import vn.meetmate.meeting.common.FocusLevel;
import vn.meetmate.meeting.common.LlmMode;
import vn.meetmate.meeting.common.TermsSection;
import vn.meetmate.meeting.common.TermsSection.Key;
import vn.meetmate.meeting.config.ParticipationProperties;
import vn.meetmate.meeting.entity.Meeting;

import java.util.ArrayList;
import java.util.List;

/**
 * Sinh điều khoản ghi âm, giám sát từ chính sách cuộc họp (UC-MEET-04). Cùng chính sách cho cùng nội dung, nên
 * termsVersion (tăng khi chính sách đổi, BR-MEET-05) đủ để biết người dùng đã đồng ý nội dung nào.
 * Phần EXTERNAL_LLM chỉ có khi llmMode là EXTERNAL_API (C04), phần FOCUS chỉ có khi bật giám sát (C05).
 */
@Component
public class MeetingTermsBuilder {
    private final ParticipationProperties properties;

    public MeetingTermsBuilder(ParticipationProperties properties) {
        this.properties = properties;
    }

    public List<TermsSection> build(Meeting meeting) {
        List<TermsSection> sections = new ArrayList<>();
        sections.add(new TermsSection(Key.RECORDING, "Ghi âm", recording(meeting)));
        sections.add(new TermsSection(Key.TRANSCRIPTION, "Phiên âm và lưu trữ", transcription(meeting)));
        if (meeting.getLlmMode() == LlmMode.EXTERNAL_API) {
            sections.add(new TermsSection(Key.EXTERNAL_LLM, "Gửi nội dung tới nhà cung cấp LLM bên ngoài",
                    "Nội dung phiên âm của cuộc họp được gửi tới nhà cung cấp LLM bên ngoài để tóm tắt và trích"
                            + " xuất công việc. Audio không được gửi đi."));
        }
        if (meeting.isFocusEnabled()) {
            sections.add(new TermsSection(Key.FOCUS, "Giám sát tập trung", focus(meeting)));
        }
        return sections;
    }

    /** C02 chế độ thu âm, C13 số ngày giữ audio, UC-MEET-05 A5 nút tắt mic MeetMate. */
    private String recording(Meeting meeting) {
        CaptureMode mode = meeting.getCaptureMode();
        String source = switch (mode) {
            case PER_DEVICE -> "Mỗi máy trong phòng họp MeetMate gửi âm thanh từ mic của chính máy đó.";
            case HOST_LOOPBACK -> "Máy của chủ trì gửi mic của chủ trì cùng âm thanh hệ thống, gồm cả giọng của"
                    + " người không dùng MeetMate. Người nói được tách tự động và chủ trì gán tên.";
            case ROOM -> "Một máy trong phòng họp thu âm cho cả phòng. Người nói được tách tự động và chủ trì gán"
                    + " tên.";
            case IMPORT -> "Cuộc họp được tạo từ một file ghi âm có sẵn.";
        };
        int days = meeting.getAudioRetentionDays() == null ? properties.audioRetentionDays() : meeting.getAudioRetentionDays();
        String retention = days == 0
                ? " Audio bị xóa ngay khi xử lý xong."
                : " Audio được giữ " + days + " ngày sau khi cuộc họp kết thúc rồi bị xóa.";
        String mute = mode == CaptureMode.IMPORT ? ""
                : " Trong phòng họp, bạn bấm \"Tắt mic MeetMate\" để ngừng gửi âm thanh bất cứ lúc nào.";
        return source + retention + mute;
    }

    /** C03 phiên âm trên máy chủ MeetMate, C13 thời gian lưu chụp từ nhóm. */
    private static String transcription(Meeting meeting) {
        String llm = meeting.getLlmMode() == LlmMode.INTERNAL
                ? " Tóm tắt và trích xuất công việc chạy bằng model nội bộ, nội dung không gửi ra ngoài."
                : "";
        String minutes = meeting.getMinutesRetentionDays() == null
                ? " Biên bản không tự xóa."
                : " Biên bản được giữ " + meeting.getMinutesRetentionDays() + " ngày.";
        return "Lời nói được phiên âm trên máy chủ của MeetMate, audio không gửi tới bên thứ ba để phiên âm."
                + " Phiên âm được giữ " + meeting.getTranscriptRetentionDays() + " ngày." + minutes + llm;
    }

    /** C05 tín hiệu, C06 chủ trì thấy gì, C13 hạn giải trình và hạn xóa. */
    private String focus(Meeting meeting) {
        StringBuilder body = new StringBuilder("MeetMate theo dõi trên máy bạn, ở mức ")
                .append(levelName(meeting.getFocusLevel()))
                .append(": dùng ứng dụng ngoài cuộc họp và không tương tác trong thời gian dài.");
        if (meeting.isCameraEnabled()) {
            body.append(" Cuộc họp có dùng camera để nhận biết bạn rời khỏi máy hoặc không nhìn màn hình."
                    + " Người trong phòng thấy bạn đang bật hay tắt camera của MeetMate, không thấy hình.");
        } else {
            body.append(" Cuộc họp không dùng camera.");
        }
        if (!meeting.getFocusAppExceptions().isEmpty()) {
            body.append(" Ứng dụng được tính là phục vụ cuộc họp: ")
                    .append(String.join(", ", meeting.getFocusAppExceptions())).append('.');
        }
        int disputeDays = properties.disputeWindowDays();
        int purgeDays = disputeDays + properties.disputeReviewDays();
        body.append(" Ảnh camera và tên cửa sổ không rời máy bạn.")
                .append(" Trong lúc họp, chủ trì chỉ thấy số người đang mất tập trung, không thấy tên.")
                .append(" Báo cáo theo từng người có sau khi họp.")
                .append(" Bạn xem được toàn bộ dữ liệu giám sát của mình và giải trình được từng cảnh báo trong ")
                .append(disputeDays).append(" ngày từ khi có báo cáo.")
                .append(" Dữ liệu giám sát theo từng người bị xóa chậm nhất ").append(purgeDays)
                .append(" ngày sau khi có báo cáo.");
        return body.toString();
    }

    private static String levelName(FocusLevel level) {
        return switch (level) {
            case LIGHT -> "Nhẹ";
            case MEDIUM -> "Vừa";
            case STRICT -> "Chặt";
        };
    }
}
