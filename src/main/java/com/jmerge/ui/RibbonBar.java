package com.jmerge.ui;

import javax.swing.JButton;
import javax.swing.JToolBar;
import java.awt.event.ActionListener;

public class RibbonBar extends JToolBar {

    public RibbonBar(ActionListener onToggleTheme, ActionListener onShowOverlay) {
        this(null, null, null, null, null, onToggleTheme, onShowOverlay);
    }

    public RibbonBar(
        ActionListener onOpenFolder,
        ActionListener onOpenTwoWay,
        ActionListener onOpenThreeWay,
        ActionListener onOpenMedia,
        ActionListener onToggleTheme,
        ActionListener onShowOverlay
    ) {
        this(onOpenFolder, onOpenTwoWay, onOpenThreeWay, onOpenMedia, null, onToggleTheme, onShowOverlay);
    }

    public RibbonBar(
        ActionListener onOpenFolder,
        ActionListener onOpenTwoWay,
        ActionListener onOpenThreeWay,
        ActionListener onOpenMedia,
        ActionListener onOpenScm,
        ActionListener onToggleTheme,
        ActionListener onShowOverlay
    ) {
        super("Ribbon");
        setFloatable(false);

        add(createButton("Buka Folder...", "Pilih folder/arsip Source dan Target", onOpenFolder));
        add(createButton("Git / SCM...", "Clone Git remote atau pilih revisi lokal Git", onOpenScm));
        add(createButton("Two-Way File...", "Pilih file Left dan Right untuk perbandingan dua arah", onOpenTwoWay));
        add(createButton("Three-Way Merge...", "Pilih file Left, Base (Center), dan Right", onOpenThreeWay));
        add(createButton("Media / Binary...", "Pilih file gambar atau biner untuk dibandingkan", onOpenMedia));

        addSeparator();

        add(createButton("Tema Dark/Light", "Ganti tema FlatLaf Dark/Light", onToggleTheme));
        add(createButton("Tampilkan Progress", "Tampilkan kembali panel progress", onShowOverlay));
    }

    private JButton createButton(String label, String tooltip, ActionListener listener) {
        JButton button = new JButton(label);
        button.setToolTipText(tooltip);
        if (listener != null) {
            button.addActionListener(listener);
        } else {
            button.setEnabled(false);
        }
        return button;
    }
}