import re
from datetime import date, datetime
from decimal import Decimal

from pydantic import BaseModel, ConfigDict, field_validator, model_validator

from app.models.auth import UserStatus
from app.models.branch import BranchStatus


class HealthResponse(BaseModel):
    """Response body schema for the system and database health-check endpoint."""

    status: str # Overall system status
    service: str# Backend service name
    database: str# Database connection status


class RoleResponse(BaseModel):
    """Response body schema for a staff role option returned to the login UI."""

    model_config = ConfigDict(from_attributes=True) # Allow Pydantic to read fields directly from SQLAlchemy Role ORM objects

    id: int
    code: str
    name: str


MAX_STAFF_ID_LENGTH = 50  
_INTERNAL_WHITESPACE_REGEX = re.compile(r"\s")
_STAFF_ID_REGEX = re.compile(r"^EMP-\d{5}$", re.ASCII)# Staff ID must start with "EMP-" followed by exactly 5 digits.


def validate_staff_id_value(value: str) -> str:
    """Validate and normalize a Staff ID using the canonical GoviPOS format (EMP-12345)."""
    if value is None:
        raise ValueError("Please enter your Staff ID.")
    if not isinstance(value, str):
        raise ValueError("Staff ID must follow the format EMP-12345.")

    trimmed = value.strip()
    if not trimmed:
        raise ValueError("Please enter your Staff ID.")
    if _INTERNAL_WHITESPACE_REGEX.search(trimmed):
        raise ValueError("Staff ID cannot contain spaces.")
    if len(trimmed) > MAX_STAFF_ID_LENGTH:
        raise ValueError("Staff ID must be 50 characters or fewer.")

    normalized = trimmed.upper()
    if not _STAFF_ID_REGEX.match(normalized):
        raise ValueError("Staff ID must follow the format EMP-12345.")

    return normalized


def normalize_role_code_value(value: object) -> str:
    """Validate and normalize a staff role code (e.g., '  cashier  ' -> 'CASHIER')."""
    if not isinstance(value, str) or not value.strip():
        raise ValueError("Please select your assigned staff role.")
    return value.strip().upper()


# Shared Pydantic model for validating Staff ID inputs across future auth endpoints.
class StaffIdInput(BaseModel):
    """Reusable request schema validating Staff ID input format and normalization."""

    staff_id: str

    @field_validator("staff_id", mode="before")
    @classmethod
    def validate_staff_id(cls, value: object) -> str:
        return validate_staff_id_value(value)  # type: ignore[arg-type]


class CredentialVerifyRequest(BaseModel):
    """Request body schema for verifying Staff ID, password, account status, and assigned role."""

    staff_id: str
    password: str
    role_code: str

    @field_validator("staff_id", mode="before")
    @classmethod
    def validate_staff_id(cls, value: object) -> str:
        return validate_staff_id_value(value)  # type: ignore[arg-type]

    @field_validator("password", mode="before")
    @classmethod
    def validate_password(cls, value: object) -> str:
        if not isinstance(value, str) or not value:
            raise ValueError("Please enter your password.")
        return value

    # Normalize the selected role code so role matching against roles.code is consistent.
    @field_validator("role_code", mode="before")
    @classmethod
    def validate_role_code(cls, value: object) -> str:
        return normalize_role_code_value(value)


class CredentialVerifyResponse(BaseModel):
    """Response body schema returned when credentials, active status, and assigned role match."""

    verified: bool
    staff_id: str
    full_name: str
    account_status: UserStatus
    role_code: str
    role_name: str
    message: str


class SessionBranchResponse(BaseModel):
    """Assigned store branch summary returned inside authenticated session responses."""

    model_config = ConfigDict(from_attributes=True)

    id: int
    branch_code: str
    branch_name: str
    province: str
    status: BranchStatus


class AuthenticatedSessionResponse(BaseModel):
    """Verified staff profile, role, branch, RBAC permissions, and dashboard target for an active session."""

    staff_id: str
    full_name: str
    email: str | None = None
    account_status: UserStatus
    role_code: str
    role_name: str
    branch: SessionBranchResponse | None = None
    permissions: list[str]
    dashboard_target: str
    expires_at: datetime


