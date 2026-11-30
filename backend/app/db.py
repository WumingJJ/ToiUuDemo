import os

from sqlalchemy import create_engine

DATABASE_URL = os.getenv("DATABASE_URL", "postgresql+psycopg://demo:demo@127.0.0.1:55432/toiuu_demo")

# Engine dung chung cho cac API demo (Lazy, Pagination, Nen anh, Chi muc).
# Muc Connection pooling dung engine rieng trong app/routers/pool.py de dem su kien doc lap.
engine = create_engine(DATABASE_URL, pool_size=10, max_overflow=10, pool_pre_ping=True, pool_recycle=300)
