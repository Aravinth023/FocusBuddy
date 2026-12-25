package com.focusbuddy.voice;

import java.util.function.Consumer;

/**
 * Provider abstraction for Speech-to-Text transcription so STT backends
 * (e.g., Gemini API, Google Cloud STT, Whisper) can be swapped without changing callers.
 */
public interface SpeechToTextProvider {

    /**
     * Transcribes WAV audio bytes into text for the requested BCP-47 language code (e.g. {@code ta-IN}).
     *
     * @throws VoiceException on empty audio, missing/invalid credentials, quota limits, or network errors
     */
    String transcribe(byte[] wavAudio, String languageCode) throws VoiceException;

    /**
     * Optional overload accepting a retry status listener invoked on transient 503/429 retries.
     */
    default String transcribe(byte[] wavAudio, String languageCode, Consumer<String> retryStatusListener)
            throws VoiceException {
        return transcribe(wavAudio, languageCode);
    }
}
