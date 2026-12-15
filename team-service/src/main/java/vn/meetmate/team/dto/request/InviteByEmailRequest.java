package vn.meetmate.team.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record InviteByEmailRequest(
        @NotNull @Size(min = 1, max = 20)
        List<@NotBlank @Email @Size(max = 254) String> emails) {
}
