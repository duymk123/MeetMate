package vn.meetmate.meeting.dto.response;

/** PauseInterval: mili giây từ startedAt; resumedAtMs null khi đang tạm dừng. */
public record PauseIntervalResponse(long pausedAtMs, Long resumedAtMs) {
}
