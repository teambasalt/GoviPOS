package com.govipos.inventory.grn;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.govipos.inventory.application.service.GrnService;
import com.govipos.inventory.domain.model.GrnDraft;
import com.govipos.inventory.domain.model.GrnItem;
import com.govipos.inventory.domain.model.GrnResult;
import com.govipos.inventory.domain.model.ProductSummary;
import com.govipos.inventory.domain.model.Supplier;
import com.govipos.inventory.domain.port.GrnApiPort;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

class GrnServiceTest {

    private static final Supplier SUPPLIER = new Supplier(1, "Ceylon Agro", "Colombo", "0112345678");
    private static final ProductSummary PRODUCT = new ProductSummary(
            1,
            "Urea 46%",
            "kg",
            new BigDecimal("20"),
            new BigDecimal("100"),
            new BigDecimal("3600.00"),
            new BigDecimal("4250.00"),
            new BigDecimal("70")
    );

    private static GrnApiPort stubPort() {
        return new GrnApiPort() {
            @Override
            public CompletableFuture<List<Supplier>> getSuppliers() {
                return CompletableFuture.completedFuture(List.of(SUPPLIER));
            }

            @Override
            public CompletableFuture<List<ProductSummary>> getActiveProducts() {
                return CompletableFuture.completedFuture(List.of(PRODUCT));
            }

            @Override
            public CompletableFuture<GrnResult> submitGrn(GrnDraft draft) {
                return CompletableFuture.completedFuture(new GrnResult(
                        123,
                        "GRN-B01-000123",
                        draft.supplierId(),
                        draft.invoiceNo(),
                        draft.receivedDate()
                ));
            }
        };
    }

    @Test
    void calculatesMarkupLineTotalAndGrandTotal() {
        GrnItem item = new GrnItem(
                PRODUCT,
                "LOT-01",
                null,
                LocalDate.now().plusDays(180),
                new BigDecimal("40"),
                new BigDecimal("1000.00"),
                new BigDecimal("1250.00")
        );

        assertEquals(new BigDecimal("40000.00"), item.lineTotal());
        assertEquals(new BigDecimal("25.0"), item.markupPercent());
        assertEquals(new BigDecimal("40000.00"), GrnService.calculateGrandTotal(List.of(item)));
    }

    @Test
    void validatesDatesAndRejectsExpiredOrFutureMfg() {
        assertNotNull(GrnService.validateDates(LocalDate.now().plusDays(1), null));
        assertNotNull(GrnService.validateDates(null, LocalDate.now().minusDays(1)));
        assertNotNull(GrnService.validateDates(LocalDate.now(), LocalDate.now()));
        assertNull(GrnService.validateDates(LocalDate.now().minusDays(5), LocalDate.now().plusDays(30)));
    }

    @Test
    void detectsMaxStockWarningAndSubmitsValidGrn() {
        assertTrue(GrnService.wouldExceedMaxQuantity(PRODUCT, List.of(), new BigDecimal("31")));
        assertFalse(GrnService.wouldExceedMaxQuantity(PRODUCT, List.of(), new BigDecimal("30")));
        assertTrue(GrnService.isSaleLowerThanCost(new BigDecimal("1000"), new BigDecimal("900")));

        GrnService service = new GrnService(stubPort());
        assertThrows(IllegalArgumentException.class,
                () -> service.submitGrn(SUPPLIER, "INV-1", LocalDate.now(), List.of()));

        GrnItem item = new GrnItem(
                PRODUCT, "LOT-01", null, null,
                new BigDecimal("10"), new BigDecimal("3600.00"), new BigDecimal("4250.00")
        );
        GrnResult result = service.submitGrn(SUPPLIER, "INV-1", LocalDate.now(), List.of(item)).join();
        assertEquals("GRN-B01-000123", result.grnNo());
    }
}
