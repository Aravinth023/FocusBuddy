package com.focusbuddy.voice;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.sound.sampled.Clip;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * Dark-themed modal dialog for testing microphone availability, live input levels,
 * and audio playback using {@link AudioRecorder}.
 */
public class MicTestDialog extends JDialog {

    private static final Color BG_DARK = new Color(26, 26, 32);
    private static final Color PANEL_DARK = new Color(36, 36, 44);
    private static final Color BORDER_COLOR = new Color(64, 64, 76);
    private static final Color ACCENT_PINK = new Color(240, 98, 146);
    private static final Color TEXT_LIGHT = new Color(240, 240, 245);
    private static final Color TEXT_MUTED = new Color(155, 155, 168);

    private final AudioRecorder recorder = new AudioRecorder();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "FocusBuddy-MicTestWorker");
        t.setDaemon(true);
        return t;
    });

    private final JLabel deviceStatusLabel;
    private final JLabel recordingStatusLabel;
    private final LevelMeterPanel levelMeter;
    private final JButton recordBtn;
    private final JButton playBtn;
    private final JButton closeBtn;
    private final Timer elapsedTimer;

    private byte[] lastCapturedWav;
    private Clip activePlaybackClip;

    public MicTestDialog(Frame owner) {
        super(owner, "Microphone Test", true);
        setSize(380, 250);
        setResizable(false);
        setLocationRelativeTo(owner);
        getContentPane().setBackground(BG_DARK);
        setLayout(new BorderLayout());

        JPanel main = new JPanel();
        main.setLayout(new BoxLayout(main, BoxLayout.Y_AXIS));
        main.setBackground(BG_DARK);
        main.setBorder(BorderFactory.createEmptyBorder(14, 16, 12, 16));

        JLabel title = new JLabel("MICROPHONE CHECK (16 kHz / 16-bit Mono)");
        title.setForeground(TEXT_MUTED);
        title.setFont(new Font("SansSerif", Font.BOLD, 10));
        main.add(title);
        main.add(Box.createVerticalStrut(6));

        boolean micOk = recorder.isMicrophoneAvailable();
        deviceStatusLabel = new JLabel(micOk
                ? "Mic Status: Ready (Compatible input detected)"
                : "Mic Status: No compatible microphone detected");
        deviceStatusLabel.setForeground(micOk ? new Color(129, 199, 132) : new Color(239, 83, 80));
        deviceStatusLabel.setFont(new Font("SansSerif", Font.BOLD, 12));
        main.add(deviceStatusLabel);
        main.add(Box.createVerticalStrut(12));

        levelMeter = new LevelMeterPanel();
        levelMeter.setMaximumSize(new Dimension(4000, 18));
        levelMeter.setPreferredSize(new Dimension(330, 18));
        main.add(levelMeter);
        main.add(Box.createVerticalStrut(8));

        recordingStatusLabel = new JLabel("Click 'Start Test' and speak into your microphone.");
        recordingStatusLabel.setForeground(TEXT_LIGHT);
        recordingStatusLabel.setFont(new Font("SansSerif", Font.PLAIN, 12));
        main.add(recordingStatusLabel);
        main.add(Box.createVerticalGlue());

        add(main, BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        buttons.setBackground(PANEL_DARK);
        buttons.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, BORDER_COLOR));

        recordBtn = styledButton("Start Test", true);
        recordBtn.setEnabled(micOk);
        playBtn = styledButton("Play Sample", false);
        playBtn.setEnabled(false);
        closeBtn = styledButton("Close", false);

        buttons.add(recordBtn);
        buttons.add(playBtn);
        buttons.add(closeBtn);
        add(buttons, BorderLayout.SOUTH);

        elapsedTimer = new Timer(100, e -> {
            if (recorder.isRecording()) {
                double sec = recorder.getElapsedMillis() / 1000.0;
                recordingStatusLabel.setText(String.format("Recording... %.1fs (speak now)", sec));
            }
        });

        recordBtn.addActionListener(e -> toggleTestRecording());
        playBtn.addActionListener(e -> playSample());
        closeBtn.addActionListener(e -> closeDialog());

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                cleanup();
            }
        });
    }

    private void toggleTestRecording() {
        if (!recorder.isRecording()) {
            stopActivePlayback();
            recordBtn.setEnabled(false);
            playBtn.setEnabled(false);
            recordingStatusLabel.setText("Opening microphone...");

            worker.submit(() -> {
                try {
                    recorder.startRecording(
                            level -> SwingUtilities.invokeLater(() -> levelMeter.setLevel(level)),
                            err -> SwingUtilities.invokeLater(() -> onCaptureFailure(err))
                    );
                    SwingUtilities.invokeLater(() -> {
                        recordBtn.setText("Stop Test");
                        recordBtn.setEnabled(true);
                        elapsedTimer.start();
                    });
                } catch (VoiceException ex) {
                    SwingUtilities.invokeLater(() -> onCaptureFailure(ex.getMessage()));
                }
            });
        } else {
            recordBtn.setEnabled(false);
            elapsedTimer.stop();
            recordingStatusLabel.setText("Finalizing sample...");

            worker.submit(() -> {
                byte[] wav = recorder.stopRecording();
                SwingUtilities.invokeLater(() -> {
                    levelMeter.setLevel(0.0);
                    recordBtn.setText("Start Test");
                    recordBtn.setEnabled(true);
                    if (wav.length > 44) {
                        lastCapturedWav = wav;
                        double sec = AudioRecorder.estimateWavDurationSeconds(wav);
                        int kb = Math.max(1, wav.length / 1024);
                        recordingStatusLabel.setText(String.format("Captured %.1fs (%d KB). Click 'Play Sample'.", sec, kb));
                        playBtn.setEnabled(true);
                    } else {
                        recordingStatusLabel.setText("No audio was captured. Try speaking louder.");
                        playBtn.setEnabled(false);
                    }
                });
            });
        }
    }

    private void onCaptureFailure(String message) {
        elapsedTimer.stop();
        levelMeter.setLevel(0.0);
        recordBtn.setText("Start Test");
        recordBtn.setEnabled(recorder.isMicrophoneAvailable());
        recordingStatusLabel.setForeground(new Color(239, 83, 80));
        recordingStatusLabel.setText(message);
    }

    private void playSample() {
        if (lastCapturedWav == null || lastCapturedWav.length <= 44) {
            return;
        }
        stopActivePlayback();
        playBtn.setEnabled(false);
        recordingStatusLabel.setForeground(TEXT_LIGHT);
        recordingStatusLabel.setText("Playing back captured sample...");

        activePlaybackClip = AudioRecorder.playWavAsync(
                lastCapturedWav,
                () -> SwingUtilities.invokeLater(() -> {
                    playBtn.setEnabled(true);
                    recordingStatusLabel.setText("Playback finished. Mic test passed!");
                }),
                err -> SwingUtilities.invokeLater(() -> {
                    playBtn.setEnabled(true);
                    recordingStatusLabel.setForeground(new Color(239, 83, 80));
                    recordingStatusLabel.setText(err);
                })
        );
    }

    private void stopActivePlayback() {
        if (activePlaybackClip != null) {
            try {
                activePlaybackClip.stop();
                activePlaybackClip.close();
            } catch (Exception ignored) {}
            activePlaybackClip = null;
        }
    }

    private void closeDialog() {
        cleanup();
        dispose();
    }

    private void cleanup() {
        elapsedTimer.stop();
        stopActivePlayback();
        if (recorder.isRecording()) {
            recorder.stopRecording();
        }
        worker.shutdownNow();
    }

    private JButton styledButton(String text, boolean accent) {
        JButton btn = new JButton(text);
        btn.setFocusPainted(false);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.setFont(new Font("SansSerif", Font.BOLD, 11));
        btn.setForeground(TEXT_LIGHT);
        btn.setBackground(accent ? new Color(216, 27, 96) : new Color(50, 50, 62));
        btn.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(accent ? ACCENT_PINK : BORDER_COLOR),
                BorderFactory.createEmptyBorder(6, 12, 6, 12)
        ));
        return btn;
    }

    private static class LevelMeterPanel extends JPanel {
        private double level = 0.0;

        LevelMeterPanel() {
            setBackground(PANEL_DARK);
            setBorder(BorderFactory.createLineBorder(BORDER_COLOR));
        }

        void setLevel(double level) {
            this.level = Math.max(0.0, Math.min(1.0, level));
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth() - 4;
            int h = getHeight() - 4;
            int fillW = (int) Math.round(w * level);
            g2.setColor(ACCENT_PINK);
            g2.fillRoundRect(2, 2, Math.max(0, fillW), Math.max(0, h), 6, 6);
            g2.dispose();
        }
    }
}
