"""Giữ đầu vào khi worker khởi động lại và cố định prompt v1."""
import json
from pathlib import Path

import sqlalchemy as sa
from alembic import op

revision = "0003_summary"
down_revision = "0002_audio_boundaries"
ROOT = Path(__file__).resolve().parents[1] / "templates"


def upgrade():
    for name in ("participants", "bookmarks"):
        op.add_column("meeting_contexts", sa.Column(name, sa.JSON))
    for kind in ("summary", "extraction"):
        version = kind + "-v1"
        prompts = {f.name[len(version)+1:-4]: f.read_text(encoding="utf8")
                   for f in ROOT.glob(version + ".*.txt")}
        if kind == "summary":
            prompts["partialSchema"] = json.loads((ROOT / "summary-partial.schema.json").read_text(encoding="utf8"))
        op.get_bind().execute(sa.text("""
            INSERT INTO prompt_templates (prompt_version,kind,content,output_schema,created_at)
            VALUES (:v,:kind,:prompts,:schema,UTC_TIMESTAMP(6))
            ON DUPLICATE KEY UPDATE prompt_version=prompt_version"""),
            dict(v=version, kind=kind.upper(), prompts=json.dumps(prompts, ensure_ascii=False),
                 schema=(ROOT / (kind + "-output.schema.json")).read_text(encoding="utf8")))


def downgrade():
    # Giữ prompt mà ai_results có thể đang tham chiếu.
    for name in ("participants", "bookmarks"):
        op.drop_column("meeting_contexts", name)
