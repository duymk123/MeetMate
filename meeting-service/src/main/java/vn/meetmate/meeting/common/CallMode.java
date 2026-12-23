package vn.meetmate.meeting.common;

/** Cuộc họp nói chuyện ở đâu (C18). Cố định khi cuộc họp rời SCHEDULED, như captureMode. */
public enum CallMode {
    /** Ứng dụng họp ngoài hoặc họp trực tiếp; MeetMate chạy cạnh. */
    EXTERNAL,
    /** Gọi video ngay trong MeetMate qua LiveKit Cloud. Chỉ đi với captureMode PER_DEVICE. */
    IN_APP
}
