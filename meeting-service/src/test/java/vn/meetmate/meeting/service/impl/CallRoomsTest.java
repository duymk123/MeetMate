package vn.meetmate.meeting.service.impl;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import vn.meetmate.meeting.client.LiveKitClient;
import vn.meetmate.meeting.common.CallMode;
import vn.meetmate.meeting.entity.Meeting;

import java.time.Duration;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CallRoomsTest {
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");

    private final LiveKitClient liveKit = mock(LiveKitClient.class);
    private final CallRooms rooms = new CallRooms(liveKit, Runnable::run, Duration.ZERO);

    @BeforeEach
    void setUp() {
        when(liveKit.configured()).thenReturn(true);
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    /** Rollback thì afterCommit không chạy: cuộc họp chưa kết thúc thì không ai bị ngắt. */
    @Test
    void waitsForCommit() {
        TransactionSynchronizationManager.initSynchronization();
        rooms.close(meeting(CallMode.IN_APP));
        verify(liveKit, never()).deleteRoom(any());

        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        verify(liveKit).deleteRoom(MEETING);
    }

    @Test
    void ignoresExternalMeetingsAndMissingConfiguration() {
        rooms.close(meeting(CallMode.EXTERNAL));
        rooms.remove(meeting(CallMode.EXTERNAL), MINH);
        when(liveKit.configured()).thenReturn(false);
        rooms.close(meeting(CallMode.IN_APP));
        rooms.remove(meeting(CallMode.IN_APP), MINH);
        verify(liveKit, never()).deleteRoom(any());
        verify(liveKit, never()).removeParticipant(any(), any());
    }

    @Test
    void retriesThenGivesUpWithoutThrowing() {
        doThrow(new IllegalStateException()).doNothing().when(liveKit).removeParticipant(MEETING, MINH);
        rooms.remove(meeting(CallMode.IN_APP), MINH);
        verify(liveKit, times(2)).removeParticipant(MEETING, MINH);

        doThrow(new IllegalStateException()).when(liveKit).deleteRoom(MEETING);
        rooms.close(meeting(CallMode.IN_APP));
        verify(liveKit, times(3)).deleteRoom(MEETING);
        doNothing().when(liveKit).deleteRoom(MEETING);
    }

    private static Meeting meeting(CallMode mode) {
        Meeting meeting = new Meeting();
        meeting.setId(MEETING);
        meeting.setCallMode(mode);
        return meeting;
    }
}
