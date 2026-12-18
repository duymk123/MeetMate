package vn.meetmate.auth.service.impl;

import org.springframework.stereotype.Service;
import vn.meetmate.auth.common.Actor;
import vn.meetmate.auth.common.ErrorCode;
import vn.meetmate.auth.dto.response.UserProfile;
import vn.meetmate.auth.exception.BusinessException;
import vn.meetmate.auth.repository.UserProfileQueries;
import vn.meetmate.auth.repository.UserProfileQueries.Profile;
import vn.meetmate.auth.service.ProfileService;

import java.util.List;

@Service
public class ProfileServiceImpl implements ProfileService {
    private final UserProfileQueries profiles;

    public ProfileServiceImpl(UserProfileQueries profiles) {
        this.profiles = profiles;
    }

    @Override
    public UserProfile me(Actor actor) {
        Profile profile = profiles.findById(actor.userId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Profile not found"));
        return view(profile, actor);
    }

    /** roles lấy theo JWT đã xác minh: Keycloak giữ role, user_profiles không có cột role. */
    private UserProfile view(Profile profile, Actor actor) {
        return new UserProfile(profile.id(), profile.email(), profile.fullName(), profile.displayName(), null,
                List.of(actor.role().name()), profile.createdAt(), profile.version());
    }
}
