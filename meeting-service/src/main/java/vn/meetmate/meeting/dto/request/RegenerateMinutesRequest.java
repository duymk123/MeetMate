package vn.meetmate.meeting.dto.request;

/** Body POST /meetings/{id}/minutes/regenerate, tùy chọn; reextractTasks mặc định false (UC-SUM-04 bước 1). */
public record RegenerateMinutesRequest(Boolean reextractTasks) {

    public boolean reextract() {
        return Boolean.TRUE.equals(reextractTasks);
    }
}
