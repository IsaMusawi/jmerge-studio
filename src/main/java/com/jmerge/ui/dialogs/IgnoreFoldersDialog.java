package com.jmerge.ui.dialogs;

import com.jmerge.integrations.DatabaseManager;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class IgnoreFoldersDialog extends JDialog {
    public static final List<String> DEFAULT_PATTERNS = List.of(
        ".git",
        "node_modules",
        "target",
        "build",
        "dist",
        "out",
        "__pycache__",
        ".idea",
        ".vscode",
        "*.class",
        "*.log",
        "*.tmp",
        "Thumbs.db",
        ".DS_Store"
    );

    private final DatabaseManager db;
    private final DefaultListModel<String> listModel = new DefaultListModel<>();
    private final JList<String> patternList = new JList<>(listModel);
    private final JTextField inputField = new JTextField();
    private final JCheckBox saveDefaultCheck = new JCheckBox("Simpan sebagai daftar default aplikasi", true);

    private boolean confirmed = false;

    public IgnoreFoldersDialog(JFrame owner) {
        this(owner, null, null);
    }

    public IgnoreFoldersDialog(JFrame owner, List<String> initialPatterns) {
        this(owner, null, initialPatterns);
    }

    public IgnoreFoldersDialog(JFrame owner, DatabaseManager db) {
        this(owner, db, db != null ? db.getIgnorePatterns(DEFAULT_PATTERNS) : DEFAULT_PATTERNS);
    }

    public IgnoreFoldersDialog(JFrame owner, DatabaseManager db, List<String> initialPatterns) {
        super(owner, "Ignore Folders & File Patterns", true);
        this.db = db;

        setLayout(new BorderLayout(8, 8));
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        setContentPane(root);

        JLabel info = new JLabel(
            "<html>Masukkan nama folder/file (contoh: <b>target</b>, <b>src/generated</b>) atau pola glob (<b>*.log</b>, <b>*.class</b>). "
                + "Pisahkan beberapa entri dengan koma jika ingin menambah sekaligus.</html>"
        );
        root.add(info, BorderLayout.NORTH);

        patternList.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        loadPatterns(initialPatterns != null ? initialPatterns : DEFAULT_PATTERNS);

        JPanel center = new JPanel(new BorderLayout(6, 6));
        JPanel addRow = new JPanel(new BorderLayout(6, 0));
        JButton addBtn = new JButton("Tambah");
        addRow.add(inputField, BorderLayout.CENTER);
        addRow.add(addBtn, BorderLayout.EAST);
        center.add(addRow, BorderLayout.NORTH);
        center.add(new JScrollPane(patternList), BorderLayout.CENTER);

        JPanel sideBtns = new JPanel(new GridLayout(0, 1, 0, 6));
        JButton editBtn = new JButton("Edit Terpilih");
        JButton removeBtn = new JButton("Hapus Terpilih");
        JButton resetBtn = new JButton("Reset Default");
        JButton clearBtn = new JButton("Kosongkan");
        sideBtns.add(editBtn);
        sideBtns.add(removeBtn);
        sideBtns.add(resetBtn);
        sideBtns.add(clearBtn);
        JPanel sideWrap = new JPanel(new BorderLayout());
        sideWrap.add(sideBtns, BorderLayout.NORTH);
        center.add(sideWrap, BorderLayout.EAST);

        JPanel presetBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        presetBar.add(new JLabel("Preset Cepat:"));
        JButton javaBtn = new JButton("+ Java/Maven");
        JButton nodeBtn = new JButton("+ Node/JS");
        JButton pyBtn = new JButton("+ Python");
        JButton osBtn = new JButton("+ IDE/OS");
        presetBar.add(javaBtn);
        presetBar.add(nodeBtn);
        presetBar.add(pyBtn);
        presetBar.add(osBtn);
        center.add(presetBar, BorderLayout.SOUTH);

        root.add(center, BorderLayout.CENTER);

        JPanel south = new JPanel(new BorderLayout(6, 6));
        saveDefaultCheck.setEnabled(db != null);
        saveDefaultCheck.setVisible(db != null);
        south.add(saveDefaultCheck, BorderLayout.WEST);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton okBtn = new JButton("Terapkan");
        JButton cancelBtn = new JButton("Batal");
        actions.add(okBtn);
        actions.add(cancelBtn);
        south.add(actions, BorderLayout.EAST);
        root.add(south, BorderLayout.SOUTH);

        addBtn.addActionListener(e -> addFromInput());
        inputField.addActionListener(e -> addFromInput());
        editBtn.addActionListener(e -> editSelected());
        removeBtn.addActionListener(e -> removeSelected());
        resetBtn.addActionListener(e -> loadPatterns(DEFAULT_PATTERNS));
        clearBtn.addActionListener(e -> listModel.clear());

        javaBtn.addActionListener(e -> addUnique(List.of("target", "build", ".gradle", "*.class", "*.jar")));
        nodeBtn.addActionListener(e -> addUnique(List.of("node_modules", "dist", ".next", ".cache", "*.map")));
        pyBtn.addActionListener(e -> addUnique(List.of("__pycache__", ".venv", "venv", ".pytest_cache", "*.pyc")));
        osBtn.addActionListener(e -> addUnique(List.of(".idea", ".vscode", "Thumbs.db", ".DS_Store", "*.swp")));

        okBtn.addActionListener(e -> {
            if (this.db != null && saveDefaultCheck.isSelected()) {
                this.db.setIgnorePatterns(getPatterns());
            }
            confirmed = true;
            dispose();
        });
        cancelBtn.addActionListener(e -> dispose());

        setSize(560, 440);
        setLocationRelativeTo(owner);
    }

    private void loadPatterns(List<String> patterns) {
        listModel.clear();
        addUnique(patterns);
    }

    private void addFromInput() {
        String raw = inputField.getText();
        if (raw == null || raw.isBlank()) {
            return;
        }
        String[] parts = raw.split(",");
        List<String> items = new ArrayList<>();
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                items.add(trimmed);
            }
        }
        addUnique(items);
        inputField.setText("");
        inputField.requestFocusInWindow();
    }

    private void addUnique(List<String> incoming) {
        Set<String> existing = new LinkedHashSet<>(getPatterns());
        for (String p : incoming) {
            if (p != null) {
                String clean = p.trim();
                if (!clean.isEmpty() && existing.add(clean)) {
                    listModel.addElement(clean);
                }
            }
        }
    }

    private void editSelected() {
        int idx = patternList.getSelectedIndex();
        if (idx < 0) {
            return;
        }
        String current = listModel.getElementAt(idx);
        String updated = JOptionPane.showInputDialog(this, "Ubah pola ignore:", current);
        if (updated == null) {
            return;
        }
        String clean = updated.trim();
        if (clean.isEmpty()) {
            return;
        }
        for (int i = 0; i < listModel.size(); i++) {
            if (i != idx && listModel.getElementAt(i).equals(clean)) {
                JOptionPane.showMessageDialog(this, "Pola tersebut sudah ada dalam daftar.");
                return;
            }
        }
        listModel.set(idx, clean);
    }

    private void removeSelected() {
        int[] indices = patternList.getSelectedIndices();
        for (int i = indices.length - 1; i >= 0; i--) {
            listModel.remove(indices[i]);
        }
    }

    public boolean isConfirmed() {
        return confirmed;
    }

    public List<String> getPatterns() {
        List<String> result = new ArrayList<>(listModel.size());
        for (int i = 0; i < listModel.size(); i++) {
            result.add(listModel.getElementAt(i));
        }
        return result;
    }
}