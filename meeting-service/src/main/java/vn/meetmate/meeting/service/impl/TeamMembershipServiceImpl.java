package vn.meetmate.meeting.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.meeting.common.EndReason;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.ParticipantRole;
import vn.meetmate.meeting.common.ParticipantStatus;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.MeetingParticipant;
import vn.meetmate.meeting.messaging.KafkaTopics;
import vn.meetmate.meeting.messaging.OutboxWriter;
import vn.meetmate.meeting.messaging.ProcessedEventClaimer;
import vn.meetmate.meeting.messaging.event.TeamMemberRemoved;
import vn.meetmate.meeting.repository.MeetingParticipantRepository;
import vn.meetmate.meeting.repository.MeetingRepository;
import vn.meetmate.meeting.service.TeamMembershipService;
import vn.meetmate.meeting.service.impl.ParticipationServiceImpl.LeftReason;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

/**
 * NEN-MEET-01, nghe team.member-removed (docs/kafka/events.md). Người rời nhóm chuyển REMOVED ở mọi cuộc họp
 * SCHEDULED, LIVE, PAUSED của nhóm (BR-MEET-02, UC-TEAM-04 bước 5 và E4). Cuộc họp đang diễn ra phát
 * participant.left lý do REMOVED để ai-service đóng audio, desktop bỏ người đó khỏi danh sách. Cuộc họp SCHEDULED
 * phát meeting.updated (changedFields inviteeIds, updatedBy null). Chủ trì rời nhóm thì cuộc họp SCHEDULED bị hủy,
 * cuộc họp đang diễn ra kết thúc với lý do HOST_REMOVED.
 */
@Service
public class TeamMembershipServiceImpl implements TeamMembershipService {
    private final MeetingRepository meetings;
    private final MeetingParticipantRepository participants;
    private final ProcessedEventClaimer claimer;
    private final OutboxWriter outbox;
    private final CallRooms callRooms;
    private final MeetingLifecycleServiceImpl lifecycle;
    private final Clock clock;
    private final TransactionTemplate tx;

    public TeamMembershipServiceImpl(MeetingRepository meetings, MeetingParticipantRepository participants,
                                     ProcessedEventClaimer claimer, OutboxWriter outbox, CallRooms callRooms,
                                     MeetingLifecycleServiceImpl lifecycle, Clock clock,
                                     PlatformTransactionManager transactionManager) {
        this.meetings = meetings;
        this.participants = participants;
        this.claimer = claimer;
        this.outbox = outbox;
        this.callRooms = callRooms;
        this.lifecycle = lifecycle;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    @Override
    public int memberRemoved(TeamMemberRemoved event) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Integer changed = tx.execute(status -> {
            // Claim cùng transaction với thay đổi: lỗi giữa chừng thì rollback cả claim, lần retry làm lại từ đầu.
            if (!claimer.claim(event)) {
                return 0;
            }
            int count = 0;
            for (UUID meetingId : participants.findOpenMeetingIdsOfMember(event.teamId(), event.userId())) {
                if (removeFrom(meetingId, event, now)) {
                    count++;
                }
            }
            return count;
        });
        return changed == null ? 0 : changed;
    }

    private boolean removeFrom(UUID meetingId, TeamMemberRemoved event, Instant now) {
        // FOR SHARE như lúc vào phòng: kết thúc, hủy cuộc họp phải chờ, nên không phát participant.left sau
        // meeting.ended và không bỏ sót cuộc họp vừa bắt đầu.
        Optional<Meeting> found = meetings.findByIdForShare(meetingId);
        if (found.isEmpty() || MeetingRules.isFinished(found.get())) {
            return false;
        }
        Meeting meeting = found.get();
        Optional<MeetingParticipant> invited = meeting.getParticipants().stream()
                .filter(p -> p.getUserId().equals(event.userId()) && p.getStatus() != ParticipantStatus.REMOVED)
                .findFirst();
        if (invited.isEmpty()) {
            return false;
        }
        MeetingStatus meetingStatus = meeting.getStatus();
        boolean host = invited.get().getRole() == ParticipantRole.HOST;
        if (participants.markRemoved(invited.get().getId(), now) == 0) {
            return false;
        }
        callRooms.remove(meeting, event.userId());
        if (meetingStatus != MeetingStatus.SCHEDULED) {
            // Phát cho cả người chưa vào phòng: desktop cần sự kiện để bỏ họ khỏi danh sách người tham gia.
            outbox.append(KafkaTopics.PARTICIPANT_LEFT, meetingId, now, ParticipationServiceImpl.leftPayload(
                    meetingId, event.userId(), LeftReason.REMOVED, meetingStatus));
        }
        if (host) {
            if (meetingStatus == MeetingStatus.SCHEDULED) {
                cancelWithoutHost(meetingId, event.removedBy(), now);
            } else {
                lifecycle.endMeeting(meetingId, EndReason.HOST_REMOVED, now);
            }
        } else if (meetingStatus == MeetingStatus.SCHEDULED) {
            inviteeRemoved(meetingId, event.userId(), now);
        }
        return true;
    }

    /**
     * Cuộc họp chưa bắt đầu mất một người được mời: tăng version, phát meeting.updated để notification-service báo
     * người đó và dời lịch nhắc (docs/kafka/events.md, bên phát meeting.updated).
     */
    private void inviteeRemoved(UUID meetingId, UUID userId, Instant now) {
        if (meetings.touch(meetingId, now, MeetingStatus.SCHEDULED) == 0) {
            return;
        }
        Meeting updated = meetings.findById(meetingId).orElseThrow();
        outbox.append(KafkaTopics.MEETING_UPDATED, meetingId, now,
                MeetingServiceImpl.inviteeRemovedPayload(updated, userId));
    }

    /** Cuộc họp chưa bắt đầu mất chủ trì: hủy như UC-MEET-02 A1, người hủy là người xóa (bằng chủ trì khi LEFT). */
    private void cancelWithoutHost(UUID meetingId, UUID removedBy, Instant now) {
        if (meetings.cancel(meetingId, removedBy, null, now, MeetingStatus.SCHEDULED, MeetingStatus.CANCELLED) == 0) {
            return;
        }
        Meeting cancelled = meetings.findById(meetingId).orElseThrow();
        outbox.append(KafkaTopics.MEETING_CANCELLED, meetingId, now, MeetingServiceImpl.cancelledPayload(cancelled));
        callRooms.close(cancelled);
    }
}
