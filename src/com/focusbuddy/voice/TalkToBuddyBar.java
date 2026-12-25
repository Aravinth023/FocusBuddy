package com.focusbuddy.voice;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JWindow;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * Floating voice control bar docked directly near the desktop cat window.
 * Provides the "Talk to Buddy" button, a live microphone level indicator during capture,
 * and quick access to {@link MicTestDialog}.
 *
 * Uses {@code setFocusableWindowState(false)} so clicking it does not steal Windows
 * foreground focus from the user's monitored application.
 */
public class TalkToBuddyBar extends JWindow {

    private static final Color BG_CARD = new Color(32, 32, 40, 240);
    private static final Color BORDER_COLOR = new Color(74, 74, 90);
    private static final Color ACCENT_PINK = new Color(216, 27, 96);
    private static final Color ACCENT_HOVER = new Color(233, 30, 99);
    private static final Color ACCENT_ACTIVE = new Color(240, 98, 146);
    private static final Color BTN_MUTED = new Color(50, 50, 62);
    private static final Color TEXT_LIGHT = new Color(240, 240, 245);
    private static final Color TEXT_MUTED = new Color(165, 165, 180);
    private static final Color ERROR_RED = new Color(239, 83, 80);

    private final VoiceHostBridge host;
    private final AudioRecorder recorder = new AudioRecorder();
    private final ExecutorService audioExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "FocusBuddy-VoiceBarAudio");
        t.setDaemon(true);
        return t;
    });

    private final PillButton talkButton;
    private final PillButton chatButton;
    private final PillButton micTestButton;
    private final MiniLevelBar levelBar;
    private final JLabel statusLabel;
    private final Timer statusClearTimer;
    private final Timer elapsedTimer;

    private Consumer<byte[]> onAudioCapturedListener;
    private Runnable onChatToggleListener;
    private boolean voiceEnabled = true;

    public TalkToBuddyBar(VoiceHostBridge host) {
        this.host = host;

        setFocusableWindowState(false);
        setAlwaysOnTop(host.isCatAlwaysOnTop());
        applyTransparencyIfSupported();

        JPanel root = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setComposite(AlphaComposite.Clear);
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.setComposite(AlphaComposite.SrcOver);

                g2.setColor(BG_CARD);
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 14, 14);
                g2.setColor(BORDER_COLOR);
                g2.setStroke(new BasicStroke(1f));
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 14, 14);
                g2.dispose();
            }
        };
        root.setOpaque(false);
        root.setLayout(new BoxLayout(root, BoxLayout.Y_AXIS));
        root.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));

        JPanel controlsRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 5, 0));
        controlsRow.setOpaque(false);

        talkButton = new PillButton("Talk to Buddy", true);
        talkButton.setPreferredSize(new Dimension(116, 28));
        talkButton.addActionListener(e -> onTalkButtonClicked());

        chatButton = new PillButton("Chat", false);
        chatButton.setToolTipText("Show or hide Voice Chat window");
        chatButton.setPreferredSize(new Dimension(46, 28));
        chatButton.addActionListener(e -> {
            if (onChatToggleListener != null) {
                onChatToggleListener.run();
            }
        });

        micTestButton = new PillButton("Mic", false);
        micTestButton.setToolTipText("Test microphone input and playback");
        micTestButton.setPreferredSize(new Dimension(40, 28));
        micTestButton.addActionListener(e -> openMicTest());

        controlsRow.add(talkButton);
        controlsRow.add(chatButton);
        controlsRow.add(micTestButton);
        root.add(controlsRow);

        levelBar = new MiniLevelBar();
        levelBar.setVisible(false);
        levelBar.setPreferredSize(new Dimension(170, 5));
        levelBar.setMaximumSize(new Dimension(170, 5));
        root.add(Box.createVerticalStrut(4));
        root.add(levelBar);

        statusLabel = new JLabel("", SwingConstants.CENTER);
        statusLabel.setForeground(TEXT_MUTED);
        statusLabel.setFont(new Font("SansSerif", Font.PLAIN, 10));
        statusLabel.setAlignmentX(CENTER_ALIGNMENT);
        statusLabel.setVisible(false);
        root.add(Box.createVerticalStrut(2));
        root.add(statusLabel);

        setContentPane(root);
        pack();

        statusClearTimer = new Timer(4500, e -> {
            if (!recorder.isRecording() && voiceEnabled) {
                statusLabel.setVisible(false);
                pack();
                repositionNearCat();
            }
        });
        statusClearTimer.setRepeats(false);

        elapsedTimer = new Timer(100, e -> {
            if (recorder.isRecording()) {
                double sec = recorder.getElapsedMillis() / 1000.0;
                talkButton.setText(String.format("Stop (%.1fs)", sec));
            }
        });

        attachToCatWindow();
    }

    /**
     * Registers a callback invoked on the Swing EDT when a WAV recording finishes.
     * Stage 3 will attach the STT -> LLM -> Command/TTS pipeline here.
     */
    public void setOnAudioCapturedListener(Consumer<byte[]> listener) {
        this.onAudioCapturedListener = listener;
    }

    public void setOnChatToggleListener(Runnable listener) {
        this.onChatToggleListener = listener;
    }

    public void showExternalStatus(String text, boolean isError) {
        if (!voiceEnabled && isError) {
            return;
        }
        String display = (text != null && text.length() > 38) ? text.substring(0, 35) + "..." : text;
        showStatus(display, isError);
    }

    /**
     * Enables or disables the "Talk to Buddy" button (e.g. when internet is unavailable).
     */
    public void setVoiceEnabled(boolean enabled, String reason) {
        this.voiceEnabled = enabled;
        talkButton.setEnabled(enabled);
        if (!enabled) {
            if (recorder.isRecording()) {
                handleCaptureError(reason != null ? reason : "Offline - Voice disabled");
            }
            talkButton.setToolTipText(reason != null ? reason : "Internet required for Voice AI");
            String msg = (reason != null && !reason.isEmpty()) ? reason : "Offline - Voice disabled";
            showPersistentStatus(msg, true);
        } else {
            talkButton.setToolTipText("Click to speak with FocusBuddy");
            if (!recorder.isRecording() && statusLabel.isVisible()) {
                statusLabel.setVisible(false);
                pack();
                repositionNearCat();
            }
        }
    }

    public void syncAlwaysOnTop(boolean alwaysOnTop) {
        setAlwaysOnTop(alwaysOnTop);
    }

    public void shutdown() {
        elapsedTimer.stop();
        statusClearTimer.stop();
        if (recorder.isRecording()) {
            recorder.stopRecording();
        }
        audioExecutor.shutdownNow();
        dispose();
    }

    private void attachToCatWindow() {
        Window catWindow = host.getCatWindow();
        if (catWindow == null) {
            return;
        }
        catWindow.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentMoved(ComponentEvent e) {
                repositionNearCat();
            }

            @Override
            public void componentResized(ComponentEvent e) {
                repositionNearCat();
            }

            @Override
            public void componentShown(ComponentEvent e) {
                repositionNearCat();
                setVisible(true);
            }

            @Override
            public void componentHidden(ComponentEvent e) {
                setVisible(false);
            }
        });

        repositionNearCat();
        if (catWindow.isVisible()) {
            setVisible(true);
        }
    }

    public void repositionNearCat() {
        Window catWindow = host.getCatWindow();
        if (catWindow == null) {
            return;
        }
        int barW = getWidth();
        int barH = getHeight();
        int x = catWindow.getX() + (catWindow.getWidth() - barW) / 2;
        int y = catWindow.getY() + catWindow.getHeight() + 4;

        Rectangle screenBounds = GraphicsEnvironment.getLocalGraphicsEnvironment()
                .getMaximumWindowBounds();
        if (y + barH > screenBounds.y + screenBounds.height) {
            y = catWindow.getY() - barH - 4;
        }
        x = Math.max(screenBounds.x, Math.min(x, screenBounds.x + screenBounds.width - barW));
        y = Math.max(screenBounds.y, y);
        setLocation(x, y);
    }

    private void onTalkButtonClicked() {
        if (!voiceEnabled) {
            return;
        }
        if (!recorder.isRecording()) {
            startVoiceCapture();
        } else {
            stopVoiceCapture();
        }
    }

    private void startVoiceCapture() {
        talkButton.setEnabled(false);
        statusClearTimer.stop();
        showStatus("Listening...", false);

        audioExecutor.submit(() -> {
            try {
                recorder.startRecording(
                        level -> SwingUtilities.invokeLater(() -> levelBar.setLevel(level)),
                        err -> SwingUtilities.invokeLater(() -> handleCaptureError(err))
                );
                SwingUtilities.invokeLater(() -> {
                    talkButton.setText("Stop (0.0s)");
                    talkButton.setActiveRecording(true);
                    talkButton.setEnabled(true);
                    levelBar.setVisible(true);
                    pack();
                    repositionNearCat();
                    elapsedTimer.start();
                    host.setCatVoiceState(VoiceState.LISTENING, "Listening...");
                });
            } catch (VoiceException ex) {
                SwingUtilities.invokeLater(() -> handleCaptureError(ex.getMessage()));
            }
        });
    }

    private void stopVoiceCapture() {
        elapsedTimer.stop();
        talkButton.setEnabled(false);
        talkButton.setActiveRecording(false);
        talkButton.setText("Processing...");
        levelBar.setLevel(0.0);
        levelBar.setVisible(false);
        pack();
        repositionNearCat();

        audioExecutor.submit(() -> {
            byte[] wavBytes = recorder.stopRecording();
            SwingUtilities.invokeLater(() -> {
                talkButton.setText("Talk to Buddy");
                talkButton.setEnabled(voiceEnabled);
                if (onAudioCapturedListener != null) {
                    if (wavBytes.length > 44) {
                        double sec = AudioRecorder.estimateWavDurationSeconds(wavBytes);
                        int kb = Math.max(1, wavBytes.length / 1024);
                        showStatus(String.format("Captured %.1fs (%d KB)", sec, kb), false);
                    }
                    onAudioCapturedListener.accept(wavBytes);
                    return;
                }

                if (wavBytes.length <= 44) {
                    host.setCatVoiceState(VoiceState.IDLE, null);
                    showStatus("No audio captured.", true);
                    return;
                }

                double sec = AudioRecorder.estimateWavDurationSeconds(wavBytes);
                int kb = Math.max(1, wavBytes.length / 1024);
                showStatus(String.format("Captured %.1fs (%d KB)", sec, kb), false);
                host.setCatVoiceState(VoiceState.IDLE, "Heard " + String.format("%.1fs!", sec));
                Timer clearBubble = new Timer(1800, ev -> host.setCatVoiceState(VoiceState.IDLE, null));
                clearBubble.setRepeats(false);
                clearBubble.start();
            });
        });
    }

    private void handleCaptureError(String message) {
        elapsedTimer.stop();
        levelBar.setLevel(0.0);
        levelBar.setVisible(false);
        talkButton.setActiveRecording(false);
        talkButton.setText("Talk to Buddy");
        talkButton.setEnabled(voiceEnabled);
        host.setCatVoiceState(VoiceState.ERROR, "Mic error");
        showStatus(message, true);
    }

    private void showStatus(String text, boolean isError) {
        statusLabel.setText(text);
        statusLabel.setForeground(isError ? ERROR_RED : TEXT_MUTED);
        statusLabel.setVisible(true);
        pack();
        repositionNearCat();
        statusClearTimer.restart();
    }

    private void showPersistentStatus(String text, boolean isError) {
        statusClearTimer.stop();
        statusLabel.setText(text);
        statusLabel.setForeground(isError ? ERROR_RED : TEXT_MUTED);
        statusLabel.setVisible(true);
        pack();
        repositionNearCat();
    }

    private void openMicTest() {
        if (recorder.isRecording()) {
            stopVoiceCapture();
        }
        MicTestDialog dialog = new MicTestDialog(host.getOwnerFrame());
        dialog.setVisible(true);
    }

    private void applyTransparencyIfSupported() {
        try {
            GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
            GraphicsDevice gd = ge.getDefaultScreenDevice();
            if (gd.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT)) {
                setBackground(new Color(0, 0, 0, 0));
            }
        } catch (Exception ignored) {}
    }

    private static class PillButton extends JButton {
        private final boolean accent;
        private boolean activeRecording = false;

        PillButton(String text, boolean accent) {
            super(text);
            this.accent = accent;
            setFocusPainted(false);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setOpaque(false);
            setForeground(TEXT_LIGHT);
            setFont(new Font("SansSerif", Font.BOLD, 11));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        }

        void setActiveRecording(boolean activeRecording) {
            this.activeRecording = activeRecording;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Color bg;
            if (!isEnabled()) {
                bg = new Color(45, 45, 52);
            } else if (activeRecording) {
                bg = getModel().isRollover() ? ACCENT_HOVER : ACCENT_ACTIVE;
            } else if (accent) {
                bg = getModel().isRollover() ? ACCENT_HOVER : ACCENT_PINK;
            } else {
                bg = getModel().isRollover() ? new Color(66, 66, 80) : BTN_MUTED;
            }
            g2.setColor(bg);
            g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 10, 10);
            g2.dispose();
            setForeground(isEnabled() ? TEXT_LIGHT : new Color(130, 130, 140));
            super.paintComponent(g);
        }
    }

    private static class MiniLevelBar extends JPanel {
        private double level = 0.0;

        MiniLevelBar() {
            setOpaque(false);
        }

        void setLevel(double level) {
            this.level = Math.max(0.0, Math.min(1.0, level));
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(new Color(52, 52, 64));
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 4, 4);
            int fillW = (int) Math.round(getWidth() * level);
            g2.setColor(ACCENT_ACTIVE);
            g2.fillRoundRect(0, 0, Math.max(0, fillW), getHeight(), 4, 4);
            g2.dispose();
        }
    }
}
