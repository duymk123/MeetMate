"""Mốc đổi trạng thái để kiểm thời điểm thu cả khi Kafka tới đảo thứ tự hoặc máy nối lại."""
from alembic import op
import sqlalchemy as sa

revision = "0002_audio_boundaries"
down_revision = "0001_init"
branch_labels = None
depends_on = None


def upgrade():
    # Không có FK: meeting.paused và meeting.resumed có thể tới trước meeting.started.
    op.create_table("audio_state_boundaries",
                    sa.Column("meeting_id", sa.CHAR(36), primary_key=True),
                    sa.Column("meeting_version", sa.BigInteger(), primary_key=True),
                    sa.Column("offset_ms", sa.BigInteger(), nullable=False),
                    sa.Column("state", sa.String(10), nullable=False))


def downgrade():
    op.drop_table("audio_state_boundaries")
