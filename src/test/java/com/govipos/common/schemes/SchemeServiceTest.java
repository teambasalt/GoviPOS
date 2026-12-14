package com.govipos.common.schemes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.govipos.cashier.domain.model.CartItem;
import com.govipos.cashier.domain.model.Product;
import com.govipos.cashier.domain.model.Scheme;
import com.govipos.cashier.domain.model.Scheme.SchemeType;
import com.govipos.cashier.infrastructure.persistence.DatabaseManager;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SchemeServiceTest {

    @TempDir
    Path tempDir;

    private SchemeDao schemeDao;
    private SchemeService schemeService;

    @BeforeEach
    void setUp() throws Exception {
        String dbUrl = "jdbc:sqlite:" + tempDir.resolve("test_schemes.db");
        DatabaseManager dbManager = new DatabaseManager(dbUrl, null);
        dbManager.runMigrations();
        schemeDao = new SchemeDao(dbManager);
        schemeService = new SchemeService(schemeDao);
    }

    @Test
    void createSearchUpdateAndSoftDeleteSchemes() throws Exception {
        Scheme ureaScheme = schemeService.createScheme(
                "Govt. Urea 50kg Controlled Scheme",
                SchemeType.CONTROLLED_PRICE,
                "1450.00",
                "Fertilizers",
                "30 Nov 2026"
        );
        Scheme microScheme = schemeService.createScheme(
                "Phosphate Micronutrient Quantity Ceiling",
                SchemeType.CONTROLLED_QUANTITY,
                "12",
                "Pesticides",
                "31 Oct 2026"
        );

        assertEquals(2, schemeService.countActiveSchemes());
        assertEquals(1, schemeService.searchActiveSchemes("Urea").size());

        // Edit scheme details
        Scheme updatedUrea = schemeService.updateScheme(
                ureaScheme,
                "Govt. Urea 50kg Revised Scheme",
                SchemeType.CONTROLLED_PRICE,
                "1500.00",
                "Fertilizers",
                "31 Dec 2026"
        );
        assertEquals("Govt. Urea 50kg Revised Scheme", updatedUrea.name());
        assertEquals(new BigDecimal("1500.00"), updatedUrea.schemeValue());
        assertEquals("Rs. 1,500.00", updatedUrea.formattedValue());

        // Soft delete
        assertTrue(schemeService.deleteScheme(microScheme.schemeId()));
        assertEquals(1, schemeService.countActiveSchemes());
        Scheme deletedRecord = schemeDao.findByIdIncludingDeleted(microScheme.schemeId()).orElseThrow();
        assertTrue(deletedRecord.deleted());
    }

    @Test
    void autoApplyControlledPriceAndQuantitySchemesByCategory() throws Exception {
        schemeService.createScheme(
                "Govt. Fertilizer Ceiling",
                SchemeType.CONTROLLED_PRICE,
                "1450.00",
                "Fertilizers",
                "30 Nov 2026"
        );
        schemeService.createScheme(
                "Insecticide Purchase Cap",
                SchemeType.CONTROLLED_QUANTITY,
                "3",
                "Insecticides",
                "30 Nov 2026"
        );

        List<Scheme> active = schemeService.getActiveSchemes();

        // Fertilizer product priced at 1800 LKR gets capped automatically to 1450 LKR
        Product ureaBag = new Product(
                "PROD-1", "BAR-01", "BATCH-UR-2026", "Urea 46% 50kg",
                "Fertilizer & Soil Nutrients", "bag", new BigDecimal("1800.00"), false, null
        );
        CartItem cartItem = schemeService.buildCartItemWithAutoScheme(ureaBag, 2, active);
        assertNotNull(cartItem.appliedScheme());
        assertEquals(new BigDecimal("1450.00"), cartItem.unitPrice());
        assertEquals(new BigDecimal("2900.00"), cartItem.totalPrice());

        // Insecticide product exceeding Controlled Quantity (max 3) is blocked
        Product insecticide = new Product(
                "PROD-2", "BAR-02", "BATCH-IN-2026", "Regulated Insecticide",
                "Insecticides", "bottle", new BigDecimal("950.00"), true, null
        );
        assertThrows(
                IllegalStateException.class,
                () -> schemeService.buildCartItemWithAutoScheme(insecticide, 4, active)
        );
    }
}
