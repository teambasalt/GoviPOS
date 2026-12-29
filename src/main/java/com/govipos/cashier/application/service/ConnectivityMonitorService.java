package com.govipos.cashier.application.service;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Background connectivity monitor that periodically probes internet access on a daemon thread
 * so the JavaFX UI thread is never blocked.
 */
public class ConnectivityMonitorService implements AutoCloseable {

    public static final long DEFAULT_POLL_INTERVAL_SECONDS = 5L;

    private final BooleanSupplier connectivityProbe;
    private final long pollIntervalSeconds;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private ScheduledExecutorService executor;

    public ConnectivityMonitorService(BooleanSupplier connectivityProbe) {
        this(connectivityProbe, DEFAULT_POLL_INTERVAL_SECONDS);
    }

    public ConnectivityMonitorService(BooleanSupplier connectivityProbe, long pollIntervalSeconds) {
        this.connectivityProbe = Objects.requireNonNull(connectivityProbe, "Connectivity probe is required");
        this.pollIntervalSeconds = Math.max(1L, pollIntervalSeconds);
    }

    /**
     * Starts periodic background checks immediately and invokes {@code onStatusChecked}
     * with the latest connectivity boolean after each probe.
     */
    public synchronized void start(Consumer<Boolean> onStatusChecked) {
        Objects.requireNonNull(onStatusChecked, "Status callback is required");
        if (running.getAndSet(true)) {
            return;
        }
        executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "govipos-connectivity-monitor");
            thread.setDaemon(true);
            return thread;
        });
        executor.scheduleAtFixedRate(
                () -> {
                    boolean online = safeProbe();
                    onStatusChecked.accept(online);
                },
                0L,
                pollIntervalSeconds,
                TimeUnit.SECONDS
        );
    }

    /**
     * Triggers an immediate non-blocking connectivity check outside the regular schedule.
     */
    public CompletableFuture<Boolean> checkNow() {
        return CompletableFuture.supplyAsync(this::safeProbe);
    }

    public boolean isRunning() {
        return running.get();
    }

    public void stop() {
        synchronized (this) {
            running.set(false);
            if (executor != null) {
                executor.shutdownNow();
                executor = null;
            }
        }
    }

    @Override
    public void close() {
        stop();
    }

    private boolean safeProbe() {
        try {
            return connectivityProbe.getAsBoolean();
        } catch (RuntimeException ignored) {
            return false;
        }
    }
}
