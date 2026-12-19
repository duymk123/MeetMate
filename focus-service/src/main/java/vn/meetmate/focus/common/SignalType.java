package vn.meetmate.focus.common;

/** Tín hiệu giám sát trên máy (docs/architecture/focus-engine.md, mục "Tín hiệu"). S2, S3 cần camera. */
public enum SignalType {
    S1_OFF_MEETING_APP,
    S2_ABSENT,
    S3_NOT_LOOKING,
    S4_IDLE_SILENT
}
