package vn.meetmate.notification.service.impl;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.notification.messaging.ProcessedEventClaimer;
import vn.meetmate.notification.messaging.event.BusinessEvent;
import vn.meetmate.notification.messaging.event.MeetingEnded;
import vn.meetmate.notification.messaging.event.MeetingPauseChanged;
import vn.meetmate.notification.messaging.event.ParticipantJoined;
import vn.meetmate.notification.messaging.event.ParticipantLeft;
import vn.meetmate.notification.messaging.event.ParticipantMediaChanged;
import vn.meetmate.notification.realtime.FocusLiveSequences;
import vn.meetmate.notification.realtime.MeetingAccessRevoker;
import vn.meetmate.notification.realtime.MeetingStateMessage;
import vn.meetmate.notification.service.MeetingStateService;

import java.util.List;

/**
 * Ánh xạ sự kiện vòng đời sang MeetingStateMessage (notification-service-openapi.yaml): paused, resumed, ended là
 * STATUS_CHANGED kèm offsetMs; participant.* là PARTICIPANT_JOINED, PARTICIPANT_LEFT, PARTICIPANT_MEDIA_CHANGED kèm userId và trạng thái cuộc
 * họp. Không theo dõi meetingVersion: message chỉ là gợi ý làm mới, desktop gọi REST để lấy trạng thái đúng.
 */
@Service
public class MeetingStateServiceImpl implements MeetingStateService {
    private final ProcessedEventClaimer claimer;
    private final ApplicationEventPublisher events;
    private final MeetingAccessRevoker access;
    private final FocusLiveSequences focusSequences;

    public MeetingStateServiceImpl(ProcessedEventClaimer claimer, ApplicationEventPublisher events,
                                   MeetingAccessRevoker access, FocusLiveSequences focusSequences) {
        this.claimer = claimer;
        this.events = events;
        this.access = access;
        this.focusSequences = focusSequences;
    }

    @Override
    @Transactional
    public void paused(MeetingPauseChanged event) {
        push(event, MeetingStateMessage.status(event.meetingId(), "PAUSED", null, event.offsetMs(),
                event.occurredAt()));
    }

    @Override
    @Transactional
    public void resumed(MeetingPauseChanged event) {
        push(event, MeetingStateMessage.status(event.meetingId(), "LIVE", null, event.offsetMs(),
                event.occurredAt()));
    }

    @Override
    @Transactional
    public void ended(MeetingEnded event) {
        // Cuộc họp kết thúc thì focus-service không phát focus.live-status nữa (docs/kafka/events.md).
        focusSequences.forget(event.meetingId());
        push(event, MeetingStateMessage.status(event.meetingId(), "ENDED", null, null, event.occurredAt()));
    }

    @Override
    @Transactional
    public void participantJoined(ParticipantJoined event) {
        push(event, MeetingStateMessage.participant(event.meetingId(), MeetingStateMessage.PARTICIPANT_JOINED,
                event.userId(), event.meetingStatus(), event.occurredAt()));
    }

    @Override
    @Transactional
    public void participantLeft(ParticipantLeft event) {
        // Thu hồi trước khi đẩy: chính message PARTICIPANT_LEFT tới người bị bỏ sẽ thành ERROR FORBIDDEN.
        if (event.removed()) access.revoke(event.meetingId(), List.of(event.userId()));
        push(event, MeetingStateMessage.participant(event.meetingId(), MeetingStateMessage.PARTICIPANT_LEFT,
                event.userId(), event.meetingStatus(), event.occurredAt()));
    }

    @Override
    @Transactional
    public void participantMediaChanged(ParticipantMediaChanged event) {
        push(event, MeetingStateMessage.participant(event.meetingId(), MeetingStateMessage.PARTICIPANT_MEDIA_CHANGED,
                event.userId(), event.meetingStatus(), event.occurredAt()));
    }

    private void push(BusinessEvent event, MeetingStateMessage state) {
        if (claimer.claim(event)) events.publishEvent(state);
    }
}
