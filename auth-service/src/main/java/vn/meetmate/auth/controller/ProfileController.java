package vn.meetmate.auth.controller;

import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import vn.meetmate.auth.common.Actor;
import vn.meetmate.auth.common.ErrorCode;
import vn.meetmate.auth.dto.request.ChangePasswordRequest;
import vn.meetmate.auth.dto.request.UpdateProfileRequest;
import vn.meetmate.auth.dto.response.UserProfile;
import vn.meetmate.auth.exception.BusinessException;
import vn.meetmate.auth.service.ProfileService;

import java.io.IOException;

/** Hồ sơ của tôi (SCR-04). Danh tính lấy từ JWT, không nhận userId từ client (P4). */
@RestController
@RequestMapping("/api/v1/me")
public class ProfileController {
    private final ProfileService profiles;

    public ProfileController(ProfileService profiles) {
        this.profiles = profiles;
    }

    /** GET /api/v1/me. Mục đích: hồ sơ sau khi đăng nhập (UC-AUTH-02 bước 6) và ở SCR-04 (UC-AUTH-05). */
    @GetMapping
    public UserProfile me(@AuthenticationPrincipal Actor actor) {
        return profiles.me(actor);
    }

    /** PATCH /api/v1/me. Mục đích: sửa họ tên, tên hiển thị theo version (UC-AUTH-05). */
    @PatchMapping
    public UserProfile update(@AuthenticationPrincipal Actor actor, @Valid @RequestBody UpdateProfileRequest request) {
        return profiles.update(actor, request);
    }

    /** PUT /api/v1/me/avatar. Mục đích: đổi ảnh đại diện png, jpg tối đa 2 MB (UC-AUTH-05). */
    @PutMapping(path = "/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public UserProfile avatar(@AuthenticationPrincipal Actor actor, @RequestPart("file") MultipartFile file) {
        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException unreadable) {
            throw new BusinessException(ErrorCode.INVALID_AVATAR, "Avatar could not be read");
        }
        return profiles.changeAvatar(actor, content);
    }

    /** POST /api/v1/me/password. Mục đích: đổi mật khẩu, thu hồi các phiên khác (UC-AUTH-05 A1). */
    @PostMapping("/password")
    public ResponseEntity<Void> changePassword(@AuthenticationPrincipal Actor actor,
                                               @Valid @RequestBody ChangePasswordRequest request) {
        profiles.changePassword(actor, request);
        return ResponseEntity.noContent().build();
    }
}
