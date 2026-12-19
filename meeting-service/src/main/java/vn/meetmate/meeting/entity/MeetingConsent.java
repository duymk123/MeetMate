package vn.meetmate.meeting.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import vn.meetmate.meeting.common.TermsSection;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Bảng meeting_consents: đồng ý điều khoản theo từng termsVersion (UC-MEET-04). Không xóa khi chính sách đổi:
 * đồng ý cũ tự mất hiệu lực vì khác meetings.terms_version. Chỉ thêm, không sửa.
 */
@Entity
@Table(name = "meeting_consents")
@Getter
@Setter
@NoArgsConstructor
public class MeetingConsent {

    @Id
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, updatable = false, length = 36)
    private UUID id;

    /** FK sang meetings; map bằng id để không phải nạp cuộc họp khi đọc đồng ý. */
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "meeting_id", nullable = false, updatable = false, length = 36)
    private UUID meetingId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "user_id", nullable = false, updatable = false, length = 36)
    private UUID userId;

    @Column(name = "terms_version", nullable = false, updatable = false)
    private int termsVersion;

    /** Các phần điều khoản người dùng đã đọc, JSON, để đối chiếu sau. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "terms_snapshot", nullable = false, updatable = false, columnDefinition = "json")
    private List<TermsSection> termsSnapshot = new ArrayList<>();

    @Column(name = "consented_at", nullable = false, updatable = false)
    private Instant consentedAt;

    public MeetingConsent(UUID id, UUID meetingId, UUID userId, int termsVersion, List<TermsSection> termsSnapshot,
                          Instant consentedAt) {
        this.id = id;
        this.meetingId = meetingId;
        this.userId = userId;
        this.termsVersion = termsVersion;
        this.termsSnapshot = new ArrayList<>(termsSnapshot);
        this.consentedAt = consentedAt;
    }
}