class LoginSessionResponse(AuthenticatedSessionResponse):
    """Response body returned by POST /auth/login after creating a server-side session."""

    access_token: str
    token_type: str = "bearer"
    message: str


class LogoutResponse(BaseModel):
    """Response body returned by POST /auth/logout after revoking the current session."""

    logged_out: bool
    message: str


class StaffRegisterRequest(BaseModel):
    """Request body schema for registering a new staff account via POST /admin/staff."""

    role_code: str
    full_name: str
    email: str
    branch_id: int | None = None
    password: str


class StaffRegisterResponse(BaseModel):
    """Response body schema returned after creating a staff account with an auto-generated Staff ID."""

    staff_id: str
    full_name: str
    email: str
    account_status: UserStatus
    role_code: str
    role_name: str
    branch: SessionBranchResponse | None = None
    created_at: datetime
    message: str

# Sri Lankan phone format after removing spaces: 0XXXXXXXXX (10 chars) or +94XXXXXXXXX (12 chars)
_SL_PHONE_REGEX = re.compile(r"^(?:0\d{9}|\+94\d{9})$")
_ALLOWED_UNITS = {"kg", "litre", "packet"}


class SupplierCreate(BaseModel):
    """Request body schema for creating a new supplier."""

    name: str
    address: str
    contact_number: str

    @field_validator("name")
    @classmethod
    def validate_name(cls, value: str) -> str:
        cleaned = value.strip()
        if not cleaned:
            raise ValueError("Supplier name is required and cannot be empty.")
        if len(cleaned) > 150:
            raise ValueError("Supplier name must be 150 characters or fewer.")
        return cleaned

    @field_validator("address")
    @classmethod
    def validate_address(cls, value: str) -> str:
        cleaned = value.strip()
        if not cleaned:
            raise ValueError("Supplier address is required and cannot be empty.")
        if len(cleaned) > 255:
            raise ValueError("Supplier address must be 255 characters or fewer.")
        return cleaned

    @field_validator("contact_number")
    @classmethod
    def validate_contact_number(cls, value: str) -> str:
        cleaned = re.sub(r"\s+", "", value.strip())
        if not cleaned:
            raise ValueError("Contact number is required and cannot be empty.")
        if not _SL_PHONE_REGEX.match(cleaned):
            raise ValueError(
                "Contact number must be a valid Sri Lankan number (0XXXXXXXXX or +94XXXXXXXXX)."
            )
        return cleaned


class SupplierResponse(BaseModel):
    """Response body schema for a created supplier."""

    model_config = ConfigDict(from_attributes=True)

    id: int
    name: str
    address: str
    contact_number: str
    is_active: bool
    created_at: datetime


class CategoryResponse(BaseModel):
    """Response body schema for a product category."""

    model_config = ConfigDict(from_attributes=True)

    id: int
    name: str


class ProductCreate(BaseModel):
    """Request body schema for adding a new item to the central product catalog."""

    name: str
    category_id: int
    unit: str
    min_quantity: Decimal
    max_quantity: Decimal
    cost_price: Decimal
    sale_price: Decimal

    @field_validator("name")
    @classmethod
    def validate_name(cls, value: str) -> str:
        cleaned = value.strip()
        if not cleaned:
            raise ValueError("Item name is required and cannot be empty.")
        if len(cleaned) > 150:
            raise ValueError("Item name must be 150 characters or fewer.")
        return cleaned

    @field_validator("unit")
    @classmethod
    def validate_unit(cls, value: str) -> str:
        cleaned = value.strip().lower()
        if cleaned not in _ALLOWED_UNITS:
            raise ValueError("Unit must be one of: kg, litre, packet.")
        return cleaned

    @field_validator("min_quantity")
    @classmethod
    def validate_min_quantity(cls, value: Decimal) -> Decimal:
        if value < 0:
            raise ValueError("Minimum quantity must be 0 or greater.")
        return value

    @field_validator("cost_price")
    @classmethod
    def validate_cost_price(cls, value: Decimal) -> Decimal:
        if value <= 0:
            raise ValueError("Cost price must be greater than 0.")
        return value

    @field_validator("sale_price")
    @classmethod
    def validate_sale_price(cls, value: Decimal) -> Decimal:
        if value <= 0:
            raise ValueError("Sale price must be greater than 0.")
        return value

    @model_validator(mode="after")
    def validate_quantity_range(self):
        if self.max_quantity <= self.min_quantity:
            raise ValueError("Maximum quantity must be greater than minimum quantity.")
        return self


