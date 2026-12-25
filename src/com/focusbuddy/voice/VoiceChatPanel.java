package com.focusbuddy.voice;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.text.DefaultEditorKit;

/**
 * Dark-themed floating chat panel displaying the user's Tamil/Tanglish speech
 * transcripts, FocusBuddy's text replies / classified command JSON, and error messages.
 */
public class VoiceChatPanel extends JDialog {

    private static final Color BG_DARK = new Color(26, 26, 32);
    private static final Color PANEL_DARK = new Color(36, 36, 44);
    private static final Color USER_BUBBLE = new Color(48, 52, 68);
    private static final Color BUDDY_BUBBLE = new Color(46, 36, 48);
    private static final Color ERROR_BUBBLE = new Color(64, 34, 38);
    private static final Color BORDER_COLOR = new Color(64, 64, 76);
    private static final Color ACCENT_PINK = new Color(240, 98, 146);
    private static final Color FIELD_DARK = new Color(50, 50, 62);
    private static final Color ACCENT_BTN = new Color(216, 27, 96);
    private static final Color TEXT_LIGHT = new Color(240, 240, 245);
    private static final Color TEXT_MUTED = new Color(165, 165, 180);
    private static final Color ERROR_TEXT = new Color(255, 138, 128);

    private final Font uiFont;
    private final Font headerFont;
    private final JPanel messagesContainer;
    private final JScrollPane scrollPane;
    private final JLabel statusLabel;
    private final JTextField inputField;
    private final JButton sendButton;
    private Consumer<String> onTextSubmittedListener;
    private Point dragOrigin;
    private boolean positionedOnce = false;

