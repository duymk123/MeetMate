package vn.meetmate.auth.controller;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.auth.dto.request.UserBatchRequest;
import vn.meetmate.auth.dto.response.UserSummary;
import vn.meetmate.auth.service.InternalUserService;

import java.util.List;

/**
 * REST nội bộ (NEN-AUTH-01). Chỉ token client_credentials của team-service, notification-service vào được, luật ở
 * SecurityConfig theo x-allowed-callers.
 */
@RestController
@RequestMapping("/internal/users")
public class InternalUserController {
    private final InternalUserService users;

    public InternalUserController(InternalUserService users) {
        this.users = users;
    }

    /** POST /internal/users/batch. Mục đích: tên hiển thị, email của nhiều người dùng một lần. */
    @PostMapping("/batch")
    public List<UserSummary> batch(@Valid @RequestBody UserBatchRequest request) {
        return users.summaries(request.userIds());
    }
}
