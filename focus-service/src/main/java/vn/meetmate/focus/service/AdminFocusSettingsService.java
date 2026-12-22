package vn.meetmate.focus.service;

import vn.meetmate.focus.common.Actor;
import vn.meetmate.focus.dto.request.UpdateFocusSettingsRequest;
import vn.meetmate.focus.dto.response.FocusSettingsResponse;

/** Ngưỡng các mức (UC-ADM-03) và hai hạn giải trình (UC-ADM-04) do admin đặt. */
public interface AdminFocusSettingsService {
    /** Giới hạn mỗi ngưỡng, giây (Threshold trong OpenAPI). */
    int MIN_SECONDS = 10;
    int MAX_SECONDS = 1800;

    FocusSettingsResponse get();

    FocusSettingsResponse update(Actor admin, UpdateFocusSettingsRequest request);
}
