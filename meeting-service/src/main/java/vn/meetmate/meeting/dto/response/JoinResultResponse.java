package vn.meetmate.meeting.dto.response;

import java.util.List;

/**
 * JoinResult trong OpenAPI: thông tin để desktop mở SCR-11 (UC-MEET-05 bước 4, 5).
 *
 * @param sendsAudio  false với máy không gửi audio ở HOST_LOOPBACK, ROOM (A2)
 * @param audioWsPath đường WebSocket gửi audio; null khi máy này không gửi audio
 * @param topics      topic STOMP desktop đăng ký: transcript, state
 */
public record JoinResultResponse(
        MeetingDetailResponse meeting,
        boolean sendsAudio,
        String audioWsPath,
        List<String> topics,
        int heartbeatIntervalSeconds) {
}
