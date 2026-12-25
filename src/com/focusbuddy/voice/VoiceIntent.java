package com.focusbuddy.voice;

/**
 * Structured intent produced by {@link LlmClient} classifying a user utterance as
 * either a {@code QUESTION} (short reply text) or a {@code COMMAND} (action + parameters).
 */
public class VoiceIntent {

    public enum Type {
        QUESTION,
        COMMAND
    }

    private final Type type;
    private final String replyText;
    private final String action;
    private final String query;
    private final String url;
    private final String app;

    private VoiceIntent(Type type, String replyText, String action, String query, String url, String app) {
        this.type = type;
        this.replyText = replyText == null ? "" : replyText.trim();
        this.action = action == null ? "" : action.trim();
        this.query = query == null ? "" : query.trim();
        this.url = url == null ? "" : url.trim();
        this.app = app == null ? "" : app.trim();
    }

    public static VoiceIntent question(String replyText) {
        return new VoiceIntent(Type.QUESTION, replyText, "", "", "", "");
    }

    public static VoiceIntent command(String action, String query, String url, String app) {
        return new VoiceIntent(Type.COMMAND, "", action, query, url, app);
    }

    public Type getType() {
        return type;
    }

    public String getReplyText() {
        return replyText;
    }

    public String getAction() {
        return action;
    }

    public String getQuery() {
        return query;
    }

    public String getUrl() {
        return url;
    }

    public String getApp() {
        return app;
    }

    /**
     * Returns a compact JSON representation for display or debugging.
     */
    public String toCommandJson() {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"action\":").append(MinimalJson.quote(action));
        if (!query.isEmpty()) {
            sb.append(",\"query\":").append(MinimalJson.quote(query));
        }
        if (!url.isEmpty()) {
            sb.append(",\"url\":").append(MinimalJson.quote(url));
        }
        if (!app.isEmpty()) {
            sb.append(",\"app\":").append(MinimalJson.quote(app));
        }
        sb.append('}');
        return sb.toString();
    }
}
