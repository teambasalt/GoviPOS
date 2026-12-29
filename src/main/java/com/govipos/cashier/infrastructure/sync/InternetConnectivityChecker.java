package com.govipos.cashier.infrastructure.sync;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.SocketException;
import java.util.Enumeration;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Non-blocking internet reachability detector for the Cashier Dashboard Online/Offline indicator.
 * Performs a fast local network-adapter check followed by a lightweight TCP probe to verify
 * actual internet access (independent of whether localhost:8000 is running).
 */
public class InternetConnectivityChecker implements BooleanSupplier {

    private static final int PROBE_TIMEOUT_MS = 1500;
    private static final List<InetSocketAddress> PROBE_TARGETS = List.of(
            new InetSocketAddress("1.1.1.1", 53),
            new InetSocketAddress("8.8.8.8", 53)
    );

    private final int timeoutMs;

    public InternetConnectivityChecker() {
        this(PROBE_TIMEOUT_MS);
    }

    public InternetConnectivityChecker(int timeoutMs) {
        this.timeoutMs = Math.max(200, timeoutMs);
    }

    @Override
    public boolean getAsBoolean() {
        return isInternetAvailable();
    }

    public boolean isInternetAvailable() {
        if (!hasActiveNetworkInterface()) {
            return false;
        }
        for (InetSocketAddress target : PROBE_TARGETS) {
            if (canConnect(target)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasActiveNetworkInterface() {
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            if (interfaces == null) {
                return false;
            }
            while (interfaces.hasMoreElements()) {
                NetworkInterface nif = interfaces.nextElement();
                if (nif.isUp() && !nif.isLoopback() && !nif.isVirtual()) {
                    return true;
                }
            }
        } catch (SocketException ignored) {
            return false;
        }
        return false;
    }

    private boolean canConnect(InetSocketAddress target) {
        try (Socket socket = new Socket()) {
            socket.connect(target, timeoutMs);
            return true;
        } catch (IOException ignored) {
            return false;
        }
    }
}
