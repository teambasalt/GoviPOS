package com.govipos.inventory.domain.model;

import java.util.Objects;

/**
 * Domain model representing an agricultural supplier registered in GoviPOS.
 */
public record Supplier(
        Integer id,
        String supplierName,
        String supplierAddress,
        String contactNumber
) {

    public Supplier(String supplierName, String supplierAddress, String contactNumber) {
        this(null, supplierName, supplierAddress, contactNumber);
    }

    public Supplier {
        Objects.requireNonNull(supplierName, "Supplier Name is required");
        Objects.requireNonNull(supplierAddress, "Supplier Address is required");
        Objects.requireNonNull(contactNumber, "Contact Number is required");
    }

    /**
     * Structured payload representation matching the UI contract.
     */
    public String toPayloadSummary() {
        return "{ supplierName: \"" + supplierName
                + "\", supplierAddress: \"" + supplierAddress
                + "\", contactNumber: \"" + contactNumber + "\" }";
    }
}
