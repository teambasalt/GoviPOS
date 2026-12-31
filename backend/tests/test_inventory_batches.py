import os
from datetime import date, timedelta
from decimal import Decimal
from pathlib import Path

import pytest
from dotenv import load_dotenv
from fastapi.testclient import TestClient
from sqlalchemy import create_engine
from sqlalchemy.orm import sessionmaker

from app.config import CURRENT_BRANCH_ID, EXPIRING_SOON_DAYS
from app.database import Base, get_db
from app.inventory_batches_routes import get_store_today
from app.main import app
from app.models import Batch, Category, Grn, Product, Supplier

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
    Base.metadata.drop_all(bind=test_engine)
    Base.metadata.create_all(bind=test_engine)
    today = get_store_today()

    with TestingSessionLocal() as db:
        cat_fert = Category(name="Fertilizers")
        cat_seed = Category(name="Seeds")
        sup = Supplier(
            name="Test Agro Supplier",
            address="Colombo",
            contact_number="0112223344",
        )
        db.add_all([cat_fert, cat_seed, sup])
        db.flush()

        p_urea = Product(
            name="Urea 50kg",
            category_id=cat_fert.id,
            unit="kg",
            min_quantity=Decimal("10.00"),
            max_quantity=Decimal("100.00"),
            cost_price=Decimal("1200.00"),
            sale_price=Decimal("1500.00"),
        )
        p_seed = Product(
            name="Paddy Seed 5kg",
            category_id=cat_seed.id,
            unit="packet",
            min_quantity=Decimal("20.00"),
            max_quantity=Decimal("200.00"),
            cost_price=Decimal("500.00"),
            sale_price=Decimal("700.00"),
        )
        db.add_all([p_urea, p_seed])
        db.flush()

        grn = Grn(
            grn_no="GRN-B01-000001",
            branch_id=CURRENT_BRANCH_ID,
            supplier_id=sup.id,
            invoice_no="INV-100",
            received_date=today - timedelta(days=10),
        )
        db.add(grn)
        db.flush()

        db.add_all([
            # 1. Equal to min_quantity (NOT low), expires in 10 days (soon)
            Batch(
                grn_id=grn.id,
                branch_id=CURRENT_BRANCH_ID,
                product_id=p_urea.id,
                batch_no="B-EQUAL-MIN",
                mfg_date=today - timedelta(days=30),
                expiry_date=today + timedelta(days=10),
                qty_received=Decimal("20.00"),
                qty_remaining=Decimal("10.00"),
                cost_price=Decimal("1200.00"),
                sale_price=Decimal("1500.00"),
            ),
            # 2. Below min_quantity (low), expired yesterday
            Batch(
                grn_id=grn.id,
                branch_id=CURRENT_BRANCH_ID,
                product_id=p_seed.id,
                batch_no="B-LOW-EXPIRED",
                mfg_date=today - timedelta(days=60),
                expiry_date=today - timedelta(days=1),
                qty_received=Decimal("30.00"),
                qty_remaining=Decimal("5.00"),
                cost_price=Decimal("500.00"),
                sale_price=Decimal("700.00"),
            ),
            # 3. Healthy, no expiry
            Batch(
                grn_id=grn.id,
                branch_id=CURRENT_BRANCH_ID,
                product_id=p_urea.id,
                batch_no="B-NO-EXPIRY",
                mfg_date=None,
                expiry_date=None,
                qty_received=Decimal("50.00"),
                qty_remaining=Decimal("50.00"),
                cost_price=Decimal("1200.00"),
                sale_price=Decimal("1550.00"),
            ),
            # 4. Zero remaining -> MUST NOT appear in counts or list
            Batch(
                grn_id=grn.id,
                branch_id=CURRENT_BRANCH_ID,
                product_id=p_seed.id,
                batch_no="B-ZERO-EMPTY",
                mfg_date=today - timedelta(days=90),
                expiry_date=today - timedelta(days=5),
                qty_received=Decimal("10.00"),
                qty_remaining=Decimal("0.00"),
                cost_price=Decimal("500.00"),
                sale_price=Decimal("700.00"),
            ),
        ])
        db.commit()

    yield


