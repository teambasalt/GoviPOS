# GoviPOS Database Connectivity & Product Schema Review

## 1. Architecture Overview

GoviPOS follows an **offline-first hybrid cloud architecture** for the **Register New Inventory Item (`Add new item`)** screen:

1. **Local Persistence (SQLite / SQLCipher)**:
   - Managed by `InventoryDatabaseManager` (`src/main/java/com/govipos/inventory/db/InventoryDatabaseManager.java`).
   - Uses the existing `org.xerial:sqlite-jdbc` driver declared in `pom.xml`.
   - When the Inventory Officer clicks **"Add item"**, the product and initial GRN batch are immediately validated and stored locally in `govipos_inventory.db` (`inventory_items` and `inventory_batches` tables) with `sync_status = 'PENDING'`.
2. **Cloud Database Synchronization (PostgreSQL + FastAPI / REST)**:
   - Managed by `InventoryCloudSyncService` (`src/main/java/com/govipos/inventory/db/InventoryCloudSyncService.java`).
   - Immediately after saving locally, `InventoryDashboardService#registerNewItem` asynchronously pushes the new item to the cloud PostgreSQL database:
     - **FastAPI / PostgREST HTTPS Endpoint**: Sends an asynchronous `POST /products` JSON request using Java's built-in `java.net.http.HttpClient` with Bearer / API key authentication.
     - **Direct PostgreSQL JDBC Fallback**: If a PostgreSQL JDBC driver and credentials are provided at runtime, executes an `INSERT INTO products ... ON CONFLICT (product_id) DO UPDATE` directly against the PostgreSQL cloud instance.
   - Once the cloud confirmation returns (`HTTP 2xx` or JDBC commit), the local SQLite record's `sync_status` is updated to `'SYNCED'`.

---

## 2. PostgreSQL Product Database Schema

The PostgreSQL schema is located at `src/main/resources/db/postgres_product_schema.sql`.

### `products` Table
Stores every product registered through the **Register New Inventory Item** screen:

| Column | PostgreSQL Type | Constraints | Description |
| :--- | :--- | :--- | :--- |
| `product_id` | `VARCHAR(64)` | `PRIMARY KEY` | Unique product identifier (e.g., `PRD-8F4A2C10`) |
| `sku` | `VARCHAR(64)` | `NOT NULL UNIQUE` | Auto-generated category SKU (e.g., `SKU-FRT-8F4A2C10`) |
| `item_name` | `VARCHAR(255)` | `NOT NULL` | Full product name (e.g., `Bio-Chelated Micronutrient Zinc 20% WP`) |
| `category` | `VARCHAR(128)` | `NOT NULL CHECK (...)` | One of the 4 primary agro-retail categories |
| `unit_label` | `VARCHAR(32)` | `NOT NULL DEFAULT 'Units'` | Unit of measure (`Units`) |
| `max_quantity` | `INTEGER` | `NOT NULL CHECK (>= 0)` | Maximum stock threshold |
| `min_quantity` | `INTEGER` | `NOT NULL CHECK (>= 0)` | Minimum buffer / reorder alert threshold |
| `current_grn_qty`| `INTEGER` | `NOT NULL CHECK (>= 0)` | Initial GRN intake quantity |
| `unit_cost` | `NUMERIC(12, 2)` | `NOT NULL CHECK (>= 0.00)` | Supplier invoiced unit cost in LKR (Rs.) |
| `unit_sale_price`| `NUMERIC(12, 2)` | `NOT NULL CHECK (>= 0.00)` | Retail counter unit sale price in LKR (Rs.) |
| `branch_code` | `VARCHAR(64)` | `NOT NULL DEFAULT 'Piliyandala #01'` | Branch identifier |
| `created_by` | `VARCHAR(128)` | Nullable | Officer who registered the item |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT CURRENT_TIMESTAMP` | Registration timestamp |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT CURRENT_TIMESTAMP` | Last update timestamp |

### Allowed Primary Categories
- `Fertilizer & Soil Nutrients`
- `Crop Protection / Agrochemicals`
- `Certified Seeds & Grains`
- `Organic Amendments`

---

## 3. Credentials & `.gitignore` Security

All database credentials and API tokens are excluded from version control in `.gitignore`:
- `db.properties` (git-ignored local properties file loaded by `CloudDatabaseConfig`)
- `.env` and `.env.*` (git-ignored environment files)
- `*.db` (git-ignored local SQLite database files)

A safe template file `.env.example` is tracked in the repository for reference.

### Configuring Credentials
Edit `db.properties` (or create `.env` from `.env.example`) in the `GoviPOS` root directory:

```properties
govipos.cloud.api.url=http://localhost:8000/api/v1
govipos.cloud.api.key=your_cloud_api_token
govipos.postgres.url=jdbc:postgresql://your-cloud-host:5432/govipos_cloud
govipos.postgres.user=govipos_admin
govipos.postgres.password=your_secure_password
govipos.cloud.timeout.seconds=5
```

`CloudDatabaseConfig.loadDefault()` resolves values in the following priority order:
1. `db.properties` file in the working directory
2. `.env` file in the working directory
3. Operating System environment variables (`GOVIPOS_CLOUD_API_URL`, `GOVIPOS_CLOUD_API_KEY`, `GOVIPOS_POSTGRES_URL`, `GOVIPOS_POSTGRES_USER`, `GOVIPOS_POSTGRES_PASSWORD`)

---

## 4. JSON Payload Contract (`POST /api/v1/products`)

When clicking **"Add item"**, `InventoryCloudSyncService` sends the following JSON payload to the cloud API:

```json
{
  "product_id": "PRD-A1B2C3D4",
  "sku": "SKU-FRT-A1B2C3D4",
  "item_name": "Bio-Chelated Micronutrient Zinc 20% WP",
  "category": "Fertilizer & Soil Nutrients",
  "unit_label": "Units",
  "max_quantity": 500,
  "min_quantity": 20,
  "current_grn_qty": 60,
  "unit_cost": 3600.00,
  "unit_sale_price": 4250.00,
  "branch_code": "Piliyandala #01",
  "created_at": "2026-11-29T13:20:00Z"
}
```

---

## 5. Verification & Testing

Run the automated unit test suite via Maven to verify SQLite persistence, PostgreSQL schema validation, credential loading, and cloud synchronization:

```bash
mvn test
```
