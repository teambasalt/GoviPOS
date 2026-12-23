import os
from pathlib import Path

import pytest
from dotenv import load_dotenv
from fastapi.testclient import TestClient
from sqlalchemy import create_engine, text
from sqlalchemy.orm import sessionmaker

from app.database import Base, get_db
from app.main import app
from app.models import Category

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
    """Recreate tables and seed default categories before each test."""
    Base.metadata.drop_all(bind=test_engine)
    Base.metadata.create_all(bind=test_engine)
    with TestingSessionLocal() as db:
        db.add_all(
            [
                Category(name="Fertilizer"),
                Category(name="Seed"),
                Category(name="Pesticide"),
                Category(name="Agrochemical"),
            ]
        )
        db.commit()
    yield
    with test_engine.begin() as conn:
        conn.execute(text("TRUNCATE TABLE products, categories RESTART IDENTITY CASCADE"))


def override_get_db():
    db = TestingSessionLocal()
    try:
        yield db
    finally:
        db.close()


app.dependency_overrides[get_db] = override_get_db
client = TestClient(app)


def test_list_categories():
    response = client.get("/categories")
    assert response.status_code == 200
    names = [c["name"] for c in response.json()]
    assert names == ["Fertilizer", "Seed", "Pesticide", "Agrochemical"]


def test_create_product_success():
    payload = {
        "name": "  Urea 46% Nitrogen  ",
        "category_id": 1,
        "unit": "kg",
        "min_quantity": "20.00",
        "max_quantity": "500.00",
        "cost_price": "3600.00",
        "sale_price": "4250.00",
    }
    response = client.post("/products", json=payload)
    assert response.status_code == 201
    data = response.json()
    assert data["id"] == 1
    assert data["name"] == "Urea 46% Nitrogen"
    assert data["category_id"] == 1
    assert data["unit"] == "kg"
    assert data["status"] == "active"
    assert "created_at" in data


def test_create_product_sale_lower_than_cost_allowed():
    payload = {
        "name": "Promo Herbicide 500ml",
        "category_id": 4,
        "unit": "litre",
        "min_quantity": "5",
        "max_quantity": "50",
        "cost_price": "1200.00",
        "sale_price": "1000.00",
    }
    response = client.post("/products", json=payload)
    assert response.status_code == 201


def test_create_product_duplicate_name_case_insensitive_returns_409():
    payload = {
        "name": "Paddy Seed BG-300",
        "category_id": 2,
        "unit": "packet",
        "min_quantity": "10",
        "max_quantity": "100",
        "cost_price": "500.00",
        "sale_price": "650.00",
    }
    assert client.post("/products", json=payload).status_code == 201

    payload["name"] = "paddy seed bg-300"
    dup = client.post("/products", json=payload)
    assert dup.status_code == 409
    assert "already exists" in dup.json()["detail"].lower()


@pytest.mark.parametrize(
    "overrides",
    [
        {"name": "   "},
        {"unit": "box"},
        {"min_quantity": "-1"},
        {"min_quantity": "50", "max_quantity": "50"},
        {"min_quantity": "50", "max_quantity": "20"},
        {"cost_price": "0"},
        {"sale_price": "-10"},
        {"category_id": 999},
    ],
)
def test_create_product_invalid_inputs_return_422(overrides):
    payload = {
        "name": "Valid Item",
        "category_id": 1,
        "unit": "kg",
        "min_quantity": "10",
        "max_quantity": "100",
        "cost_price": "100.00",
        "sale_price": "150.00",
    }
    payload.update(overrides)
    response = client.post("/products", json=payload)
    assert response.status_code == 422
