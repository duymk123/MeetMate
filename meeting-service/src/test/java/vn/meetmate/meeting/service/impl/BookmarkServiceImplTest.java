package vn.meetmate.meeting.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.common.BusinessRole;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.ParticipantRole;
import vn.meetmate.meeting.common.ParticipantStatus;
import vn.meetmate.meeting.dto.response.BookmarkResponse;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.MeetingBookmark;
import vn.meetmate.meeting.entity.MeetingParticipant;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.repository.MeetingBookmarkRepository;
import vn.meetmate.meeting.repository.MeetingRepository;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** DUY-13 (UC-MEET-08): thêm, xem, xóa bookmark. */
class BookmarkServiceImplTest {
    private static final Instant STARTED = Instant.parse("2026-12-15T02:00:00Z");
    private static final Instant NOW = Instant.parse("2026-12-15T02:12:30.250Z");
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID HA = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID STRANGER = UUID.fromString("55555555-5555-4555-8555-555555555555");
    private static final Actor MINH_ACTOR = new Actor(MINH, BusinessRole.USER, null);

    private final MeetingRepository meetings = mock(MeetingRepository.class);
    private final MeetingBookmarkRepository bookmarks = mock(MeetingBookmarkRepository.class);
    private BookmarkServiceImpl service;
    private Meeting meeting;

