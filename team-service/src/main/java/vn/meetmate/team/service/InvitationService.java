package vn.meetmate.team.service;

import vn.meetmate.team.dto.response.*;
import vn.meetmate.team.entity.InvitationStatus;
import java.util.*;

public interface InvitationService {
    List<InvitationView> list(UUID team, UUID actor, InvitationStatus status);
    InviteBatchResult invite(UUID team, UUID actor, List<String> emails);
    void revoke(UUID team, UUID actor, UUID invitation);
    InvitationView resend(UUID team, UUID actor, UUID invitation);
    InviteCode generateCode(UUID team, UUID actor);
    void disableCode(UUID team, UUID actor);
}
