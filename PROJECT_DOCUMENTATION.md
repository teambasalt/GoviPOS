# GoviPOS — Project Documentation

> **Living Document**: Update this file whenever new modules, UI screens, business rules, database schemas, or backend integrations are added or modified.

---

## 1. Project Overview

**GoviPOS** is an offline-first agricultural Point-of-Sale (POS) and multi-branch management desktop application built with **Java 26**, **JavaFX 24** (FXML + CSS), **Maven**, and **SQLite** (with hybrid PostgreSQL/FastAPI cloud synchronization support).

### Technology Stack (Team-Agreed)
| Layer | Technology | Version / Notes |
| :--- | :--- | :--- |
| Language | Java | Release `26` (`maven.compiler.release=26`) |
| Desktop UI | JavaFX (`javafx-controls`, `javafx-fxml`) | `24` via `javafx-maven-plugin:0.0.8` |
| Build Tool | Apache Maven | `pom.xml` |
| Local Persistence (JavaFX) | SQLite (`org.xerial:sqlite-jdbc`) | `3.49.1.0` (offline-first) |
| Shared Relational DB (Backend) | PostgreSQL + SQLAlchemy + Alembic + `psycopg[binary]` | Schema managed via `backend/alembic/` migrations |
| Testing | JUnit 5 (`junit-jupiter`) | `5.11.4` |
| Typography | Bundled TTF fonts (`src/main/resources/fonts/`) | `Space Grotesk`, `Manrope`, `Inter` |

---

## 2. Overall Project Structure

GoviPOS follows a modular **Clean / Hexagonal Architecture** organized by business domain under `com.govipos.*`:

```text
GoviPOS/
├── pom.xml                                  # Maven build, Java 26, JavaFX 24, SQLite, JUnit 5
├── README.md                                # High-level project introduction
├── database.md                              # Offline-first SQLite + PostgreSQL cloud sync design
├── PROJECT_DOCUMENTATION.md                 # This living project documentation
├── .env.example                             # Environment variable template (Java + PostgreSQL/Alembic URLs)
├── backend/                                 # [NEW] Modular Shared Backend (PostgreSQL + SQLAlchemy + Alembic)
│   ├── alembic.ini                          # Alembic configuration (loads DB URL from root .env)
│   ├── requirements.txt                     # alembic, sqlalchemy, psycopg[binary], python-dotenv
│   ├── alembic/
│   │   ├── env.py                           # Supports dev (`DATABASE_URL`) and test (`-x db=test`)
│   │   ├── script.py.mako                   # Migration script template
│   │   └── versions/                        # Shared Alembic migration files
│   └── app/
│       ├── core/config.py                   # Root `.env` loader (`DATABASE_URL`, `TEST_DATABASE_URL`)
│       ├── db/
│       │   ├── base.py                      # Shared DeclarativeBase + naming conventions + model registry
│       │   └── session.py                   # SQLAlchemy engine & SessionLocal factory
│       └── models/
│           ├── branch.py                    # Shared `branches` model (`BranchStatus`)
│           └── auth.py                      # Login/RBAC models (`roles`, `permissions`, `role_permissions`, `user_accounts`, `user_roles`, `UserStatus`)
└── src/
    ├── main/
    │   ├── java/com/govipos/
    │   │   ├── login/                       # [NEW] Staff Login Module (Frontend UI Phase)
    │   │   │   ├── domain/model/
    │   │   │   │   ├── StaffRole.java       # Role enum (Admin, Branch Manager, Cashier, Inventory Manager)
    │   │   │   │   └── LoginRequest.java    # Immutable login payload + client-side validation
    │   │   │   ├── application/port/
    │   │   │   │   └── LoginAuthenticator.java # Port decoupling UI from future auth/DB service
    │   │   │   └── presentation/
    │   │   │       ├── LoginApp.java        # Standalone JavaFX entrypoint (IDE + Maven compatible)
    │   │   │       └── LoginController.java # FXML controller (role select, password toggle, validation)
    │   │   ├── cashier/                     # Cashier POS Module (Clean Architecture)
    │   │   │   ├── domain/                  # CartItem, Customer, Product, SaleTransaction, Scheme, Ports
    │   │   │   ├── application/             # TransactionModeService, CashierSessionPort
    │   │   │   ├── infrastructure/          # DatabaseManager, CustomerCreditDao, CloudSyncService
    │   │   │   └── presentation/            # CashierApp, CashierShellController, TxModeController
    │   │   ├── inventory/                   # Inventory Manager Module (Clean Architecture)
    │   │   │   ├── domain/                  # InventoryAction, InventoryBatch, WarehouseSummary, Port
    │   │   │   ├── application/             # InventoryDashboardService, InventorySessionPort
    │   │   │   ├── infrastructure/          # InventoryDatabaseManager, InventoryBatchDao
    │   │   │   └── presentation/            # InventoryApp, InventoryLauncher, Controllers
    │   │   ├── branch/                      # Branch Manager Module
    │   │   │   └── BranchManagerApp.java, BranchManagerShellController.java, ManageSchemesDialog.java
    │   │   └── common/schemes/              # Shared Government/Branch Schemes DAO & Service
    │   └── resources/
    │       ├── com/govipos/login/
    │       │   ├── LoginView.fxml           # 50/50 split-screen login UI layout
    │       │   └── login.css                # Emerald brand theme & form control styling
    │       ├── com/govipos/cashier/         # Cashier FXML views
    │       ├── com/govipos/inventory/       # Inventory FXML views, CSS, SVG assets
    │       ├── com/govipos/branch/          # Branch Manager FXML view
    │       ├── db/                          # schema.sql, inventory_schema.sql
    │       └── fonts/                       # Space Grotesk, Manrope, Inter TTF fonts
    └── test/java/com/govipos/
        ├── login/LoginRequestTest.java      # [NEW] Unit tests for login validation & auth port
        ├── cashier/txmode/                  # TransactionModeServiceTest
        ├── common/schemes/                  # SchemeServiceTest
        └── inventory/dashboard/             # InventoryDashboardServiceTest
```

