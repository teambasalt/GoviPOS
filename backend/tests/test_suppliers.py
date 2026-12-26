import os
from pathlib import Path

import pytest
from dotenv import load_dotenv
from fastapi.testclient import TestClient
from sqlalchemy import create_engine, text
from sqlalchemy.orm import sessionmaker

from app.database import Base, get_db
from app.main import app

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
    """Recreate tables cleanly in the test database before each test."""
    Base.metadata.drop_all(bind=test_engine)
    Base.metadata.create_all(bind=test_engine)
    yield
    with test_engine.begin() as conn:
        conn.execute(text("TRUNCATE TABLE suppliers RESTART IDENTITY CASCADE"))


def override_get_db():
    db = TestingSessionLocal()
    try:
        yield db
    finally:
        db.close()


app.dependency_overrides[get_db] = override_get_db
client = TestClient(app)


def test_create_supplier_success():
    payload = {
        "name": "  Harischandra Agri Inputs  ",
        "address": "  No. 74/2, Dambulla, Sri Lanka  ",
        "contact_number": "077 412 8900",
    }
    response = client.post("/suppliers", json=payload)

    assert response.status_code == 201
    data = response.json()
    assert data["id"] == 1
    assert data["name"] == "Harischandra Agri Inputs"
    assert data["address"] == "No. 74/2, Dambulla, Sri Lanka"
    assert data["contact_number"] == "0774128900"
    assert data["is_active"] is True
    assert "created_at" in data


def test_create_supplier_success_with_plus94():
    payload = {
        "name": "BioTech Lanka Ltd",
        "address": "Colombo 07, Sri Lanka",
        "contact_number": "+94 77 412 8900",
    }
    response = client.post("/suppliers", json=payload)

    assert response.status_code == 201
    assert response.json()["contact_number"] == "+94774128900"


@pytest.mark.parametrize("field", ["name", "address", "contact_number"])
def test_create_supplier_empty_field_returns_422(field):
    payload = {
        "name": "Green Valley Agro",
        "address": "Kandy Road, Peradeniya",
        "contact_number": "0712345678",
    }
    payload[field] = "   "

    response = client.post("/suppliers", json=payload)
    assert response.status_code == 422


@pytest.mark.parametrize(
    "bad_phone",
    [
        "12345",
        "07712345",
        "077123456789",
        "+14155550199",
        "abc0771234567",
        "+947712345",
    ],
)
def test_create_supplier_bad_contact_number_returns_422(bad_phone):
    payload = {
        "name": "Green Valley Agro",
        "address": "Kandy Road, Peradeniya",
        "contact_number": bad_phone,
    }
    response = client.post("/suppliers", json=payload)
    assert response.status_code == 422


def test_create_supplier_duplicate_name_case_insensitive_returns_409():
    payload = {
        "name": "Harischandra Agri Inputs",
        "address": "Dambulla, Sri Lanka",
        "contact_number": "0774128900",
    }
    first = client.post("/suppliers", json=payload)
    assert first.status_code == 201

    duplicate = client.post(
        "/suppliers",
        json={
            "name": "harischandra agri inputs",
            "address": "Kurunegala, Sri Lanka",
            "contact_number": "+94711112222",
        },
    )
    assert duplicate.status_code == 409
    assert "already exists" in duplicate.json()["detail"].lower()
