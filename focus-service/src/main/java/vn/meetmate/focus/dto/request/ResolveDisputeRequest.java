package vn.meetmate.focus.dto.request;

import jakarta.validation.constraints.NotNull;
import org.hibernate.validator.constraints.CodePointLength;
import vn.meetmate.focus.common.DisputeDecision;

/** Body của POST /focus/warnings/{warningId}/dispute-resolution (UC-FOCUS-08). Phản hồi trống coi như không có. */
public record ResolveDisputeRequest(@NotNull DisputeDecision decision, @CodePointLength(max = 500) String response) {
    public ResolveDisputeRequest {
        response = response == null || response.isBlank() ? null : response.strip();
    }

    @Override
    public String toString() {
        return "ResolveDisputeRequest[decision=" + decision + ", response=***]";
    }
}