@pytest.fixture()
def client():
    def _override():
        db = TestingSessionLocal()
        try:
            yield db
        finally:
            db.close()

    previous = app.dependency_overrides.get(get_db)
    app.dependency_overrides[get_db] = _override
    try:
        with TestClient(app) as test_client:
            yield test_client
    finally:
        if previous is not None:
            app.dependency_overrides[get_db] = previous
        else:
            app.dependency_overrides.pop(get_db, None)


def test_summary_excludes_zero_qty_and_treats_equal_min_as_not_low(client: TestClient):
    res = client.get("/inventory/batches/summary")
    assert res.status_code == 200
    assert res.json() == {
        "total_batches": 3,
        "low_stock_batches": 1,
        "expired_batches": 1,
    }


def test_list_batches_search_filter_and_pagination(client: TestClient):
    # Default list returns 3 active batches ordered by expiry_date ASC NULLS LAST
    res = client.get("/inventory/batches?page=1&page_size=2")
    assert res.status_code == 200
    body = res.json()
    assert body["total"] == 3
    assert len(body["items"]) == 2
    assert body["items"][0]["batch_no"] == "B-LOW-EXPIRED"
    assert body["items"][1]["batch_no"] == "B-EQUAL-MIN"
    assert body["items"][1]["is_low_stock"] is False

    # Page 2 returns B-NO-EXPIRY
    res_p2 = client.get("/inventory/batches?page=2&page_size=2")
    assert res_p2.status_code == 200
    assert [i["batch_no"] for i in res_p2.json()["items"]] == ["B-NO-EXPIRY"]

    # Search by partial batch_no (case-insensitive)
    res_search = client.get("/inventory/batches?search=equal")
    assert res_search.status_code == 200
    assert res_search.json()["total"] == 1
    assert res_search.json()["items"][0]["batch_no"] == "B-EQUAL-MIN"

    # Filter by stock=expiring_soon
    res_soon = client.get(f"/inventory/batches?stock=expiring_soon")
    assert res_soon.status_code == 200
    assert [i["batch_no"] for i in res_soon.json()["items"]] == ["B-EQUAL-MIN"]

    # Filter by stock=expired
    res_exp = client.get("/inventory/batches?stock=expired")
    assert res_exp.status_code == 200
    assert [i["batch_no"] for i in res_exp.json()["items"]] == ["B-LOW-EXPIRED"]

    # Filter by stock=low_stock
    res_low = client.get("/inventory/batches?stock=low_stock")
    assert res_low.status_code == 200
    assert [i["batch_no"] for i in res_low.json()["items"]] == ["B-LOW-EXPIRED"]


def test_patch_batch_updates_allowed_fields_and_validates(client: TestClient):
    list_res = client.get("/inventory/batches?search=B-EQUAL-MIN")
    batch_id = list_res.json()["items"][0]["id"]
    today = get_store_today()

    # Invalid: expiry_date <= mfg_date
    bad_dates = client.patch(
        f"/inventory/batches/{batch_id}",
        json={
            "batch_no": "B-EQUAL-MIN",
            "mfg_date": today.isoformat(),
            "expiry_date": (today - timedelta(days=1)).isoformat(),
            "sale_price": "1500.00",
        },
    )
    assert bad_dates.status_code == 422

    # Invalid: negative sale_price
    bad_price = client.patch(
        f"/inventory/batches/{batch_id}",
        json={
            "batch_no": "B-EQUAL-MIN",
            "mfg_date": None,
            "expiry_date": None,
            "sale_price": "-10.00",
        },
    )
    assert bad_price.status_code == 422

    # Valid update
    new_exp = today + timedelta(days=EXPIRING_SOON_DAYS + 60)
    ok = client.patch(
        f"/inventory/batches/{batch_id}",
        json={
            "batch_no": "B-UPDATED-01",
            "mfg_date": (today - timedelta(days=5)).isoformat(),
            "expiry_date": new_exp.isoformat(),
            "sale_price": "1650.00",
        },
    )
    assert ok.status_code == 200
    updated = ok.json()
    assert updated["batch_no"] == "B-UPDATED-01"
    assert updated["sale_price"] == "1650.00"
    assert updated["qty_remaining"] == "10.00"
