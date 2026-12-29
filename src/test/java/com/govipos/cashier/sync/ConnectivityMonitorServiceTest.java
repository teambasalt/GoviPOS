package com.govipos.cashier.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.govipos.cashier.application.service.ConnectivityMonitorService;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class ConnectivityMonitorServiceTest {

    @Test
    void detectsOnlineAndOfflineTransitionsAndStopsCleanly() throws Exception {
        AtomicBoolean simulatedInternet = new AtomicBoolean(true);
        List<Boolean> observed = new ArrayList<>();
        CountDownLatch twoChecksLatch = new CountDownLatch(2);

        try (ConnectivityMonitorService monitor = new ConnectivityMonitorService(simulatedInternet::get, 1L)) {
            monitor.start(isOnline -> {
                synchronized (observed) {
                    observed.add(isOnline);
                }
                simulatedInternet.set(false); // Flip to offline after first probe
                twoChecksLatch.countDown();
            });

            assertTrue(monitor.isRunning());
            assertTrue(twoChecksLatch.await(3, TimeUnit.SECONDS));
            assertEquals(true, observed.get(0));
            assertEquals(false, observed.get(1));

            monitor.stop();
            assertFalse(monitor.isRunning());
        }
    }

    @Test
    void checkNowHandlesExceptionsAsOffline() throws Exception {
        try (ConnectivityMonitorService monitor = new ConnectivityMonitorService(() -> {
            throw new IllegalStateException("Network interface unavailable");
        }, 5L)) {
            assertFalse(monitor.checkNow().get(2, TimeUnit.SECONDS));
        }
    }
}
