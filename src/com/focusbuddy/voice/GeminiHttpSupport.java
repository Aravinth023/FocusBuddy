package com.focusbuddy.voice;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;

/**
 * Shared HTTP helper for calling Gemini REST APIs via {@link HttpClient}.
 * Handles exponential-backoff retries on 503/429 (1s, 2s, 4s), optional single fallback
 * model invocation, and user-friendly {@link VoiceException} error translation without
 * ever logging or exposing API keys.
 */
public final class GeminiHttpSupport {

    public static final String BUSY_FRIENDLY_MESSAGE =
            "Gemini busy-ah irukku, konjam neram kazhichu try pannunga.";

    private static final String BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models/";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private static final long[] DEFAULT_BACKOFF_MILLIS = { 1000L, 2000L, 4000L };

    private static final HttpClient SHARED_CLIENT = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .build();

    private GeminiHttpSupport() {}

    public static String postGenerateContent(String apiKey, String model, String jsonPayload) throws VoiceException {
        return postGenerateContent(BASE_URL, apiKey, model, null, jsonPayload, null, DEFAULT_BACKOFF_MILLIS);
    }

    public static String postGenerateContent(
            String apiKey,
            String primaryModel,
            String fallbackModel,
            String jsonPayload,
            Consumer<String> retryStatusListener
    ) throws VoiceException {
        return postGenerateContent(
                BASE_URL,
                apiKey,
                primaryModel,
                fallbackModel,
                jsonPayload,
                retryStatusListener,
                DEFAULT_BACKOFF_MILLIS
        );
    }

    /**
     * Package-private overload allowing mock server base URLs and fast backoff timings in tests.
     */
    static String postGenerateContent(
            String baseUrl,
            String apiKey,
            String primaryModel,
            String fallbackModel,
            String jsonPayload,
            Consumer<String> retryStatusListener,
            long[] backoffMillis
    ) throws VoiceException {
        if (SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("Gemini API requests must run on a background thread, never on the Swing EDT.");
        }
        if (apiKey == null || apiKey.trim().isEmpty()) {
            throw new VoiceException(
                    VoiceException.Category.CONFIG_MISSING,
                    "Gemini API key is missing. Add it in Settings -> Voice AI."
            );
        }

        String effectiveBaseUrl = (baseUrl == null || baseUrl.trim().isEmpty()) ? BASE_URL : baseUrl.trim();
        String effectivePrimary = (primaryModel == null || primaryModel.trim().isEmpty())
                ? VoiceConfigManager.DEFAULT_LLM_MODEL
                : primaryModel.trim();
        long[] delays = (backoffMillis == null) ? DEFAULT_BACKOFF_MILLIS : backoffMillis;

        for (int attempt = 0; attempt <= delays.length; attempt++) {
            HttpResponse<String> response = sendOnce(effectiveBaseUrl, apiKey, effectivePrimary, jsonPayload);
            int status = response.statusCode();
            String body = response.body() == null ? "" : response.body();

            if (status >= 200 && status < 300) {
                return body;
            }
            if (!isTransientBusy(status, body)) {
                throw mapHttpError(status, body);
            }
            if (attempt < delays.length) {
                if (retryStatusListener != null) {
                    retryStatusListener.accept("Server busy, retrying...");
                }
                sleepBackoff(delays[attempt]);
            }
        }

        // Primary model exhausted retries on 503/429; try optional fallback model once if configured
        String trimmedFallback = fallbackModel == null ? "" : fallbackModel.trim();
        if (!trimmedFallback.isEmpty() && !trimmedFallback.equalsIgnoreCase(effectivePrimary)) {
            if (retryStatusListener != null) {
                retryStatusListener.accept("Server busy, retrying...");
            }
            HttpResponse<String> fallbackResp = sendOnce(effectiveBaseUrl, apiKey, trimmedFallback, jsonPayload);
            int fbStatus = fallbackResp.statusCode();
            String fbBody = fallbackResp.body() == null ? "" : fallbackResp.body();
            if (fbStatus >= 200 && fbStatus < 300) {
                return fbBody;
            }
            if (!isTransientBusy(fbStatus, fbBody) && (fbStatus == 401 || fbStatus == 403 || fbStatus == 404)) {
                throw mapHttpError(fbStatus, fbBody);
            }
        }

        throw new VoiceException(VoiceException.Category.API_ERROR, BUSY_FRIENDLY_MESSAGE);
    }

