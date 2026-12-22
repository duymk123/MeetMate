package vn.meetmate.meeting.service.impl;

import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.meeting.client.AiClient;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.config.ParticipationProperties;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.repository.MeetingRepository;

import java.util.Objects;
import java.util.UUID;

/** BR-MEET-05. Đồng bộ trước khi đọc, ký, vào phòng chờ hoặc bắt đầu, không gọi AI dưới khóa DB. */
@Component
public class MeetingAudioRetention {
    private final MeetingRepository meetings;
    private final AiClient ai;
    private final ParticipationProperties legacy;
    private final TransactionTemplate tx;

    public MeetingAudioRetention(MeetingRepository meetings, AiClient ai, ParticipationProperties legacy,
                                 PlatformTransactionManager manager) {
        this.meetings = meetings;
        this.ai = ai;
        this.legacy = legacy;
        this.tx = new TransactionTemplate(manager);
    }

    public void refresh(Actor actor, UUID id) {
        refresh(actor, id, false);
    }

    public void beforeStart(Actor actor, UUID id) {
        refresh(actor, id, true);
    }

    private void refresh(Actor actor, UUID id, boolean starting) {
        Meeting before = tx.execute(status -> {
            Meeting meeting = meetings.findById(id).orElseThrow(MeetingAudioRetention::notFound);
            if (starting) {
                MeetingRules.requireHost(meeting, actor);
            } else {
                MeetingRules.requireInvited(meeting, actor);
            }
            return meeting;
        });
        if (before.getStatus() != MeetingStatus.SCHEDULED) return;
        int days = ai.audioRetentionDays();
        if (Objects.equals(before.getAudioRetentionDays(), days)) return;

        // Giao dịch riêng để phiên bản mới vẫn có hiệu lực khi bước sau trả TERMS_OUTDATED.
        tx.executeWithoutResult(status -> {
            Meeting meeting = meetings.findByIdForUpdate(id).orElseThrow(MeetingAudioRetention::notFound);
            if (meeting.getStatus() != MeetingStatus.SCHEDULED
                    || Objects.equals(meeting.getAudioRetentionDays(), days)) return;
            if (!Objects.equals(before.getAudioRetentionDays(), meeting.getAudioRetentionDays())) {
                throw new BusinessException(ErrorCode.TERMS_OUTDATED, "Terms changed, reload the current terms");
            }
            int previous = meeting.getAudioRetentionDays() == null
                    ? legacy.audioRetentionDays() : meeting.getAudioRetentionDays();
            meeting.setAudioRetentionDays(days);
            if (previous != days) meeting.setTermsVersion(meeting.getTermsVersion() + 1);
        });
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.NOT_FOUND, "Meeting not found");
    }
}
