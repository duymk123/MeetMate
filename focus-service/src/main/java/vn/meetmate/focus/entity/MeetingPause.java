package vn.meetmate.focus.entity;

/**
 * Một khoảng cuộc họp PAUSED, cùng dạng với pauses của meeting.ended: mili giây từ startedAt.
 *
 * @param resumedAtMs null khi cuộc họp kết thúc lúc đang tạm dừng
 */
public record MeetingPause(long pausedAtMs, Long resumedAtMs) {
}