---

## 3. Modules & Features

### 3.1 Login Module (`com.govipos.login`) — Frontend UI Implemented
- **Split-Screen Layout (50% / 50%)**: Responsive `GridPane` with deep-to-vibrant emerald gradient brand panel (`Account Login`) on the left and a clean white form panel (`Welcome back`) on the right.
- **Assigned Staff Role Selector**: `ComboBox<StaffRole>` populated with GoviPOS staff roles (`Admin`, `Branch Manager`, `Cashier`, `Inventory Manager`) and `"Select role"` prompt text.
- **Staff ID Input**: Styled `TextField` with `EMP-84021` placeholder and Enter-key submission support.
- **Password Input with Visibility Toggle**: Synchronized `PasswordField` and plain-text `TextField` wrapped in a unified focus-ring container with an SVG eye / eye-off toggle button that preserves caret position.
- **Remember This Profile**: Custom emerald-styled `CheckBox` (checked by default) captured in `LoginRequest.rememberProfile()`.
- **Sign In Action**: Horizontal emerald gradient button with inline right-arrow vector icon, client-side validation feedback, and pluggable `LoginAuthenticator` port.

### 3.2 Shared PostgreSQL Database Layer (`backend/`) — Login & RBAC Schema
Implements the 6 tables required for the login use case from the GoviPOS ER diagram using standard PostgreSQL `snake_case` naming:

