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
import com.govipos.cashier.infrastructure.persistence.ProductDao;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SchemeServiceTest {

    @TempDir
    Path tempDir;

    private DatabaseManager dbManager;
    private SchemeDao schemeDao;
    private SchemeService schemeService;

    @BeforeEach
    void setUp() throws Exception {
        String dbUrl = "jdbc:sqlite:" + tempDir.resolve("test_schemes.db");
        dbManager = new DatabaseManager(dbUrl, null);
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
                "Fertilizer",
                "30 Nov 2026"
        );
        Scheme microScheme = schemeService.createScheme(
                "Phosphate Micronutrient Quantity Ceiling",
                SchemeType.CONTROLLED_QUANTITY,
                "12",
                "Pesticide",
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
                "Fertilizer",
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
                "Fertilizer",
                "30 Nov 2026"
        );
        schemeService.createScheme(
                "Agrochemical Purchase Cap",
                SchemeType.CONTROLLED_QUANTITY,
                "3",
                "Agrochemical",
                "30 Nov 2026"
        );

        List<Scheme> active = schemeService.getActiveSchemes();

        // Fertilizer product priced at 1800 LKR gets capped automatically to 1450 LKR
        Product ureaBag = new Product(
                "PROD-1", "BAR-01", "BATCH-UR-2026", "Urea 46% 50kg",
                "Fertilizer", "bag", new BigDecimal("1800.00"), false, null
        );
        CartItem cartItem = schemeService.buildCartItemWithAutoScheme(ureaBag, 2, active);
        assertNotNull(cartItem.appliedScheme());
        assertEquals(new BigDecimal("1450.00"), cartItem.unitPrice());
        assertEquals(new BigDecimal("2900.00"), cartItem.totalPrice());

        // Agrochemical product exceeding Controlled Quantity (max 3) is blocked
        Product agrochemical = new Product(
                "PROD-2", "BAR-02", "BATCH-AG-2026", "Regulated Agrochemical",
                "Agrochemical", "bottle", new BigDecimal("950.00"), true, null
        );
        assertThrows(
                IllegalStateException.class,
                () -> schemeService.buildCartItemWithAutoScheme(agrochemical, 4, active)
        );
    }

    @Test
    void loadsAvailableCategoriesDynamicallyFromProductsTableCombinedWithBaseCatalog() throws Exception {
        // 1. Before any products exist in SQLite, returns the 4 official catalog categories
        List<String> initialCategories = schemeService.getAvailableProductCategories();
        assertEquals(List.of("Fertilizer", "Seed", "Pesticide", "Agrochemical"), initialCategories);

        // 2. When products are stored in products table, distinct products.category values appear automatically
        ProductDao productDao = new ProductDao(dbManager);
        productDao.saveProduct(new Product(
                "PROD-10", "BAR-10", "BATCH-10", "Urea 50kg",
                "fertilizer", "kg", new BigDecimal("1600.00"), false, null
        ));
        productDao.saveProduct(new Product(
                "PROD-11", "BAR-11", "BATCH-11", "Selective Weedkiller",
                "Herbicide", "litre", new BigDecimal("2200.00"), false, null
        ));
        productDao.saveProduct(new Product(
                "PROD-12", "BAR-12", "BATCH-12", "Bio Compost",
                "Organic Amendment", "packet", new BigDecimal("850.00"), false, null
        ));

        List<String> updatedCategories = schemeService.getAvailableProductCategories();
        assertEquals(
                List.of("Fertilizer", "Seed", "Pesticide", "Agrochemical", "Herbicide", "Organic Amendment"),
                updatedCategories
        );
    }
}
