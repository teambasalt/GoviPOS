import os
from datetime import date, timedelta
from decimal import Decimal
from pathlib import Path

import pytest
from dotenv import load_dotenv
from fastapi.testclient import TestClient
from sqlalchemy import create_engine, func, select, text
from sqlalchemy.orm import sessionmaker

from app.database import Base, get_db
from app.main import app
from app.models import Batch, Category, Grn, Product, StockMovement, Supplier

_BACKEND_DIR = Path(__file__).resolve().parent.parent
load_dotenv(_BACKEND_DIR / ".env")
load_dotenv(_BACKEND_DIR.parent / ".env")

TEST_DATABASE_URL = os.getenv("TEST_DATABASE_URL")
if not TEST_DATABASE_URL:
    raise RuntimeError("TEST_DATABASE_URL must be set in .env before running tests.")

test_engine = create_engine(TEST_DATABASE_URL, pool_pre_ping=True)
TestingSessionLocal = sessionmaker(autocommit=False, autoflush=False, bind=test_engine)


@pytest.fixture(autouse=True)
def reset_test_database():
    """Recreate tables and seed baseline supplier, category, and product data."""
    Base.metadata.drop_all(bind=test_engine)
    Base.metadata.create_all(bind=test_engine)
    with TestingSessionLocal() as db:
        cat = Category(name="Fertilizer")
        sup = Supplier(
            name="Ceylon Agro Chemicals Ltd",
            address="Colombo 03",
            contact_number="0112345678",
        )
        db.add_all([cat, sup])
        db.flush()

        prod = Product(
            name="Urea 46% Nitrogen",
            category_id=cat.id,
            unit="kg",
            min_quantity=Decimal("20.00"),
            max_quantity=Decimal("500.00"),
            cost_price=Decimal("3600.00"),
            sale_price=Decimal("4250.00"),
            status="active",
        )
        db.add(prod)
        db.commit()
    yield
    with test_engine.begin() as conn:
        conn.execute(
            text(
                "TRUNCATE TABLE stock_movement, batches, grn, products, categories, suppliers "
                "RESTART IDENTITY CASCADE"
            )
        )


def override_get_db():
    db = TestingSessionLocal()
    try:
        yield db
    finally:
        db.close()


app.dependency_overrides[get_db] = override_get_db
client = TestClient(app)


def test_create_grn_success_inserts_grn_batches_and_stock_movements():
    payload = {
        "supplier_id": 1,
        "invoice_no": "INV-2026-001",
        "received_date": date.today().isoformat(),
        "items": [
            {
                "product_id": 1,
                "batch_no": "LOT-2026-01",
                "mfg_date": (date.today() - timedelta(days=30)).isoformat(),
                "expiry_date": (date.today() + timedelta(days=365)).isoformat(),
                "qty_received": "40.00",
                "cost_price": "3500.00",
                "sale_price": "4250.00",
            }
        ],
    }
    response = client.post("/grns", json=payload)
    assert response.status_code == 201
    data = response.json()
    assert data["grn_no"] == "GRN-B01-000001"
    assert len(data["batches"]) == 1
    assert data["batches"][0]["qty_received"] == "40.00"
    assert data["batches"][0]["qty_remaining"] == "40.00"

    # Verify products table prices were NOT overwritten
    with TestingSessionLocal() as db:
        product = db.get(Product, 1)
        assert product.cost_price == Decimal("3600.00")
        assert product.sale_price == Decimal("4250.00")
        movements = list(db.scalars(select(StockMovement)))
        assert len(movements) == 1
        assert movements[0].type == "GRN"
        assert movements[0].quantity == Decimal("40.00")


def test_create_grn_duplicate_invoice_returns_409():
    payload = {
        "supplier_id": 1,
        "invoice_no": "INV-DUP-100",
        "received_date": date.today().isoformat(),
        "items": [
            {
                "product_id": 1,
                "batch_no": "LOT-A",
                "qty_received": "10",
                "cost_price": "3600.00",
                "sale_price": "4250.00",
            }
        ],
    }
    assert client.post("/grns", json=payload).status_code == 201

    dup = client.post("/grns", json=payload)
    assert dup.status_code == 409
    assert "already been recorded" in dup.json()["detail"].lower()


def test_create_grn_expired_item_returns_422():
    payload = {
        "supplier_id": 1,
        "invoice_no": "INV-EXP-01",
        "received_date": date.today().isoformat(),
        "items": [
            {
                "product_id": 1,
                "batch_no": "LOT-OLD",
                "expiry_date": (date.today() - timedelta(days=1)).isoformat(),
                "qty_received": "10",
                "cost_price": "3600.00",
                "sale_price": "4250.00",
            }
        ],
    }
    response = client.post("/grns", json=payload)
    assert response.status_code == 422


def test_create_grn_empty_items_returns_422():
    payload = {
        "supplier_id": 1,
        "invoice_no": "INV-EMPTY-01",
        "received_date": date.today().isoformat(),
        "items": [],
    }
    response = client.post("/grns", json=payload)
    assert response.status_code == 422


def test_create_grn_rollback_on_failed_insert(monkeypatch):
    def fail_on_stock_movement(*args, **kwargs):
        raise RuntimeError("Simulated DB failure")

    # Trigger failure when adding StockMovement after Grn + Batch were flushed
    from app import routes

    orig_stock_movement = routes.StockMovement

    class FailingStockMovement:
        def __init__(self, *args, **kwargs):
            fail_on_stock_movement()

    monkeypatch.setattr(routes, "StockMovement", FailingStockMovement)

    payload = {
        "supplier_id": 1,
        "invoice_no": "INV-ROLLBACK-01",
        "received_date": date.today().isoformat(),
        "items": [
            {
                "product_id": 1,
                "batch_no": "LOT-RB",
                "qty_received": "25",
                "cost_price": "3600.00",
                "sale_price": "4250.00",
            }
        ],
    }
    response = client.post("/grns", json=payload)
    assert response.status_code == 500

    monkeypatch.setattr(routes, "StockMovement", orig_stock_movement)

    with TestingSessionLocal() as db:
        assert db.scalar(select(func.count()).select_from(Grn)) == 0
        assert db.scalar(select(func.count()).select_from(Batch)) == 0
        assert db.scalar(select(func.count()).select_from(StockMovement)) == 0
