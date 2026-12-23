package vn.meetmate.meeting.common;

/**
 * Một phần của điều khoản ghi âm, giám sát (UC-MEET-04, OpenAPI MeetingTerms.sections). Dùng cho response và
 * meeting_consents.terms_snapshot, nên đổi tên trường là đổi cả dữ liệu đã lưu.
 */
public record TermsSection(Key key, String title, String body) {

    /** Thứ tự desktop hiện, theo các ý của UC-MEET-04. CALL chỉ có khi callMode là IN_APP (C18). */
    public enum Key {
        RECORDING, TRANSCRIPTION, EXTERNAL_LLM, CALL, FOCUS
    }
}
