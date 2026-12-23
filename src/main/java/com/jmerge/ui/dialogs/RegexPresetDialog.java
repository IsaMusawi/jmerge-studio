package com.jmerge.ui.dialogs;

import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;

public class RegexPresetDialog extends JDialog {
    public RegexPresetDialog(JFrame owner) {
        super(owner, "RegexPresetDialog", true);
        add(new JLabel("RegexPresetDialog — siap dikembangkan lebih lanjut."));
        setSize(480, 320);
        setLocationRelativeTo(owner);
    }
}
