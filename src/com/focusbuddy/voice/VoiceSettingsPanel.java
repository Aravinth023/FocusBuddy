package com.focusbuddy.voice;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/**
 * Dark-themed "Voice AI" settings tab panel for configuring Gemini and YouTube API keys,
 * speech language, TTS preference, microphone test, and network connectivity checks.
 */
public class VoiceSettingsPanel extends JPanel {

    private static final Color BG_DARK = new Color(26, 26, 32);
    private static final Color PANEL_DARK = new Color(36, 36, 44);
    private static final Color FIELD_DARK = new Color(50, 50, 62);
    private static final Color BORDER_COLOR = new Color(64, 64, 76);
    private static final Color ACCENT_PINK = new Color(240, 98, 146);
    private static final Color TEXT_LIGHT = new Color(240, 240, 245);
    private static final Color TEXT_MUTED = new Color(155, 155, 168);
    private static final Color ONLINE_GREEN = new Color(129, 199, 132);
    private static final Color OFFLINE_RED = new Color(239, 83, 80);

    private final JPasswordField geminiKeyField;
    private final JPasswordField youtubeKeyField;
    private final JCheckBox showGeminiBox;
    private final JCheckBox showYoutubeBox;
    private final char geminiEchoChar;
    private final char youtubeEchoChar;
    private final JTextField llmModelField;
    private final JTextField sttModelField;
    private final JTextField ttsModelField;
    private final JTextField fallbackModelField;
    private final JTextField languageField;
    private final JCheckBox ttsEnabledBox;
    private final JLabel connectionStatusLabel;
    private final JButton checkConnBtn;

    private final NetworkChecker networkChecker;
    private final Consumer<Boolean> onConnectionChecked;

