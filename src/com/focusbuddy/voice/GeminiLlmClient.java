package com.focusbuddy.voice;

import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Gemini-backed {@link LlmClient} that classifies Tamil and Tanglish utterances into strict JSON:
 * either {@code QUESTION} (with a short helpful reply) or {@code COMMAND} (action + parameters).
 */
public class GeminiLlmClient implements LlmClient {

    private static final String SYSTEM_PROMPT =
            "You are FocusBuddy, a friendly Tamil productivity cat companion. "
            + "The user speaks Tamil or Tanglish (Tamil mixed with English). "
            + "Classify the user's message as either QUESTION or COMMAND and return ONLY valid JSON.\n\n"
            + "Rules:\n"
            + "1) If it is a QUESTION, greeting, study doubt, or general chat, return:\n"
            + "   {\"type\":\"QUESTION\",\"reply\":\"<short, friendly answer in simple Tamil or Tanglish, max 2 sentences>\"}\n"
            + "2) If it is a COMMAND, return:\n"
            + "   {\"type\":\"COMMAND\",\"action\":\"<action>\",\"query\":\"<optional>\",\"url\":\"<optional>\",\"app\":\"<optional>\"}\n"
            + "   Allowed actions ONLY:\n"
            + "   - \"play_youtube\": play/search a YouTube video or song (set \"query\", e.g. \"love failure song\")\n"
            + "   - \"open_url\": open a website in browser (set \"url\" starting with https://)\n"
            + "   - \"open_app\": open a desktop app like notepad, calculator, chrome, edge, explorer, vscode (set \"app\")\n"
            + "   - \"start_pomodoro\": start/resume the Pomodoro focus timer\n"
            + "   - \"stop_pomodoro\": pause/stop the Pomodoro focus timer\n"
            + "   - \"unknown\": if the user asks for an unsupported/unsafe system command\n"
            + "Do not include markdown or extra commentary outside JSON.";

    private final VoiceConfigManager config;
    private final String baseUrlOverride;
    private final long[] backoffMillisOverride;

    public GeminiLlmClient(VoiceConfigManager config) {
        this(config, null, null);
    }

    /** Package-private constructor allowing mock server base URLs in tests. */
    GeminiLlmClient(VoiceConfigManager config, String baseUrlOverride) {
        this(config, baseUrlOverride, null);
    }

    GeminiLlmClient(VoiceConfigManager config, String baseUrlOverride, long[] backoffMillisOverride) {
        this.config = config;
        this.baseUrlOverride = baseUrlOverride;
        this.backoffMillisOverride = backoffMillisOverride;
    }

    @Override
    public VoiceIntent classifyAndRespond(String userTranscript) throws VoiceException {
        return classifyAndRespond(userTranscript, null);
    }

    @Override
    public VoiceIntent classifyAndRespond(String userTranscript, Consumer<String> retryStatusListener)
            throws VoiceException {
        if (userTranscript == null || userTranscript.trim().isEmpty()) {
            throw new VoiceException(
                    VoiceException.Category.AUDIO_EMPTY,
                    "Empty transcript. Please speak clearly and try again."
            );
        }

        String payload = "{"
                + "\"systemInstruction\":{\"parts\":[{\"text\":" + MinimalJson.quote(SYSTEM_PROMPT) + "}]},"
                + "\"contents\":[{\"parts\":[{\"text\":" + MinimalJson.quote(userTranscript.trim()) + "}]}],"
                + "\"generationConfig\":{\"responseMimeType\":\"application/json\",\"temperature\":0.2}"
                + "}";

        String responseJson = (baseUrlOverride == null && backoffMillisOverride == null)
                ? GeminiHttpSupport.postGenerateContent(
                        config.getGeminiApiKey(),
                        config.getLlmModel(),
                        config.getFallbackModel(),
                        payload,
                        retryStatusListener)
                : GeminiHttpSupport.postGenerateContent(
                        baseUrlOverride,
                        config.getGeminiApiKey(),
                        config.getLlmModel(),
                        config.getFallbackModel(),
                        payload,
                        retryStatusListener,
                        backoffMillisOverride);

        String candidateText = MinimalJson.stripCodeFences(GeminiHttpSupport.extractFirstCandidateText(responseJson));
        return parseIntent(candidateText);
    }

    static VoiceIntent parseIntent(String rawJson) throws VoiceException {
        try {
            Map<String, Object> obj = MinimalJson.parseObject(rawJson);
            String typeStr = MinimalJson.asString(obj.get("type"));
            if (typeStr != null && typeStr.trim().toUpperCase(Locale.ROOT).equals("COMMAND")) {
                String action = nonNull(MinimalJson.asString(obj.get("action")));
                String query = nonNull(MinimalJson.asString(obj.get("query")));
                String url = nonNull(MinimalJson.asString(obj.get("url")));
                String app = nonNull(MinimalJson.asString(obj.get("app")));
                if (action.isEmpty()) {
                    action = "unknown";
                }
                return VoiceIntent.command(action, query, url, app);
            }

            // Default to QUESTION if type is QUESTION or reply is present
            String reply = nonNull(MinimalJson.asString(obj.get("reply")));
            if (reply.isEmpty() && obj.get("action") != null) {
                return VoiceIntent.command(
                        nonNull(MinimalJson.asString(obj.get("action"))),
                        nonNull(MinimalJson.asString(obj.get("query"))),
                        nonNull(MinimalJson.asString(obj.get("url"))),
                        nonNull(MinimalJson.asString(obj.get("app")))
                );
            }
            if (reply.isEmpty()) {
                reply = "Puriyala, marubadiyum sollunga.";
            }
            return VoiceIntent.question(reply);
        } catch (Exception ex) {
            throw new VoiceException(
                    VoiceException.Category.API_ERROR,
                    "Could not understand LLM response format.",
                    ex
            );
        }
    }

    private static String nonNull(String s) {
        return s == null ? "" : s.trim();
    }
}
