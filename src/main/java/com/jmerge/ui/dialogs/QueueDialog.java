package com.jmerge.ui.dialogs;

import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;

public class QueueDialog extends JDialog {
    public QueueDialog(JFrame owner) {
        super(owner, "QueueDialog", true);
        add(new JLabel("QueueDialog — siap dikembangkan lebih lanjut."));
        setSize(480, 320);
        setLocationRelativeTo(owner);
    }
}