    @BeforeEach
    void setUp() {
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new BookmarkServiceImpl(meetings, bookmarks, Clock.fixed(NOW, ZoneOffset.UTC), transactions);
        meeting = liveMeeting();
        when(meetings.findById(MEETING)).thenAnswer(call -> Optional.of(meeting));
        when(meetings.findByIdForUpdate(MEETING)).thenAnswer(call -> Optional.of(meeting));
        when(meetings.findByIdForShare(MEETING)).thenAnswer(call -> Optional.of(meeting));
        when(bookmarks.save(any(MeetingBookmark.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void createComputesOffsetFromStartAndTrimsNote() {
        BookmarkResponse created = service.create(MINH_ACTOR, MEETING, "  Chốt ngày demo  ");

        assertThat(created.offsetMs()).isEqualTo(750_250);
        assertThat(created.note()).isEqualTo("Chốt ngày demo");
        assertThat(created.meetingId()).isEqualTo(MEETING);
        assertThat(created.createdBy().userId()).isEqualTo(MINH);
        assertThat(created.createdBy().displayName()).isEqualTo("Minh");
        assertThat(created.createdBy().avatarUrl()).isNull();
        assertThat(created.createdAt()).isEqualTo(NOW);
        ArgumentCaptor<MeetingBookmark> saved = ArgumentCaptor.forClass(MeetingBookmark.class);
        verify(bookmarks).save(saved.capture());
        assertThat(saved.getValue().getCreatedBy()).isEqualTo(MINH);
    }

    @Test
    void blankNoteIsStoredAsNull() {
        assertThat(service.create(MINH_ACTOR, MEETING, "   ").note()).isNull();
        assertThat(service.create(MINH_ACTOR, MEETING, null).note()).isNull();
    }

    @Test
    void createNeedsLiveMeetingAndJoinedParticipant() {
        meeting.setStatus(MeetingStatus.PAUSED);
        assertThatThrownBy(() -> service.create(MINH_ACTOR, MEETING, null))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getErrorCode()).isEqualTo(ErrorCode.INVALID_STATE);
                    assertThat(error.getExtra()).isEqualTo(Map.of("currentStatus", "PAUSED"));
                });

        meeting.setStatus(MeetingStatus.LIVE);
        participant(MINH).setStatus(ParticipantStatus.LEFT);
        assertCode(() -> service.create(MINH_ACTOR, MEETING, null), ErrorCode.INVALID_STATE);
        verify(bookmarks, never()).save(any());
    }

    @Test
    void strangersAndRemovedParticipantsGetNotFound() {
        assertCode(() -> service.create(new Actor(STRANGER, BusinessRole.USER, null), MEETING, null),
                ErrorCode.NOT_FOUND);
        participant(HA).setStatus(ParticipantStatus.REMOVED);
        Actor ha = new Actor(HA, BusinessRole.USER, null);
        assertCode(() -> service.create(ha, MEETING, null), ErrorCode.NOT_FOUND);
        assertCode(() -> service.list(ha, MEETING), ErrorCode.NOT_FOUND);
        when(meetings.findByIdForUpdate(MEETING)).thenReturn(Optional.empty());
        assertCode(() -> service.create(MINH_ACTOR, MEETING, null), ErrorCode.NOT_FOUND);
    }

    @Test
    void hundredthBookmarkIsTheLast() {
        when(bookmarks.countByMeetingId(MEETING)).thenReturn(99L);
        service.create(MINH_ACTOR, MEETING, null);

        when(bookmarks.countByMeetingId(MEETING)).thenReturn(100L);
        assertCode(() -> service.create(MINH_ACTOR, MEETING, null), ErrorCode.BOOKMARK_LIMIT_REACHED);
        verify(bookmarks).save(any());
    }

    @Test
    void listKeepsRepositoryOrderAndNamesRemovedCreators() {
        participant(HA).setStatus(ParticipantStatus.REMOVED);
        when(bookmarks.findByMeetingIdOrderByOffsetMsAscCreatedAtAsc(MEETING)).thenReturn(List.of(
                bookmark(HA, 1_000), bookmark(MINH, 5_000)));

        List<BookmarkResponse> list = service.list(MINH_ACTOR, MEETING);

        assertThat(list).extracting(BookmarkResponse::offsetMs).containsExactly(1_000L, 5_000L);
        assertThat(list).extracting(b -> b.createdBy().displayName()).containsExactly("Hà", "Minh");
    }

    @Test
    void ownerDeletesBeforeMeetingEnds() {
        MeetingBookmark mine = bookmark(MINH, 1_000);
        when(bookmarks.findByIdAndMeetingId(mine.getId(), MEETING)).thenReturn(Optional.of(mine));
        meeting.setStatus(MeetingStatus.PAUSED);

        service.delete(MINH_ACTOR, MEETING, mine.getId());

        verify(bookmarks).delete(mine);
    }

    @Test
    void othersBookmarkIsNotFoundAndEndedMeetingIsLocked() {
        MeetingBookmark lans = bookmark(LAN, 1_000);
        when(bookmarks.findByIdAndMeetingId(lans.getId(), MEETING)).thenReturn(Optional.of(lans));
        assertCode(() -> service.delete(MINH_ACTOR, MEETING, lans.getId()), ErrorCode.NOT_FOUND);
        assertCode(() -> service.delete(MINH_ACTOR, MEETING, UUID.randomUUID()), ErrorCode.NOT_FOUND);

        MeetingBookmark mine = bookmark(MINH, 2_000);
        when(bookmarks.findByIdAndMeetingId(mine.getId(), MEETING)).thenReturn(Optional.of(mine));
        meeting.setStatus(MeetingStatus.ENDED);
        assertCode(() -> service.delete(MINH_ACTOR, MEETING, mine.getId()), ErrorCode.INVALID_STATE);
        verify(bookmarks, never()).delete(any());
    }

    private static MeetingBookmark bookmark(UUID createdBy, long offsetMs) {
        return new MeetingBookmark(UUID.randomUUID(), MEETING, createdBy, offsetMs, null, STARTED.plusMillis(offsetMs));
    }

    private MeetingParticipant participant(UUID userId) {
        return meeting.getParticipants().stream().filter(p -> p.getUserId().equals(userId)).findFirst().orElseThrow();
    }

    private static void assertCode(Runnable call, ErrorCode code) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(code));
    }

    private static Meeting liveMeeting() {
        Meeting meeting = new Meeting();
        meeting.setId(MEETING);
        meeting.setHostId(LAN);
        meeting.setStatus(MeetingStatus.LIVE);
        meeting.setStartedAt(STARTED);
        meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), LAN, "Lan", ParticipantRole.HOST, true));
        meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), MINH, "Minh", ParticipantRole.PARTICIPANT, true));
        meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), HA, "Hà", ParticipantRole.PARTICIPANT, true));
        meeting.getParticipants().forEach(p -> p.setStatus(ParticipantStatus.JOINED));
        return meeting;
    }
}
