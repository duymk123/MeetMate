package vn.meetmate.meeting.common;

/** processing.failed.reason (docs/kafka/events.md), CHECK của meetings.processing_failure_reason. */
public enum ProcessingFailureReason {
    INSUFFICIENT_CONTENT,
    LLM_UNAVAILABLE,
    LLM_MODE_UNAVAILABLE,
    TRANSCRIPTION_FAILED,
    EXTRACTION_FAILED
}
