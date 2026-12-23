package com.jmerge.ui.dialogs;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public class IgnoreFoldersDialog extends JDialog {

    private static final List<String> DEFAULT_PRESETS = List.of(
        ".git",
        "node_modules",
        "target",
        "build",
        "dist",
        "out",
        "__pycache__",
        ".idea",
        ".vscode",
        "*.log",
        "*.tmp",
        "*.bak",
        "Thumbs.db",
        ".DS_Store"
    );

    private static final List<String> JAVA_MAVEN_PRESETS = List.of("target", ".mvn", "*.class", "*.jar.bak", ".idea", ".settings");
    private static final List<String> NODE_PRESETS = List.of("node_modules", "dist", "build", ".next", ".nuxt", "*.log");
    private static final List<String> PYTHON_PRESETS = List.of("__pycache__", ".venv", "venv", "*.pyc", ".pytest_cache");
    private static final List<String> OS_PRESETS = List.of("Thumbs.db", "desktop.ini", ".DS_Store", "*.tmp", "*.swp");

    private final DefaultListModel<String> listModel = new DefaultListModel<>();
    private final JList<String> patternList = new JList<>(listModel);
    private final JTextField inputField = new JTextField();
    private final JTextField testPathField = new JTextField();
    private final JLabel testResultLabel = new JLabel("Masukkan path relatif sampel (contoh: src/main/app.log)");
    private final JComboBox<String> presetCombo = new JComboBox<>(new String[]{
        "Java / Maven", "Node.js", "Python", "File Sistem OS"
    });

    private boolean confirmed = false;

    public IgnoreFoldersDialog(JFrame owner) {
        this((Window) owner, List.of());
    }

    public IgnoreFoldersDialog(Window owner, List<String> initialPatterns) {
        super(owner, "Kelola Ignore Folders & Pola Wildcard", ModalityType.APPLICATION_MODAL);
        setSize(620, 500);
        setMinimumSize(new java.awt.Dimension(520, 420));
        setLocationRelativeTo(owner);

        if (initialPatterns != null) {
            for (String p : initialPatterns) {
                addPatternIfValid(p, false);
            }
        }

        setLayout(new BorderLayout(8, 8));
        JPanel content = new JPanel(new BorderLayout(8, 8));
        content.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

        JLabel info = new JLabel(
            "<html>Pola mendukung nama folder/file (<b>node_modules</b>, <b>target</b>), path relatif (<b>src/generated</b>), "
                + "wildcard (<b>*.log</b>, <b>**/cache</b>), dan awalan <b>/</b> untuk jangkar root.</html>"
        );
        content.add(info, BorderLayout.NORTH);

        JPanel center = new JPanel(new BorderLayout(6, 6));
        center.add(buildInputPanel(), BorderLayout.NORTH);

        patternList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        center.add(new JScrollPane(patternList), BorderLayout.CENTER);
        center.add(buildSideButtons(), BorderLayout.EAST);
        content.add(center, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout(6, 8));
        bottom.add(buildTestPanel(), BorderLayout.NORTH);
        bottom.add(buildActionPanel(), BorderLayout.SOUTH);
        content.add(bottom, BorderLayout.SOUTH);

        add(content, BorderLayout.CENTER);

        getRootPane().registerKeyboardAction(
            e -> dispose(),
            KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
            JComponent.WHEN_IN_FOCUSED_WINDOW
        );

        wireEvents();
        updateTestResult();
    }

    private JPanel buildInputPanel() {
        JPanel p = new JPanel(new BorderLayout(6, 0));
        inputField.setToolTipText("Contoh: node_modules, /build, *.log, **/*.tmp");
        JButton addBtn = new JButton("Tambah");
        addBtn.addActionListener(e -> {
            String raw = inputField.getText();
            if (addPatternIfValid(raw, true)) {
                inputField.setText("");
            }
        });
        inputField.addActionListener(e -> addBtn.doClick());
        p.add(new JLabel("Pola Baru:"), BorderLayout.WEST);
        p.add(inputField, BorderLayout.CENTER);
        p.add(addBtn, BorderLayout.EAST);
        return p;
    }

    private JPanel buildSideButtons() {
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(2, 2, 2, 2);

        JButton editBtn = new JButton("Edit...");
        JButton removeBtn = new JButton("Hapus");
        JButton addPresetBtn = new JButton("+ Preset");
        JButton defaultsBtn = new JButton("Reset Default");
        JButton clearBtn = new JButton("Kosongkan");

        editBtn.addActionListener(e -> editSelected());
        removeBtn.addActionListener(e -> removeSelected());
        addPresetBtn.addActionListener(e -> applySelectedPreset());
        defaultsBtn.addActionListener(e -> resetDefaults());
        clearBtn.addActionListener(e -> {
            if (listModel.isEmpty()) return;
            int confirm = JOptionPane.showConfirmDialog(
                this, "Kosongkan seluruh pola ignore kustom?", "Konfirmasi", JOptionPane.YES_NO_OPTION
            );
            if (confirm == JOptionPane.YES_OPTION) {
                listModel.clear();
                updateTestResult();
            }
        });

        int row = 0;
        c.gridy = row++; p.add(editBtn, c);
        c.gridy = row++; p.add(removeBtn, c);
        c.gridy = row++; c.insets = new Insets(10, 2, 2, 2); p.add(new JLabel("Preset Cepat:"), c);
        c.gridy = row++; c.insets = new Insets(2, 2, 2, 2); p.add(presetCombo, c);
        c.gridy = row++; p.add(addPresetBtn, c);
        c.gridy = row++; c.insets = new Insets(10, 2, 2, 2); p.add(defaultsBtn, c);
        c.gridy = row++; c.insets = new Insets(2, 2, 2, 2); p.add(clearBtn, c);
        c.gridy = row; c.weighty = 1.0; p.add(new JPanel(), c);
        return p;
    }

    private JPanel buildTestPanel() {
        JPanel p = new JPanel(new BorderLayout(4, 4));
        p.setBorder(BorderFactory.createTitledBorder("Test Pola Langsung"));
        p.add(testPathField, BorderLayout.CENTER);
        p.add(testResultLabel, BorderLayout.SOUTH);
        return p;
    }

    private JPanel buildActionPanel() {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        JButton cancelBtn = new JButton("Batal");
        JButton saveBtn = new JButton("Simpan Pola");
        cancelBtn.addActionListener(e -> {
            confirmed = false;
            dispose();
        });
        saveBtn.addActionListener(e -> {
            confirmed = true;
            dispose();
        });
        p.add(cancelBtn);
        p.add(saveBtn);
        getRootPane().setDefaultButton(saveBtn);
        return p;
    }

    private void wireEvents() {
        testPathField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { updateTestResult(); }
            @Override public void removeUpdate(DocumentEvent e) { updateTestResult(); }
            @Override public void changedUpdate(DocumentEvent e) { updateTestResult(); }
        });

        patternList.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2) {
                    editSelected();
                }
            }
        });
    }

    private void editSelected() {
        int idx = patternList.getSelectedIndex();
        if (idx < 0) return;
        String current = listModel.getElementAt(idx);
        String updated = JOptionPane.showInputDialog(this, "Ubah pola ignore:", current);
        if (updated == null) return;
        String clean = sanitizePattern(updated);
        if (clean.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Pola tidak boleh kosong atau komentar (#).");
            return;
        }
        for (int i = 0; i < listModel.size(); i++) {
            if (i != idx && listModel.getElementAt(i).equalsIgnoreCase(clean)) {
                JOptionPane.showMessageDialog(this, "Pola sudah ada: " + clean);
                return;
            }
        }
        listModel.set(idx, clean);
        updateTestResult();
    }

    private void removeSelected() {
        int idx = patternList.getSelectedIndex();
        if (idx >= 0) {
            listModel.remove(idx);
            updateTestResult();
        }
    }

    private void applySelectedPreset() {
        String key = (String) presetCombo.getSelectedItem();
        List<String> preset = switch (key == null ? "" : key) {
            case "Java / Maven" -> JAVA_MAVEN_PRESETS;
            case "Node.js" -> NODE_PRESETS;
            case "Python" -> PYTHON_PRESETS;
            default -> OS_PRESETS;
        };
        int added = 0;
        for (String pat : preset) {
            if (addPatternIfValid(pat, false)) {
                added++;
            }
        }
        updateTestResult();
        if (added == 0) {
            JOptionPane.showMessageDialog(this, "Semua pola preset '" + key + "' sudah terdaftar.");
        }
    }

    private void resetDefaults() {
        int confirm = JOptionPane.showConfirmDialog(
            this,
            "Ganti daftar saat ini dengan preset default umum?",
            "Reset Default",
            JOptionPane.YES_NO_OPTION
        );
        if (confirm != JOptionPane.YES_OPTION) return;
        listModel.clear();
        for (String pat : DEFAULT_PRESETS) {
            addPatternIfValid(pat, false);
        }
        updateTestResult();
    }

    private boolean addPatternIfValid(String raw, boolean showFeedback) {
        String clean = sanitizePattern(raw);
        if (clean.isEmpty()) {
            if (showFeedback) {
                JOptionPane.showMessageDialog(this, "Pola tidak valid atau kosong.");
            }
            return false;
        }
        for (int i = 0; i < listModel.size(); i++) {
            if (listModel.getElementAt(i).equalsIgnoreCase(clean)) {
                if (showFeedback) {
                    JOptionPane.showMessageDialog(this, "Pola sudah ada: " + clean);
                }
                return false;
            }
        }
        listModel.addElement(clean);
        updateTestResult();
        return true;
    }

    private void updateTestResult() {
        String sample = normalizeRelativePath(testPathField.getText());
        if (sample.isEmpty()) {
            testResultLabel.setForeground(getForeground());
            testResultLabel.setText("Masukkan path relatif sampel (contoh: src/main/app.log atau node_modules/pkg/index.js)");
            return;
        }
        List<String> current = getPatterns();
        String matched = findMatchingPattern(sample, current);
        if (matched != null) {
            testResultLabel.setForeground(new Color(46, 170, 95));
            testResultLabel.setText("Akan DIABAIKAN — cocok dengan pola: " + matched);
        } else {
            testResultLabel.setForeground(new Color(200, 120, 40));
            testResultLabel.setText("Tidak diabaikan (tetap dibandingkan).");
        }
    }

    public boolean isConfirmed() {
        return confirmed;
    }

    public List<String> getPatterns() {
        List<String> out = new ArrayList<>(listModel.size());
        for (int i = 0; i < listModel.size(); i++) {
            out.add(listModel.getElementAt(i));
        }
        return out;
    }

    public static List<String> defaultPresets() {
        return DEFAULT_PRESETS;
    }

    public static String serializePatterns(List<String> patterns) {
        if (patterns == null || patterns.isEmpty()) {
            return "";
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String p : patterns) {
            String clean = sanitizePattern(p);
            if (!clean.isEmpty()) {
                unique.add(clean);
            }
        }
        return String.join("\n", unique);
    }

    public static List<String> deserializePatterns(String stored) {
        if (stored == null || stored.isBlank()) {
            return new ArrayList<>();
        }
        List<String> out = new ArrayList<>();
        for (String line : stored.split("\\R")) {
            String clean = sanitizePattern(line);
            if (!clean.isEmpty() && !out.contains(clean)) {
                out.add(clean);
            }
        }
        return out;
    }

    public static String sanitizePattern(String raw) {
        if (raw == null) return "";
        String s = raw.trim().replace('\\', '/');
        if (s.isEmpty() || s.startsWith("#")) return "";
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        while (s.startsWith("./")) {
            s = s.substring(2);
        }
        s = s.replaceAll("(\\*\\*/)+", "**/").replaceAll("\\*{3,}", "**");
        return s.trim();
    }

    public static String normalizeRelativePath(String raw) {
        if (raw == null) return "";
        String s = raw.trim().replace('\\', '/');
        while (s.startsWith("./")) s = s.substring(2);
        while (s.startsWith("/")) s = s.substring(1);
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    public static List<Pattern> compilePatterns(List<String> patterns) {
        if (patterns == null || patterns.isEmpty()) {
            return List.of();
        }
        int flags = isWindows() ? Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE : 0;
        List<Pattern> compiled = new ArrayList<>(patterns.size());
        for (String raw : patterns) {
            String clean = sanitizePattern(raw);
            if (!clean.isEmpty()) {
                compiled.add(compileSingle(clean, flags));
            }
        }
        return compiled;
    }

    public static boolean matchesAny(String relativePath, List<Pattern> compiledPatterns) {
        if (compiledPatterns == null || compiledPatterns.isEmpty()) {
            return false;
        }
        String norm = normalizeRelativePath(relativePath);
        if (norm.isEmpty()) {
            return false;
        }
        for (Pattern pat : compiledPatterns) {
            if (pat.matcher(norm).matches()) {
                return true;
            }
        }
        return false;
    }

    public static String findMatchingPattern(String relativePath, List<String> patterns) {
        if (patterns == null || patterns.isEmpty()) {
            return null;
        }
        String norm = normalizeRelativePath(relativePath);
        if (norm.isEmpty()) {
            return null;
        }
        int flags = isWindows() ? Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE : 0;
        for (String raw : patterns) {
            String clean = sanitizePattern(raw);
            if (clean.isEmpty()) continue;
            if (compileSingle(clean, flags).matcher(norm).matches()) {
                return clean;
            }
        }
        return null;
    }

    private static Pattern compileSingle(String pattern, int flags) {
        boolean anchored = pattern.startsWith("/");
        String body = anchored ? pattern.substring(1) : pattern;
        StringBuilder sb = new StringBuilder();
        sb.append(anchored ? "^" : "(^|.*/)");

        for (int i = 0; i < body.length(); i++) {
            if (body.startsWith("**/", i)) {
                sb.append("(?:.*/)?");
                i += 2;
            } else if (body.startsWith("**", i)) {
                sb.append(".*");
                i += 1;
            } else {
                char ch = body.charAt(i);
                switch (ch) {
                    case '*' -> sb.append("[^/]*");
                    case '?' -> sb.append("[^/]");
                    case '.', '(', ')', '+', '|', '^', '$', '@', '%', '[', ']', '{', '}', '\\' ->
                        sb.append('\\').append(ch);
                    default -> sb.append(ch);
                }
            }
        }
        sb.append("(/.*)?$");
        return Pattern.compile(sb.toString(), flags);
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }
}