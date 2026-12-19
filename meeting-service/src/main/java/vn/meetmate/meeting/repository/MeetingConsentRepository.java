package vn.meetmate.meeting.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.meetmate.meeting.entity.MeetingConsent;

import java.util.Optional;
import java.util.UUID;

public interface MeetingConsentRepository extends JpaRepository<MeetingConsent, UUID> {

    /** Đồng ý của một người với một termsVersion (uk_meeting_consents_version). */
    Optional<MeetingConsent> findByMeetingIdAndUserIdAndTermsVersion(UUID meetingId, UUID userId, int termsVersion);
}