    private static HttpResponse<String> sendOnce(String baseUrl, String apiKey, String model, String jsonPayload)
            throws VoiceException {
        String url = (baseUrl.endsWith("/") ? baseUrl : baseUrl + "/") + model + ":generateContent";
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "application/json; charset=UTF-8")
                .header("x-goog-api-key", apiKey.trim())
                .timeout(REQUEST_TIMEOUT)
                .POST(HttpRequest.BodyPublishers.ofString(jsonPayload, StandardCharsets.UTF_8))
                .build();

        try {
            return SHARED_CLIENT.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            throw new VoiceException(
                    VoiceException.Category.NETWORK_OFFLINE,
                    "Network error while contacting Gemini API. Check your internet connection.",
                    ex
            );
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new VoiceException(
                    VoiceException.Category.API_ERROR,
                    "Gemini request was interrupted.",
                    ex
            );
        }
    }

    private static void sleepBackoff(long delayMillis) throws VoiceException {
        if (delayMillis <= 0L) {
            return;
        }
        try {
            Thread.sleep(delayMillis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new VoiceException(
                    VoiceException.Category.API_ERROR,
                    "Gemini request was interrupted while retrying.",
                    ex
            );
        }
    }

    private static boolean isTransientBusy(int status, String body) {
        if (status == 503 || status == 429) {
            return true;
        }
        if (status >= 500 && body != null) {
            String lower = body.toLowerCase(Locale.ROOT);
            return lower.contains("unavailable") || lower.contains("high demand") || lower.contains("overloaded");
        }
        return false;
    }

    /**
     * Extracts concatenated text from {@code candidates[0].content.parts[*].text}.
     */
    public static String extractFirstCandidateText(String responseJson) throws VoiceException {
        try {
            Map<String, Object> root = MinimalJson.parseObject(responseJson);
            List<Object> candidates = MinimalJson.asArray(root.get("candidates"));
            if (candidates == null || candidates.isEmpty()) {
                throw new VoiceException(
                        VoiceException.Category.API_ERROR,
                        "Gemini returned no response candidates."
                );
            }
            Map<String, Object> first = MinimalJson.asObject(candidates.get(0));
            Map<String, Object> content = first == null ? null : MinimalJson.asObject(first.get("content"));
            List<Object> parts = content == null ? null : MinimalJson.asArray(content.get("parts"));
            if (parts == null || parts.isEmpty()) {
                throw new VoiceException(
                        VoiceException.Category.API_ERROR,
                        "Gemini response contained no content parts."
                );
            }

            StringBuilder text = new StringBuilder();
            for (Object partObj : parts) {
                Map<String, Object> part = MinimalJson.asObject(partObj);
                if (part != null && part.get("text") != null) {
                    text.append(MinimalJson.asString(part.get("text")));
                }
            }
            return text.toString().trim();
        } catch (VoiceException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new VoiceException(
                    VoiceException.Category.API_ERROR,
                    "Failed to parse Gemini API response.",
                    ex
            );
        }
    }

    static VoiceException mapHttpError(int status, String body) {
        String apiMessage = extractErrorMessage(body);
        String combined = (apiMessage + " " + body).toLowerCase(Locale.ROOT);

        if (status == 401 || status == 403
                || combined.contains("api_key_invalid")
                || combined.contains("api key not valid")
                || combined.contains("permission_denied")
                || combined.contains("invalid api key")) {
            return new VoiceException(
                    VoiceException.Category.CONFIG_MISSING,
                    "Invalid Gemini API key. Check your key in Settings -> Voice AI."
            );
        }

        if (status == 503 || status == 429
                || combined.contains("resource_exhausted")
                || combined.contains("quota")
                || combined.contains("rate limit")
                || combined.contains("unavailable")) {
            return new VoiceException(
                    VoiceException.Category.API_ERROR,
                    BUSY_FRIENDLY_MESSAGE
            );
        }

        if (status == 404
                || combined.contains("not_found")
                || combined.contains("is not found")
                || combined.contains("no longer available")
                || combined.contains("not supported for generatecontent")) {
            return new VoiceException(
                    VoiceException.Category.API_ERROR,
                    "Model not available, change it in Settings -> Voice AI"
            );
        }

        String detail = apiMessage.isEmpty() ? ("HTTP " + status) : apiMessage;
        return new VoiceException(
                VoiceException.Category.API_ERROR,
                "Gemini API error (" + status + "): " + detail
        );
    }

    private static String extractErrorMessage(String body) {
        if (body == null || body.trim().isEmpty()) {
            return "";
        }
        try {
            Map<String, Object> root = MinimalJson.parseObject(body);
            Map<String, Object> err = MinimalJson.asObject(root.get("error"));
            if (err != null && err.get("message") != null) {
                return MinimalJson.asString(err.get("message"));
            }
        } catch (Exception ignored) {}
        return "";
    }
}
