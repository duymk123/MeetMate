package vn.meetmate.meeting.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.UUID;

/** Bảng agenda_items. Sửa cuộc họp: xóa hết rồi thêm lại. position từ 1 đến 20. */
@Entity
@Table(name = "agenda_items")
@Getter
@Setter
@NoArgsConstructor
public class AgendaItem {

    @Id
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, updatable = false, length = 36)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "meeting_id", nullable = false, updatable = false)
    private Meeting meeting;

    @Column(nullable = false)
    private int position;

    @Column(nullable = false, length = 200)
    private String title;

    public AgendaItem(UUID id, int position, String title) {
        this.id = id;
        this.position = position;
        this.title = title;
    }
}