| Table | Role | Key Columns & Constraints |
| :--- | :--- | :--- |
| `branches` *(shared)* | Physical GoviPOS branch | `id` (PK), `manager_id` (FK → `user_accounts.id`, unique, nullable, `use_alter=True`), `branch_code` (unique), `branch_name`, `province`, `street_address`, `phone`, `status` (`ACTIVE`, `DEACTIVATED`), `created_at` |
| `roles` | System roles | `id` (PK), `code` (unique), `name` |
| `permissions` | Granular permissions | `id` (PK), `code` (unique), `description` |
| `role_permissions` | Role ↔ Permission M:N | Composite PK (`permission_id` FK → `permissions.id`, `role_id` FK → `roles.id`) |
| `user_accounts` | Staff login accounts | `id` (PK), `staff_id` (unique, indexed), `full_name`, `branch_id` (FK → `branches.id`, nullable), `email` (unique, nullable), `password_hash`, `status` (`ACTIVE`, `INACTIVE`, `SUSPENDED`), `created_at` |
| `user_roles` | Staff ↔ Role assignments | `id` (PK), `role_id` (FK → `roles.id`), `user_id` (FK → `user_accounts.id`), `assigned_by` (FK → `user_accounts.id`, nullable), `branch_id` (FK → `branches.id`, nullable), `assigned_at`, `revoked_at` (nullable), `is_active` |

*(Out of scope for this phase: `pos_terminals` and `pos_terminal_assignments`, to be added later by the POS/Branch module.)*

### 3.3 Existing Team Modules (Untouched)
- **Cashier Module (`com.govipos.cashier`)**: Transaction modes (Cash/Credit), customer credit tracking, schemes, SQLite persistence, and cloud sync service.
- **Inventory Module (`com.govipos.inventory`)**: Warehouse summary, GRN/batch tracking, low-count and expiry alerts, SQLite persistence.
- **Branch Manager Module (`com.govipos.branch`)**: Branch shell and Manage Schemes modal workflow.

---

## 4. Business Logic & Architecture Decisions

1. **Frontend-Only Phase (No Premature DB Coupling)**:
   - Per project staging, no database tables or backend auth calls were added during UI implementation.
   - Instead, `LoginController` delegates sign-in to the functional interface `LoginAuthenticator`. When the database & auth phase begins, a real `StaffAuthService` implementing `LoginAuthenticator` can be injected via `LoginController#setAuthenticator(...)` with zero FXML/CSS rewrites.
2. **IDE-Safe Launcher Pattern**:
   - `LoginApp` follows the exact pattern established in `InventoryApp`: an outer non-`Application` class with `main(String[])` calling `Application.launch(FxApplication.class, args)` and loading the team's bundled `/fonts/*.ttf` assets. This prevents the common `"JavaFX runtime components are missing"` error when launched from an IDE.
3. **Role Consistency**:
   - `StaffRole` enum values (`Admin`, `Branch Manager`, `Cashier`, `Inventory Manager`) match the existing roles defined in `InventoryHeaderController.AVAILABLE_ROLES`.
4. **JavaFX Launch Configuration (`pom.xml`)**:
   - Updated `javafx-maven-plugin` `<mainClass>` in `pom.xml` to `com.govipos.login.presentation.LoginApp` on the `login` branch so running `mvn javafx:run` launches the Login UI directly. Existing team dashboards (`CashierApp`, `InventoryApp`, `BranchManagerApp`) remain untouched and can still be launched directly from an IDE or by overriding `-Djavafx.mainClass`.
5. **Vector Icons via `SVGPath`**:
   - Password visibility eye icons and the Sign In button arrow are rendered using JavaFX `SVGPath` rather than Unicode glyphs or external raster images, guaranteeing crisp HiDPI rendering across Windows/macOS/Linux.
