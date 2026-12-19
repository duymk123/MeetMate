package vn.meetmate.focus.dto.response;

/**
 * FocusSessionBundle (focus-service-openapi.yaml).
 *
 * @param catalogVersion khác bản desktop đang giữ thì desktop tải lại GET /focus/app-catalog
 */
public record FocusSessionBundle(FocusSessionResponse session, LockedPolicy policy, int catalogVersion) {
}
