package vn.meetmate.team.service;

import vn.meetmate.team.dto.response.InternalMember;
import vn.meetmate.team.dto.response.MeetingDefaults;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** REST nội bộ cho meeting-service, notification-service, task-service, ai-service (NEN-TEAM-01). */
public interface InternalTeamService {

    /** @throws vn.meetmate.team.exception.BusinessException NOT_FOUND khi nhóm không tồn tại */
    List<InternalMember> members(UUID teamId);

    /**
     * @return rỗng khi người này không phải thành viên
     * @throws vn.meetmate.team.exception.BusinessException NOT_FOUND khi nhóm không tồn tại
     */
    Optional<InternalMember> member(UUID teamId, UUID userId);

    /** @throws vn.meetmate.team.exception.BusinessException NOT_FOUND khi nhóm không tồn tại */
    MeetingDefaults meetingDefaults(UUID teamId);
}
