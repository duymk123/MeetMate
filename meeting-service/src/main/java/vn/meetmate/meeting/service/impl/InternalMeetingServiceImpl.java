package vn.meetmate.meeting.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.dto.response.InternalMeetingResponse;
import vn.meetmate.meeting.dto.response.InternalParticipantResponse;
import vn.meetmate.meeting.dto.response.ViewableMeetingsResponse;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.MeetingParticipant;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.repository.MeetingConsentRepository;
import vn.meetmate.meeting.repository.MeetingRepository;
import vn.meetmate.meeting.service.InternalMeetingService;

import java.util.UUID;

@Service
public class InternalMeetingServiceImpl implements InternalMeetingService {
    private final MeetingRepository meetings;
    private final MeetingConsentRepository consents;
    private final TransactionTemplate readTx;

    public InternalMeetingServiceImpl(MeetingRepository meetings, MeetingConsentRepository consents,
                                      PlatformTransactionManager transactionManager) {
        this.meetings = meetings;
        this.consents = consents;
        this.readTx = new TransactionTemplate(transactionManager);
        this.readTx.setReadOnly(true);
    }

    @Override
    public InternalMeetingResponse getMeeting(UUID meetingId) {
        return readTx.execute(status -> InternalMeetingResponse.from(findMeeting(meetingId)));
    }

    @Override
    public InternalParticipantResponse getParticipant(UUID meetingId, UUID userId) {
        return readTx.execute(status -> {
            Meeting meeting = findMeeting(meetingId);
            MeetingParticipant participant = meeting.getParticipants().stream()
                    .filter(p -> p.getUserId().equals(userId))
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_A_PARTICIPANT,
                            "User is not invited to this meeting"));
            boolean consentValid = consents.findByMeetingIdAndUserIdAndTermsVersion(meetingId, userId,
                    meeting.getTermsVersion()).isPresent();
            return new InternalParticipantResponse(meetingId, meeting.getTeamId(), userId,
                    participant.getDisplayName(), participant.getRole(), participant.getStatus(), meeting.getStatus(),
                    consentValid, participant.isSendsAudio());
        });
    }

    @Override
    public ViewableMeetingsResponse viewableMeetings(UUID teamId, UUID userId) {
        return readTx.execute(status -> new ViewableMeetingsResponse(
                meetings.findViewableIds(teamId.toString(), userId.toString()).stream()
                        .map(UUID::fromString)
                        .toList()));
    }

    private Meeting findMeeting(UUID meetingId) {
        return meetings.findById(meetingId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Meeting not found"));
    }
}
