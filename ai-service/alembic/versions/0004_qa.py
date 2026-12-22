"""Nạp prompt hỏi đáp cố định theo UC-SUM-07."""
import json
from pathlib import Path

import sqlalchemy as sa
from alembic import op

revision = "0004_qa"
down_revision = "0003_summary"
ROOT = Path(__file__).resolve().parents[1] / "templates"


def upgrade():
    prompts = {name: (ROOT / f"qa-v1.{name}.txt").read_text(encoding="utf8") for name in ("system", "user")}
    op.get_bind().execute(sa.text("""
        INSERT INTO prompt_templates (prompt_version,kind,content,output_schema,created_at)
        VALUES ('qa-v1','QA',:content,:schema,UTC_TIMESTAMP(6))
        ON DUPLICATE KEY UPDATE prompt_version=prompt_version"""),
        dict(content=json.dumps(prompts, ensure_ascii=False),
             schema=(ROOT / "qa-output.schema.json").read_text(encoding="utf8")))


def downgrade():
    # Giữ nguyên phiên bản prompt khi hạ cấp, như 0003_summary.
    pass
