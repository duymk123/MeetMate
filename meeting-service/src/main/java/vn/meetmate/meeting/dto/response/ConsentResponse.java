package vn.meetmate.meeting.dto.response;

import vn.meetmate.meeting.entity.MeetingConsent;

import java.time.Instant;
import java.util.UUID;

/** Consent trong OpenAPI. */
public record ConsentResponse(UUID meetingId, UUID userId, int termsVersion, Instant consentedAt) {

    public static ConsentResponse from(MeetingConsent consent) {
        return new ConsentResponse(consent.getMeetingId(), consent.getUserId(), consent.getTermsVersion(),
                consent.getConsentedAt());
    }
}
