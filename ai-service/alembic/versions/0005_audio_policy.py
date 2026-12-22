"""C13. Phân biệt hạn đã chốt lúc bắt đầu họp với bản ghi cũ hoặc nhập file."""
from alembic import op

revision = "0005_audio_policy"
down_revision = "0004_qa"


def upgrade():
    op.execute("""ALTER TABLE meeting_contexts ADD COLUMN audio_retention_days INT NULL,
        ADD CONSTRAINT chk_context_audio_days CHECK (audio_retention_days BETWEEN 0 AND 30)""")


def downgrade():
    op.execute("""ALTER TABLE meeting_contexts DROP CHECK chk_context_audio_days,
        DROP COLUMN audio_retention_days""")
