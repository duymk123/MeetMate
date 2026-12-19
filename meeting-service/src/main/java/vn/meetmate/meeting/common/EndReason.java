package vn.meetmate.meeting.common;

public enum EndReason {
    HOST_ENDED,
    MAX_DURATION,
    IMPORTED,
    /** Chủ trì bị xóa khỏi nhóm hoặc tự rời nhóm khi cuộc họp đang diễn ra (team.member-removed). */
    HOST_REMOVED
}