    public VoiceSettingsPanel(
            Frame owner,
            VoiceConfigManager config,
            NetworkChecker networkChecker,
            Consumer<Boolean> onConnectionChecked
    ) {
        this.networkChecker = networkChecker;
        this.onConnectionChecked = onConnectionChecked;

        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setBackground(BG_DARK);
        setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        JPanel form = new JPanel(new GridBagLayout());
        form.setBackground(BG_DARK);
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(5, 4, 5, 4);
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.anchor = GridBagConstraints.WEST;

        // Gemini API Key
        geminiKeyField = new JPasswordField(config.getStoredGeminiApiKey());
        styleField(geminiKeyField);
        geminiEchoChar = geminiKeyField.getEchoChar();
        showGeminiBox = showToggleBox(geminiKeyField, geminiEchoChar);
        addKeyRow(form, gbc, 0, "Gemini API Key (STT/LLM/TTS):", geminiKeyField, showGeminiBox);

        // YouTube Data API v3 Key
        youtubeKeyField = new JPasswordField(config.getYoutubeApiKey());
        styleField(youtubeKeyField);
        youtubeEchoChar = youtubeKeyField.getEchoChar();
        showYoutubeBox = showToggleBox(youtubeKeyField, youtubeEchoChar);
        addKeyRow(form, gbc, 1, "YouTube Data API v3 Key:", youtubeKeyField, showYoutubeBox);

        // Configurable Gemini Models (LLM, STT, TTS)
        llmModelField = new JTextField(config.getLlmModel());
        styleField(llmModelField);
        addSimpleRow(form, gbc, 2, "LLM Model:", llmModelField);

        sttModelField = new JTextField(config.getSttModel());
        styleField(sttModelField);
        addSimpleRow(form, gbc, 3, "STT Model (Audio Input):", sttModelField);

        ttsModelField = new JTextField(config.getTtsModel());
        styleField(ttsModelField);
        addSimpleRow(form, gbc, 4, "TTS Model (Speech):", ttsModelField);

        fallbackModelField = new JTextField(config.getFallbackModel());
        styleField(fallbackModelField);
        fallbackModelField.setToolTipText("Optional backup model (e.g. gemini-3.6-flash) tried if primary fails after retries");
        addSimpleRow(form, gbc, 5, "Fallback Model (Optional):", fallbackModelField);

        // Speech Language
        languageField = new JTextField(config.getLanguageCode());
        styleField(languageField);
        addSimpleRow(form, gbc, 6, "Speech Language:", languageField);

        add(form);
        add(Box.createVerticalStrut(6));

        ttsEnabledBox = new JCheckBox("Enable Tamil Voice Replies (TTS)", config.isTtsEnabled());
        ttsEnabledBox.setForeground(TEXT_LIGHT);
        ttsEnabledBox.setOpaque(false);
        ttsEnabledBox.setAlignmentX(LEFT_ALIGNMENT);
        add(ttsEnabledBox);
        add(Box.createVerticalStrut(10));

        // Tools card: Mic Test + Connection Check
        JPanel toolsCard = new JPanel(new BorderLayout(8, 8));
        toolsCard.setBackground(PANEL_DARK);
        toolsCard.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER_COLOR),
                BorderFactory.createEmptyBorder(8, 10, 8, 10)
        ));
        toolsCard.setMaximumSize(new Dimension(4000, 74));
        toolsCard.setAlignmentX(LEFT_ALIGNMENT);

        JPanel btnRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        btnRow.setOpaque(false);

        JButton micTestBtn = styledButton("Test Microphone", true);
        micTestBtn.addActionListener(e -> {
            MicTestDialog dialog = new MicTestDialog(owner);
            dialog.setVisible(true);
        });

        checkConnBtn = styledButton("Check Internet", false);
        checkConnBtn.addActionListener(e -> runManualConnectionCheck());

        btnRow.add(micTestBtn);
        btnRow.add(checkConnBtn);
        toolsCard.add(btnRow, BorderLayout.NORTH);

        connectionStatusLabel = new JLabel();
        connectionStatusLabel.setFont(new Font("SansSerif", Font.BOLD, 11));
        updateConnectionLabel(networkChecker.isOnline());
        toolsCard.add(connectionStatusLabel, BorderLayout.SOUTH);

        add(toolsCard);
        add(Box.createVerticalStrut(8));

        String noteText = config.isUsingGeminiEnvFallback()
                ? "Using GEMINI_API_KEY env fallback. Saved keys stay in data/voice-config.properties (git-ignored)."
                : "API keys are saved locally in data/voice-config.properties (ignored by Git).";
        JLabel noteLabel = new JLabel(noteText);
        noteLabel.setForeground(TEXT_MUTED);
        noteLabel.setFont(new Font("SansSerif", Font.PLAIN, 10));
        noteLabel.setAlignmentX(LEFT_ALIGNMENT);
        add(noteLabel);
        add(Box.createVerticalGlue());
    }

    /**
     * Persists edited values into {@link VoiceConfigManager} and re-masks API key fields.
     */
    public void saveTo(VoiceConfigManager config) {
        config.setGeminiApiKey(new String(geminiKeyField.getPassword()));
        config.setYoutubeApiKey(new String(youtubeKeyField.getPassword()));
        config.setLlmModel(llmModelField.getText());
        config.setSttModel(sttModelField.getText());
        config.setTtsModel(ttsModelField.getText());
        config.setFallbackModel(fallbackModelField.getText());
        config.setLanguageCode(languageField.getText());
        config.setTtsEnabled(ttsEnabledBox.isSelected());
        config.save();
        maskKeyFields();
    }

    private void maskKeyFields() {
        showGeminiBox.setSelected(false);
        showYoutubeBox.setSelected(false);
        geminiKeyField.setEchoChar(geminiEchoChar);
        youtubeKeyField.setEchoChar(youtubeEchoChar);
    }

    private void runManualConnectionCheck() {
        checkConnBtn.setEnabled(false);
        connectionStatusLabel.setForeground(TEXT_MUTED);
        connectionStatusLabel.setText("Internet Status: Checking...");

        Thread t = new Thread(() -> {
            boolean online = networkChecker.checkOnlineNow();
            SwingUtilities.invokeLater(() -> {
                checkConnBtn.setEnabled(true);
                updateConnectionLabel(online);
                if (onConnectionChecked != null) {
                    onConnectionChecked.accept(online);
                }
            });
        }, "FocusBuddy-ManualNetCheck");
        t.setDaemon(true);
        t.start();
    }

    private void updateConnectionLabel(boolean online) {
        if (online) {
            connectionStatusLabel.setForeground(ONLINE_GREEN);
            connectionStatusLabel.setText("Internet Status: Online (Voice AI ready)");
        } else {
            connectionStatusLabel.setForeground(OFFLINE_RED);
            connectionStatusLabel.setText("Internet Status: Offline (Voice button disabled)");
        }
    }

    private void addKeyRow(
            JPanel form,
            GridBagConstraints gbc,
            int row,
            String labelText,
            JPasswordField field,
            JCheckBox showBox
    ) {
        gbc.gridy = row;
        gbc.gridx = 0;
        gbc.weightx = 0.0;
        form.add(fieldLabel(labelText), gbc);

        gbc.gridx = 1;
        gbc.weightx = 1.0;
        form.add(field, gbc);

        gbc.gridx = 2;
        gbc.weightx = 0.0;
        form.add(showBox, gbc);
    }

    private void addSimpleRow(
            JPanel form,
            GridBagConstraints gbc,
            int row,
            String labelText,
            JTextField field
    ) {
        gbc.gridy = row;
        gbc.gridx = 0;
        gbc.weightx = 0.0;
        form.add(fieldLabel(labelText), gbc);

        gbc.gridx = 1;
        gbc.weightx = 1.0;
        gbc.gridwidth = 2;
        form.add(field, gbc);
        gbc.gridwidth = 1;
    }

    private JLabel fieldLabel(String text) {
        JLabel label = new JLabel(text);
        label.setForeground(TEXT_LIGHT);
        label.setFont(new Font("SansSerif", Font.PLAIN, 12));
        return label;
    }

    private void styleField(JTextField field) {
        field.setBackground(FIELD_DARK);
        field.setForeground(TEXT_LIGHT);
        field.setCaretColor(TEXT_LIGHT);
        field.setPreferredSize(new Dimension(180, 26));
        field.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER_COLOR),
                BorderFactory.createEmptyBorder(3, 6, 3, 6)
        ));
    }

    private JCheckBox showToggleBox(JPasswordField field, char defaultEcho) {
        JCheckBox box = new JCheckBox("Show");
        box.setForeground(TEXT_MUTED);
        box.setFont(new Font("SansSerif", Font.PLAIN, 11));
        box.setOpaque(false);
        box.addActionListener(e -> field.setEchoChar(box.isSelected() ? (char) 0 : defaultEcho));
        return box;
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
                BorderFactory.createEmptyBorder(5, 10, 5, 10)
        ));
        return btn;
    }
}
