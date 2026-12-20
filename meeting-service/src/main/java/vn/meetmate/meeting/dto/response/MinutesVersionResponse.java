package vn.meetmate.meeting.dto.response;

import vn.meetmate.meeting.common.MinutesSource;

import java.time.Instant;

/** MinutesVersion: aiGenerated true thì giao diện gắn nhãn "Do AI tạo" (BR-SUM-05). */
public record MinutesVersionResponse(int versionNumber,
                                     MinutesSource source,
                                     PersonRef createdBy,
                                     Instant createdAt,
                                     boolean published,
                                     MinutesContentResponse content,
                                     boolean aiGenerated) {
}
