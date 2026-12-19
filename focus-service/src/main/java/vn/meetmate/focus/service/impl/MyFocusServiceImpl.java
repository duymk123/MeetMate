package vn.meetmate.focus.service.impl;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.focus.common.Actor;
import vn.meetmate.focus.common.ErrorCode;
import vn.meetmate.focus.dto.response.MyFocusMeeting;
import vn.meetmate.focus.dto.response.ParticipantFocusDetail;
import vn.meetmate.focus.entity.FocusReport;
import vn.meetmate.focus.entity.MeetingFocusPolicy;
import vn.meetmate.focus.exception.BusinessException;
import vn.meetmate.focus.repository.FocusReportRepository;
import vn.meetmate.focus.repository.FocusSessionRepository;
import vn.meetmate.focus.repository.MeetingFocusPolicyRepository;
import vn.meetmate.focus.service.FocusViews;
import vn.meetmate.focus.service.MyFocusService;

import java.util.UUID;

@Service
public class MyFocusServiceImpl implements MyFocusService {
    private final FocusSessionRepository sessions;
    private final MeetingFocusPolicyRepository policies;
    private final FocusReportRepository reports;
    private final FocusViews views;

    public MyFocusServiceImpl(FocusSessionRepository sessions, MeetingFocusPolicyRepository policies,
                              FocusReportRepository reports, FocusViews views) {
        this.sessions = sessions;
        this.policies = policies;
        this.reports = reports;
        this.views = views;
    }

    @Override
    @Transactional(readOnly = true)
    public Page<MyFocusMeeting> meetings(Actor actor, int page, int size) {
        return sessions.findMyMeetings(actor.userId(), PageRequest.of(page, size));
    }

    @Override
    @Transactional(readOnly = true)
    public ParticipantFocusDetail detail(Actor actor, UUID meetingId) {
        UUID userId = actor.userId();
        FocusReport report = reports.findById(meetingId).orElse(null);
        if (report != null && report.getPurgedAt() != null) {
            // Phiên đã bị xóa nên không còn biết người gọi có trong cuộc họp hay không. 410 không kèm dữ liệu nào.
            throw new BusinessException(ErrorCode.FOCUS_REPORT_EXPIRED, "Focus data has been deleted");
        }
        if (!sessions.existsByMeetingIdAndUserId(meetingId, userId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Meeting not found");
        }
        MeetingFocusPolicy policy = policies.findById(meetingId)
                .orElseThrow(() -> new IllegalStateException("Focus session without policy"));
        return views.detail(policy, report, userId);
    }
}
