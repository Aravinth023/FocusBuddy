package com.focusbuddy.voice;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Properties;

/**
 * Loads and persists AI Voice Assistant configuration (API keys, model, language, TTS toggle)
 * in {@code data/voice-config.properties}. API keys are never hardcoded or logged.
 */
public class VoiceConfigManager {

    public static final String DEFAULT_FILE_PATH = "data/voice-config.properties";
    public static final String DEFAULT_LLM_MODEL = "gemini-3.5-flash-lite";
    public static final String DEFAULT_STT_MODEL = "gemini-3.5-flash-lite";
    public static final String DEFAULT_TTS_MODEL = "gemini-3.8-flash-lite-tts";
    public static final String DEFAULT_GEMINI_MODEL = DEFAULT_LLM_MODEL;
    public static final String DEFAULT_LANGUAGE_CODE = "ta-IN";

    private static final String DEPRECATED_DEFAULT_MODEL = "gemini-2.5-flash";

    private final String filePath;

    private String geminiApiKey = "";
    private String youtubeApiKey = "";
    private String geminiModelLlm = DEFAULT_LLM_MODEL;
    private String geminiModelStt = DEFAULT_STT_MODEL;
    private String geminiModelTts = DEFAULT_TTS_MODEL;
    private String geminiModelFallback = "";
    private String languageCode = DEFAULT_LANGUAGE_CODE;
    private boolean ttsEnabled = true;

    public VoiceConfigManager() {
        this(DEFAULT_FILE_PATH);
    }

    public VoiceConfigManager(String filePath) {
        this.filePath = filePath;
        load();
    }

    public synchronized void load() {
        File file = new File(filePath);
        if (!file.exists()) {
            return;
        }
        Properties props = new Properties();
        try (FileInputStream in = new FileInputStream(file)) {
            props.load(in);
            geminiApiKey = safeTrim(props.getProperty("geminiApiKey", ""));
            youtubeApiKey = safeTrim(props.getProperty("youtubeApiKey", ""));

            String llm = safeTrim(props.getProperty("gemini.model.llm", ""));
            if (llm.isEmpty()) {
                String legacy = safeTrim(props.getProperty("geminiModel", ""));
                if (!legacy.isEmpty() && !DEPRECATED_DEFAULT_MODEL.equalsIgnoreCase(legacy)) {
                    llm = legacy;
                }
            }
            geminiModelLlm = llm.isEmpty() ? DEFAULT_LLM_MODEL : llm;

            String stt = safeTrim(props.getProperty("gemini.model.stt", ""));
            geminiModelStt = stt.isEmpty() ? DEFAULT_STT_MODEL : stt;

            String tts = safeTrim(props.getProperty("gemini.model.tts", ""));
            geminiModelTts = tts.isEmpty() ? DEFAULT_TTS_MODEL : tts;

            geminiModelFallback = safeTrim(props.getProperty("gemini.model.fallback", ""));

            String lang = safeTrim(props.getProperty("languageCode", DEFAULT_LANGUAGE_CODE));
            languageCode = lang.isEmpty() ? DEFAULT_LANGUAGE_CODE : lang;
            ttsEnabled = Boolean.parseBoolean(props.getProperty("ttsEnabled", "true"));
        } catch (Exception ex) {
            System.err.println("FocusBuddy Voice: Could not load voice config - " + ex.getMessage());
        }
    }

    public synchronized void save() {
        File file = new File(filePath);
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }

        Properties props = new Properties();
        props.setProperty("geminiApiKey", geminiApiKey);
        props.setProperty("youtubeApiKey", youtubeApiKey);
        props.setProperty("gemini.model.llm", geminiModelLlm);
        props.setProperty("gemini.model.stt", geminiModelStt);
        props.setProperty("gemini.model.tts", geminiModelTts);
        props.setProperty("gemini.model.fallback", geminiModelFallback);
        props.setProperty("languageCode", languageCode);
        props.setProperty("ttsEnabled", String.valueOf(ttsEnabled));

        try (FileOutputStream out = new FileOutputStream(file)) {
            props.store(out, "FocusBuddy Voice AI Configuration (Keep Private - Ignored by Git)");
        } catch (IOException ex) {
            System.err.println("FocusBuddy Voice: Could not save voice config - " + ex.getMessage());
        }
    }

    /**
     * Returns the Gemini API key from {@code data/voice-config.properties},
     * falling back to the {@code GEMINI_API_KEY} environment variable if unset.
     */
    public synchronized String getGeminiApiKey() {
        if (!geminiApiKey.isEmpty()) {
            return geminiApiKey;
        }
        return readEnvFallback("GEMINI_API_KEY");
    }

    /**
     * Returns only the Gemini API key persisted in {@code data/voice-config.properties}.
     */
    public synchronized String getStoredGeminiApiKey() {
        return geminiApiKey;
    }

    public synchronized boolean isUsingGeminiEnvFallback() {
        return geminiApiKey.isEmpty() && !readEnvFallback("GEMINI_API_KEY").isEmpty();
    }

    public synchronized void setGeminiApiKey(String geminiApiKey) {
        this.geminiApiKey = safeTrim(geminiApiKey);
    }

    public synchronized String getYoutubeApiKey() {
        return youtubeApiKey;
    }

    public synchronized void setYoutubeApiKey(String youtubeApiKey) {
        this.youtubeApiKey = safeTrim(youtubeApiKey);
    }

    public synchronized String getLlmModel() {
        return geminiModelLlm;
    }

    public synchronized void setLlmModel(String model) {
        String trimmed = safeTrim(model);
        this.geminiModelLlm = trimmed.isEmpty() ? DEFAULT_LLM_MODEL : trimmed;
    }

    public synchronized String getSttModel() {
        return geminiModelStt;
    }

    public synchronized void setSttModel(String model) {
        String trimmed = safeTrim(model);
        this.geminiModelStt = trimmed.isEmpty() ? DEFAULT_STT_MODEL : trimmed;
    }

    public synchronized String getTtsModel() {
        return geminiModelTts;
    }

    public synchronized void setTtsModel(String model) {
        String trimmed = safeTrim(model);
        this.geminiModelTts = trimmed.isEmpty() ? DEFAULT_TTS_MODEL : trimmed;
    }

    public synchronized String getFallbackModel() {
        return geminiModelFallback;
    }

    public synchronized void setFallbackModel(String model) {
        this.geminiModelFallback = safeTrim(model);
    }

    public synchronized String getGeminiModel() {
        return geminiModelLlm;
    }

    public synchronized void setGeminiModel(String geminiModel) {
        setLlmModel(geminiModel);
    }

    public synchronized String getLanguageCode() {
        return languageCode;
    }

    public synchronized void setLanguageCode(String languageCode) {
        String trimmed = safeTrim(languageCode);
        this.languageCode = trimmed.isEmpty() ? DEFAULT_LANGUAGE_CODE : trimmed;
    }

    public synchronized boolean isTtsEnabled() {
        return ttsEnabled;
    }

    public synchronized void setTtsEnabled(boolean ttsEnabled) {
        this.ttsEnabled = ttsEnabled;
    }

    public synchronized boolean hasGeminiApiKey() {
        return !getGeminiApiKey().isEmpty();
    }

    public synchronized boolean hasYoutubeApiKey() {
        return !youtubeApiKey.isEmpty();
    }

    private static String readEnvFallback(String name) {
        try {
            return safeTrim(System.getenv(name));
        } catch (SecurityException ex) {
            return "";
        }
    }

    private static String safeTrim(String value) {
        return value == null ? "" : value.trim();
    }
}
