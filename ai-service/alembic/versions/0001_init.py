"""Schema đầu tiên của meetmate_ai, chạy đúng file alembic/sql/0001_init.sql.

File SQL chép từ docs/database/ai/init.sql. Sửa schema sau này: thêm revision mới, không sửa file đã chạy.

Revision ID: 0001_init
Revises:
Create Date: 2026-12-13
"""
import re
from pathlib import Path

from alembic import op

revision = "0001_init"
down_revision = None
branch_labels = None
depends_on = None

SQL_FILE = Path(__file__).resolve().parent.parent / "sql" / "0001_init.sql"


def statements() -> list[str]:
    """Mỗi câu lệnh kết thúc bằng ';' ở cuối dòng; ';' giữa dòng chỉ nằm trong comment."""
    text = SQL_FILE.read_text(encoding="utf-8")
    parts = re.split(r";[ \t]*$", text, flags=re.MULTILINE)
    result = []
    for part in parts:
        code = "\n".join(line for line in part.splitlines() if not line.lstrip().startswith("--")).strip()
        if code:
            result.append(part.strip())
    return result


def upgrade() -> None:
    for statement in statements():
        op.execute(statement)


def downgrade() -> None:
    tables = re.findall(r"CREATE TABLE (\w+)", SQL_FILE.read_text(encoding="utf-8"))
    for table in reversed(tables):
        op.execute(f"DROP TABLE IF EXISTS {table}")
