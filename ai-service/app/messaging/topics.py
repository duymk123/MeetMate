"""Topic Kafka ai-service phát và nghe (docs/kafka/events.md). Tên topic cũng là eventType."""

TRANSCRIPT_SEGMENT_FINALIZED = "transcript.segment-finalized"
PROCESSING_PROGRESSED = "processing.progressed"
SUMMARY_GENERATED = "summary.generated"
ACTIONITEMS_EXTRACTED = "actionitems.extracted"
PROCESSING_FAILED = "processing.failed"

MEETING_STARTED = "meeting.started"
MEETING_PAUSED = "meeting.paused"
MEETING_RESUMED = "meeting.resumed"
MEETING_ENDED = "meeting.ended"
PARTICIPANT_LEFT = "participant.left"

PRODUCED = [TRANSCRIPT_SEGMENT_FINALIZED, PROCESSING_PROGRESSED, SUMMARY_GENERATED, ACTIONITEMS_EXTRACTED,
            PROCESSING_FAILED]
CONSUMED = [MEETING_STARTED, MEETING_PAUSED, MEETING_RESUMED, PARTICIPANT_LEFT, MEETING_ENDED]

DLQ = "ai.dlq"
CONSUMER_GROUP = "meetmate-ai"
