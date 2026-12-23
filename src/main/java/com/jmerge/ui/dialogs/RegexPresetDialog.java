package com.jmerge.ui.dialogs;

import com.jmerge.core.LinePreProcessor;
import com.jmerge.integrations.DatabaseManager;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.TableModelEvent;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class RegexPresetDialog extends JDialog {

    private final DatabaseManager db;
    private final List<DatabaseManager.RegexPresetRecord> presets = new ArrayList<>();
    private final DefaultTableModel model = new DefaultTableModel(
        new Object[]{"Aktif", "Nama", "Pattern Regex", "Replacement", "Deskripsi", "Tipe"}, 0
    ) {
        @Override
        public Class<?> getColumnClass(int columnIndex) {
            return columnIndex == 0 ? Boolean.class : String.class;
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return column == 0;
        }
    };
    private final JTable table = new JTable(model);
    private final JTextField sampleInput = new JTextField("2026-12-23T16:15:00Z id=550e8400-e29b-41d4-a716-446655440000 commit=a1b2c3d4");
    private final JTextField sampleOutput = new JTextField();

    private boolean updatingTable = false;
    private boolean applied = false;

    public RegexPresetDialog(JFrame owner) {
        this(owner, DatabaseManager.getInstance());
    }

    public RegexPresetDialog(Window owner, DatabaseManager db) {
        super(owner, "Kelola Regex Presets (Pre-Processing)", ModalityType.APPLICATION_MODAL);
        this.db = db == null ? DatabaseManager.getInstance() : db;

        setLayout(new BorderLayout(8, 8));
        ((JPanel) getContentPane()).setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getColumnModel().getColumn(0).setPreferredWidth(48);
        table.getColumnModel().getColumn(0).setMaxWidth(58);
        table.getColumnModel().getColumn(1).setPreferredWidth(155);
        table.getColumnModel().getColumn(2).setPreferredWidth(230);
        table.getColumnModel().getColumn(3).setPreferredWidth(90);
        table.getColumnModel().getColumn(4).setPreferredWidth(220);
        table.getColumnModel().getColumn(5).setPreferredWidth(70);

        add(buildCrudToolbar(), BorderLayout.NORTH);
        add(new JScrollPane(table), BorderLayout.CENTER);
        add(buildBottomPanel(), BorderLayout.SOUTH);

        wireEvents();
        reloadTable();

        setSize(860, 480);
        setLocationRelativeTo(owner);
    }

    private JPanel buildCrudToolbar() {
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        JButton addBtn = new JButton("Tambah Preset...");
        JButton editBtn = new JButton("Edit...");
        JButton dupBtn = new JButton("Duplikat");
        JButton delBtn = new JButton("Hapus");

        addBtn.addActionListener(e -> onAdd());
        editBtn.addActionListener(e -> onEdit());
        dupBtn.addActionListener(e -> onDuplicate());
        delBtn.addActionListener(e -> onDelete());

        bar.add(addBtn);
        bar.add(editBtn);
        bar.add(dupBtn);
        bar.add(delBtn);
        return bar;
    }

    private JPanel buildBottomPanel() {
        JPanel wrap = new JPanel(new BorderLayout(0, 6));

        JPanel testPanel = new JPanel(new GridBagLayout());
        testPanel.setBorder(BorderFactory.createTitledBorder("Uji Preset Terpilih (atau Semua yang Aktif jika Tidak Ada Baris Dipilih)"));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 6, 3, 6);
        c.fill = GridBagConstraints.HORIZONTAL;

        c.gridx = 0; c.gridy = 0; c.weightx = 0;
        testPanel.add(new JLabel("Teks Contoh:"), c);
        c.gridx = 1; c.weightx = 1.0;
        testPanel.add(sampleInput, c);

        c.gridx = 0; c.gridy = 1; c.weightx = 0;
        testPanel.add(new JLabel("Hasil Transformasi:"), c);
        c.gridx = 1; c.weightx = 1.0;
        sampleOutput.setEditable(false);
        testPanel.add(sampleOutput, c);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 2));
        JButton applyBtn = new JButton("Terapkan ke Editor");
        JButton closeBtn = new JButton("Tutup");
        applyBtn.addActionListener(e -> {
            applied = true;
            dispose();
        });
        closeBtn.addActionListener(e -> dispose());
        actions.add(closeBtn);
        actions.add(applyBtn);

        wrap.add(testPanel, BorderLayout.CENTER);
        wrap.add(actions, BorderLayout.SOUTH);
        return wrap;
    }

    private void wireEvents() {
        model.addTableModelListener(e -> {
            if (updatingTable || e.getType() != TableModelEvent.UPDATE) {
                return;
            }
            if (e.getColumn() == 0 && e.getFirstRow() >= 0 && e.getFirstRow() < presets.size()) {
                int row = e.getFirstRow();
                boolean enabled = Boolean.TRUE.equals(model.getValueAt(row, 0));
                DatabaseManager.RegexPresetRecord rec = presets.get(row);
                db.setRegexPresetEnabled(rec.id(), enabled);
                presets.set(row, new DatabaseManager.RegexPresetRecord(
                    rec.id(), rec.name(), rec.pattern(), rec.replacement(),
                    rec.description(), enabled, rec.builtin(), rec.createdAt()
                ));
                updateTestPreview();
            }
        });

        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                updateTestPreview();
            }
        });

        sampleInput.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { updateTestPreview(); }
            @Override public void removeUpdate(DocumentEvent e) { updateTestPreview(); }
            @Override public void changedUpdate(DocumentEvent e) { updateTestPreview(); }
        });
    }

    private void reloadTable() {
        updatingTable = true;
        try {
            presets.clear();
            presets.addAll(db.listRegexPresets());
            model.setRowCount(0);
            for (DatabaseManager.RegexPresetRecord rec : presets) {
                model.addRow(new Object[]{
                    rec.enabled(),
                    rec.name(),
                    rec.pattern(),
                    rec.replacement() == null ? "" : rec.replacement(),
                    rec.description() == null ? "" : rec.description(),
                    rec.builtin() ? "Built-in" : "Custom"
                });
            }
        } finally {
            updatingTable = false;
        }
        updateTestPreview();
    }

    private void onAdd() {
        PresetFormResult form = showPresetForm("Tambah Regex Preset", "", "", "", "", true);
        if (form == null) return;
        long id = db.insertRegexPreset(form.name(), form.pattern(), form.replacement(), form.description(), form.enabled());
        if (id < 0) {
            JOptionPane.showMessageDialog(this, "Gagal menyimpan preset ke SQLite.", "Error Database", JOptionPane.ERROR_MESSAGE);
            return;
        }
        reloadTable();
    }

    private void onEdit() {
        int row = table.getSelectedRow();
        if (row < 0 || row >= presets.size()) {
            JOptionPane.showMessageDialog(this, "Pilih baris preset terlebih dahulu.");
            return;
        }
        DatabaseManager.RegexPresetRecord rec = presets.get(row);
        if (rec.builtin()) {
            JOptionPane.showMessageDialog(
                this,
                "Preset bawaan tidak dapat diubah langsung.\nGunakan tombol 'Duplikat' untuk membuat versi kustom.",
                "Preset Built-in",
                JOptionPane.INFORMATION_MESSAGE
            );
            return;
        }
        PresetFormResult form = showPresetForm(
            "Edit Regex Preset",
            rec.name(),
            rec.pattern(),
            rec.replacement() == null ? "" : rec.replacement(),
            rec.description() == null ? "" : rec.description(),
            rec.enabled()
        );
        if (form == null) return;
        db.updateRegexPreset(rec.id(), form.name(), form.pattern(), form.replacement(), form.description(), form.enabled());
        reloadTable();
        if (row < table.getRowCount()) {
            table.setRowSelectionInterval(row, row);
        }
    }

    private void onDuplicate() {
        int row = table.getSelectedRow();
        if (row < 0 || row >= presets.size()) {
            JOptionPane.showMessageDialog(this, "Pilih baris preset yang ingin diduplikasi.");
            return;
        }
        DatabaseManager.RegexPresetRecord rec = presets.get(row);
        PresetFormResult form = showPresetForm(
            "Duplikat Sebagai Preset Custom",
            rec.name() + " (Copy)",
            rec.pattern(),
            rec.replacement() == null ? "" : rec.replacement(),
            rec.description() == null ? "" : rec.description(),
            false
        );
        if (form == null) return;
        db.insertRegexPreset(form.name(), form.pattern(), form.replacement(), form.description(), form.enabled());
        reloadTable();
    }

    private void onDelete() {
        int row = table.getSelectedRow();
        if (row < 0 || row >= presets.size()) {
            JOptionPane.showMessageDialog(this, "Pilih baris preset terlebih dahulu.");
            return;
        }
        DatabaseManager.RegexPresetRecord rec = presets.get(row);
        if (rec.builtin()) {
            JOptionPane.showMessageDialog(this, "Preset bawaan tidak dapat dihapus. Anda dapat menonaktifkannya lewat checkbox.", "Preset Built-in", JOptionPane.WARNING_MESSAGE);
            return;
        }
        int confirm = JOptionPane.showConfirmDialog(
            this,
            "Hapus preset '" + rec.name() + "'?",
            "Konfirmasi Hapus",
            JOptionPane.YES_NO_OPTION
        );
        if (confirm != JOptionPane.YES_OPTION) return;
        db.deleteRegexPreset(rec.id());
        reloadTable();
    }

    private PresetFormResult showPresetForm(
        String title,
        String name,
        String pattern,
        String replacement,
        String description,
        boolean enabled
    ) {
        JTextField nameField = new JTextField(name, 28);
        JTextField patternField = new JTextField(pattern, 28);
        JTextField replaceField = new JTextField(replacement, 28);
        JTextField descField = new JTextField(description, 28);
        JCheckBox enabledBox = new JCheckBox("Aktifkan preset ini", enabled);

        JPanel panel = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 6, 4, 6);
        c.fill = GridBagConstraints.HORIZONTAL;

        c.gridx = 0; c.gridy = 0; c.weightx = 0; panel.add(new JLabel("Nama:"), c);
        c.gridx = 1; c.weightx = 1.0; panel.add(nameField, c);

        c.gridx = 0; c.gridy = 1; c.weightx = 0; panel.add(new JLabel("Pattern Regex:"), c);
        c.gridx = 1; c.weightx = 1.0; panel.add(patternField, c);

        c.gridx = 0; c.gridy = 2; c.weightx = 0; panel.add(new JLabel("Replacement:"), c);
        c.gridx = 1; c.weightx = 1.0; panel.add(replaceField, c);

        c.gridx = 0; c.gridy = 3; c.weightx = 0; panel.add(new JLabel("Deskripsi:"), c);
        c.gridx = 1; c.weightx = 1.0; panel.add(descField, c);

        c.gridx = 1; c.gridy = 4; panel.add(enabledBox, c);

        while (true) {
            int res = JOptionPane.showConfirmDialog(this, panel, title, JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (res != JOptionPane.OK_OPTION) {
                return null;
            }
            String nm = nameField.getText().trim();
            String pt = patternField.getText();
            if (nm.isEmpty()) {
                JOptionPane.showMessageDialog(this, "Nama preset tidak boleh kosong.", "Validasi", JOptionPane.WARNING_MESSAGE);
                continue;
            }
            String err = LinePreProcessor.validateRegex(pt);
            if (err != null) {
                JOptionPane.showMessageDialog(this, "Pattern regex tidak valid:\n" + err, "Validasi Regex", JOptionPane.WARNING_MESSAGE);
                continue;
            }
            return new PresetFormResult(nm, pt, replaceField.getText(), descField.getText().trim(), enabledBox.isSelected());
        }
    }

    private void updateTestPreview() {
        String text = sampleInput.getText();
        if (text == null) {
            sampleOutput.setText("");
            return;
        }
        int row = table.getSelectedRow();
        String result = text;
        if (row >= 0 && row < presets.size()) {
            DatabaseManager.RegexPresetRecord rec = presets.get(row);
            result = applySingleRule(result, rec.pattern(), rec.replacement());
        } else {
            for (DatabaseManager.RegexPresetRecord rec : presets) {
                if (rec.enabled()) {
                    result = applySingleRule(result, rec.pattern(), rec.replacement());
                }
            }
        }
        sampleOutput.setText(result);
    }

    private String applySingleRule(String input, String regex, String replacement) {
        String err = LinePreProcessor.validateRegex(regex);
        if (err != null) {
            return "[Error Regex: " + err + "]";
        }
        String repl = replacement == null ? "" : replacement;
        Pattern p = LinePreProcessor.compileSafe(regex);
        try {
            return p.matcher(input).replaceAll(repl);
        } catch (IllegalArgumentException | IndexOutOfBoundsException ex) {
            return p.matcher(input).replaceAll(Matcher.quoteReplacement(repl));
        }
    }

    public boolean isApplied() {
        return applied;
    }

    public List<LinePreProcessor.RegexRule> getEnabledRules() {
        List<LinePreProcessor.RegexRule> rules = new ArrayList<>();
        for (DatabaseManager.RegexPresetRecord rec : presets) {
            if (rec.enabled()) {
                rules.add(rec.toRegexRule());
            }
        }
        return rules;
    }

    private record PresetFormResult(String name, String pattern, String replacement, String description, boolean enabled) {}
}