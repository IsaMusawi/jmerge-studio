package com.jmerge.ui;

import com.jmerge.core.DiffEngine;
import com.jmerge.core.LinePreProcessor;
import com.jmerge.parsers.DocumentParser;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.fife.ui.rtextarea.RTextScrollPane;

import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.File;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;

public class DiffEditorView extends JPanel {
    private final boolean threeWay;
    private boolean leftReadOnly;

    private final RSyntaxTextArea leftArea = new RSyntaxTextArea();
    private final RSyntaxTextArea centerArea = new RSyntaxTextArea();
    private final RSyntaxTextArea rightArea = new RSyntaxTextArea();

    private final RTextScrollPane leftScroll;
    private final RTextScrollPane centerScroll;
    private final RTextScrollPane rightScroll;

    private final JTextField leftPathField = new JTextField();
    private final JTextField centerPathField = new JTextField();
    private final JTextField rightPathField = new JTextField();

    private final JButton saveLeftBtn = new JButton("Save");
    private final JButton saveCenterBtn = new JButton("Save");
    private final JButton saveRightBtn = new JButton("Save");
    private final JButton autoMergeBtn = new JButton("Auto-Merge ke Center");
    private final JButton saveOutputBtn = new JButton("Save Output...");

    private final LinkingCanvas linkingCanvas = new LinkingCanvas();
    private final OverviewStrip overviewStrip;
    private final DiffEngine diffEngine = new DiffEngine();
    private final LinePreProcessor preProcessor = new LinePreProcessor();
    private final DocumentParser documentParser = new DocumentParser();
    private final Timer debounceTimer;

    private Path leftPath;
    private Path centerPath;
    private Path rightPath;
    private Path mergeOutputPath;
    private File lastDirectory;
    private BiConsumer<Boolean, String> statusListener;

    public DiffEditorView(boolean threeWay, boolean leftReadOnly) {
        super(new BorderLayout());
        this.threeWay = threeWay;
        this.leftReadOnly = leftReadOnly;

        configureArea(leftArea, !leftReadOnly);
        configureArea(centerArea, threeWay);
        configureArea(rightArea, true);

        leftScroll = new RTextScrollPane(leftArea);
        centerScroll = threeWay ? new RTextScrollPane(centerArea) : null;
        rightScroll = new RTextScrollPane(rightArea);

        leftScroll.setLineNumbersEnabled(true);
        if (centerScroll != null) {
            centerScroll.setLineNumbersEnabled(true);
        }
        rightScroll.setLineNumbersEnabled(true);

        overviewStrip = new OverviewStrip(this::scrollToRatio);
        linkingCanvas.setMinimumSize(new Dimension(48, 100));

        add(buildTopToolbar(), BorderLayout.NORTH);
        add(buildEditorsGrid(), BorderLayout.CENTER);
        add(overviewStrip, BorderLayout.WEST);

        debounceTimer = new Timer(220, e -> recompute());
        debounceTimer.setRepeats(false);

        attachRealtimeListener(leftArea);
        if (threeWay) {
            attachRealtimeListener(centerArea);
        }
        attachRealtimeListener(rightArea);
    }

    private void configureArea(RSyntaxTextArea area, boolean editable) {
        area.setEditable(editable);
        area.setCodeFoldingEnabled(true);
        area.setAntiAliasingEnabled(true);
    }

