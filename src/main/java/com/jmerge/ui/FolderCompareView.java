package com.jmerge.ui;

import com.formdev.flatlaf.FlatClientProperties;
import com.jmerge.core.FolderSyncEngine;
import com.jmerge.integrations.ScmClient;
import com.jmerge.parsers.DocumentParser;
import com.jmerge.ui.dialogs.ScmDialog;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class FolderCompareView extends JPanel {

    @FunctionalInterface
    public interface OpenFileDiffHandler {
        void openFile(String title, Path left, Path right, boolean mediaMode, Runnable onSaved);
    }

    private final JTextField sourceField = new JTextField();
    private final JTextField targetField = new JTextField();
    private final JButton browseSourceBtn = new JButton("Browse...");
    private final JButton scmSourceBtn = new JButton("Git / SCM...");
    private final JButton browseTargetBtn = new JButton("Browse...");
    private final JButton compareBtn = new JButton("Bandingkan");

    private final DefaultTableModel model = new DefaultTableModel(
        new Object[]{"Path", "Status", "Source", "Target"}, 0
    ) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JTable table = new JTable(model);
    private final DiffEditorView previewEditor = new DiffEditorView(false, true);

    private final JButton syncButton = new JButton("Sync Source -> Target");
    private final JCheckBox deleteExtraCheckbox = new JCheckBox("Hapus ekstra di Target");
    private final JCheckBox gitIgnoreCheckbox = new JCheckBox("Gunakan .gitignore", true);
    private final JComboBox<String> filterCombo = new JComboBox<>(new String[]{
        "Semua", "Hanya Perbedaan", "Changed", "Inserted", "Removed", "Unchanged"
    });

    private final JPanel northCard = new JPanel(new BorderLayout(0, 6));
    private final JPanel actionBar = new JPanel();

    private final FolderSyncEngine engine = new FolderSyncEngine();
    private final ScmClient scmClient = new ScmClient();
    private final DocumentParser documentParser = new DocumentParser();

    private final List<FolderSyncEngine.CompareEntry> allEntries = new ArrayList<>();
    private final List<FolderSyncEngine.CompareEntry> visibleEntries = new ArrayList<>();

    private boolean sourceIsGitRemote = false;
    private String lastClonedKey = null;
    private Path clonedSourceDir = null;

    private String pendingBranchOrRef = null;
    private String activeRemoteUrl = null;
    private Path pendingLocalRepoDir = null;
    private String pendingLocalRevision = null;
    private String activeLocalRevDisplay = null;

    private Path activeSourcePath = null;
    private Path activeTargetPath = null;
    private File lastDirectory = null;
    private Path appRoot = Path.of("").toAbsolutePath();

    private BiConsumer<Boolean, String> statusListener;
    private OpenFileDiffHandler onOpenFileDiff;

    public FolderCompareView() {
        super(new BorderLayout());

        northCard.add(buildPathPanel(), BorderLayout.NORTH);
        northCard.add(buildActionBar(), BorderLayout.SOUTH);

        configureTableStyle();

        // Auto re-compare folder setelah file Target di-save dari previewEditor
        previewEditor.setOnFileSaved(this::startCompare);

        JScrollPane tableScroll = new JScrollPane(table);
        tableScroll.setBorder(BorderFactory.createEmptyBorder());

        JSplitPane split = new JSplitPane(
            JSplitPane.VERTICAL_SPLIT,
            tableScroll,
            previewEditor
        );
        split.setResizeWeight(0.55);
        split.setBorder(BorderFactory.createEmptyBorder());

        add(northCard, BorderLayout.NORTH);
        add(split, BorderLayout.CENTER);

        applyPanelTheme();
        wireEvents();
    }

    @Override
    public void updateUI() {
        super.updateUI();
        SwingUtilities.invokeLater(this::applyPanelTheme);
    }

    private void applyPanelTheme() {
        boolean dark = LinkingCanvas.isDarkTheme();
        Color cardBg = dark ? new Color(28, 33, 40) : new Color(248, 250, 252);
        Color border = dark ? new Color(46, 52, 62) : new Color(226, 232, 240);

        northCard.setBackground(cardBg);
        northCard.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, border),
            BorderFactory.createEmptyBorder(10, 12, 8, 12)
        ));
        actionBar.setOpaque(false);
        actionBar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, border),
            BorderFactory.createEmptyBorder(8, 0, 0, 0)
        ));
        table.setGridColor(dark ? new Color(40, 45, 54) : new Color(226, 232, 240));
        repaint();
    }

    public void setAppRoot(Path appRoot) {
        if (appRoot != null) {
            this.appRoot = appRoot;
        }
    }

    private JPanel buildPathPanel() {
        JPanel p = new JPanel(new GridBagLayout());
        p.setOpaque(false);
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 4, 3, 6);
        c.fill = GridBagConstraints.HORIZONTAL;

        JLabel srcLabel = new JLabel("Source (Read-Only)");
        srcLabel.setFont(srcLabel.getFont().deriveFont(Font.BOLD, 12f));
        c.gridx = 0; c.gridy = 0; c.weightx = 0;
        p.add(srcLabel, c);

        c.gridx = 1; c.weightx = 1.0;
        sourceField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Path folder lokal, arsip (.zip/.tar*), atau URL Git remote...");
        sourceField.putClientProperty(FlatClientProperties.STYLE, "arc: 8; margin: 4,8,4,8;");
        sourceField.setToolTipText("Path folder lokal, arsip (.zip/.tar*), atau URL Git remote");
        p.add(sourceField, c);

        JPanel srcBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        srcBtns.setOpaque(false);
        styleSecondaryButton(browseSourceBtn);
        browseSourceBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 8; margin: 4,12,4,12;");
        scmSourceBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        scmSourceBtn.putClientProperty(FlatClientProperties.STYLE,
            "arc: 8; margin: 4,12,4,12; background: #2563EB24; hoverBackground: #2563EB40; borderColor: #3B82F680;");
        srcBtns.add(browseSourceBtn);
        srcBtns.add(scmSourceBtn);
        c.gridx = 2; c.weightx = 0; c.insets = new Insets(3, 0, 3, 0);
        p.add(srcBtns, c);

        JLabel dstLabel = new JLabel("Target");
        dstLabel.setFont(dstLabel.getFont().deriveFont(Font.BOLD, 12f));
        c.gridx = 0; c.gridy = 1; c.weightx = 0; c.insets = new Insets(3, 4, 3, 6);
        p.add(dstLabel, c);

        c.gridx = 1; c.weightx = 1.0;
        targetField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Path folder lokal atau arsip (.zip/.tar*, read-only)...");
        targetField.putClientProperty(FlatClientProperties.STYLE, "arc: 8; margin: 4,8,4,8;");
        targetField.setToolTipText("Path folder lokal atau arsip (.zip/.tar*, read-only)");
        p.add(targetField, c);

        styleSecondaryButton(browseTargetBtn);
        c.gridx = 2; c.weightx = 0; c.insets = new Insets(3, 0, 3, 0);
        p.add(browseTargetBtn, c);

        return p;
    }

    private JPanel buildActionBar() {
        actionBar.setLayout(new BoxLayout(actionBar, BoxLayout.X_AXIS));

        compareBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        compareBtn.setFont(compareBtn.getFont().deriveFont(Font.BOLD, 12.5f));
        compareBtn.putClientProperty(FlatClientProperties.STYLE,
            "arc: 8; margin: 5,16,5,16; background: #2563EB; foreground: #FFFFFF; hoverBackground: #1D4ED8; borderWidth: 0;");

        filterCombo.putClientProperty(FlatClientProperties.STYLE, "arc: 8;");
        filterCombo.setMaximumSize(new Dimension(160, 30));

        styleSecondaryButton(syncButton);
        syncButton.putClientProperty(FlatClientProperties.STYLE, "arc: 8; margin: 5,14,5,14;");

        JLabel filterLbl = new JLabel("Filter:");
        filterLbl.setFont(filterLbl.getFont().deriveFont(Font.PLAIN, 12f));

        actionBar.add(compareBtn);
        actionBar.add(Box.createHorizontalStrut(12));
        actionBar.add(filterLbl);
        actionBar.add(Box.createHorizontalStrut(6));
        actionBar.add(filterCombo);
        actionBar.add(Box.createHorizontalStrut(12));
        actionBar.add(gitIgnoreCheckbox);
        actionBar.add(Box.createHorizontalStrut(8));
        actionBar.add(deleteExtraCheckbox);
        actionBar.add(Box.createHorizontalGlue());
        actionBar.add(syncButton);

        return actionBar;
    }

    private void styleSecondaryButton(JButton btn) {
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.setFocusable(false);
        btn.putClientProperty(FlatClientProperties.STYLE, "arc: 8; margin: 4,12,4,12;");
    }

    private void configureTableStyle() {
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowHeight(26);
        table.setShowVerticalLines(false);
        table.setIntercellSpacing(new Dimension(8, 1));
        table.getTableHeader().setReorderingAllowed(false);

        table.getColumnModel().getColumn(0).setPreferredWidth(520);
        table.getColumnModel().getColumn(1).setPreferredWidth(110);
        table.getColumnModel().getColumn(2).setPreferredWidth(110);
        table.getColumnModel().getColumn(3).setPreferredWidth(110);

        table.getColumnModel().getColumn(1).setCellRenderer(new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable tbl, Object val, boolean isSel, boolean hasFocus, int row, int col) {
                JLabel lbl = (JLabel) super.getTableCellRendererComponent(tbl, val, isSel, hasFocus, row, col);
                lbl.setHorizontalAlignment(SwingConstants.CENTER);
                lbl.setFont(lbl.getFont().deriveFont(Font.BOLD, 11.5f));
                if (!isSel && val instanceof FolderSyncEngine.EntryStatus st) {
                    boolean dark = LinkingCanvas.isDarkTheme();
                    lbl.setForeground(switch (st) {
                        case CHANGED -> dark ? new Color(96, 165, 250) : new Color(37, 99, 235);
                        case INSERTED -> dark ? new Color(74, 222, 128) : new Color(22, 163, 74);
                        case REMOVED -> dark ? new Color(248, 113, 113) : new Color(220, 38, 38);
                        case FOLDER -> dark ? new Color(251, 191, 36) : new Color(217, 119, 6);
                        default -> dark ? new Color(148, 163, 184) : new Color(100, 116, 139);
                    });
                }
                return lbl;
            }
        });

        DefaultTableCellRenderer sizeRenderer = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable tbl, Object val, boolean isSel, boolean hasFocus, int row, int col) {
                String text = "-";
                if (val instanceof Number num) {
                    long bytes = num.longValue();
                    if (bytes > 0) {
                        text = formatBytes(bytes);
                    }
                }
                JLabel lbl = (JLabel) super.getTableCellRendererComponent(tbl, text, isSel, hasFocus, row, col);
                lbl.setHorizontalAlignment(SwingConstants.RIGHT);
                return lbl;
            }
        };
        table.getColumnModel().getColumn(2).setCellRenderer(sizeRenderer);
        table.getColumnModel().getColumn(3).setCellRenderer(sizeRenderer);
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.ROOT, "%.2f MB", bytes / (1024.0 * 1024.0));
    }

    private void wireEvents() {
        browseSourceBtn.addActionListener(e -> browsePath(sourceField, "Pilih Folder / Arsip Source"));
        scmSourceBtn.addActionListener(e -> openScmDialog());
        browseTargetBtn.addActionListener(e -> browsePath(targetField, "Pilih Folder / Arsip Target"));
        compareBtn.addActionListener(e -> startCompare());
        filterCombo.addActionListener(e -> applyFilter());

        sourceField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { onSourceTextChanged(); }
            @Override public void removeUpdate(DocumentEvent e) { onSourceTextChanged(); }
            @Override public void changedUpdate(DocumentEvent e) { onSourceTextChanged(); }
        });

        syncButton.addActionListener(e -> executeSync());

        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                int row = table.getSelectedRow();
                if (row >= 0) {
                    int modelRow = table.convertRowIndexToModel(row);
                    if (modelRow >= 0 && modelRow < visibleEntries.size()) {
                        previewEntry(visibleEntries.get(modelRow));
                    }
                }
            }
        });

        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && table.getSelectedRow() >= 0) {
                    int modelRow = table.convertRowIndexToModel(table.getSelectedRow());
                    if (modelRow >= 0 && modelRow < visibleEntries.size()) {
                        openEntryInTab(visibleEntries.get(modelRow));
                    }
                }
            }
        });
    }

    public void openScmDialog() {
        JFrame owner = (JFrame) SwingUtilities.getWindowAncestor(this);
        ScmDialog dlg = new ScmDialog(owner);
        dlg.setVisible(true);
        if (!dlg.isConfirmed()) return;

        if (dlg.getSelectedMode() == ScmDialog.SourceMode.REMOTE_CLONE) {
            clearPendingLocalRevision();
            activeRemoteUrl = dlg.getRemoteUrl();
            pendingBranchOrRef = dlg.getBranchOrRef();
            sourceField.setText(activeRemoteUrl);
            setSourceIsGitRemote(true);
        } else {
            clearPendingRemote();
            pendingLocalRepoDir = dlg.getLocalRepoDir();
            pendingLocalRevision = dlg.getRevision();
            activeLocalRevDisplay = pendingLocalRepoDir + "@" + pendingLocalRevision;
            sourceField.setText(activeLocalRevDisplay);
            setSourceIsGitRemote(true);
        }
        if (!targetField.getText().isBlank()) {
            startCompare();
        } else {
            setStatus(false, "Source Git telah diisi. Pilih Target lalu klik Bandingkan.");
        }
    }

    private void clearPendingRemote() {
        activeRemoteUrl = null;
        pendingBranchOrRef = null;
    }

    private void clearPendingLocalRevision() {
        pendingLocalRepoDir = null;
        pendingLocalRevision = null;
        activeLocalRevDisplay = null;
    }

    private void onSourceTextChanged() {
        String text = sourceField.getText().trim();
        boolean matchesLocalRev = pendingLocalRepoDir != null
            && activeLocalRevDisplay != null
            && text.equals(activeLocalRevDisplay);
        if (!matchesLocalRev && pendingLocalRepoDir != null) {
            clearPendingLocalRevision();
        }

        boolean matchesRemote = activeRemoteUrl != null && text.equals(activeRemoteUrl);
        if (!matchesRemote && activeRemoteUrl != null) {
            clearPendingRemote();
        }

        boolean isGit = ScmClient.isGitRemoteUrl(text) || matchesLocalRev;
        setSourceIsGitRemote(isGit);
    }

    private void browsePath(JTextField field, String title) {
        JFileChooser chooser = createChooser(title, field.getText());
        chooser.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            File selected = chooser.getSelectedFile();
            lastDirectory = selected.isDirectory() ? selected : selected.getParentFile();
            if (field == this.sourceField) {
                clearPendingRemote();
                clearPendingLocalRevision();
            }
            field.setText(selected.getAbsolutePath());
        }
    }

    private JFileChooser createChooser(String title, String currentPath) {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(title);
        if (currentPath != null && !currentPath.isBlank() && !ScmClient.isGitRemoteUrl(currentPath)) {
            File f = new File(currentPath.trim());
            if (f.exists()) {
                chooser.setCurrentDirectory(f.isDirectory() ? f : f.getParentFile());
            } else if (lastDirectory != null && lastDirectory.exists()) {
                chooser.setCurrentDirectory(lastDirectory);
            }
        } else if (lastDirectory != null && lastDirectory.exists()) {
            chooser.setCurrentDirectory(lastDirectory);
        }
        return chooser;
    }

    public void promptOpenSourceAndTarget() {
        JFileChooser srcChooser = createChooser("Pilih Folder / Arsip Source (Read-Only)", sourceField.getText());
        srcChooser.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
        if (srcChooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File srcFile = srcChooser.getSelectedFile();
        lastDirectory = srcFile.isDirectory() ? srcFile : srcFile.getParentFile();
        clearPendingRemote();
        clearPendingLocalRevision();
        sourceField.setText(srcFile.getAbsolutePath());

        JFileChooser dstChooser = createChooser("Pilih Folder / Arsip Target", targetField.getText());
        dstChooser.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
        if (dstChooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File dstFile = dstChooser.getSelectedFile();
        lastDirectory = dstFile.isDirectory() ? dstFile : dstFile.getParentFile();
        targetField.setText(dstFile.getAbsolutePath());

        startCompare();
    }

    public void loadPaths(String sourcePath, String targetPath) {
        clearPendingRemote();
        clearPendingLocalRevision();
        sourceField.setText(sourcePath == null ? "" : sourcePath.trim());
        targetField.setText(targetPath == null ? "" : targetPath.trim());
        if (!sourceField.getText().isBlank() && !targetField.getText().isBlank()) {
            startCompare();
        }
    }

    public void setStatusListener(BiConsumer<Boolean, String> listener) {
        this.statusListener = listener;
        this.previewEditor.setStatusListener(listener);
    }

    public void setOnOpenFileDiff(OpenFileDiffHandler handler) {
        this.onOpenFileDiff = handler;
    }

    public void setSourceIsGitRemote(boolean isGitRemote) {
        this.sourceIsGitRemote = isGitRemote;
        syncButton.setEnabled(!isGitRemote);
        deleteExtraCheckbox.setEnabled(!isGitRemote);
        syncButton.setToolTipText(
            isGitRemote
                ? "Nonaktif untuk Git Remote / Revisi Git (read-only)"
                : "Sinkronisasi satu arah Source -> Target"
        );
    }

    public void setEntries(List<FolderSyncEngine.CompareEntry> entries) {
        allEntries.clear();
        if (entries != null) {
            allEntries.addAll(entries);
        }
        applyFilter();
    }

    public void disposeTempClones() {
        if (clonedSourceDir != null) {
            ScmClient.deleteTreeForce(clonedSourceDir);
            clonedSourceDir = null;
            lastClonedKey = null;
        }
    }

    private void applyFilter() {
        String selectedFilter = (String) filterCombo.getSelectedItem();
        if (selectedFilter == null) selectedFilter = "Semua";
        visibleEntries.clear();
        model.setRowCount(0);

        for (FolderSyncEngine.CompareEntry entry : allEntries) {
            boolean show = switch (selectedFilter) {
                case "Hanya Perbedaan" -> entry.status() == FolderSyncEngine.EntryStatus.CHANGED
                    || entry.status() == FolderSyncEngine.EntryStatus.INSERTED
                    || entry.status() == FolderSyncEngine.EntryStatus.REMOVED;
                case "Changed" -> entry.status() == FolderSyncEngine.EntryStatus.CHANGED;
                case "Inserted" -> entry.status() == FolderSyncEngine.EntryStatus.INSERTED;
                case "Removed" -> entry.status() == FolderSyncEngine.EntryStatus.REMOVED;
                case "Unchanged" -> entry.status() == FolderSyncEngine.EntryStatus.UNCHANGED;
                default -> true;
            };
            if (show) {
                visibleEntries.add(entry);
                model.addRow(new Object[]{
                    entry.relativePath(),
                    entry.status(),
                    entry.sourceSize(),
                    entry.targetSize()
                });
            }
        }
    }

    public void startCompare() {
        String srcRaw = sourceField.getText().trim();
        String dstRaw = targetField.getText().trim();
        if (srcRaw.isEmpty() || dstRaw.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Harap isi path Source dan Target terlebih dahulu.", "Path Kosong", JOptionPane.WARNING_MESSAGE);
            return;
        }

        boolean isLocalRev = pendingLocalRepoDir != null
            && pendingLocalRevision != null
            && activeLocalRevDisplay != null
            && srcRaw.equals(activeLocalRevDisplay);
        boolean isRemoteGit = !isLocalRev && ScmClient.isGitRemoteUrl(srcRaw);
        boolean readOnlyGit = isRemoteGit || isLocalRev;
        boolean useGitIgnore = gitIgnoreCheckbox.isSelected();
        String branchSnapshot = (activeRemoteUrl != null && srcRaw.equals(activeRemoteUrl)) ? pendingBranchOrRef : null;
        Path localRepoSnapshot = pendingLocalRepoDir;
        String localRevSnapshot = pendingLocalRevision;

        setSourceIsGitRemote(readOnlyGit);
        setStatus(true, readOnlyGit ? "Menyiapkan sumber Git..." : "Membandingkan folder...");

        new SwingWorker<CompareOutcome, Void>() {
            @Override
            protected CompareOutcome doInBackground() throws Exception {
                Path srcPath;
                String warning = null;
                if (isLocalRev) {
                    String key = "REV:" + localRepoSnapshot.toAbsolutePath() + "@" + localRevSnapshot;
                    if (clonedSourceDir != null && key.equals(lastClonedKey) && Files.isDirectory(clonedSourceDir)) {
                        srcPath = clonedSourceDir;
                    } else {
                        disposeTempClones();
                        try (ExecutorService vExec = Executors.newVirtualThreadPerTaskExecutor()) {
                            srcPath = vExec.submit(() ->
                                scmClient.materializeGitRevisionTree(localRepoSnapshot, localRevSnapshot, appRoot)
                            ).get();
                        }
                        clonedSourceDir = srcPath;
                        lastClonedKey = key;
                    }
                } else if (isRemoteGit) {
                    String key = "URL:" + srcRaw + "#" + (branchSnapshot == null ? "" : branchSnapshot);
                    if (clonedSourceDir != null && key.equals(lastClonedKey) && Files.isDirectory(clonedSourceDir)) {
                        srcPath = clonedSourceDir;
                    } else {
                        disposeTempClones();
                        try (ExecutorService vExec = Executors.newVirtualThreadPerTaskExecutor()) {
                            srcPath = vExec.submit(() ->
                                scmClient.shallowCloneGit(srcRaw, branchSnapshot, appRoot)
                            ).get();
                        }
                        clonedSourceDir = srcPath;
                        lastClonedKey = key;
                    }
                } else {
                    srcPath = Path.of(srcRaw);
                    if (!Files.exists(srcPath)) {
                        throw new IOException("Source tidak ditemukan: " + srcPath);
                    }
                }

                Path dstPath = Path.of(dstRaw);
                if (!Files.exists(dstPath)) {
                    throw new IOException("Target tidak ditemukan: " + dstPath);
                }

                List<String> simpleIgnores = new ArrayList<>();
                List<Pattern> globIgnores = new ArrayList<>();
                if (useGitIgnore) {
                    loadGitIgnoreRules(srcPath, simpleIgnores, globIgnores);
                    loadGitIgnoreRules(dstPath, simpleIgnores, globIgnores);
                }

                boolean srcArchive = Files.isRegularFile(srcPath) && FolderSyncEngine.isArchive(srcPath);
                boolean dstArchive = Files.isRegularFile(dstPath) && FolderSyncEngine.isArchive(dstPath);

                List<FolderSyncEngine.CompareEntry> entries;
                if (!srcArchive && !dstArchive) {
                    entries = engine.compare(srcPath, dstPath, useGitIgnore, simpleIgnores);
                } else {
                    boolean hasNonZip = (srcArchive && !isZip(srcPath)) || (dstArchive && !isZip(dstPath));
                    if (hasNonZip) {
                        warning = "Arsip non-ZIP dibandingkan berdasarkan daftar path saja.";
                    }
                    entries = compareWithArchives(srcPath, srcArchive, dstPath, dstArchive, simpleIgnores);
                }

                if (!globIgnores.isEmpty()) {
                    entries = entries.stream()
                        .filter(en -> !matchesAnyGlob(en.relativePath(), globIgnores))
                        .toList();
                }

                return new CompareOutcome(srcPath, dstPath, entries, warning);
            }

            @Override
            protected void done() {
                try {
                    CompareOutcome outcome = get();
                    activeSourcePath = outcome.srcPath();
                    activeTargetPath = outcome.dstPath();
                    setEntries(outcome.entries());
                    String msg = "Selesai (" + outcome.entries().size() + " item)";
                    if (outcome.warning() != null) msg += " — " + outcome.warning();
                    setStatus(false, msg);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    setStatus(false, "Perbandingan dibatalkan.");
                } catch (Exception ex) {
                    setStatus(false, "Gagal membandingkan.");
                    JOptionPane.showMessageDialog(FolderCompareView.this, "Gagal membandingkan: " + rootMessage(ex), "Error Perbandingan", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void executeSync() {
        if (sourceIsGitRemote) {
            JOptionPane.showMessageDialog(this, "Sync dinonaktifkan karena Source berupa Git Remote atau Revisi Git.");
            return;
        }
        String srcRaw = sourceField.getText().trim();
        String dstRaw = targetField.getText().trim();
        if (srcRaw.isEmpty() || dstRaw.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Harap isi path Source dan Target terlebih dahulu.");
            return;
        }

        Path src = Path.of(srcRaw);
        Path dst = Path.of(dstRaw);
        if (!Files.isDirectory(src)
            || (Files.exists(dst) && !Files.isDirectory(dst))
            || FolderSyncEngine.isArchive(src)
            || FolderSyncEngine.isArchive(dst)) {
            JOptionPane.showMessageDialog(this, "Sync hanya didukung antar folder lokal (arsip bersifat read-only).", "Sync Tidak Tersedia", JOptionPane.WARNING_MESSAGE);
            return;
        }

        boolean deleteExtra = deleteExtraCheckbox.isSelected();
        String message = deleteExtra
            ? "Sinkronisasi satu arah Source -> Target dan HAPUS file ekstra di Target?\nTindakan penghapusan tidak dapat dibatalkan."
            : "Sinkronisasi satu arah Source -> Target (salin file baru/berubah)?";
        int confirm = JOptionPane.showConfirmDialog(this, message, "Konfirmasi Sinkronisasi", JOptionPane.YES_NO_OPTION, deleteExtra ? JOptionPane.WARNING_MESSAGE : JOptionPane.QUESTION_MESSAGE);
        if (confirm != JOptionPane.YES_OPTION) return;

        setStatus(true, "Menyinkronkan Source -> Target...");
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                engine.syncOneWaySourceToTarget(src, dst, deleteExtra, false);
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                    setStatus(false, "Sinkronisasi selesai.");
                    startCompare();
                } catch (Exception ex) {
                    setStatus(false, "Sinkronisasi gagal.");
                    JOptionPane.showMessageDialog(FolderCompareView.this, "Gagal sinkronisasi: " + rootMessage(ex), "Error Sinkronisasi", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void previewEntry(FolderSyncEngine.CompareEntry entry) {
        if (entry.status() == FolderSyncEngine.EntryStatus.FOLDER || activeSourcePath == null || activeTargetPath == null) {
            previewEditor.setTargetPathForSave(null, null);
            previewEditor.setTexts("", "", "");
            return;
        }
        Path leftFile = (!FolderSyncEngine.isArchive(activeSourcePath) && entry.status() != FolderSyncEngine.EntryStatus.INSERTED)
            ? activeSourcePath.resolve(entry.relativePath()) : null;
        Path rightFile = (!FolderSyncEngine.isArchive(activeTargetPath) && entry.status() != FolderSyncEngine.EntryStatus.REMOVED)
            ? activeTargetPath.resolve(entry.relativePath()) : null;
        previewEditor.setTargetPathForSave(leftFile, rightFile);

        setStatus(true, "Memuat pratinjau " + entry.relativePath() + "...");
        new SwingWorker<String[], Void>() {
            @Override
            protected String[] doInBackground() throws Exception {
                String left = readSideText(activeSourcePath, entry.relativePath(), entry.status() != FolderSyncEngine.EntryStatus.INSERTED);
                String right = readSideText(activeTargetPath, entry.relativePath(), entry.status() != FolderSyncEngine.EntryStatus.REMOVED);
                return new String[]{left, right};
            }

            @Override
            protected void done() {
                try {
                    String[] pair = get();
                    previewEditor.setTexts(pair[0], "", pair[1]);
                    setStatus(false, "Pratinjau: " + entry.relativePath());
                } catch (Exception ex) {
                    setStatus(false, "Gagal memuat pratinjau.");
                    previewEditor.setTexts("", "", "[Gagal membaca pratinjau: " + rootMessage(ex) + "]");
                }
            }
        }.execute();
    }

    private String readSideText(Path root, String rel, boolean existsInSide) throws Exception {
        if (!existsInSide) return "";
        if (Files.isRegularFile(root) && FolderSyncEngine.isArchive(root)) {
            if (!isZip(root)) return "[Pratinjau isi arsip non-ZIP belum didukung.]";
            try (ZipFile zf = new ZipFile(root.toFile())) {
                ZipEntry ze = findZipEntry(zf, rel);
                if (ze == null || ze.isDirectory()) return "";
                if (isMediaOrBinaryName(rel)) return "[File biner/gambar — gunakan tab Media untuk perbandingan.]";
                try (InputStream is = zf.getInputStream(ze)) {
                    return new String(is.readNBytes(2 * 1024 * 1024), StandardCharsets.UTF_8);
                }
            }
        }
        Path file = root.resolve(rel);
        if (!Files.isRegularFile(file)) return "";
        if (isMediaOrBinaryName(rel)) return "[File biner/gambar — double-click baris untuk membuka di tab Media.]";
        if (isDocumentName(rel)) return documentParser.extractText(file);
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (MalformedInputException ex) {
            return Files.readString(file, StandardCharsets.ISO_8859_1);
        }
    }

    private void openEntryInTab(FolderSyncEngine.CompareEntry entry) {
        if (onOpenFileDiff == null || entry.status() == FolderSyncEngine.EntryStatus.FOLDER || activeSourcePath == null || activeTargetPath == null) return;
        if (FolderSyncEngine.isArchive(activeSourcePath) || FolderSyncEngine.isArchive(activeTargetPath)) {
            JOptionPane.showMessageDialog(this, "Pembukaan tab terpisah saat ini hanya tersedia untuk file dari folder lokal (bukan di dalam arsip).");
            return;
        }
        Path left = entry.status() == FolderSyncEngine.EntryStatus.INSERTED ? null : activeSourcePath.resolve(entry.relativePath());
        Path right = entry.status() == FolderSyncEngine.EntryStatus.REMOVED ? null : activeTargetPath.resolve(entry.relativePath());
        String name = Path.of(entry.relativePath()).getFileName().toString();
        onOpenFileDiff.openFile(name, left, right, isMediaOrBinaryName(entry.relativePath()), this::startCompare);
    }

    private List<FolderSyncEngine.CompareEntry> compareWithArchives(
        Path srcPath, boolean srcArchive,
        Path dstPath, boolean dstArchive,
        List<String> simpleIgnores
    ) throws IOException {
        Map<String, EntryMeta> srcMap = srcArchive ? readArchiveMeta(srcPath) : readDirMeta(srcPath);
        Map<String, EntryMeta> dstMap = dstArchive ? readArchiveMeta(dstPath) : readDirMeta(dstPath);

        Set<String> all = new TreeSet<>();
        all.addAll(srcMap.keySet());
        all.addAll(dstMap.keySet());

        List<FolderSyncEngine.CompareEntry> result = new ArrayList<>();
        for (String rel : all) {
            if (isSimpleIgnored(rel, simpleIgnores)) continue;
            EntryMeta sm = srcMap.get(rel);
            EntryMeta dm = dstMap.get(rel);
            if ((sm != null && sm.directory()) || (dm != null && dm.directory())) {
                result.add(new FolderSyncEngine.CompareEntry(rel, FolderSyncEngine.EntryStatus.FOLDER, 0, 0));
            } else if (sm != null && dm == null) {
                result.add(new FolderSyncEngine.CompareEntry(rel, FolderSyncEngine.EntryStatus.REMOVED, sm.size(), 0));
            } else if (sm == null && dm != null) {
                result.add(new FolderSyncEngine.CompareEntry(rel, FolderSyncEngine.EntryStatus.INSERTED, 0, dm.size()));
            } else if (sm != null && dm != null) {
                boolean same = (sm.crc() != null && dm.crc() != null)
                    ? (sm.size() == dm.size() && sm.crc().equals(dm.crc()))
                    : (sm.size() == dm.size());
                FolderSyncEngine.EntryStatus st = same ? FolderSyncEngine.EntryStatus.UNCHANGED : FolderSyncEngine.EntryStatus.CHANGED;
                result.add(new FolderSyncEngine.CompareEntry(rel, st, Math.max(0, sm.size()), Math.max(0, dm.size())));
            }
        }
        return result;
    }

    private Map<String, EntryMeta> readArchiveMeta(Path archive) throws IOException {
        Map<String, EntryMeta> map = new HashMap<>();
        if (isZip(archive)) {
            try (ZipFile zf = new ZipFile(archive.toFile())) {
                Enumeration<? extends ZipEntry> en = zf.entries();
                while (en.hasMoreElements()) {
                    ZipEntry ze = en.nextElement();
                    String rel = normalizeRel(ze.getName());
                    if (rel.isEmpty()) continue;
                    map.put(rel, new EntryMeta(ze.isDirectory(), Math.max(0, ze.getSize()), ze.isDirectory() ? null : ze.getCrc()));
                }
            }
        } else {
            for (String rawName : engine.listArchiveEntries(archive)) {
                boolean isDir = rawName.endsWith("/") || rawName.endsWith("\\");
                String rel = normalizeRel(rawName);
                if (rel.isEmpty()) continue;
                map.put(rel, new EntryMeta(isDir, 0L, null));
            }
        }
        return map;
    }

    private Map<String, EntryMeta> readDirMeta(Path root) throws IOException {
        Map<String, EntryMeta> map = new HashMap<>();
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                if (!dir.equals(root)) {
                    Path name = dir.getFileName();
                    if (name != null && ".git".equals(name.toString())) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    String rel = normalizeRel(root.relativize(dir).toString());
                    if (!rel.isEmpty()) {
                        map.put(rel, new EntryMeta(true, 0L, null));
                    }
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (!file.equals(root)) {
                    String rel = normalizeRel(root.relativize(file).toString());
                    if (!rel.isEmpty()) {
                        try {
                            long size = Files.size(file);
                            long crc = computeFileCrc(file);
                            map.put(rel, new EntryMeta(false, size, crc));
                        } catch (IOException ignored) {
                            map.put(rel, new EntryMeta(false, 0L, null));
                        }
                    }
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException exc) {
                return FileVisitResult.CONTINUE;
            }
        });
        return map;
    }

    private long computeFileCrc(Path file) throws IOException {
        CRC32 crc = new CRC32();
        try (InputStream is = Files.newInputStream(file)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) >= 0) crc.update(buf, 0, n);
        }
        return crc.getValue();
    }

    private ZipEntry findZipEntry(ZipFile zf, String normalizedRel) {
        ZipEntry direct = zf.getEntry(normalizedRel);
        if (direct != null) return direct;
        Enumeration<? extends ZipEntry> en = zf.entries();
        while (en.hasMoreElements()) {
            ZipEntry ze = en.nextElement();
            if (normalizeRel(ze.getName()).equals(normalizedRel)) return ze;
        }
        return null;
    }

    private void loadGitIgnoreRules(Path root, List<String> simpleIgnores, List<Pattern> globIgnores) {
        if (!Files.isDirectory(root)) return;
        Path gi = root.resolve(".gitignore");
        if (!Files.isRegularFile(gi)) return;
        try {
            for (String line : Files.readAllLines(gi, StandardCharsets.UTF_8)) {
                String trimmed = normalizeRel(line.trim());
                if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("!")) continue;
                if (trimmed.contains("*") || trimmed.contains("?")) {
                    globIgnores.add(globToRegex(trimmed));
                } else {
                    simpleIgnores.add(trimmed);
                }
            }
        } catch (IOException ignored) {
        }
    }

    private Pattern globToRegex(String glob) {
        StringBuilder sb = new StringBuilder("(^|.*/)");
        for (char ch : glob.toCharArray()) {
            switch (ch) {
                case '*' -> sb.append("[^/]*");
                case '?' -> sb.append("[^/]");
                case '.', '(', ')', '+', '|', '^', '$', '@', '%', '[', ']', '{', '}', '\\' -> sb.append('\\').append(ch);
                default -> sb.append(ch);
            }
        }
        sb.append("(/.*)?$");
        return Pattern.compile(sb.toString());
    }

    private boolean matchesAnyGlob(String rel, List<Pattern> patterns) {
        for (Pattern pat : patterns) {
            if (pat.matcher(rel).matches()) return true;
        }
        return false;
    }

    private boolean isSimpleIgnored(String rel, List<String> patterns) {
        String normRel = normalizeRel(rel);
        for (String pat : patterns) {
            String clean = normalizeRel(pat);
            if (clean.isEmpty()) continue;
            if (normRel.equals(clean)
                || normRel.startsWith(clean + "/")
                || normRel.endsWith("/" + clean)
                || normRel.contains("/" + clean + "/")) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeRel(String raw) {
        String s = raw == null ? "" : raw.replace('\\', '/');
        while (s.startsWith("./")) s = s.substring(2);
        while (s.startsWith("/")) s = s.substring(1);
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    private static boolean isZip(Path path) {
        return path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip");
    }

    private static boolean isDocumentName(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".docx") || lower.endsWith(".doc") || lower.endsWith(".xlsx")
            || lower.endsWith(".xls") || lower.endsWith(".pdf") || lower.endsWith(".odt")
            || lower.endsWith(".rtf");
    }

    private static boolean isMediaOrBinaryName(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")
            || lower.endsWith(".bmp") || lower.endsWith(".gif") || lower.endsWith(".webp")
            || lower.endsWith(".exe") || lower.endsWith(".dll") || lower.endsWith(".jar")
            || lower.endsWith(".class") || lower.endsWith(".bin") || lower.endsWith(".ico");
    }

    private void setStatus(boolean loading, String msg) {
        if (statusListener != null) statusListener.accept(loading, msg);
    }

    private static String rootMessage(Throwable ex) {
        Throwable cur = ex;
        while (cur.getCause() != null) cur = cur.getCause();
        return cur.getMessage() != null ? cur.getMessage() : cur.getClass().getSimpleName();
    }

    private record EntryMeta(boolean directory, long size, Long crc) {}

    private record CompareOutcome(Path srcPath, Path dstPath, List<FolderSyncEngine.CompareEntry> entries, String warning) {}
}