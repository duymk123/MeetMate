package vn.meetmate.auth.service;

import vn.meetmate.auth.common.Actor;
import vn.meetmate.auth.dto.response.UserProfile;

/** Hồ sơ của người đang đăng nhập (UC-AUTH-02 bước 6, UC-AUTH-05). */
public interface ProfileService {

    UserProfile me(Actor actor);
}
