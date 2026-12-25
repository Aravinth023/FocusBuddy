import javax.swing.*;
import java.awt.*;
import java.util.*;
import java.util.List;

public class NotificationSettingsDialog extends JDialog {

    public NotificationSettingsDialog(Frame owner, NotificationGuard guard) {
        super(owner, "Mute apps during focus", true);

        JPanel listPanel = new JPanel();
        listPanel.setLayout(new BoxLayout(listPanel, BoxLayout.Y_AXIS));
        List<JCheckBox> boxes = new ArrayList<>();

        for (String id : NotificationGuard.listApps()) {
            JCheckBox cb = new JCheckBox(id, guard.getSelected().contains(id));
            boxes.add(cb);
            listPanel.add(cb);
        }

        JButton save = new JButton("Save");
        save.addActionListener(e -> {
            Set<String> chosen = new LinkedHashSet<>();
            for (JCheckBox cb : boxes) if (cb.isSelected()) chosen.add(cb.getText());
            guard.setSelected(chosen);
            dispose();
        });

        JLabel note = new JLabel("Banking / payment apps are protected and never muted.");
        note.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));

        add(note, BorderLayout.NORTH);
        add(new JScrollPane(listPanel), BorderLayout.CENTER);
        add(save, BorderLayout.SOUTH);
        setSize(460, 400);
        setLocationRelativeTo(owner);
    }
}