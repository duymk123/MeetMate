package vn.meetmate.task.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/** ReviewSuggestionsRequest (UC-TASK-02): tối đa 30 quyết định một lần. */
public record ReviewSuggestionsRequest(@NotNull @Size(min = 1, max = 30) List<@NotNull @Valid Decision> decisions) {

    public enum Action {
        ACCEPT,
        REJECT
    }

    /** edits chỉ dùng với ACCEPT; gửi kèm REJECT thì việc đó FAILED với VALIDATION_ERROR. */
    public record Decision(@NotNull UUID taskId,
                           @NotNull Action action,
                           @NotNull @PositiveOrZero Long version,
                           @Valid SuggestionEdits edits) {
    }
}
