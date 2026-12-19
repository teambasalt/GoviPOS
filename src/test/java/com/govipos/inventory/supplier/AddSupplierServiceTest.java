package com.govipos.inventory.supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.govipos.inventory.application.service.AddSupplierService;
import com.govipos.inventory.domain.model.Supplier;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

class AddSupplierServiceTest {

    @Test
    void validatesAndRegistersSupplierWithTrimmedFields() {
        AddSupplierService service = new AddSupplierService(
                supplier -> CompletableFuture.completedFuture(
                        new Supplier(1, supplier.supplierName(), supplier.supplierAddress(), supplier.contactNumber())
                )
        );

        Supplier saved = service.registerSupplier(
                "  Harischandra Agri Inputs  ",
                "  No. 74/2, Dambulla  ",
                "+94 77 412 8900"
        ).join();

        assertEquals(1, saved.id());
        assertEquals("Harischandra Agri Inputs", saved.supplierName());
        assertEquals("No. 74/2, Dambulla", saved.supplierAddress());
        assertEquals("+94774128900", saved.contactNumber());
        assertTrue(saved.toPayloadSummary().contains("supplierName"));
    }

    @Test
    void validatesLocalSriLankanFormatWithLeadingZero() {
        assertNull(AddSupplierService.validateContactNumber("077 412 8900"));
        assertNull(AddSupplierService.validateContactNumber("0774128900"));
        assertNull(AddSupplierService.validateContactNumber("+94 77 412 8900"));
        assertEquals("0774128900", AddSupplierService.normalizeContactNumber("077 412 8900"));
    }

    @Test
    void rejectsEmptyFieldsAndInvalidContactNumbers() {
        AddSupplierService service = new AddSupplierService(CompletableFuture::completedFuture);

        assertThrows(IllegalArgumentException.class,
                () -> service.registerSupplier("   ", "Dambulla", "0774128900"));
        assertThrows(IllegalArgumentException.class,
                () -> service.registerSupplier("Agro Ltd", "", "0774128900"));
        assertThrows(IllegalArgumentException.class,
                () -> service.registerSupplier("Agro Ltd", "Dambulla", "   "));
        assertNotNull(AddSupplierService.validateContactNumber("12345"));
        assertNotNull(AddSupplierService.validateContactNumber("+1 415 555 0199"));
        assertNotNull(AddSupplierService.validateContactNumber("077-412-8900"));
    }
}
