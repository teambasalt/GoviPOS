# GoviPOS
GoviPOS is an Agricultural based POS system that enables multi branch management, product based expiry tracking and numerous tasks convenient while obeying an offline first architecture.

## Backend Setup (FastAPI + PostgreSQL)

1. Copy `.env.example` to `backend/.env` and set your local PostgreSQL credentials:
   ```env
   DATABASE_URL=postgresql+psycopg://postgres:your_postgres_password@localhost:5432/govipos_dev
   TEST_DATABASE_URL=postgresql+psycopg://postgres:your_postgres_password@localhost:5432/govipos_test
   GOVIPOS_API_URL=http://localhost:8000
   ```
   *(Never commit `.env` — it is ignored by `.gitignore`.)*

2. Create the databases (`govipos_dev` and `govipos_test`) in PostgreSQL.

3. Create a virtual environment and install dependencies:
   ```bash
   cd backend
   python -m venv .venv
   # Windows PowerShell:
   .venv\Scripts\activate
   # Linux/macOS:
   # source .venv/bin/activate
   pip install -r requirements.txt
   ```

4. Run database migrations:
   ```bash
   alembic upgrade head
   ```

5. Start the FastAPI server:
   ```bash
   uvicorn app.main:app --reload
   ```

6. Run backend tests (uses `TEST_DATABASE_URL`, not the development database):
   ```bash
   pytest
   ```

## Frontend Tests (JavaFX / Maven)
From the repository root:
```bash
mvn test
```

See [docs/add-new-supplier.md](docs/add-new-supplier.md) for full documentation on the **Add New Agricultural Supplier** screen and `POST /suppliers` API.
