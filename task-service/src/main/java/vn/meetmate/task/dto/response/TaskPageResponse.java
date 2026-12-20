package vn.meetmate.task.dto.response;

import java.util.List;

/** TaskPage: {content, page{size, number, totalElements, totalPages}} (docs/api/README.md, mục "Phân trang"). */
public record TaskPageResponse(List<TaskSummaryResponse> content, PageMeta page) {

    public record PageMeta(int size, int number, long totalElements, int totalPages) {
    }
}
