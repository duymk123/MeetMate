package vn.meetmate.meeting.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.meetmate.meeting.entity.MeetingParticipant;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Chuyển trạng thái người tham gia bằng cập nhật có điều kiện (mục 11.2 COMMON-ARCHITECTURE): chỉ bên đổi được
 * dòng mới ghi outbox, nên join, leave và scheduler chạy song song vẫn phát mỗi sự kiện một lần.
 */
public interface MeetingParticipantRepository extends JpaRepository<MeetingParticipant, UUID> {

    /** UC-MEET-05 bước 3: INVITED hoặc LEFT sang JOINED. Trả 0 khi đã JOINED hoặc đã REMOVED. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update MeetingParticipant p set p.status = vn.meetmate.meeting.common.ParticipantStatus.JOINED,"
            + " p.firstJoinedAt = coalesce(p.firstJoinedAt, :at), p.lastJoinedAt = :at, p.lastHeartbeatAt = :at,"
            + " p.micOn = false, p.cameraOn = false,"
            + " p.updatedAt = :at, p.version = p.version + 1"
            + " where p.id = :id and p.status in (vn.meetmate.meeting.common.ParticipantStatus.INVITED,"
            + " vn.meetmate.meeting.common.ParticipantStatus.LEFT)")
    int markJoined(@Param("id") UUID id, @Param("at") Instant at);

    /** UC-MEET-05 A3: JOINED sang LEFT. Trả 0 khi không còn JOINED. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update MeetingParticipant p set p.status = vn.meetmate.meeting.common.ParticipantStatus.LEFT,"
            + " p.leftAt = :at, p.updatedAt = :at, p.version = p.version + 1"
            + " where p.id = :id and p.status = vn.meetmate.meeting.common.ParticipantStatus.JOINED")
    int markLeft(@Param("id") UUID id, @Param("at") Instant at);

    /**
     * UC-MEET-05 A4: JOINED sang LEFT khi heartbeat cuối cũ hơn cutoff. Kiểm lại cutoff để heartbeat vừa tới
     * thắng scheduler.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update MeetingParticipant p set p.status = vn.meetmate.meeting.common.ParticipantStatus.LEFT,"
            + " p.leftAt = :at, p.updatedAt = :at, p.version = p.version + 1"
            + " where p.id = :id and p.status = vn.meetmate.meeting.common.ParticipantStatus.JOINED"
            + " and p.lastHeartbeatAt < :cutoff")
    int markTimedOut(@Param("id") UUID id, @Param("cutoff") Instant cutoff, @Param("at") Instant at);

    /**
     * UC-MEET-09 bước 2: mọi người JOINED của cuộc họp sang LEFT khi cuộc họp kết thúc. Không phát participant.left,
     * meeting.ended đã đủ.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update MeetingParticipant p set p.status = vn.meetmate.meeting.common.ParticipantStatus.LEFT,"
            + " p.leftAt = :at, p.updatedAt = :at, p.version = p.version + 1"
            + " where p.meeting.id = :meetingId and p.status = vn.meetmate.meeting.common.ParticipantStatus.JOINED")
    int markAllJoinedLeft(@Param("meetingId") UUID meetingId, @Param("at") Instant at);

    /**
     * NEN-MEET-01: id các cuộc họp SCHEDULED, LIVE, PAUSED của nhóm mà người này còn trong danh sách mời (chưa
     * REMOVED). Sắp theo id để các consumer khóa cuộc họp cùng một thứ tự.
     */
    @Query("select distinct p.meeting.id from MeetingParticipant p where p.meeting.teamId = :teamId"
            + " and p.userId = :userId and p.status <> vn.meetmate.meeting.common.ParticipantStatus.REMOVED"
            + " and p.meeting.status in (vn.meetmate.meeting.common.MeetingStatus.SCHEDULED,"
            + " vn.meetmate.meeting.common.MeetingStatus.LIVE, vn.meetmate.meeting.common.MeetingStatus.PAUSED)"
            + " order by p.meeting.id")
    List<UUID> findOpenMeetingIdsOfMember(@Param("teamId") UUID teamId, @Param("userId") UUID userId);

    /** NEN-MEET-01: bỏ người khỏi cuộc họp vì rời nhóm. Trả 0 khi đã REMOVED (message gửi lại hoặc xử lý chen). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update MeetingParticipant p set p.status = vn.meetmate.meeting.common.ParticipantStatus.REMOVED,"
            + " p.removedAt = :at, p.updatedAt = :at, p.version = p.version + 1"
            + " where p.id = :id and p.status <> vn.meetmate.meeting.common.ParticipantStatus.REMOVED")
    int markRemoved(@Param("id") UUID id, @Param("at") Instant at);

    /**
     * Ghi heartbeat của người đang JOINED. Không tăng version: heartbeat chạy mỗi 30 giây, tăng version sẽ làm
     * khóa lạc quan của lần sửa cuộc họp (UC-MEET-02) hỏng vô cớ.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update MeetingParticipant p set p.lastHeartbeatAt = :at"
            + " where p.id = :id and p.status = vn.meetmate.meeting.common.ParticipantStatus.JOINED")
    int touchHeartbeat(@Param("id") UUID id, @Param("at") Instant at);

    /**
     * UC-MEET-05 A6: mic, camera của MeetMate trên máy người đang JOINED. Trả 0 khi không đổi, để không phát lại sự
     * kiện. Không tăng version, cùng lý do với touchHeartbeat.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update MeetingParticipant p set p.micOn = :micOn, p.cameraOn = :cameraOn"
            + " where p.id = :id and p.status = vn.meetmate.meeting.common.ParticipantStatus.JOINED"
            + " and (p.micOn <> :micOn or p.cameraOn <> :cameraOn)")
    int updateMedia(@Param("id") UUID id, @Param("micOn") boolean micOn, @Param("cameraOn") boolean cameraOn);

    /**
     * Người JOINED quá hạn heartbeat trong cuộc họp chưa kết thúc (idx_meeting_participants_heartbeat). Cuộc họp
     * ENDED, CANCELLED bỏ qua: meeting.ended đã đủ, không phát participant.left cho từng người.
     */
    @Query(value = "SELECT p.id FROM meeting_participants p JOIN meetings m ON m.id = p.meeting_id"
            + " WHERE p.status = 'JOINED' AND p.last_heartbeat_at < :cutoff"
            + " AND m.status IN ('SCHEDULED','LIVE','PAUSED')"
            + " ORDER BY p.last_heartbeat_at LIMIT :limit", nativeQuery = true)
    List<String> findTimedOutIds(@Param("cutoff") LocalDateTime cutoff, @Param("limit") int limit);
}
