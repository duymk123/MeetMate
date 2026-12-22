package vn.meetmate.meeting.service;

import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.dto.request.HeartbeatRequest;
import vn.meetmate.meeting.dto.response.ConsentResponse;
import vn.meetmate.meeting.dto.response.JoinResultResponse;
import vn.meetmate.meeting.dto.response.MeetingTermsResponse;
import vn.meetmate.meeting.dto.response.ParticipantResponse;

import java.util.List;
import java.util.UUID;

/** Điều khoản, đồng ý và trạng thái trong phòng họp của người được mời (UC-MEET-04, UC-MEET-05). */
public interface ParticipationService {

    /** UC-MEET-04: điều khoản phiên bản hiện tại kèm đồng ý của người gọi. */
    MeetingTermsResponse getTerms(Actor actor, UUID meetingId);

    /** UC-MEET-04 bước 3: lưu đồng ý termsVersion hiện tại; gửi lặp trả đồng ý cũ. */
    ConsentResponse consent(Actor actor, UUID meetingId, int termsVersion);

    /** UC-MEET-05 bước 3: vào phòng, phát participant.joined khi đổi sang JOINED. */
    JoinResultResponse join(Actor actor, UUID meetingId);

    /**
     * UC-MEET-05 A4: desktop báo còn trong phòng. media khác trạng thái đang lưu thì lưu và phát
     * participant.media-changed (A6); media null thì giữ nguyên.
     */
    void heartbeat(Actor actor, UUID meetingId, HeartbeatRequest media);

    /** UC-MEET-05 A3: rời phòng, phát participant.left khi đổi từ JOINED. */
    void leave(Actor actor, UUID meetingId);

    /** Người được mời chưa REMOVED và trạng thái trong phòng, không có trạng thái đồng ý của người khác. */
    List<ParticipantResponse> listParticipants(Actor actor, UUID meetingId);

    /** UC-MEET-05 A4: chuyển LEFT những người quá hạn heartbeat. Trả số người đã chuyển. */
    int expireStaleParticipants();
}
