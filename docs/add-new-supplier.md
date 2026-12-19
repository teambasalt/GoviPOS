# Add New Agricultural Supplier — Screen & API Documentation

## 1. Overview
The **Add New Agricultural Supplier** screen allows the Inventory Manager to register new agro-retail suppliers into GoviPOS. It uses a strict **3-field form** backed by a Python **FastAPI + PostgreSQL** API.

---

## 2. Screen Layout (JavaFX)
- **FXML:** `src/main/resources/com/govipos/inventory/supplier/AddNewSupplierView.fxml`
- **Controller:** `src/main/java/com/govipos/inventory/presentation/AddNewSupplierController.java`
- **Styles:** `src/main/resources/Styles/inventory.css` (using color tokens from `Styles/theme.css` and `sans-serif` font family)
- **Navigation:** Accessed from the Inventory Dashboard **"Add new supplier"** button (`InventoryAction.ADD_NEW_SUPPLIER`). Top bar provides **← Back to Inventory Hub**.

### Form Fields (Strict 3-Field Scope)
| # | Label | Placeholder | Validation Rules |
|---|-------|-------------|------------------|
| 1 | **Supplier Name \*** | `e.g., enter name` | Required, trimmed, max 150 chars |
| 2 | **Supplier Address \*** | `e.g., enter address` | Required, trimmed, max 255 chars |
| 3 | **Contact Number \*** | `+xx xx xx xxxxx` | Required, digits/spaces/optional leading `+`, Sri Lankan format `0XXXXXXXXX` or `+94XXXXXXXXX` after removing spaces |

### Actions
- **Cancel & Return:** Clears all inputs/errors/toasts and returns to the Inventory Dashboard.
- **Add Supplier:** Runs inline validation, highlights invalid fields with red borders and error messages, sends `POST /suppliers`, shows a success toast with the created supplier payload (`{ supplierName, supplierAddress, contactNumber }`), and invokes the optional `Consumer<Supplier>` callback.

---

## 3. Clean Architecture Mapping (Java)
| Layer | File | Responsibility |
|-------|------|----------------|
| **Domain** | `inventory/domain/model/Supplier.java` | Immutable record (`id`, `supplierName`, `supplierAddress`, `contactNumber`) |
| **Domain Port** | `inventory/domain/port/SupplierApiPort.java` | API contract (`createSupplier`) |
| **Application** | `inventory/application/service/AddSupplierService.java` | Field trimming, validation rules, orchestrates API call |
| **Infrastructure** | `inventory/infrastructure/api/SupplierApiClient.java` | `HttpClient` calling `POST /suppliers` (`GOVIPOS_API_URL`, default `http://localhost:8000`) |
| **Presentation** | `inventory/presentation/AddNewSupplierController.java` | JavaFX UI bindings, inline errors, async submit & toast |

---

## 4. Backend API (FastAPI)
- **Location:** `backend/app/` (`database.py`, `models.py`, `schemas.py`, `routes.py`, `main.py`)
- **Endpoint:** `POST /suppliers`
- **Request Body:**
```json
{
  "name": "Harischandra Agri Inputs",
  "address": "No. 74/2, Dambulla, Sri Lanka",
  "contact_number": "077 412 8900"
}
```
- **Responses:**
  - `201 Created`: Returns `{ id, name, address, contact_number, is_active, created_at }` (`contact_number` stored as string with spaces removed, preserving leading `0` or `+94`).
  - `409 Conflict`: Duplicate supplier name (case-insensitive check via `lower(name)`).
  - `422 Unprocessable Entity`: Missing/empty field, over-length value, or invalid Sri Lankan contact number.

---

## 5. Database Schema (PostgreSQL + Alembic)
Table: `suppliers` (created by migration `backend/alembic/versions/0001_create_suppliers_table.py`)

| Column | Type | Constraints |
|--------|------|-------------|
| `id` | `INTEGER` | Primary Key, Auto-increment |
| `name` | `VARCHAR(150)` | NOT NULL, unique case-insensitive index `ix_suppliers_name_lower` |
| `address` | `VARCHAR(255)` | NOT NULL |
| `contact_number` | `VARCHAR(15)` | NOT NULL (string preserves leading `0`) |
| `is_active` | `BOOLEAN` | NOT NULL, DEFAULT `true` |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` |

---

## 6. Running Backend & Tests
```bash
cd backend
python -m venv .venv
.venv\Scripts\activate      # Windows PowerShell
pip install -r requirements.txt
alembic upgrade head
uvicorn app.main:app --reload
```
Run tests (uses `TEST_DATABASE_URL` from `.env`):
```bash
pytest
```