    public VoiceChatPanel(Frame owner) {
        super(owner, "Buddy Voice Chat", false);
        setUndecorated(true);
        setSize(340, 360);
        setAutoRequestFocus(false);
        getContentPane().setBackground(BG_DARK);

        String fontName = pickTamilCapableFont();
        this.uiFont = new Font(fontName, Font.PLAIN, 12);
        this.headerFont = new Font(fontName, Font.BOLD, 11);

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(BG_DARK);
        root.setBorder(BorderFactory.createLineBorder(BORDER_COLOR, 1));

        // Title bar
        JPanel titleBar = new JPanel(new BorderLayout());
        titleBar.setBackground(PANEL_DARK);
        titleBar.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 8));

        JLabel titleLabel = new JLabel("\u25CF Buddy Voice Chat (ta-IN)");
        titleLabel.setForeground(ACCENT_PINK);
        titleLabel.setFont(new Font(fontName, Font.BOLD, 12));
        titleBar.add(titleLabel, BorderLayout.WEST);

        JPanel titleButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        titleButtons.setOpaque(false);
        JButton clearBtn = miniButton("Clear");
        JButton closeBtn = miniButton("X");
        clearBtn.addActionListener(e -> clearMessages());
        closeBtn.addActionListener(e -> setVisible(false));
        titleButtons.add(clearBtn);
        titleButtons.add(closeBtn);
        titleBar.add(titleButtons, BorderLayout.EAST);

        MouseAdapter dragHandler = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                dragOrigin = e.getPoint();
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                Point screen = e.getLocationOnScreen();
                setLocation(screen.x - dragOrigin.x, screen.y - dragOrigin.y);
            }
        };
        titleBar.addMouseListener(dragHandler);
        titleBar.addMouseMotionListener(dragHandler);
        root.add(titleBar, BorderLayout.NORTH);

        // Messages list
        messagesContainer = new JPanel();
        messagesContainer.setLayout(new BoxLayout(messagesContainer, BoxLayout.Y_AXIS));
        messagesContainer.setBackground(BG_DARK);
        messagesContainer.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        scrollPane = new JScrollPane(messagesContainer);
        scrollPane.setBorder(BorderFactory.createEmptyBorder());
        scrollPane.getViewport().setBackground(BG_DARK);
        scrollPane.getVerticalScrollBar().setUnitIncrement(14);
        root.add(scrollPane, BorderLayout.CENTER);

        // Bottom area: text input row + status bar
        JPanel bottomPanel = new JPanel(new BorderLayout(0, 0));
        bottomPanel.setBackground(PANEL_DARK);
        bottomPanel.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, BORDER_COLOR));

        JPanel inputRow = new JPanel(new BorderLayout(6, 0));
        inputRow.setBackground(PANEL_DARK);
        inputRow.setBorder(BorderFactory.createEmptyBorder(6, 8, 4, 8));

        inputField = new JTextField();
        inputField.setBackground(FIELD_DARK);
        inputField.setForeground(TEXT_LIGHT);
        inputField.setCaretColor(TEXT_LIGHT);
        inputField.setFont(uiFont);
        inputField.setToolTipText("Type Tamil or Tanglish (Ctrl+V to paste) and press Enter");
        inputField.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER_COLOR),
                BorderFactory.createEmptyBorder(5, 8, 5, 8)
        ));
        inputField.addActionListener(e -> submitTypedMessage());

        JPopupMenu contextMenu = new JPopupMenu();
        JMenuItem pasteItem = new JMenuItem(new DefaultEditorKit.PasteAction());
        pasteItem.setText("Paste");
        contextMenu.add(pasteItem);
        inputField.setComponentPopupMenu(contextMenu);

        sendButton = new JButton("Send");
        sendButton.setFocusPainted(false);
        sendButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        sendButton.setFont(new Font(fontName, Font.BOLD, 11));
        sendButton.setForeground(TEXT_LIGHT);
        sendButton.setBackground(ACCENT_BTN);
        sendButton.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ACCENT_PINK),
                BorderFactory.createEmptyBorder(5, 12, 5, 12)
        ));
        sendButton.addActionListener(e -> submitTypedMessage());

        inputRow.add(inputField, BorderLayout.CENTER);
        inputRow.add(sendButton, BorderLayout.EAST);
        bottomPanel.add(inputRow, BorderLayout.NORTH);

        statusLabel = new JLabel("Speak or type in Tamil / Tanglish and press Enter.");
        statusLabel.setForeground(TEXT_MUTED);
        statusLabel.setFont(new Font(fontName, Font.PLAIN, 10));
        statusLabel.setBorder(BorderFactory.createEmptyBorder(2, 10, 5, 10));
        statusLabel.setOpaque(false);
        bottomPanel.add(statusLabel, BorderLayout.SOUTH);

        root.add(bottomPanel, BorderLayout.SOUTH);

        setContentPane(root);
    }

    public void setOnTextSubmittedListener(Consumer<String> listener) {
        this.onTextSubmittedListener = listener;
    }

    private void submitTypedMessage() {
        String text = inputField.getText();
        if (text == null || text.trim().isEmpty()) {
            return;
        }
        String trimmed = text.trim();
        inputField.setText("");
        if (onTextSubmittedListener != null) {
            onTextSubmittedListener.accept(trimmed);
        }
    }

    public void appendUserTranscript(String transcript) {
        appendMessageCard("YOU", transcript, USER_BUBBLE, BORDER_COLOR, TEXT_LIGHT);
    }

    public void appendBuddyReply(String reply) {
        appendMessageCard("BUDDY", reply, BUDDY_BUBBLE, ACCENT_PINK, TEXT_LIGHT);
    }

    public void appendCommandPreview(VoiceIntent intent) {
        appendMessageCard("COMMAND", intent.toCommandJson(), BUDDY_BUBBLE, ACCENT_PINK, TEXT_LIGHT);
    }

    public void appendError(String errorMessage) {
        appendMessageCard("ERROR", errorMessage, ERROR_BUBBLE, ERROR_TEXT, ERROR_TEXT);
    }

    public void appendStatusNotice(String message) {
        appendMessageCard("STATUS", message, PANEL_DARK, BORDER_COLOR, TEXT_MUTED);
    }

    public void setStatusText(String status) {
        statusLabel.setText(status);
    }

    public void clearMessages() {
        messagesContainer.removeAll();
        messagesContainer.revalidate();
        messagesContainer.repaint();
    }

    public void showNearCat(Window catWindow) {
        if (!positionedOnce && catWindow != null) {
            Rectangle bounds = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            int x = catWindow.getX() + catWindow.getWidth() + 12;
            if (x + getWidth() > bounds.x + bounds.width) {
                x = catWindow.getX() - getWidth() - 12;
            }
            x = Math.max(bounds.x, Math.min(x, bounds.x + bounds.width - getWidth()));
            int y = Math.max(bounds.y, Math.min(catWindow.getY(), bounds.y + bounds.height - getHeight()));
            setLocation(x, y);
            positionedOnce = true;
        }
        if (!isVisible()) {
            setVisible(true);
        }
    }

    private void appendMessageCard(String sender, String text, Color bg, Color border, Color textColor) {
        JPanel card = new JPanel(new BorderLayout(0, 3));
        card.setBackground(bg);
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(border, 1),
                BorderFactory.createEmptyBorder(6, 8, 6, 8)
        ));
        card.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel senderLabel = new JLabel(sender);
        senderLabel.setForeground(sender.equals("ERROR") ? ERROR_TEXT : ACCENT_PINK);
        senderLabel.setFont(headerFont);
        card.add(senderLabel, BorderLayout.NORTH);

        JTextArea area = new JTextArea(text);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setOpaque(false);
        area.setForeground(textColor);
        area.setFont(uiFont);
        area.setBorder(BorderFactory.createEmptyBorder());
        card.add(area, BorderLayout.CENTER);

        card.setMaximumSize(new Dimension(296, Integer.MAX_VALUE));
        messagesContainer.add(card);
        messagesContainer.add(Box.createVerticalStrut(6));
        messagesContainer.revalidate();
        messagesContainer.repaint();

        SwingUtilities.invokeLater(() -> {
            JScrollBar bar = scrollPane.getVerticalScrollBar();
            bar.setValue(bar.getMaximum());
        });
    }

    private JButton miniButton(String text) {
        JButton b = new JButton(text);
        b.setFocusPainted(false);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 10));
        b.setForeground(TEXT_LIGHT);
        b.setBackground(new Color(50, 50, 62));
        b.setBorder(BorderFactory.createEmptyBorder(2, 7, 2, 7));
        return b;
    }

    private static String pickTamilCapableFont() {
        String[] available = GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames();
        for (String preferred : Arrays.asList("Nirmala UI", "Latha", "Noto Sans Tamil")) {
            for (String f : available) {
                if (f.equalsIgnoreCase(preferred)) {
                    return f;
                }
            }
        }
        return Font.SANS_SERIF;
    }
}
