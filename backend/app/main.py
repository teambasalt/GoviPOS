from fastapi import Depends, FastAPI, HTTPException, status
from sqlalchemy import text
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Session

from app.routes import (
    categories_router,
    grns_router,
    products_router,
    router as suppliers_router,
)

# Create the FastAPI application
app = FastAPI(
    title="GoviPOS API",
    description="Unified Backend REST API for GoviPOS (Agro-Retail POS System)",
    version="0.1.0",
)

app.include_router(suppliers_router)
app.include_router(categories_router)
app.include_router(products_router)
app.include_router(grns_router)

# Health check endpoint for the backend and database
@app.get(
    "/health",
    response_model=HealthResponse,
    tags=["System"],
    summary="Verify API server and PostgreSQL database connectivity",
)
def health_check(db: Session = Depends(get_db)) -> HealthResponse:
    """Verify that the FastAPI server is running and PostgreSQL is reachable."""
    try:
        db.execute(text("SELECT 1"))
    except SQLAlchemyError as exc:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,  # Return a 503 error if the database connection fails
            detail="Database connection unavailable.",
        ) from exc

@app.get("/health", tags=["System"])
def health_check():
    return {"status": "ok"}