    private JPanel buildTopToolbar() {
        JPanel wrap = new JPanel(new BorderLayout(0, 2));

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 3));
        JButton openAllBtn = new JButton(threeWay ? "Buka 3 File..." : "Buka 2 File...");
        openAllBtn.addActionListener(e -> promptOpenAll());
        JButton recomputeBtn = new JButton("Bandingkan Ulang");
        recomputeBtn.addActionListener(e -> recompute());
        actions.add(openAllBtn);
        actions.add(recomputeBtn);

        if (threeWay) {
            autoMergeBtn.addActionListener(e -> runAutoMerge());
            saveOutputBtn.addActionListener(e -> saveMergeOutput());
            actions.add(autoMergeBtn);
            actions.add(saveOutputBtn);
        }

        JPanel headers = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = 0;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(2, 4, 2, 4);

        c.gridx = 0;
        c.weightx = threeWay ? 0.333 : 0.5;
        headers.add(buildPaneHeader(leftReadOnly ? "Left (RO):" : "Left:", leftPathField, 0, saveLeftBtn, !leftReadOnly), c);

        if (threeWay) {
            c.gridx = 1;
            c.weightx = 0.333;
            headers.add(buildPaneHeader("Base:", centerPathField, 1, saveCenterBtn, true), c);

            c.gridx = 2;
            c.weightx = 0.334;
            headers.add(buildPaneHeader("Right:", rightPathField, 2, saveRightBtn, true), c);
        } else {
            c.gridx = 1;
            c.weightx = 0;
            JPanel spacer = new JPanel();
            spacer.setPreferredSize(new Dimension(64, 1));
            headers.add(spacer, c);

            c.gridx = 2;
            c.weightx = 0.5;
            headers.add(buildPaneHeader("Right:", rightPathField, 2, saveRightBtn, true), c);
        }

        wrap.add(actions, BorderLayout.NORTH);
        wrap.add(headers, BorderLayout.SOUTH);
        return wrap;
    }

    private JPanel buildPaneHeader(String labelText, JTextField field, int slot, JButton saveBtn, boolean showSave) {
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = 0;
        c.insets = new Insets(0, 2, 0, 2);
        c.fill = GridBagConstraints.HORIZONTAL;

        c.gridx = 0;
        c.weightx = 0;
        p.add(new JLabel(labelText), c);

        c.gridx = 1;
        c.weightx = 1.0;
        field.setEditable(false);
        p.add(field, c);

        c.gridx = 2;
        c.weightx = 0;
        JButton browseBtn = new JButton("Browse...");
        browseBtn.addActionListener(e -> promptOpenSlot(slot));
        p.add(browseBtn, c);

        if (showSave) {
            c.gridx = 3;
            c.weightx = 0;
            saveBtn.addActionListener(e -> saveSlot(slot));
            p.add(saveBtn, c);
        }
        return p;
    }

    private JPanel buildEditorsGrid() {
        JPanel editors = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = 0;
        c.fill = GridBagConstraints.BOTH;
        c.weighty = 1.0;

        c.gridx = 0;
        c.weightx = threeWay ? 0.333 : 0.5;
        editors.add(leftScroll, c);

        if (threeWay) {
            c.gridx = 1;
            c.weightx = 0.333;
            c.insets = new Insets(0, 2, 0, 2);
            editors.add(centerScroll, c);

            c.gridx = 2;
            c.weightx = 0.334;
            c.insets = new Insets(0, 0, 0, 0);
            editors.add(rightScroll, c);
        } else {
            c.gridx = 1;
            c.weightx = 0;
            c.fill = GridBagConstraints.VERTICAL;
            editors.add(linkingCanvas, c);

            c.gridx = 2;
            c.weightx = 0.5;
            c.fill = GridBagConstraints.BOTH;
            editors.add(rightScroll, c);
        }
        return editors;
    }

    private void attachRealtimeListener(RSyntaxTextArea area) {
        area.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { debounceTimer.restart(); }
            @Override public void removeUpdate(DocumentEvent e) { debounceTimer.restart(); }
            @Override public void changedUpdate(DocumentEvent e) { debounceTimer.restart(); }
        });
    }

    public void setStatusListener(BiConsumer<Boolean, String> listener) {
        this.statusListener = listener;
    }

    public void setMergeOutputPath(Path mergeOutputPath) {
        this.mergeOutputPath = mergeOutputPath;
    }

    public void setTexts(String left, String center, String right) {
        leftArea.setText(left == null ? "" : left);
        centerArea.setText(center == null ? "" : center);
        rightArea.setText(right == null ? "" : right);
        leftArea.setCaretPosition(0);
        centerArea.setCaretPosition(0);
        rightArea.setCaretPosition(0);
        debounceTimer.restart();
    }

    public void loadFiles(Path left, Path center, Path right) {
        if (left != null) {
            loadFileToSlot(0, left);
        } else {
            leftPath = null;
            leftPathField.setText("");
            leftArea.setText("");
        }
        if (threeWay) {
            if (center != null) {
                loadFileToSlot(1, center);
            } else {
                centerPath = null;
                centerPathField.setText("");
                centerArea.setText("");
            }
        }
        if (right != null) {
            loadFileToSlot(2, right);
        } else {
            rightPath = null;
            rightPathField.setText("");
            rightArea.setText("");
        }
    }

    public void promptOpenAll() {
        if (!promptOpenSlot(0)) {
            return;
        }
        if (threeWay && !promptOpenSlot(1)) {
            return;
        }
        promptOpenSlot(2);
    }

    public boolean promptOpenSlot(int slot) {
        String title = switch (slot) {
            case 0 -> "Pilih File Left";
            case 1 -> "Pilih File Base (Common Ancestor)";
            default -> "Pilih File Right";
        };
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(title);
        chooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
        Path current = switch (slot) {
            case 0 -> leftPath;
            case 1 -> centerPath;
            default -> rightPath;
        };
        if (current != null && current.getParent() != null && Files.isDirectory(current.getParent())) {
            chooser.setCurrentDirectory(current.getParent().toFile());
        } else if (lastDirectory != null && lastDirectory.exists()) {
            chooser.setCurrentDirectory(lastDirectory);
        }

        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            File selected = chooser.getSelectedFile();
            lastDirectory = selected.getParentFile();
            loadFileToSlot(slot, selected.toPath());
            return true;
        }
        return false;
    }

    private void loadFileToSlot(int slot, Path path) {
        setStatus(true, "Membaca " + path.getFileName() + "...");
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws Exception {
                if (!Files.isRegularFile(path)) {
                    throw new IllegalArgumentException("File tidak ditemukan: " + path);
                }
                if (isOfficeOrPdf(path)) {
                    return documentParser.extractText(path);
                }
                try {
                    return Files.readString(path, StandardCharsets.UTF_8);
                } catch (MalformedInputException ex) {
                    return Files.readString(path, StandardCharsets.ISO_8859_1);
                }
            }

            @Override
            protected void done() {
                try {
                    String content = get();
                    switch (slot) {
                        case 0 -> {
                            leftPath = path;
                            leftPathField.setText(path.toString());
                            leftArea.setText(content);
                            leftArea.setCaretPosition(0);
                            applySyntaxStyle(leftArea, path);
                        }
                        case 1 -> {
                            centerPath = path;
                            centerPathField.setText(path.toString());
                            centerArea.setText(content);
                            centerArea.setCaretPosition(0);
                            applySyntaxStyle(centerArea, path);
                        }
                        default -> {
                            rightPath = path;
                            rightPathField.setText(path.toString());
                            rightArea.setText(content);
                            rightArea.setCaretPosition(0);
                            applySyntaxStyle(rightArea, path);
                        }
                    }
                    recompute();
                    String suffix = isOfficeOrPdf(path) ? " (teks diekstrak, read-only sumber asli)" : "";
                    setStatus(false, "Dimuat: " + path.getFileName() + suffix);
                } catch (Exception ex) {
                    setStatus(false, "Gagal membaca file.");
                    JOptionPane.showMessageDialog(
                        DiffEditorView.this,
                        "Gagal membaca file: " + ex.getMessage(),
                        "Error Baca File",
                        JOptionPane.ERROR_MESSAGE
                    );
                }
            }
        }.execute();
    }

    private void saveSlot(int slot) {
        if (slot == 0 && leftReadOnly) {
            return;
        }
        RSyntaxTextArea area = switch (slot) {
            case 0 -> leftArea;
            case 1 -> centerArea;
            default -> rightArea;
        };
        Path current = switch (slot) {
            case 0 -> leftPath;
            case 1 -> centerPath;
            default -> rightPath;
        };

        Path target = current;
        if (target == null || isOfficeOrPdf(target)) {
            JFileChooser chooser = new JFileChooser();
            chooser.setDialogTitle(target != null && isOfficeOrPdf(target)
                ? "Simpan Hasil Ekstraksi Teks Sebagai..."
                : "Simpan File");
            if (target != null && target.getParent() != null) {
                chooser.setCurrentDirectory(target.getParent().toFile());
            } else if (lastDirectory != null) {
                chooser.setCurrentDirectory(lastDirectory);
            }
            if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
                return;
            }
            target = chooser.getSelectedFile().toPath();
            lastDirectory = target.getParent() != null ? target.getParent().toFile() : lastDirectory;
        }

        writeCleanText(target, area.getText(), slot);
    }

    private void saveMergeOutput() {
        Path target = mergeOutputPath;
        if (target == null) {
            JFileChooser chooser = new JFileChooser();
            chooser.setDialogTitle("Simpan Output Three-Way Merge");
            if (lastDirectory != null && lastDirectory.exists()) {
                chooser.setCurrentDirectory(lastDirectory);
            }
            if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
                return;
            }
            target = chooser.getSelectedFile().toPath();
            mergeOutputPath = target;
        }
        writeCleanText(target, centerArea.getText(), -1);
    }

    private void writeCleanText(Path target, String rawText, int slot) {
        try {
            String clean = DiffEngine.getCleanText(rawText);
            if (target.getParent() != null) {
                Files.createDirectories(target.getParent());
            }
            Files.writeString(target, clean, StandardCharsets.UTF_8);
            if (slot == 0) {
                leftPath = target;
                leftPathField.setText(target.toString());
            } else if (slot == 1) {
                centerPath = target;
                centerPathField.setText(target.toString());
            } else if (slot == 2) {
                rightPath = target;
                rightPathField.setText(target.toString());
            }
            setStatus(false, "Tersimpan: " + target.getFileName());
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(
                this,
                "Gagal menyimpan file: " + ex.getMessage(),
                "Error Simpan File",
                JOptionPane.ERROR_MESSAGE
            );
        }
    }

    private void runAutoMerge() {
        List<String> l = List.of(DiffEngine.getCleanText(leftArea.getText()).split("\n", -1));
        List<String> b = List.of(DiffEngine.getCleanText(centerArea.getText()).split("\n", -1));
        List<String> r = List.of(DiffEngine.getCleanText(rightArea.getText()).split("\n", -1));
        DiffEngine.MergeResult res = diffEngine.mergeThreeWay(l, b, r);
        centerArea.setText(String.join("\n", res.mergedLines()));
        centerArea.setCaretPosition(0);
        overviewStrip.setBlocks(res.blocks());
        String msg = res.conflictCount() > 0
            ? "Auto-merge selesai dengan " + res.conflictCount() + " konflik."
            : "Auto-merge selesai tanpa konflik.";
        setStatus(false, msg);
        if (res.conflictCount() > 0) {
            JOptionPane.showMessageDialog(this, msg + "\nPeriksa dan selesaikan secara manual di panel Base.", "Konflik Merge", JOptionPane.WARNING_MESSAGE);
        }
    }

    private void recompute() {
        List<String> l = List.of(DiffEngine.getCleanText(leftArea.getText()).split("\n", -1));
        List<String> r = List.of(DiffEngine.getCleanText(rightArea.getText()).split("\n", -1));
        var blocks = diffEngine.diffTwoWay(l, r, preProcessor, LinePreProcessor.FilterOptions.defaults());
        if (!threeWay) {
            linkingCanvas.setBlocks(blocks);
        }
        overviewStrip.setBlocks(blocks);
    }

    private void scrollToRatio(double ratio) {
        double clamped = Math.max(0.0, Math.min(1.0, ratio));
        scrollBarToRatio(leftScroll.getVerticalScrollBar(), clamped);
        if (threeWay && centerScroll != null) {
            scrollBarToRatio(centerScroll.getVerticalScrollBar(), clamped);
        }
        scrollBarToRatio(rightScroll.getVerticalScrollBar(), clamped);
    }

    private void scrollBarToRatio(JScrollBar bar, double ratio) {
        int max = Math.max(0, bar.getMaximum() - bar.getVisibleAmount());
        bar.setValue((int) Math.round(max * ratio));
    }

    private void applySyntaxStyle(RSyntaxTextArea area, Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        String style = SyntaxConstants.SYNTAX_STYLE_NONE;
        if (name.endsWith(".java")) style = SyntaxConstants.SYNTAX_STYLE_JAVA;
        else if (name.endsWith(".xml") || name.endsWith(".svg")) style = SyntaxConstants.SYNTAX_STYLE_XML;
        else if (name.endsWith(".json")) style = SyntaxConstants.SYNTAX_STYLE_JSON;
        else if (name.endsWith(".js") || name.endsWith(".jsx")) style = SyntaxConstants.SYNTAX_STYLE_JAVASCRIPT;
        else if (name.endsWith(".ts") || name.endsWith(".tsx")) style = SyntaxConstants.SYNTAX_STYLE_TYPESCRIPT;
        else if (name.endsWith(".py")) style = SyntaxConstants.SYNTAX_STYLE_PYTHON;
        else if (name.endsWith(".sql")) style = SyntaxConstants.SYNTAX_STYLE_SQL;
        else if (name.endsWith(".html") || name.endsWith(".htm")) style = SyntaxConstants.SYNTAX_STYLE_HTML;
        else if (name.endsWith(".css")) style = SyntaxConstants.SYNTAX_STYLE_CSS;
        else if (name.endsWith(".bat") || name.endsWith(".cmd")) style = SyntaxConstants.SYNTAX_STYLE_WINDOWS_BATCH;
        else if (name.endsWith(".sh")) style = SyntaxConstants.SYNTAX_STYLE_UNIX_SHELL;
        else if (name.endsWith(".md")) style = SyntaxConstants.SYNTAX_STYLE_MARKDOWN;
        else if (name.endsWith(".properties") || name.endsWith(".ini")) style = SyntaxConstants.SYNTAX_STYLE_PROPERTIES_FILE;
        else if (name.endsWith(".yaml") || name.endsWith(".yml")) style = SyntaxConstants.SYNTAX_STYLE_YAML;
        area.setSyntaxEditingStyle(style);
    }

    private static boolean isOfficeOrPdf(Path path) {
        String lower = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return lower.endsWith(".docx") || lower.endsWith(".doc") || lower.endsWith(".xlsx")
            || lower.endsWith(".xls") || lower.endsWith(".pdf") || lower.endsWith(".odt")
            || lower.endsWith(".rtf");
    }

    private void setStatus(boolean loading, String msg) {
        if (statusListener != null) {
            statusListener.accept(loading, msg);
        }
    }
}