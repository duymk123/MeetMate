package vn.meetmate.meeting.dto.request;

import jakarta.validation.constraints.NotNull;

/**
 * Body tùy chọn của POST /api/v1/meetings/{meetingId}/heartbeat (UC-MEET-05 A6). micOn: MeetMate đang gửi audio từ máy
 * này. cameraOn: MeetMate đang mở camera để giám sát. Không phải mic, camera của ứng dụng họp ngoài.
 */
public record HeartbeatRequest(@NotNull Boolean micOn, @NotNull Boolean cameraOn) {
}
