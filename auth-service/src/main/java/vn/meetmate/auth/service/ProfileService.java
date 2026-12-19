package vn.meetmate.auth.service;

import vn.meetmate.auth.common.Actor;
import vn.meetmate.auth.dto.request.ChangePasswordRequest;
import vn.meetmate.auth.dto.request.UpdateProfileRequest;
import vn.meetmate.auth.dto.response.UserProfile;

/** Hồ sơ của người đang đăng nhập (UC-AUTH-02 bước 6, UC-AUTH-05). */
public interface ProfileService {

    UserProfile me(Actor actor);

    UserProfile update(Actor actor, UpdateProfileRequest request);

    /** content là toàn bộ file đã nhận, tối đa 2 MB. */
    UserProfile changeAvatar(Actor actor, byte[] content);

    void changePassword(Actor actor, ChangePasswordRequest request);
}
