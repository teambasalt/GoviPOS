"""Central branch configuration for GoviPOS backend."""

# TODO: Replace with branch_id and branch_code from the authenticated user's session
# and add a foreign key constraint from grn.branch_id / batches.branch_id /
# stock_movement.branch_id to branches(id) once the branches table is created.
CURRENT_BRANCH_ID: int = 1
CURRENT_BRANCH_CODE: str = "B01"
