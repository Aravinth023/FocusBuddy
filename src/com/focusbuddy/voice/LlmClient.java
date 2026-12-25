package com.focusbuddy.voice;

import java.util.function.Consumer;

/**
 * Abstraction for the LLM intent classifier and conversational responder.
 */
public interface LlmClient {

    /**
     * Classifies the transcribed user utterance into either a {@link VoiceIntent.Type#QUESTION}
     * with a short reply, or a {@link VoiceIntent.Type#COMMAND} with structured action parameters.
     */
    VoiceIntent classifyAndRespond(String userTranscript) throws VoiceException;

    /**
     * Optional overload accepting a retry status listener invoked on transient 503/429 retries.
     */
    default VoiceIntent classifyAndRespond(String userTranscript, Consumer<String> retryStatusListener)
            throws VoiceException {
        return classifyAndRespond(userTranscript);
    }
}
