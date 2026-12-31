package com.govipos.inventory.details;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.govipos.inventory.application.service.ProductDetailsService;
import com.govipos.inventory.application.service.ProductDetailsService.ExpiryStatus;
import com.govipos.inventory.domain.model.BatchUpdateRequest;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class ProductDetailsServiceTest {

    @Test
    void evaluatesExpiryStatusUsingSingleConfigDays() {
        LocalDate today = LocalDate.of(2026, 12, 31);

        assertEquals(ExpiryStatus.NOT_APPLICABLE,
                ProductDetailsService.evaluateExpiryStatus(null, today));
        assertEquals(ExpiryStatus.EXPIRED,
                ProductDetailsService.evaluateExpiryStatus(today.minusDays(1), today));
        assertEquals(ExpiryStatus.SOON,
                ProductDetailsService.evaluateExpiryStatus(today, today));
        assertEquals(ExpiryStatus.SOON,
                ProductDetailsService.evaluateExpiryStatus(
                        today.plusDays(ProductDetailsService.EXPIRING_SOON_DAYS), today));
        assertEquals(ExpiryStatus.NORMAL,
                ProductDetailsService.evaluateExpiryStatus(
                        today.plusDays(ProductDetailsService.EXPIRING_SOON_DAYS + 1), today));
    }

    @Test
    void formatsDatesAndQuantitiesCorrectly() {
        assertEquals("Not applicable", ProductDetailsService.formatDisplayDate(null));
        assertEquals("30 Sep 2028",
                ProductDetailsService.formatDisplayDate(LocalDate.of(2028, 9, 30)));
        assertEquals("20 kg",
                ProductDetailsService.formatQuantity(new BigDecimal("20.00"), "kg"));
        assertEquals(List.of(12, 24, 48), ProductDetailsService.PAGE_SIZE_OPTIONS);
    }

    @Test
    void validatesBatchUpdateRequests() {
        LocalDate mfg = LocalDate.of(2026, 10, 1);

        assertNotNull(ProductDetailsService.validateBatchUpdate(
                new BatchUpdateRequest("  ", mfg, mfg.plusDays(10), new BigDecimal("100.00"))));
        assertNotNull(ProductDetailsService.validateBatchUpdate(
                new BatchUpdateRequest("B-01", mfg, mfg.plusDays(10), new BigDecimal("-1.00"))));
        assertNotNull(ProductDetailsService.validateBatchUpdate(
                new BatchUpdateRequest("B-01", mfg, mfg, new BigDecimal("100.00"))));
        assertNull(ProductDetailsService.validateBatchUpdate(
                new BatchUpdateRequest("B-01", mfg, mfg.plusDays(1), new BigDecimal("0.00"))));
    }
}
