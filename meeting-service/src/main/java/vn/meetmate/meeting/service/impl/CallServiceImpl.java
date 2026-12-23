package vn.meetmate.meeting.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.meeting.client.LiveKitClient;
import vn.meetmate.meeting.client.LiveKitClient.Ticket;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.common.CallMode;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.ParticipantStatus;
import vn.meetmate.meeting.dto.response.CallTokenResponse;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.MeetingParticipant;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.repository.MeetingConsentRepository;
import vn.meetmate.meeting.repository.MeetingRepository;
import vn.meetmate.meeting.service.CallService;

import java.util.UUID;

/**
 * Cấp vé gọi video (UC-MEET-05 A7). Chỉ người đang JOINED và đã đồng ý điều khoản hiện tại: điều khoản của cuộc họp
 * IN_APP có phần nói hình và tiếng đi qua LiveKit (BR-MEET-06). Gọi được từ lúc vào phòng, kể cả SCHEDULED và PAUSED.
 */
@Service
public class CallServiceImpl implements CallService {
    private final MeetingRepository meetings;
    private final MeetingConsentRepository consents;
    private final LiveKitClient liveKit;
    private final TransactionTemplate readTx;

    public CallServiceImpl(MeetingRepository meetings, MeetingConsentRepository consents, LiveKitClient liveKit,
                           PlatformTransactionManager transactionManager) {
        this.meetings = meetings;
        this.consents = consents;
        this.liveKit = liveKit;
        this.readTx = new TransactionTemplate(transactionManager);
        this.readTx.setReadOnly(true);
    }

    @Override
    public CallTokenResponse issueToken(Actor actor, UUID meetingId) {
        readTx.executeWithoutResult(status -> requireAllowed(actor, meetingId));
        Ticket ticket = liveKit.ticket(meetingId, actor.userId());
        return new CallTokenResponse(ticket.url(), ticket.token(), ticket.expiresAt());
    }

    private void requireAllowed(Actor actor, UUID meetingId) {
        Meeting meeting = meetings.findById(meetingId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Meeting not found"));
        MeetingParticipant participant = MeetingRules.requireInvited(meeting, actor);
        if (MeetingRules.isFinished(meeting)) {
            throw MeetingRules.invalidState(meeting.getStatus());
        }
        if (meeting.getCallMode() != CallMode.IN_APP) {
            throw new BusinessException(ErrorCode.INVALID_STATE, "Meeting does not use the in-app call");
        }
        if (participant.getStatus() != ParticipantStatus.JOINED) {
            throw new BusinessException(ErrorCode.INVALID_STATE, "Participant is not in the meeting room");
        }
        if (consents.findByMeetingIdAndUserIdAndTermsVersion(meetingId, actor.userId(), meeting.getTermsVersion())
                .isEmpty()) {
            throw new BusinessException(ErrorCode.CONSENT_REQUIRED, "Consent to the current terms is required");
        }
    }
}
