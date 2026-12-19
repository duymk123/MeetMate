package vn.meetmate.notification.realtime;

import vn.meetmate.notification.messaging.event.TranscriptSegmentFinalized;

import java.util.UUID;

/**
 * TranscriptSegmentMessage trên /topic/meetings/{id}/transcript, cùng hình Segment của ai-service. Không lưu. text không
 * được log (P13), nên toString không in text và speakerName.
 */
public record TranscriptSegmentMessage(UUID meetingId,
                                       UUID segmentId,
                                       long startMs,
                                       long endMs,
                                       String speakerKey,
                                       String speakerName,
                                       String text,
                                       double confidence) {
    public static TranscriptSegmentMessage from(TranscriptSegmentFinalized event) {
        return new TranscriptSegmentMessage(event.meetingId(), event.segmentId(), event.startMs(), event.endMs(),
                event.speakerKey(), event.speakerName(), event.text(), event.confidence());
    }

    @Override
    public String toString() {
        return "TranscriptSegmentMessage[meetingId=" + meetingId + ", segmentId=" + segmentId + "]";
    }
}
