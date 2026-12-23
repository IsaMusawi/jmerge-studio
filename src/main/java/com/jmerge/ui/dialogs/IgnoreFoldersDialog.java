package com.jmerge.ui.dialogs;

import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;

public class IgnoreFoldersDialog extends JDialog {
    public IgnoreFoldersDialog(JFrame owner) {
        super(owner, "IgnoreFoldersDialog", true);
        add(new JLabel("IgnoreFoldersDialog — siap dikembangkan lebih lanjut."));
        setSize(480, 320);
        setLocationRelativeTo(owner);
    }
}
