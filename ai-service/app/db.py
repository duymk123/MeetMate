"""SQLAlchemy async engine của meetmate_ai. Schema do Alembic tạo (alembic/versions)."""
from collections.abc import AsyncIterator

from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine

from app.config import get_settings

engine = create_async_engine(get_settings().db_url, pool_pre_ping=True, pool_recycle=1800, hide_parameters=True,
                             connect_args={"init_command": "SET time_zone = '+00:00'"})
SessionLocal = async_sessionmaker(engine, expire_on_commit=False)


async def get_session() -> AsyncIterator[AsyncSession]:
    async with SessionLocal() as session:
        yield session
