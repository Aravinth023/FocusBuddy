package com.focusbuddy.voice;

/**
 * Exception thrown by voice assistant components with a categorized error type
 * and a user-friendly message suitable for display in the UI.
 */
public class VoiceException extends Exception {

    public enum Category {
        MIC_UNAVAILABLE,
        MIC_PERMISSION_DENIED,
        AUDIO_EMPTY,
        NETWORK_OFFLINE,
        CONFIG_MISSING,
        API_ERROR,
        AUDIO_PLAYBACK_ERROR,
        UNKNOWN
    }

    private final Category category;

    public VoiceException(Category category, String message) {
        super(message);
        this.category = category;
    }

    public VoiceException(Category category, String message, Throwable cause) {
        super(message, cause);
        this.category = category;
    }

    public Category getCategory() {
        return category;
    }
}
