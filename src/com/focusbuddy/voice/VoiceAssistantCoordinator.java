package com.focusbuddy.voice;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * Coordinates the voice assistant pipeline:
 * audio capture -> Gemini STT (ta-IN / Tanglish) -> Gemini LLM classification -> chat panel & cat state.
 * All network calls run on a background thread so the Swing UI never freezes.
 */
public class VoiceAssistantCoordinator {

    private final VoiceHostBridge host;
    private final VoiceConfigManager config;
    private final NetworkChecker networkChecker;
    private final TalkToBuddyBar talkBar;
    private final VoiceChatPanel chatPanel;
    private final SpeechToTextProvider sttProvider;
    private final LlmClient llmClient;
    private final ExecutorService pipelineExecutor;

    private Consumer<VoiceIntent> commandHandler;

    public VoiceAssistantCoordinator(
            VoiceHostBridge host,
            VoiceConfigManager config,
            NetworkChecker networkChecker
    ) {
        this(
                host,
                config,
                networkChecker,
                new GeminiSttProvider(config),
                new GeminiLlmClient(config)
        );
    }

    public VoiceAssistantCoordinator(
            VoiceHostBridge host,
            VoiceConfigManager config,
            NetworkChecker networkChecker,
            SpeechToTextProvider sttProvider,
            LlmClient llmClient
    ) {
        this.host = host;
        this.config = config;
        this.networkChecker = networkChecker;
        this.sttProvider = sttProvider;
        this.llmClient = llmClient;

        this.talkBar = new TalkToBuddyBar(host);
        this.chatPanel = new VoiceChatPanel(host.getOwnerFrame());
        this.pipelineExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "FocusBuddy-VoicePipeline");
            t.setDaemon(true);
            return t;
        });

        this.talkBar.setOnAudioCapturedListener(this::handleCapturedAudio);
        this.talkBar.setOnChatToggleListener(this::toggleChatPanel);
        this.chatPanel.setOnTextSubmittedListener(this::handleTypedText);
    }

    /**
     * Registers a Stage 4 handler for {@link VoiceIntent.Type#COMMAND} intents.
     */
    public void setCommandHandler(Consumer<VoiceIntent> commandHandler) {
        this.commandHandler = commandHandler;
    }

    public void applyConnectivityState(boolean online) {
        talkBar.setVoiceEnabled(online, online ? null : "No internet connection");
        if (!online) {
            chatPanel.setStatusText("Offline: check your internet connection.");
        } else {
            chatPanel.setStatusText("Online: click 'Talk to Buddy' to speak.");
        }
    }

    public void syncAlwaysOnTop(boolean alwaysOnTop) {
        talkBar.syncAlwaysOnTop(alwaysOnTop);
        chatPanel.setAlwaysOnTop(alwaysOnTop);
    }

    public void toggleChatPanel() {
        if (chatPanel.isVisible()) {
            chatPanel.setVisible(false);
        } else {
            chatPanel.setAlwaysOnTop(host.isCatAlwaysOnTop());
            chatPanel.showNearCat(host.getCatWindow());
        }
    }

    public void shutdown() {
        pipelineExecutor.shutdownNow();
        talkBar.shutdown();
        chatPanel.dispose();
    }

    private void handleCapturedAudio(byte[] wavBytes) {
        if (!networkChecker.isOnline()) {
            reportError("No internet connection. Voice assistant requires internet.");
            return;
        }
        if (!config.hasGeminiApiKey()) {
            reportError("Gemini API key is missing. Open Settings -> Voice AI to configure it.");
            return;
        }

        chatPanel.setAlwaysOnTop(host.isCatAlwaysOnTop());
        chatPanel.showNearCat(host.getCatWindow());
        chatPanel.setStatusText("Transcribing Tamil/Tanglish speech...");
        host.setCatVoiceState(VoiceState.THINKING, "Thinking...");

        pipelineExecutor.submit(() -> {
            Consumer<String> retryListener = createRetryListener();
            try {
                String transcript = sttProvider.transcribe(wavBytes, config.getLanguageCode(), retryListener);
                SwingUtilities.invokeLater(() -> {
                    chatPanel.appendUserTranscript(transcript);
                    chatPanel.setStatusText("Understanding request...");
                    host.setCatVoiceState(VoiceState.THINKING, "Thinking...");
                });

                VoiceIntent intent = llmClient.classifyAndRespond(transcript, retryListener);
                SwingUtilities.invokeLater(() -> onIntentReady(intent));
            } catch (VoiceException ex) {
                SwingUtilities.invokeLater(() -> reportError(ex.getMessage()));
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> reportError("Unexpected voice error: " + ex.getMessage()));
            }
        });
    }

    /**
     * Sends typed Tamil/Tanglish text directly to the {@link LlmClient} pipeline, skipping STT.
     */
    public void handleTypedText(String text) {
        if (text == null || text.trim().isEmpty()) {
            return;
        }
        String trimmed = text.trim();
        if (!networkChecker.isOnline()) {
            reportError("No internet connection. Voice/AI assistant requires internet.");
            return;
        }
        if (!config.hasGeminiApiKey()) {
            reportError("Gemini API key is missing. Open Settings -> Voice AI to configure it.");
            return;
        }

        chatPanel.setAlwaysOnTop(host.isCatAlwaysOnTop());
        chatPanel.showNearCat(host.getCatWindow());
        chatPanel.appendUserTranscript(trimmed);
        chatPanel.setStatusText("Understanding request...");
        host.setCatVoiceState(VoiceState.THINKING, "Thinking...");

        pipelineExecutor.submit(() -> {
            Consumer<String> retryListener = createRetryListener();
            try {
                VoiceIntent intent = llmClient.classifyAndRespond(trimmed, retryListener);
                SwingUtilities.invokeLater(() -> onIntentReady(intent));
            } catch (VoiceException ex) {
                SwingUtilities.invokeLater(() -> reportError(ex.getMessage()));
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> reportError("Unexpected AI error: " + ex.getMessage()));
            }
        });
    }

    private Consumer<String> createRetryListener() {
        AtomicBoolean noticeShown = new AtomicBoolean(false);
        return msg -> SwingUtilities.invokeLater(() -> {
            host.setCatVoiceState(VoiceState.THINKING, "Retrying...");
            chatPanel.setStatusText(msg);
            if (noticeShown.compareAndSet(false, true)) {
                chatPanel.appendStatusNotice(msg);
            }
        });
    }

    private void onIntentReady(VoiceIntent intent) {
        if (intent.getType() == VoiceIntent.Type.QUESTION) {
            chatPanel.appendBuddyReply(intent.getReplyText());
            chatPanel.setStatusText("Ready.");
            showTemporaryCatBubble(summarizeForBubble(intent.getReplyText()));
        } else {
            if (commandHandler != null) {
                commandHandler.accept(intent);
            } else {
                chatPanel.appendCommandPreview(intent);
                chatPanel.setStatusText("Command classified (execution arrives in Stage 4).");
                showTemporaryCatBubble("Action: " + intent.getAction());
            }
        }
    }

    private void reportError(String message) {
        chatPanel.setAlwaysOnTop(host.isCatAlwaysOnTop());
        chatPanel.showNearCat(host.getCatWindow());
        chatPanel.appendError(message);
        chatPanel.setStatusText("Error occurred.");
        talkBar.showExternalStatus(message, true);
        host.setCatVoiceState(VoiceState.ERROR, "Oops!");
        scheduleIdleReset();
    }

    private void showTemporaryCatBubble(String text) {
        host.setCatVoiceState(VoiceState.IDLE, text);
        scheduleIdleReset();
    }

    private void scheduleIdleReset() {
        Timer t = new Timer(2600, e -> host.setCatVoiceState(VoiceState.IDLE, null));
        t.setRepeats(false);
        t.start();
    }

    private static String summarizeForBubble(String text) {
        if (text == null) {
            return null;
        }
        String clean = text.trim();
        return clean.length() <= 26 ? clean : clean.substring(0, 23) + "...";
    }
}
