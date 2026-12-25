package com.focusbuddy.voice;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Monitors internet connectivity on a background thread using {@link HttpClient}.
 * Reports offline/online transitions so the voice UI can disable voice mode gracefully
 * when no network connection is available.
 */
public class NetworkChecker {

    private static final URI DEFAULT_PROBE_URI = URI.create("https://generativelanguage.googleapis.com/");
    private static final Duration TIMEOUT = Duration.ofSeconds(3);
    private static final long CHECK_INTERVAL_SECONDS = 15;

    private final URI probeUri;
    private final HttpClient httpClient;
    private ScheduledExecutorService scheduler;

    private volatile boolean lastKnownOnline = true;
    private volatile boolean hasCheckedOnce = false;

    public NetworkChecker() {
        this(DEFAULT_PROBE_URI);
    }

    public NetworkChecker(URI probeUri) {
        this.probeUri = probeUri;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    /**
     * Performs a synchronous connectivity check (must be called off the Swing EDT).
     * Any valid HTTP response indicates reachable network connectivity.
     */
    public boolean checkOnlineNow() {
        HttpRequest request = HttpRequest.newBuilder(probeUri)
                .method("HEAD", HttpRequest.BodyPublishers.noBody())
                .timeout(TIMEOUT)
                .build();
        try {
            HttpResponse<Void> response = httpClient.send(request, HttpResponse.BodyHandlers.discarding());
            boolean reachable = response.statusCode() > 0;
            lastKnownOnline = reachable;
            hasCheckedOnce = true;
            return reachable;
        } catch (IOException ex) {
            lastKnownOnline = false;
            hasCheckedOnce = true;
            return false;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            lastKnownOnline = false;
            hasCheckedOnce = true;
            return false;
        }
    }

    /**
     * Starts periodic background connectivity checks, invoking {@code statusListener}
     * immediately on the first result and whenever online state changes thereafter.
     */
    public synchronized void startMonitoring(Consumer<Boolean> statusListener) {
        if (scheduler != null && !scheduler.isShutdown()) {
            return;
        }
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "FocusBuddy-NetworkChecker");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleWithFixedDelay(() -> {
            boolean previous = lastKnownOnline;
            boolean firstRun = !hasCheckedOnce;
            boolean current = checkOnlineNow();
            if (statusListener != null && (firstRun || current != previous)) {
                statusListener.accept(current);
            }
        }, 0, CHECK_INTERVAL_SECONDS, TimeUnit.SECONDS);
    }

    public boolean isOnline() {
        return lastKnownOnline;
    }

    public synchronized void stop() {
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
    }
}