6. **Modular Shared Backend & PostgreSQL/Alembic Workflow**:
   - No `backend/` or Alembic setup existed on `origin/dev` or `origin/main`, so an independent, modular `backend/` package was initialized locally on `login` with deterministic SQLAlchemy constraint naming conventions (`pk_`, `fk_`, `uq_`, `ix_`, `ck_`) and multi-target Alembic support (`alembic upgrade head` for `govipos_dev`, `alembic -x db=test upgrade head` for `govipos_test`).
   - All PostgreSQL columns follow standard `snake_case` naming; `user_accounts.status` uses `ACTIVE`, `INACTIVE`, `SUSPENDED` for dashboard integration; `branches.manager_id` uses `use_alter=True` to resolve the circular FK with `user_accounts.branch_id` cleanly.
   - Existing Java/JDBC variables in `.env.example` were preserved intact, with `DATABASE_URL` and `TEST_DATABASE_URL` appended.

---

## 5. Completed Tasks

- [x] Inspected existing GoviPOS Maven setup (`Java 26`, `JavaFX 24`, `SQLite`, `JUnit 5`), Clean Architecture layout, bundled fonts, and role definitions.
- [x] Verified branch context (`login` branch / worktree branched from `login` commit `8d3eb1e`).
- [x] Created `com.govipos.login.domain.model.StaffRole` and `LoginRequest` with input validation.
- [x] Created `com.govipos.login.application.port.LoginAuthenticator` port for future backend/DB integration.
- [x] Implemented `LoginView.fxml` and `login.css` matching the approved split-screen reference design.
- [x] Implemented `LoginController.java` with role selection, password visibility toggle, remember-profile checkbox, Enter-key submission, and inline validation feedback.
- [x] Implemented `LoginApp.java` standalone entrypoint with bundled font loading.
- [x] Added JUnit 5 unit tests in `LoginRequestTest.java`.
- [x] Transferred all Login UI files, unit tests, and `PROJECT_DOCUMENTATION.md` into the original local repository (`C:\Projects\GoviPOS`) on the `login` branch.
- [x] Updated `pom.xml` `javafx-maven-plugin` `<mainClass>` to `com.govipos.login.presentation.LoginApp` for direct `mvn javafx:run` previewing.
- [x] Verified full Maven compilation and JUnit 5 test suite (`9/9` passing) in `C:\Projects\GoviPOS`.
- [x] Audited `origin/dev`, `origin/main`, and all remote branches for an existing backend/Alembic setup (none existed).
- [x] Initialized modular `backend/` structure (`requirements.txt`, `alembic.ini`, `alembic/env.py`, `app/core/config.py`, `app/db/base.py`, `app/db/session.py`).
- [x] Implemented SQLAlchemy 2.0 ORM models for `branches` (shared), `roles`, `permissions`, `role_permissions`, `user_accounts`, and `user_roles` matching the ER diagram.
- [x] Appended `DATABASE_URL` and `TEST_DATABASE_URL` templates to `.env.example` without altering existing Java/JDBC entries.
- [x] Created `govipos_dev` and `govipos_test` databases in PostgreSQL, configured local `.env` (git-ignored), generated and verified reversible Alembic migration `d1c96f34beae_create_login_database_tables.py` (including circular `fk_branches_manager_id_user_accounts` FK and enum cleanup), and applied `upgrade head` to both `govipos_dev` and `govipos_test`.
- [x] Added `backend/.gitignore` to exclude Python `__pycache__/` and `.pyc` files from Git commits.

---

## 6. Pending Tasks

- [ ] **Backend Authentication Service**: Implement authentication endpoint/service against `user_accounts`, `user_roles`, `roles`, and `permissions` with salted password hashing (Argon2/BCrypt).
- [ ] **JavaFX Login Integration & Remember Profile**: Wire `LoginAuthenticator` in JavaFX to the backend auth service and persist last-used `staffId`/`role` (never plain-text passwords) when `"Remember this profile"` is enabled.
- [ ] **Role-Based Dashboard Routing**: On successful authentication, route the user to `CashierShell`, `InventoryShell`, `BranchManagerShell`, or Admin dashboard with an initialized session context.
- [ ] **Integration Testing & PR Review**: End-to-end test login + routing, then merge `login` into `main` after review.
