package vn.meetmate.auth.service.impl;

import org.springframework.stereotype.Service;
import vn.meetmate.auth.client.AvatarStorage;
import vn.meetmate.auth.dto.response.UserSummary;
import vn.meetmate.auth.repository.UserProfileQueries;
import vn.meetmate.auth.service.InternalUserService;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

@Service
public class InternalUserServiceImpl implements InternalUserService {
    private final UserProfileQueries profiles;
    private final AvatarStorage avatars;

    public InternalUserServiceImpl(UserProfileQueries profiles, AvatarStorage avatars) {
        this.profiles = profiles;
        this.avatars = avatars;
    }

    @Override
    public List<UserSummary> summaries(Collection<UUID> userIds) {
        // Trả cả người bị khóa, kèm status: bên gọi tự quyết (ví dụ vẫn hiện tên trong biên bản cũ).
        return profiles.findAllById(new LinkedHashSet<>(userIds)).stream()
                .map(profile -> new UserSummary(profile.id(), profile.email(), profile.fullName(),
                        profile.displayName(),
                        profile.avatarObjectKey() == null ? null : avatars.url(profile.avatarObjectKey()),
                        profile.status()))
                .toList();
    }
}
