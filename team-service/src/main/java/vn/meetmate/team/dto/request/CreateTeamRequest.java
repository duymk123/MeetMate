package vn.meetmate.team.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateTeamRequest(@NotBlank @Size(min = 3, max = 100) String name,
                                @Size(max = 500) String description,
                                String timezone) {
}
