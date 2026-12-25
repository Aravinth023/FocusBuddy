package com.focusbuddy.voice;

import java.util.Base64;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Speech-to-Text implementation backed by the Gemini API ({@code generateContent} with inline WAV audio).
 * Configured for Tamil ({@code ta-IN}) as well as natural Tanglish (Tamil + English words) commands.
 */
public class GeminiSttProvider implements SpeechToTextProvider {

    private static final double MIN_DURATION_SECONDS = 0.20;
    private static final int SILENCE_PEAK_THRESHOLD = 80;

    private final VoiceConfigManager config;
    private final String baseUrlOverride;
    private final long[] backoffMillisOverride;

    public GeminiSttProvider(VoiceConfigManager config) {
        this(config, null, null);
    }

    /** Package-private constructor allowing mock server base URLs in tests. */
    GeminiSttProvider(VoiceConfigManager config, String baseUrlOverride) {
        this(config, baseUrlOverride, null);
    }

    GeminiSttProvider(VoiceConfigManager config, String baseUrlOverride, long[] backoffMillisOverride) {
        this.config = config;
        this.baseUrlOverride = baseUrlOverride;
        this.backoffMillisOverride = backoffMillisOverride;
    }

    @Override
    public String transcribe(byte[] wavAudio, String languageCode) throws VoiceException {
        return transcribe(wavAudio, languageCode, null);
    }

    @Override
    public String transcribe(byte[] wavAudio, String languageCode, Consumer<String> retryStatusListener)
            throws VoiceException {
        validateAudio(wavAudio);

        String lang = (languageCode == null || languageCode.trim().isEmpty())
                ? VoiceConfigManager.DEFAULT_LANGUAGE_CODE
                : languageCode.trim();

        String base64Wav = Base64.getEncoder().encodeToString(wavAudio);
        String systemPrompt = "You are a precise speech-to-text transcriber. "
                + "Primary language: " + lang + " (Tamil), including mixed Tamil and English (Tanglish). "
                + "Transcribe the spoken words faithfully. Keep English app names, song names, or commands "
                + "(such as YouTube, Pomodoro, Google, Notepad, start, stop) readable. "
                + "Return ONLY valid JSON of the form {\"transcript\":\"...\"}. "
                + "If there is no intelligible speech or only silence/noise, return {\"transcript\":\"\"}.";

        String payload = "{"
                + "\"systemInstruction\":{\"parts\":[{\"text\":" + MinimalJson.quote(systemPrompt) + "}]},"
                + "\"contents\":[{\"parts\":["
                + "{\"inlineData\":{\"mimeType\":\"audio/wav\",\"data\":" + MinimalJson.quote(base64Wav) + "}},"
                + "{\"text\":\"Transcribe this audio accurately.\"}"
                + "]}],"
                + "\"generationConfig\":{\"responseMimeType\":\"application/json\",\"temperature\":0.0}"
                + "}";

        String responseJson = (baseUrlOverride == null && backoffMillisOverride == null)
                ? GeminiHttpSupport.postGenerateContent(
                        config.getGeminiApiKey(),
                        config.getSttModel(),
                        config.getFallbackModel(),
                        payload,
                        retryStatusListener)
                : GeminiHttpSupport.postGenerateContent(
                        baseUrlOverride,
                        config.getGeminiApiKey(),
                        config.getSttModel(),
                        config.getFallbackModel(),
                        payload,
                        retryStatusListener,
                        backoffMillisOverride);

        String candidateText = MinimalJson.stripCodeFences(GeminiHttpSupport.extractFirstCandidateText(responseJson));
        String transcript = extractTranscript(candidateText);
        if (transcript.isEmpty() || isSilenceMarker(transcript)) {
            throw new VoiceException(
                    VoiceException.Category.AUDIO_EMPTY,
                    "No clear speech detected in the recording. Please speak clearly and try again."
            );
        }
        return transcript;
    }

    static void validateAudio(byte[] wavAudio) throws VoiceException {
        if (wavAudio == null || wavAudio.length <= 44) {
            throw new VoiceException(
                    VoiceException.Category.AUDIO_EMPTY,
                    "Audio recording is empty. Please speak into your microphone and try again."
            );
        }
        double duration = AudioRecorder.estimateWavDurationSeconds(wavAudio);
        if (duration < MIN_DURATION_SECONDS) {
            throw new VoiceException(
                    VoiceException.Category.AUDIO_EMPTY,
                    "Recording was too short. Please speak for at least half a second."
            );
        }
        int peak = computePeakPcmAmplitude(wavAudio);
        if (peak < SILENCE_PEAK_THRESHOLD) {
            throw new VoiceException(
                    VoiceException.Category.AUDIO_EMPTY,
                    "No microphone audio detected (silence). Check if your mic is muted."
            );
        }
    }

    private static int computePeakPcmAmplitude(byte[] wavAudio) {
        int peak = 0;
        for (int i = 44; i + 1 < wavAudio.length; i += 2) {
            int low = wavAudio[i] & 0xFF;
            int high = wavAudio[i + 1];
            short sample = (short) ((high << 8) | low);
            int abs = (sample == Short.MIN_VALUE) ? 32768 : Math.abs(sample);
            if (abs > peak) {
                peak = abs;
                if (peak >= SILENCE_PEAK_THRESHOLD) {
                    return peak;
                }
            }
        }
        return peak;
    }

    private static String extractTranscript(String candidateText) {
        if (candidateText == null || candidateText.isEmpty()) {
            return "";
        }
        try {
            Map<String, Object> obj = MinimalJson.parseObject(candidateText);
            String t = MinimalJson.asString(obj.get("transcript"));
            return t == null ? "" : t.trim();
        } catch (Exception ignored) {
            return candidateText.trim();
        }
    }

    private static boolean isSilenceMarker(String text) {
        String lower = text.trim().toLowerCase(Locale.ROOT);
        return lower.equals("[silence]") || lower.equals("(silence)") || lower.equals("silence");
    }
}
