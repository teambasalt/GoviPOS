from fastapi import FastAPI

from app.routes import (
    categories_router,
    grns_router,
    products_router,
    router as suppliers_router,
)

app = FastAPI(
    title="GoviPOS API",
    description="Backend API for GoviPOS Inventory Manager (Agro-Retail POS System)",
    version="0.1.0",
)

app.include_router(suppliers_router)
app.include_router(categories_router)
app.include_router(products_router)
app.include_router(grns_router)


@app.get("/health", tags=["System"])
def health_check():
    return {"status": "ok"}


if __name__ == "__main__":
    import uvicorn

    uvicorn.run("app.main:app", host="127.0.0.1", port=8000, reload=True)
