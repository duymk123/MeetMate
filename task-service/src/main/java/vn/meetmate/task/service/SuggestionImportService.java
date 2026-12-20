package vn.meetmate.task.service;

import vn.meetmate.task.messaging.event.ActionItemsExtracted;

/** UC-TASK-01: tạo việc SUGGESTED từ actionitems.extracted. */
public interface SuggestionImportService {

    /** Trả false khi message đã xử lý (dedup theo messageId). */
    boolean importSuggestions(ActionItemsExtracted event);
}
