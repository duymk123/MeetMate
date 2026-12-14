package vn.meetmate.team.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

public record InviteBatchResult(List<Item> results) {
    public enum Outcome { INVITED, ALREADY_MEMBER, ALREADY_INVITED, DUPLICATE }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Item(String email, Outcome outcome, InvitationView invitation) {}
}
