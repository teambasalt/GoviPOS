package com.govipos.inventory.application.service;

import com.govipos.inventory.domain.model.Supplier;
import com.govipos.inventory.domain.port.SupplierApiPort;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

/**
 * Application use-case service for validating and registering a new agricultural supplier.
 */
public class AddSupplierService {

    // Allows spaces, optional leading '+', and digits only
    private static final Pattern ALLOWED_CONTACT_CHARS = Pattern.compile("^\\+?[0-9\\s]+$");
    // Backend Sri Lankan phone format after stripping spaces: 0XXXXXXXXX or +94XXXXXXXXX
    private static final Pattern SRI_LANKAN_PHONE = Pattern.compile("^(?:0\\d{9}|\\+94\\d{9})$");

    private final SupplierApiPort supplierApiPort;

    public AddSupplierService(SupplierApiPort supplierApiPort) {
        this.supplierApiPort = Objects.requireNonNull(supplierApiPort, "SupplierApiPort is required");
    }

    public static String validateName(String rawName) {
        String cleaned = rawName == null ? "" : rawName.trim();
        if (cleaned.isEmpty()) {
            return "Supplier Name is required.";
        }
        if (cleaned.length() > 150) {
            return "Supplier Name must be 150 characters or fewer.";
        }
        return null;
    }

    public static String validateAddress(String rawAddress) {
        String cleaned = rawAddress == null ? "" : rawAddress.trim();
        if (cleaned.isEmpty()) {
            return "Supplier Address is required.";
        }
        if (cleaned.length() > 255) {
            return "Supplier Address must be 255 characters or fewer.";
        }
        return null;
    }

    public static String validateContactNumber(String rawContact) {
        String trimmed = rawContact == null ? "" : rawContact.trim();
        if (trimmed.isEmpty()) {
            return "Contact Number is required.";
        }
        if (!ALLOWED_CONTACT_CHARS.matcher(trimmed).matches()) {
            return "Contact Number may contain only digits, spaces, and an optional leading '+'.";
        }
        String normalized = normalizeContactNumber(trimmed);
        if (!SRI_LANKAN_PHONE.matcher(normalized).matches()) {
            return "Use Sri Lankan format: 0XXXXXXXXX or +94XXXXXXXXX.";
        }
        return null;
    }

    public static String normalizeContactNumber(String rawContact) {
        return rawContact == null ? "" : rawContact.trim().replaceAll("\\s+", "");
    }

    public CompletableFuture<Supplier> registerSupplier(
            String rawName,
            String rawAddress,
            String rawContactNumber
    ) {
        String nameErr = validateName(rawName);
        if (nameErr != null) {
            throw new IllegalArgumentException(nameErr);
        }
        String addrErr = validateAddress(rawAddress);
        if (addrErr != null) {
            throw new IllegalArgumentException(addrErr);
        }
        String contactErr = validateContactNumber(rawContactNumber);
        if (contactErr != null) {
            throw new IllegalArgumentException(contactErr);
        }

        Supplier supplier = new Supplier(
                rawName.trim(),
                rawAddress.trim(),
                normalizeContactNumber(rawContactNumber)
        );
        return supplierApiPort.createSupplier(supplier);
    }
}
