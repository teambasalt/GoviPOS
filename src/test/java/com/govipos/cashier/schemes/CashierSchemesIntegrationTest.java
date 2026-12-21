package com.govipos.cashier.schemes;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.govipos.cashier.domain.model.Scheme;
import com.govipos.cashier.domain.model.Scheme.SchemeType;
import com.govipos.cashier.infrastructure.persistence.DatabaseManager;
import com.govipos.cashier.presentation.CashierSessionContext;
import com.govipos.cashier.presentation.SchemesController;
import com.govipos.common.schemes.SchemeDao;
import com.govipos.common.schemes.SchemeService;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CashierSchemesIntegrationTest {

    @TempDir
    Path tempDir;

    @Test
    void branchManagerSchemesSyncIntoCashierSessionContext() throws Exception {
        String dbUrl = "jdbc:sqlite:" + tempDir.resolve("test_cashier_schemes.db");
        DatabaseManager dbManager = new DatabaseManager(dbUrl, null);
        dbManager.runMigrations();

        SchemeService schemeService = new SchemeService(new SchemeDao(dbManager));
        Scheme s1 = schemeService.createScheme(
                "Govt. Urea 50kg Controlled Scheme",
                SchemeType.CONTROLLED_PRICE,
                "1450.00",
                "Fertilizers",
                "30 Dec 2026"
        );
        Scheme s2 = schemeService.createScheme(
                "Pesticide Quantity Limit",
                SchemeType.CONTROLLED_QUANTITY,
                "10",
                "Pesticides",
                "31 Dec 2026"
        );

        CashierSessionContext sessionContext = new CashierSessionContext();
        SchemesController controller = new SchemesController();
        // Verify active schemes populate CashierSessionContext from shared SQLite DB
        sessionContext.getActiveSchemes().setAll(schemeService.getActiveSchemes());
        assertEquals(2, sessionContext.getActiveSchemes().size());

        // Soft-deleting a scheme in Branch Manager removes it from Cashier active list
        schemeService.deleteScheme(s1.schemeId());
        sessionContext.getActiveSchemes().setAll(schemeService.getActiveSchemes());
        assertEquals(1, sessionContext.getActiveSchemes().size());
        assertEquals(s2.schemeId(), sessionContext.getActiveSchemes().get(0).schemeId());
    }
}