class ProductResponse(BaseModel):
    """Response body schema for a created product."""

    model_config = ConfigDict(from_attributes=True)

    id: int
    name: str
    category_id: int
    unit: str
    min_quantity: Decimal
    max_quantity: Decimal
    cost_price: Decimal
    sale_price: Decimal
    status: str
    created_at: datetime


class ProductWithStockResponse(BaseModel):
    """Active product item with current branch stock for GRN selection."""

    model_config = ConfigDict(from_attributes=True)

    id: int
    name: str
    category_id: int
    unit: str
    min_quantity: Decimal
    max_quantity: Decimal
    cost_price: Decimal
    sale_price: Decimal
    current_stock: Decimal


class GrnItemCreate(BaseModel):
    """Request schema for a single batch line in a GRN submission."""

    product_id: int
    batch_no: str
    mfg_date: date | None = None
    expiry_date: date | None = None
    qty_received: Decimal
    cost_price: Decimal
    sale_price: Decimal

    @field_validator("batch_no")
    @classmethod
    def validate_batch_no(cls, value: str) -> str:
        cleaned = value.strip()
        if not cleaned:
            raise ValueError("Batch number is required.")
        if len(cleaned) > 100:
            raise ValueError("Batch number must be 100 characters or fewer.")
        return cleaned

    @field_validator("qty_received")
    @classmethod
    def validate_qty_received(cls, value: Decimal) -> Decimal:
        if value <= 0:
            raise ValueError("Quantity received must be greater than 0.")
        return value

    @field_validator("cost_price")
    @classmethod
    def validate_cost_price(cls, value: Decimal) -> Decimal:
        if value <= 0:
            raise ValueError("Unit cost must be greater than 0.")
        return value

    @field_validator("sale_price")
    @classmethod
    def validate_sale_price(cls, value: Decimal) -> Decimal:
        if value <= 0:
            raise ValueError("Unit sale price must be greater than 0.")
        return value

    @model_validator(mode="after")
    def validate_dates(self):
        today = date.today()
        if self.mfg_date is not None and self.mfg_date > today:
            raise ValueError("Manufacture date cannot be in the future.")
        if self.expiry_date is not None and self.expiry_date <= today:
            raise ValueError("Cannot accept an expired item.")
        if (
            self.mfg_date is not None
            and self.expiry_date is not None
            and self.expiry_date <= self.mfg_date
        ):
            raise ValueError("Expiry date must be after manufacture date.")
        return self


class GrnCreate(BaseModel):
    """Request schema for submitting a Goods Received Note."""

    supplier_id: int
    invoice_no: str
    received_date: date
    items: list[GrnItemCreate]

    @field_validator("invoice_no")
    @classmethod
    def validate_invoice_no(cls, value: str) -> str:
        cleaned = value.strip()
        if not cleaned:
            raise ValueError("Supplier invoice number is required.")
        if len(cleaned) > 100:
            raise ValueError("Invoice number must be 100 characters or fewer.")
        return cleaned

    @field_validator("items")
    @classmethod
    def validate_items_not_empty(cls, value: list[GrnItemCreate]) -> list[GrnItemCreate]:
        if not value:
            raise ValueError("At least one item is required in the GRN.")
        return value


class GrnBatchResponse(BaseModel):
    """Response schema for a saved batch line."""

    model_config = ConfigDict(from_attributes=True)

    id: int
    product_id: int
    batch_no: str
    mfg_date: date | None
    expiry_date: date | None
    qty_received: Decimal
    qty_remaining: Decimal
    cost_price: Decimal
    sale_price: Decimal


class GrnResponse(BaseModel):
    """Response schema for a saved GRN."""

    model_config = ConfigDict(from_attributes=True)

    id: int
    grn_no: str
    branch_id: int
    supplier_id: int
    invoice_no: str
    received_date: date
    created_at: datetime
    batches: list[GrnBatchResponse]
