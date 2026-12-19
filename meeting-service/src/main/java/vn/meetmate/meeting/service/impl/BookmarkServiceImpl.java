package vn.meetmate.meeting.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.ParticipantStatus;
import vn.meetmate.meeting.dto.response.BookmarkResponse;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.MeetingBookmark;
import vn.meetmate.meeting.entity.MeetingParticipant;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.repository.MeetingBookmarkRepository;
import vn.meetmate.meeting.repository.MeetingRepository;
import vn.meetmate.meeting.service.BookmarkService;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Bookmark của cuộc họp (DUY-13, UC-MEET-08). Không phát Kafka, không đẩy STOMP: desktop gọi GET để làm mới dòng thời
 * gian; khi kết thúc, meeting.ended mang toàn bộ bookmark cho ai-service (UC-SUM-01 bước 4).
 */
@Service
public class BookmarkServiceImpl implements BookmarkService {
    /** UC-MEET-08: tối đa 100 bookmark một cuộc họp. */
    static final int LIMIT = 100;

    private final MeetingRepository meetings;
    private final MeetingBookmarkRepository bookmarks;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final TransactionTemplate readTx;

    public BookmarkServiceImpl(MeetingRepository meetings, MeetingBookmarkRepository bookmarks, Clock clock,
                               PlatformTransactionManager transactionManager) {
        this.meetings = meetings;
        this.bookmarks = bookmarks;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
        this.readTx = new TransactionTemplate(transactionManager);
        this.readTx.setReadOnly(true);
    }

    @Override
    public BookmarkResponse create(Actor actor, UUID meetingId, String note) {
        String cleanNote = note == null || note.isBlank() ? null : note.strip();
        return tx.execute(status -> {
            Meeting meeting = meetings.findByIdForUpdate(meetingId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Meeting not found"));
            MeetingParticipant participant = MeetingRules.requireInvited(meeting, actor);
            if (meeting.getStatus() != MeetingStatus.LIVE) {
                throw MeetingRules.invalidState(meeting.getStatus());
            }
            if (participant.getStatus() != ParticipantStatus.JOINED) {
                throw new BusinessException(ErrorCode.INVALID_STATE, "Participant is not in the meeting room");
            }
            if (bookmarks.countByMeetingId(meetingId) >= LIMIT) {
                throw new BusinessException(ErrorCode.BOOKMARK_LIMIT_REACHED, "A meeting has at most 100 bookmarks");
            }
            Instant now = now();
            long offsetMs = Math.max(0, Duration.between(meeting.getStartedAt(), now).toMillis());
            MeetingBookmark saved = bookmarks.save(new MeetingBookmark(UUID.randomUUID(), meetingId, actor.userId(),
                    offsetMs, cleanNote, now));
            return BookmarkResponse.from(saved, participant.getDisplayName());
        });
    }

    @Override
    public List<BookmarkResponse> list(Actor actor, UUID meetingId) {
        return readTx.execute(status -> {
            Meeting meeting = findMeeting(meetingId);
            MeetingRules.requireInvited(meeting, actor);
            // Gồm cả người đã REMOVED: bookmark của họ vẫn còn trên dòng thời gian.
            Map<UUID, String> names = meeting.getParticipants().stream()
                    .collect(Collectors.toMap(MeetingParticipant::getUserId, MeetingParticipant::getDisplayName,
                            (first, second) -> first));
            return bookmarks.findByMeetingIdOrderByOffsetMsAscCreatedAtAsc(meetingId).stream()
                    .map(bookmark -> BookmarkResponse.from(bookmark, names.get(bookmark.getCreatedBy())))
                    .toList();
        });
    }

    @Override
    public void delete(Actor actor, UUID meetingId, UUID bookmarkId) {
        tx.executeWithoutResult(status -> {
            Meeting meeting = meetings.findByIdForShare(meetingId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Meeting not found"));
            MeetingRules.requireInvited(meeting, actor);
            MeetingBookmark bookmark = bookmarks.findByIdAndMeetingId(bookmarkId, meetingId)
                    .filter(found -> found.getCreatedBy().equals(actor.userId()))
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Bookmark not found"));
            if (MeetingRules.isFinished(meeting)) {
                throw MeetingRules.invalidState(meeting.getStatus());
            }
            bookmarks.delete(bookmark);
        });
    }

    private Meeting findMeeting(UUID meetingId) {
        return meetings.findById(meetingId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Meeting not found"));
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
