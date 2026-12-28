package com.jmerge.ui;

import com.jmerge.core.DiffEngine;
import com.jmerge.core.LinePreProcessor;
import com.jmerge.core.SyncLinkManager;
import com.jmerge.integrations.DatabaseManager;
import com.jmerge.parsers.DocumentParser;
import com.jmerge.ui.dialogs.RegexPresetDialog;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.fife.ui.rsyntaxtextarea.Theme;
import org.fife.ui.rtextarea.Gutter;
import org.fife.ui.rtextarea.RTextScrollPane;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultHighlighter;
import javax.swing.text.Highlighter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.geom.Rectangle2D;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;

public class DiffEditorView extends JPanel {

    private static final int MAX_INLINE_BLOCKS = 250;

    private final boolean threeWay;
    private final boolean leftReadOnly;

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
    private final JButton copyRightBtn = new JButton("Copy");
    private final JButton autoMergeBtn = new JButton("Auto-Merge ke Center");
    private final JButton saveOutputBtn = new JButton("Save Output...");
    private final JButton prevDiffBtn = new JButton("◀ Prev");
    private final JButton nextDiffBtn = new JButton("Next ▶");
    private final JButton nextConflictBtn = new JButton("Next Konflik");
    private final JLabel diffStatsLabel = new JLabel("Identik");

    private final JCheckBox syncScrollCheck = new JCheckBox("Sync Scroll", true);
    private final JCheckBox alignModeCheck = new JCheckBox("Align Sejajar (Git)", true);
    private final JCheckBox ignoreWsCheck = new JCheckBox("Ignore WS", false);
    private final JCheckBox ignoreBlankCheck = new JCheckBox("Ignore Blank", false);
    private final JCheckBox caseInsensitiveCheck = new JCheckBox("Case-Insensitive", false);
    private final JButton regexPresetsBtn = new JButton("Regex Presets...");
    private final JButton addSyncLinkBtn = new JButton("+ Sync Link");
    private final JButton clearSyncLinksBtn = new JButton("Clear Links");

    private final LinkingCanvas linkingCanvas = new LinkingCanvas(72);
    private final LinkingCanvas leftCenterCanvas = new LinkingCanvas(56);
    private final LinkingCanvas centerRightCanvas = new LinkingCanvas(56);
    private final OverviewStrip overviewStrip;

    private final DiffEngine diffEngine = new DiffEngine();
    private final LinePreProcessor preProcessor = new LinePreProcessor();
    private final SyncLinkManager syncLinkManager = new SyncLinkManager();
    private final DocumentParser documentParser = new DocumentParser();
    private final Timer debounceTimer;
    private final AtomicLong computeGen = new AtomicLong(0);

    private final List<Object> leftInlineTags = new ArrayList<>();
    private final List<Object> centerInlineTags = new ArrayList<>();
    private final List<Object> rightInlineTags = new ArrayList<>();

    private List<DiffEngine.DiffBlock> primaryBlocks = List.of();
    private List<DiffEngine.DiffBlock> secondaryBlocks = List.of();
    private List<DiffEngine.DiffBlock> conflictBlocks = List.of();
    private List<Boolean> leftFillerMask = List.of();
    private List<Boolean> rightFillerMask = List.of();
    private Map<Integer, DiffEngine.InlineDiffResult> primaryInlineDiffs = Map.of();
    private Map<Integer, DiffEngine.InlineDiffResult> secondaryInlineDiffs = Map.of();
    private List<LinePreProcessor.RegexRule> activeRegexRules = List.of();

    private int activeDiffIndex = -1;
    private int activeConflictIndex = -1;
    private boolean suppressDocEvents = false;
    private boolean isSyncingScroll = false;

    private Path leftPath;
    private Path centerPath;
    private Path rightPath;
    private Path mergeOutputPath;
    private File lastDirectory;
    private BiConsumer<Boolean, String> statusListener;
    private Runnable onFileSaved;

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

        applyEditorTheme();

        overviewStrip = new OverviewStrip(this::scrollToRatio);
        overviewStrip.setUseRightCoordinates(threeWay);

        bindCanvases();
        reloadRegexRulesFromDb();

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

        attachScrollSync();
        installKeyboardShortcuts();
        updateSyncLinkButtons();
    }

    @Override
    public void updateUI() {
        super.updateUI();
        if (leftArea != null && rightArea != null) {
            SwingUtilities.invokeLater(() -> {
                applyEditorTheme();
                applyAllVisuals();
            });
        }
    }

    private void applyEditorTheme() {
        boolean dark = LinkingCanvas.isDarkTheme();
        String themePath = dark
            ? "/org/fife/ui/rsyntaxtextarea/themes/dark.xml"
            : "/org/fife/ui/rsyntaxtextarea/themes/default.xml";

        Theme theme = null;
        try (InputStream in = RSyntaxTextArea.class.getResourceAsStream(themePath)) {
            if (in != null) {
                theme = Theme.load(in);
            }
        } catch (IOException ignored) {
        }

        Color editorBg = dark ? new Color(13, 17, 23) : Color.WHITE;
        Color editorFg = dark ? new Color(230, 237, 243) : new Color(31, 35, 40);
        Color gutterBg = dark ? new Color(22, 27, 34) : new Color(246, 248, 250);
        Color gutterFg = dark ? new Color(139, 148, 158) : new Color(110, 119, 129);
        Color borderLine = dark ? new Color(48, 54, 61) : new Color(208, 215, 222);

        RSyntaxTextArea[] areas = threeWay
            ? new RSyntaxTextArea[]{leftArea, centerArea, rightArea}
            : new RSyntaxTextArea[]{leftArea, rightArea};

        for (RSyntaxTextArea area : areas) {
            if (theme != null) {
                theme.apply(area);
            }
            area.setBackground(editorBg);
            area.setForeground(editorFg);
            area.setCaretColor(editorFg);
            area.setCurrentLineHighlightColor(dark ? new Color(255, 255, 255, 12) : new Color(0, 0, 0, 8));
            area.setFadeCurrentLineHighlight(false);
        }

        RTextScrollPane[] scrolls = threeWay && centerScroll != null
            ? new RTextScrollPane[]{leftScroll, centerScroll, rightScroll}
            : new RTextScrollPane[]{leftScroll, rightScroll};

        for (RTextScrollPane sp : scrolls) {
            if (sp == null) continue;
            sp.getViewport().setBackground(editorBg);
            Gutter g = sp.getGutter();
            if (g != null) {
                g.setBackground(gutterBg);
                g.setLineNumberColor(gutterFg);
                g.setBorderColor(borderLine);
            }
        }
    }

    private void configureArea(RSyntaxTextArea area, boolean editable) {
        area.setEditable(editable);
        area.setCodeFoldingEnabled(true);
        area.setAntiAliasingEnabled(true);
        area.setHighlightCurrentLine(true);
    }

    private void bindCanvases() {
        if (threeWay) {
            leftCenterCanvas.bindEditors(leftArea, leftScroll, centerArea, centerScroll, !leftReadOnly, true);
            leftCenterCanvas.setOnBlockAction((block, dir) -> {
                if (dir == LinkingCanvas.CopyDirection.LEFT_TO_RIGHT) {
                    copyBlockLines(leftArea, block.leftStart(), block.leftEnd(), centerArea, block.rightStart(), block.rightEnd());
                } else if (!leftReadOnly) {
                    copyBlockLines(centerArea, block.rightStart(), block.rightEnd(), leftArea, block.leftStart(), block.leftEnd());
                }
            });
            leftCenterCanvas.setOnBlockClicked(idx -> jumpToDiff(idx, false));

            centerRightCanvas.bindEditors(centerArea, centerScroll, rightArea, rightScroll, true, true);
            centerRightCanvas.setOnBlockAction((block, dir) -> {
                if (dir == LinkingCanvas.CopyDirection.LEFT_TO_RIGHT) {
                    copyBlockLines(centerArea, block.leftStart(), block.leftEnd(), rightArea, block.rightStart(), block.rightEnd());
                } else {
                    copyBlockLines(rightArea, block.rightStart(), block.rightEnd(), centerArea, block.leftStart(), block.leftEnd());
                }
            });
        } else {
            linkingCanvas.bindEditors(leftArea, leftScroll, rightArea, rightScroll, !leftReadOnly, true);
            linkingCanvas.setOnBlockAction((block, dir) -> {
                if (dir == LinkingCanvas.CopyDirection.LEFT_TO_RIGHT) {
                    copyBlockLines(leftArea, block.leftStart(), block.leftEnd(), rightArea, block.rightStart(), block.rightEnd());
                } else if (!leftReadOnly) {
                    copyBlockLines(rightArea, block.rightStart(), block.rightEnd(), leftArea, block.leftStart(), block.leftEnd());
                }
            });
            linkingCanvas.setOnBlockClicked(idx -> jumpToDiff(idx, false));
        }
    }

    private JPanel buildTopToolbar() {
        JPanel wrap = new JPanel(new BorderLayout(0, 2));

        JPanel row1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 3));
        JButton openAllBtn = new JButton(threeWay ? "Buka 3 File..." : "Buka 2 File...");
        openAllBtn.addActionListener(e -> promptOpenAll());
        JButton recomputeBtn = new JButton("Bandingkan Ulang");
        recomputeBtn.addActionListener(e -> recompute());

        prevDiffBtn.setToolTipText("Perbedaan sebelumnya (Alt+Up)");
        nextDiffBtn.setToolTipText("Perbedaan berikutnya (Alt+Down)");
        prevDiffBtn.addActionListener(e -> navigateDiff(-1));
        nextDiffBtn.addActionListener(e -> navigateDiff(1));

        row1.add(openAllBtn);
        row1.add(recomputeBtn);
        row1.add(prevDiffBtn);
        row1.add(nextDiffBtn);
        row1.add(diffStatsLabel);

        if (threeWay) {
            autoMergeBtn.addActionListener(e -> runAutoMerge());
            saveOutputBtn.addActionListener(e -> saveMergeOutput());
            nextConflictBtn.addActionListener(e -> navigateConflict());
            row1.add(autoMergeBtn);
            row1.add(nextConflictBtn);
            row1.add(saveOutputBtn);
        }

        JPanel row2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 1));
        row2.setBorder(BorderFactory.createMatteBorder(1, 0, 1, 0, new Color(128, 128, 128, 60)));
        ignoreWsCheck.addActionListener(e -> recompute());
        ignoreBlankCheck.addActionListener(e -> recompute());
        caseInsensitiveCheck.addActionListener(e -> recompute());
        regexPresetsBtn.addActionListener(e -> openRegexPresetDialog());

        row2.add(syncScrollCheck);
        if (!threeWay) {
            alignModeCheck.setToolTipText("Sejajarkan baris kiri dan kanan dengan baris kosong seperti tampilan Git diff");
            alignModeCheck.addActionListener(e -> toggleAlignMode());
            row2.add(alignModeCheck);
        }
        row2.add(ignoreWsCheck);
        row2.add(ignoreBlankCheck);
        row2.add(caseInsensitiveCheck);
        row2.add(regexPresetsBtn);

        if (!threeWay) {
            addSyncLinkBtn.setToolTipText("Kunci baris caret Left dengan baris caret Right sebagai titik jangkar");
            addSyncLinkBtn.addActionListener(e -> addSyncLinkAtCaret());
            clearSyncLinksBtn.addActionListener(e -> clearSyncLinks());
            row2.add(addSyncLinkBtn);
            row2.add(clearSyncLinksBtn);
        }

        JPanel headers = new JPanel(new GridBagLayout());
        headers.setBorder(BorderFactory.createEmptyBorder(0, 16, 0, 0));
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = 0;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(2, 4, 2, 4);

        c.gridx = 0;
        c.weightx = threeWay ? 0.333 : 0.5;
        // Revisi #2: Pada mode Two-Way, tombol Save & Copy hanya ada di Target (Right)
        boolean showLeftSave = threeWay && !leftReadOnly;
        headers.add(buildPaneHeader(leftReadOnly ? "Left (RO):" : "Left:", leftPathField, 0, saveLeftBtn, showLeftSave, null), c);

        if (threeWay) {
            c.gridx = 1;
            c.weightx = 0;
            headers.add(createSpacer(56), c);

            c.gridx = 2;
            c.weightx = 0.333;
            headers.add(buildPaneHeader("Base:", centerPathField, 1, saveCenterBtn, true, null), c);

            c.gridx = 3;
            c.weightx = 0;
            headers.add(createSpacer(56), c);

            c.gridx = 4;
            c.weightx = 0.334;
            headers.add(buildPaneHeader("Right:", rightPathField, 2, saveRightBtn, true, null), c);
        } else {
            c.gridx = 1;
            c.weightx = 0;
            headers.add(createSpacer(72), c);

            c.gridx = 2;
            c.weightx = 0.5;
            headers.add(buildPaneHeader("Right:", rightPathField, 2, saveRightBtn, true, copyRightBtn), c);
        }

        JPanel topBars = new JPanel(new BorderLayout(0, 1));
        topBars.add(row1, BorderLayout.NORTH);
        topBars.add(row2, BorderLayout.SOUTH);

        wrap.add(topBars, BorderLayout.NORTH);
        wrap.add(headers, BorderLayout.SOUTH);
        return wrap;
    }

    private void toggleAlignMode() {
        if (!alignModeCheck.isSelected()) {
            stripVoidFillersFromEditors();
        }
        recompute();
    }

    private void stripVoidFillersFromEditors() {
        suppressDocEvents = true;
        try {
            String cleanL = DiffEngine.getCleanText(leftArea.getText(), leftFillerMask);
            String cleanR = DiffEngine.getCleanText(rightArea.getText(), rightFillerMask);
            leftArea.setText(cleanL);
            rightArea.setText(cleanR);
            leftFillerMask = List.of();
            rightFillerMask = List.of();
        } finally {
            suppressDocEvents = false;
        }
    }

    private JPanel createSpacer(int width) {
        JPanel spacer = new JPanel();
        spacer.setPreferredSize(new Dimension(width, 1));
        spacer.setMinimumSize(new Dimension(width, 1));
        return spacer;
    }

    private JPanel buildPaneHeader(String labelText, JTextField field, int slot, JButton saveBtn, boolean showSave, JButton copyBtn) {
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

        int col = 3;
        if (copyBtn != null) {
            c.gridx = col++;
            c.weightx = 0;
            copyBtn.setToolTipText("Salin seluruh isi target ke clipboard");
            copyBtn.addActionListener(e -> copyTargetToClipboard());
            p.add(copyBtn, c);
        }

        if (showSave) {
            c.gridx = col;
            c.weightx = 0;
            saveBtn.setToolTipText("Simpan file (Ctrl+S)");
            saveBtn.addActionListener(e -> saveSlot(slot));
            p.add(saveBtn, c);
        }
        return p;
    }

    private void copyTargetToClipboard() {
        String clean = DiffEngine.getCleanText(rightArea.getText(), rightFillerMask);
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(clean), null);
        setStatus(false, "Isi Target berhasil disalin ke clipboard.");
    }

    private JPanel buildEditorsGrid() {
        JPanel editors = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = 0;
        c.weighty = 1.0;

        c.gridx = 0;
        c.weightx = threeWay ? 0.333 : 0.5;
        c.fill = GridBagConstraints.BOTH;
        editors.add(leftScroll, c);

        if (threeWay) {
            c.gridx = 1;
            c.weightx = 0;
            c.fill = GridBagConstraints.VERTICAL;
            editors.add(leftCenterCanvas, c);

            c.gridx = 2;
            c.weightx = 0.333;
            c.fill = GridBagConstraints.BOTH;
            editors.add(centerScroll, c);

            c.gridx = 3;
            c.weightx = 0;
            c.fill = GridBagConstraints.VERTICAL;
            editors.add(centerRightCanvas, c);

            c.gridx = 4;
            c.weightx = 0.334;
            c.fill = GridBagConstraints.BOTH;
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
            @Override public void insertUpdate(DocumentEvent e) { if (!suppressDocEvents) debounceTimer.restart(); }
            @Override public void removeUpdate(DocumentEvent e) { if (!suppressDocEvents) debounceTimer.restart(); }
            @Override public void changedUpdate(DocumentEvent e) { if (!suppressDocEvents) debounceTimer.restart(); }
        });
    }

    private void attachScrollSync() {
        leftScroll.getViewport().addChangeListener(e -> {
            updateOverviewViewport(leftScroll);
            if (!syncScrollCheck.isSelected() || isSyncingScroll) return;
            if (!threeWay && alignModeCheck.isSelected()) {
                syncScrollExact(leftScroll, rightScroll);
                return;
            }
            syncFrom(leftArea, leftScroll, threeWay ? centerArea : rightArea, threeWay ? centerScroll : rightScroll, primaryBlocks, true);
            if (threeWay && centerScroll != null) {
                syncFrom(centerArea, centerScroll, rightArea, rightScroll, secondaryBlocks, true);
            }
        });

        if (threeWay && centerScroll != null) {
            centerScroll.getViewport().addChangeListener(e -> {
                updateOverviewViewport(centerScroll);
                if (!syncScrollCheck.isSelected() || isSyncingScroll) return;
                syncFrom(centerArea, centerScroll, leftArea, leftScroll, primaryBlocks, false);
                syncFrom(centerArea, centerScroll, rightArea, rightScroll, secondaryBlocks, true);
            });
        }

        rightScroll.getViewport().addChangeListener(e -> {
            if (!threeWay) {
                updateOverviewViewport(rightScroll);
            }
            if (!syncScrollCheck.isSelected() || isSyncingScroll) return;
            if (!threeWay && alignModeCheck.isSelected()) {
                syncScrollExact(rightScroll, leftScroll);
                return;
            }
            if (threeWay && centerScroll != null) {
                syncFrom(rightArea, rightScroll, centerArea, centerScroll, secondaryBlocks, false);
                syncFrom(centerArea, centerScroll, leftArea, leftScroll, primaryBlocks, false);
            } else {
                syncFrom(rightArea, rightScroll, leftArea, leftScroll, primaryBlocks, false);
            }
        });
    }

    private void syncScrollExact(RTextScrollPane src, RTextScrollPane dst) {
        if (src == null || dst == null) return;
        JScrollBar srcBar = src.getVerticalScrollBar();
        JScrollBar dstBar = dst.getVerticalScrollBar();
        int dstMax = Math.max(0, dstBar.getMaximum() - dstBar.getMinimum() - dstBar.getVisibleAmount());
        isSyncingScroll = true;
        try {
            dstBar.setValue(Math.max(0, Math.min(dstMax, srcBar.getValue())));
        } finally {
            isSyncingScroll = false;
        }
    }

    private void syncFrom(
        RSyntaxTextArea srcArea,
        RTextScrollPane srcScroll,
        RSyntaxTextArea dstArea,
        RTextScrollPane dstScroll,
        List<DiffEngine.DiffBlock> blocks,
        boolean leftToRight
    ) {
        if (srcScroll == null || dstScroll == null) return;
        JScrollBar srcBar = srcScroll.getVerticalScrollBar();
        JScrollBar dstBar = dstScroll.getVerticalScrollBar();

        int srcMax = Math.max(0, srcBar.getMaximum() - srcBar.getMinimum() - srcBar.getVisibleAmount());
        int dstMax = Math.max(0, dstBar.getMaximum() - dstBar.getMinimum() - dstBar.getVisibleAmount());
        if (dstMax == 0) return;

        isSyncingScroll = true;
        try {
            if (srcMax > 0 && srcBar.getValue() >= srcMax) {
                dstBar.setValue(dstMax);
                return;
            }
            if (srcBar.getValue() <= 0) {
                dstBar.setValue(0);
                return;
            }
            int vpY = srcScroll.getViewport().getViewPosition().y;
            int srcLh = Math.max(1, srcArea.getLineHeight());
            int dstLh = Math.max(1, dstArea.getLineHeight());

            int srcLine = srcArea.viewToModel2D(new java.awt.Point(0, vpY)) >= 0
                ? safeLineOfOffset(srcArea, srcArea.viewToModel2D(new java.awt.Point(0, vpY)))
                : (vpY / srcLh);
            int srcLineTopY = docYForLine(srcArea, srcLine);
            int remainder = vpY - srcLineTopY;

            int dstLine = mapLineThroughBlocks(srcLine, blocks, leftToRight, dstArea.getLineCount());
            int dstY = docYForLine(dstArea, dstLine) + (int) Math.round(remainder * ((double) dstLh / srcLh));
            dstBar.setValue(Math.max(0, Math.min(dstMax, dstY)));
        } finally {
            isSyncingScroll = false;
        }
    }

    private int mapLineThroughBlocks(int srcLine, List<DiffEngine.DiffBlock> blocks, boolean leftToRight, int dstLineCount) {
        int prevSrc = 0;
        int prevDst = 0;
        for (DiffEngine.DiffBlock b : blocks) {
            int sStart = leftToRight ? b.leftStart() : b.rightStart();
            int sEnd = leftToRight ? b.leftEnd() : b.rightEnd();
            int dStart = leftToRight ? b.rightStart() : b.leftStart();
            int dEnd = leftToRight ? b.rightEnd() : b.leftEnd();

            if (srcLine < sStart) {
                return clampLine(prevDst + (srcLine - prevSrc), dstLineCount);
            }
            if (srcLine < sEnd) {
                int sLen = Math.max(1, sEnd - sStart);
                int dLen = Math.max(0, dEnd - dStart);
                double frac = (double) (srcLine - sStart) / sLen;
                return clampLine(dStart + (int) Math.floor(frac * dLen), dstLineCount);
            }
            prevSrc = sEnd;
            prevDst = dEnd;
        }
        return clampLine(prevDst + (srcLine - prevSrc), dstLineCount);
    }

    private void installKeyboardShortcuts() {
        var im = getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
        var am = getActionMap();

        im.put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, InputEvent.ALT_DOWN_MASK), "jmerge-next-diff");
        am.put("jmerge-next-diff", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { navigateDiff(1); }
        });

        im.put(KeyStroke.getKeyStroke(KeyEvent.VK_UP, InputEvent.ALT_DOWN_MASK), "jmerge-prev-diff");
        am.put("jmerge-prev-diff", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { navigateDiff(-1); }
        });

        int shortcutMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        im.put(KeyStroke.getKeyStroke(KeyEvent.VK_S, shortcutMask), "jmerge-save-target");
        am.put("jmerge-save-target", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                saveActiveTargetWithShortcut();
            }
        });
    }

    private void saveActiveTargetWithShortcut() {
        if (threeWay) {
            if (centerArea.isFocusOwner()) {
                saveSlot(1);
            } else if (!leftReadOnly && leftArea.isFocusOwner()) {
                saveSlot(0);
            } else {
                saveSlot(2);
            }
        } else {
            // Revisi #2: Pada mode Two-Way, Save hanya untuk Target (Right)
            saveSlot(2);
        }
    }

    public void setStatusListener(BiConsumer<Boolean, String> listener) {
        this.statusListener = listener;
    }

    public void setOnFileSaved(Runnable onFileSaved) {
        this.onFileSaved = onFileSaved;
    }

    public void setTargetPathForSave(Path left, Path right) {
        this.leftPath = left;
        this.rightPath = right;
        this.leftPathField.setText(left == null ? "" : left.toString());
        this.rightPathField.setText(right == null ? "" : right.toString());
        if (left != null) {
            applySyntaxStyle(leftArea, left);
        }
        if (right != null) {
            applySyntaxStyle(rightArea, right);
        }
    }

    public void setMergeOutputPath(Path mergeOutputPath) {
        this.mergeOutputPath = mergeOutputPath;
    }

    public void setTexts(String left, String center, String right) {
        suppressDocEvents = true;
        try {
            leftArea.setText(left == null ? "" : left);
            centerArea.setText(center == null ? "" : center);
            rightArea.setText(right == null ? "" : right);
            leftArea.setCaretPosition(0);
            centerArea.setCaretPosition(0);
            rightArea.setCaretPosition(0);
            leftFillerMask = List.of();
            rightFillerMask = List.of();
            syncLinkManager.clear();
            activeDiffIndex = -1;
            activeConflictIndex = -1;
            updateSyncLinkButtons();
        } finally {
            suppressDocEvents = false;
        }
        recompute();
    }

    public void loadFiles(Path left, Path center, Path right) {
        syncLinkManager.clear();
        activeDiffIndex = -1;
        activeConflictIndex = -1;
        leftFillerMask = List.of();
        rightFillerMask = List.of();
        updateSyncLinkButtons();

        suppressDocEvents = true;
        try {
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
        } finally {
            suppressDocEvents = false;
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
                    suppressDocEvents = true;
                    try {
                        switch (slot) {
                            case 0 -> {
                                leftPath = path;
                                leftPathField.setText(path.toString());
                                leftArea.setText(content);
                                leftArea.setCaretPosition(0);
                                leftFillerMask = List.of();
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
                                rightFillerMask = List.of();
                                applySyntaxStyle(rightArea, path);
                            }
                        }
                    } finally {
                        suppressDocEvents = false;
                    }
                    syncLinkManager.clear();
                    updateSyncLinkButtons();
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
        if (slot == 0 && (leftReadOnly || !threeWay)) {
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
                : "Simpan File Target");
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

        int confirm = JOptionPane.showConfirmDialog(
            this,
            "Simpan perubahan ke file:\n" + target.toAbsolutePath() + " ?",
            "Konfirmasi Simpan File",
            JOptionPane.YES_NO_OPTION,
            JOptionPane.QUESTION_MESSAGE
        );
        if (confirm != JOptionPane.YES_OPTION) {
            return;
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
        int confirm = JOptionPane.showConfirmDialog(
            this,
            "Simpan output merge ke:\n" + target.toAbsolutePath() + " ?",
            "Konfirmasi Simpan Output",
            JOptionPane.YES_NO_OPTION,
            JOptionPane.QUESTION_MESSAGE
        );
        if (confirm != JOptionPane.YES_OPTION) {
            return;
        }
        writeCleanText(target, centerArea.getText(), -1);
    }

    private void writeCleanText(Path target, String rawText, int slot) {
        try {
            List<Boolean> mask = (slot == 0) ? leftFillerMask : (slot == 2 ? rightFillerMask : List.of());
            String clean = DiffEngine.getCleanText(rawText, mask);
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
            setStatus(false, "Tersimpan: " + target.getFileName() + " — membandingkan ulang...");
            recompute();
            if (onFileSaved != null) {
                onFileSaved.run();
            }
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
        List<String> l = splitLines(DiffEngine.getCleanText(leftArea.getText(), leftFillerMask));
        List<String> b = splitLines(DiffEngine.getCleanText(centerArea.getText(), List.of()));
        List<String> r = splitLines(DiffEngine.getCleanText(rightArea.getText(), rightFillerMask));

        DiffEngine.MergeResult res = diffEngine.mergeThreeWay(l, b, r);
        String mergedText = String.join("\n", res.mergedLines());

        ScrollState saved = captureScrollState();
        suppressDocEvents = true;
        try {
            centerArea.beginAtomicEdit();
            try {
                centerArea.replaceRange(mergedText, 0, centerArea.getDocument().getLength());
            } finally {
                centerArea.endAtomicEdit();
            }
        } finally {
            suppressDocEvents = false;
        }

        activeConflictIndex = -1;
        recompute(saved);

        String msg = res.conflictCount() > 0
            ? "Auto-merge selesai dengan " + res.conflictCount() + " konflik (ditandai marker <<<<<<< LEFT ... >>>>>>> RIGHT)."
            : "Auto-merge selesai tanpa konflik (perubahan Left dan Right berhasil digabungkan).";
        setStatus(false, msg);
        if (res.conflictCount() > 0) {
            navigateConflict();
            JOptionPane.showMessageDialog(
                this,
                msg + "\nGunakan tombol 'Next Konflik' atau Ctrl+Z untuk membatalkan.",
                "Konflik Merge",
                JOptionPane.WARNING_MESSAGE
            );
        }
    }

    private void openRegexPresetDialog() {
        Window owner = SwingUtilities.getWindowAncestor(this);
        RegexPresetDialog dlg = new RegexPresetDialog(owner, DatabaseManager.getInstance());
        dlg.setVisible(true);
        reloadRegexRulesFromDb();
        recompute();
    }

    private void reloadRegexRulesFromDb() {
        activeRegexRules = DatabaseManager.getInstance().listEnabledRegexRules();
        regexPresetsBtn.setText(activeRegexRules.isEmpty()
            ? "Regex Presets..."
            : "Regex Presets (" + activeRegexRules.size() + ")");
    }

    private LinePreProcessor.FilterOptions currentFilterOptions() {
        return new LinePreProcessor.FilterOptions(
            ignoreWsCheck.isSelected(),
            false,
            ignoreBlankCheck.isSelected(),
            true,
            caseInsensitiveCheck.isSelected(),
            activeRegexRules
        );
    }

    private void addSyncLinkAtCaret() {
        if (threeWay) return;
        int leftLine = getCaretLine(leftArea);
        int rightLine = getCaretLine(rightArea);
        syncLinkManager.addLink(leftLine, rightLine, "L" + (leftLine + 1) + " ↔ R" + (rightLine + 1));
        updateSyncLinkButtons();
        setStatus(false, "Sync Link ditambahkan: baris " + (leftLine + 1) + " ↔ " + (rightLine + 1));
        recompute();
    }

    private void clearSyncLinks() {
        syncLinkManager.clear();
        updateSyncLinkButtons();
        setStatus(false, "Semua Sync Link dihapus.");
        recompute();
    }

    private void updateSyncLinkButtons() {
        int count = syncLinkManager.size();
        clearSyncLinksBtn.setEnabled(count > 0);
        clearSyncLinksBtn.setText(count > 0 ? "Clear Links (" + count + ")" : "Clear Links");
    }

    private void copyBlockLines(
        RSyntaxTextArea srcArea,
        int srcStart,
        int srcEnd,
        RSyntaxTextArea dstArea,
        int dstStart,
        int dstEnd
    ) {
        if (!dstArea.isEditable()) {
            return;
        }
        ScrollState saved = captureScrollState();

        List<Boolean> srcMask = (srcArea == leftArea) ? leftFillerMask : (srcArea == rightArea ? rightFillerMask : List.of());
        List<String> srcLines = splitLines(srcArea.getText());
        int sFrom = Math.max(0, Math.min(srcStart, srcLines.size()));
        int sTo = Math.max(sFrom, Math.min(srcEnd, srcLines.size()));
        List<String> copied = new ArrayList<>();
        for (int i = sFrom; i < sTo; i++) {
            boolean isFiller = i < srcMask.size() && Boolean.TRUE.equals(srcMask.get(i));
            if (!isFiller) {
                copied.add(srcLines.get(i));
            }
        }

        try {
            int docLines = Math.max(1, dstArea.getLineCount());
            int docLen = dstArea.getDocument().getLength();
            int tFrom = Math.max(0, Math.min(dstStart, docLines));
            int tTo = Math.max(tFrom, Math.min(dstEnd, docLines));

            suppressDocEvents = true;
            dstArea.beginAtomicEdit();
            try {
                if (copied.isEmpty()) {
                    if (tTo < docLines) {
                        dstArea.replaceRange("", dstArea.getLineStartOffset(tFrom), dstArea.getLineStartOffset(tTo));
                    } else if (tFrom > 0) {
                        int prevEnd = Math.max(0, dstArea.getLineEndOffset(tFrom - 1) - 1);
                        dstArea.replaceRange("", prevEnd, docLen);
                    } else {
                        dstArea.replaceRange("", 0, docLen);
                    }
                } else {
                    String payload = String.join("\n", copied);
                    if (tFrom == tTo) {
                        if (tFrom < docLines) {
                            dstArea.insert(payload + "\n", dstArea.getLineStartOffset(tFrom));
                        } else if (docLen == 0) {
                            dstArea.insert(payload, 0);
                        } else {
                            dstArea.insert("\n" + payload, docLen);
                        }
                    } else {
                        int startOff = dstArea.getLineStartOffset(tFrom);
                        if (tTo < docLines) {
                            dstArea.replaceRange(payload + "\n", startOff, dstArea.getLineStartOffset(tTo));
                        } else {
                            dstArea.replaceRange(payload, startOff, docLen);
                        }
                    }
                }
            } finally {
                dstArea.endAtomicEdit();
                suppressDocEvents = false;
            }
            restoreScrollState(saved);
            debounceTimer.stop();
            recompute(saved);
            setStatus(false, "Blok berhasil disalin (Ctrl+Z untuk membatalkan).");
        } catch (BadLocationException ex) {
            suppressDocEvents = false;
            JOptionPane.showMessageDialog(this, "Gagal menyalin blok: " + ex.getMessage(), "Error Salin Blok", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void recompute() {
        recompute(null);
    }

    private void recompute(ScrollState preserveScroll) {
        long gen = computeGen.incrementAndGet();
        boolean useAligned = !threeWay && alignModeCheck.isSelected();
        List<String> lLines = splitLines(DiffEngine.getCleanText(leftArea.getText(), leftFillerMask));
        List<String> cLines = threeWay ? splitLines(DiffEngine.getCleanText(centerArea.getText(), List.of())) : List.of();
        List<String> rLines = splitLines(DiffEngine.getCleanText(rightArea.getText(), rightFillerMask));
        LinePreProcessor.FilterOptions opts = currentFilterOptions();
        List<SyncLinkManager.SyncLink> links = threeWay ? List.of() : syncLinkManager.getLinks();

        new SwingWorker<DiffComputeResult, Void>() {
            @Override
            protected DiffComputeResult doInBackground() {
                if (threeWay) {
                    List<DiffEngine.DiffBlock> lc = diffEngine.diffTwoWay(lLines, cLines, preProcessor, opts);
                    List<DiffEngine.DiffBlock> cr = diffEngine.diffTwoWay(cLines, rLines, preProcessor, opts);
                    List<DiffEngine.DiffBlock> conflicts = diffEngine.findConflictBlocks(cLines);
                    Map<Integer, DiffEngine.InlineDiffResult> lcInline = computeInlineMap(lLines, cLines, lc);
                    Map<Integer, DiffEngine.InlineDiffResult> crInline = computeInlineMap(cLines, rLines, cr);
                    return new DiffComputeResult(lc, cr, conflicts, lcInline, crInline, links, lLines.size(), cLines.size(), rLines.size(), null);
                } else {
                    List<DiffEngine.DiffBlock> lr = diffEngine.diffTwoWay(lLines, rLines, preProcessor, opts, links);
                    if (useAligned) {
                        DiffEngine.AlignedTwoWay aligned = diffEngine.buildAlignedTwoWay(lLines, rLines, lr);
                        Map<Integer, DiffEngine.InlineDiffResult> lrInline = computeInlineMap(
                            aligned.leftAlignedLines(),
                            aligned.rightAlignedLines(),
                            aligned.alignedBlocks()
                        );
                        return new DiffComputeResult(
                            aligned.alignedBlocks(),
                            List.of(),
                            List.of(),
                            lrInline,
                            Map.of(),
                            links,
                            aligned.leftAlignedLines().size(),
                            0,
                            aligned.rightAlignedLines().size(),
                            aligned
                        );
                    }
                    Map<Integer, DiffEngine.InlineDiffResult> lrInline = computeInlineMap(lLines, rLines, lr);
                    return new DiffComputeResult(lr, List.of(), List.of(), lrInline, Map.of(), links, lLines.size(), 0, rLines.size(), null);
                }
            }

            @Override
            protected void done() {
                if (gen != computeGen.get()) {
                    return;
                }
                try {
                    DiffComputeResult res = get();
                    primaryBlocks = res.primaryBlocks();
                    secondaryBlocks = res.secondaryBlocks();
                    conflictBlocks = res.conflictBlocks();
                    primaryInlineDiffs = res.primaryInlineDiffs();
                    secondaryInlineDiffs = res.secondaryInlineDiffs();

                    if (res.alignedTwoWay() != null) {
                        DiffEngine.AlignedTwoWay a = res.alignedTwoWay();
                        leftFillerMask = a.leftIsFiller();
                        rightFillerMask = a.rightIsFiller();
                        applyAlignedTextsIfChanged(a.leftAlignedLines(), a.rightAlignedLines(), preserveScroll);
                    } else {
                        leftFillerMask = List.of();
                        rightFillerMask = List.of();
                    }

                    if (activeDiffIndex >= primaryBlocks.size()) {
                        activeDiffIndex = primaryBlocks.isEmpty() ? -1 : primaryBlocks.size() - 1;
                    }
                    if (activeConflictIndex >= conflictBlocks.size()) {
                        activeConflictIndex = conflictBlocks.isEmpty() ? -1 : conflictBlocks.size() - 1;
                    }

                    if (threeWay) {
                        leftCenterCanvas.setBlocks(primaryBlocks);
                        leftCenterCanvas.setActiveBlockIndex(activeDiffIndex);
                        centerRightCanvas.setBlocks(secondaryBlocks);
                        overviewStrip.setLineCounts(res.leftCount(), res.centerCount(), res.rightCount());
                        overviewStrip.setBlocks(primaryBlocks);
                        overviewStrip.setOverlayConflicts(conflictBlocks);
                    } else {
                        linkingCanvas.setBlocks(primaryBlocks);
                        linkingCanvas.setSyncLinks(res.alignedTwoWay() != null ? List.of() : res.syncLinks());
                        linkingCanvas.setActiveBlockIndex(activeDiffIndex);
                        overviewStrip.setLineCounts(res.leftCount(), res.rightCount());
                        overviewStrip.setBlocks(primaryBlocks);
                        overviewStrip.setOverlayConflicts(List.of());
                    }
                    overviewStrip.setActiveBlockIndex(activeDiffIndex);

                    applyAllVisuals();
                    updateStatsLabel();
                    if (preserveScroll != null) {
                        SwingUtilities.invokeLater(() -> restoreScrollState(preserveScroll));
                    }
                    updateOverviewViewport(threeWay && centerScroll != null ? centerScroll : leftScroll);
                } catch (Exception ignored) {
                }
            }
        }.execute();
    }

    private void applyAlignedTextsIfChanged(List<String> leftAligned, List<String> rightAligned, ScrollState preserveScroll) {
        String newLeft = String.join("\n", leftAligned);
        String newRight = String.join("\n", rightAligned);
        if (newLeft.equals(leftArea.getText()) && newRight.equals(rightArea.getText())) {
            return;
        }
        ScrollState saved = preserveScroll != null ? preserveScroll : captureScrollState();
        suppressDocEvents = true;
        try {
            if (!newLeft.equals(leftArea.getText())) {
                leftArea.setText(newLeft);
            }
            if (!newRight.equals(rightArea.getText())) {
                rightArea.setText(newRight);
            }
        } finally {
            suppressDocEvents = false;
        }
        SwingUtilities.invokeLater(() -> restoreScrollState(saved));
    }

    private ScrollState captureScrollState() {
        int lY = leftScroll.getVerticalScrollBar().getValue();
        int lX = leftScroll.getHorizontalScrollBar().getValue();
        int cY = centerScroll != null ? centerScroll.getVerticalScrollBar().getValue() : 0;
        int cX = centerScroll != null ? centerScroll.getHorizontalScrollBar().getValue() : 0;
        int rY = rightScroll.getVerticalScrollBar().getValue();
        int rX = rightScroll.getHorizontalScrollBar().getValue();
        return new ScrollState(lY, lX, cY, cX, rY, rX);
    }

    private void restoreScrollState(ScrollState s) {
        if (s == null) return;
        isSyncingScroll = true;
        try {
            setBarClamped(leftScroll.getVerticalScrollBar(), s.leftY());
            setBarClamped(leftScroll.getHorizontalScrollBar(), s.leftX());
            if (centerScroll != null) {
                setBarClamped(centerScroll.getVerticalScrollBar(), s.centerY());
                setBarClamped(centerScroll.getHorizontalScrollBar(), s.centerX());
            }
            setBarClamped(rightScroll.getVerticalScrollBar(), s.rightY());
            setBarClamped(rightScroll.getHorizontalScrollBar(), s.rightX());
        } finally {
            isSyncingScroll = false;
        }
        updateOverviewViewport(threeWay && centerScroll != null ? centerScroll : leftScroll);
    }

    private static void setBarClamped(JScrollBar bar, int value) {
        int maxVal = Math.max(0, bar.getMaximum() - bar.getMinimum() - bar.getVisibleAmount());
        bar.setValue(Math.max(0, Math.min(maxVal, value)));
    }

    private Map<Integer, DiffEngine.InlineDiffResult> computeInlineMap(
        List<String> leftLines,
        List<String> rightLines,
        List<DiffEngine.DiffBlock> blocks
    ) {
        Map<Integer, DiffEngine.InlineDiffResult> map = new HashMap<>();
        int computed = 0;
        for (int i = 0; i < blocks.size() && computed < MAX_INLINE_BLOCKS; i++) {
            DiffEngine.DiffBlock b = blocks.get(i);
            if (b.type() != DiffEngine.ChangeType.CHANGED) {
                continue;
            }
            int lFrom = Math.max(0, Math.min(b.leftStart(), leftLines.size()));
            int lTo = Math.max(lFrom, Math.min(b.leftEnd(), leftLines.size()));
            int rFrom = Math.max(0, Math.min(b.rightStart(), rightLines.size()));
            int rTo = Math.max(rFrom, Math.min(b.rightEnd(), rightLines.size()));
            if (lTo <= lFrom || rTo <= rFrom) {
                continue;
            }
            DiffEngine.InlineDiffResult inline = diffEngine.diffInline(
                leftLines.subList(lFrom, lTo),
                rightLines.subList(rFrom, rTo)
            );
            if (!inline.leftSpans().isEmpty() || !inline.rightSpans().isEmpty()) {
                map.put(i, inline);
            }
            computed++;
        }
        return map;
    }

    private void applyAllVisuals() {
        boolean dark = LinkingCanvas.isDarkTheme();

        leftArea.removeAllLineHighlights();
        centerArea.removeAllLineHighlights();
        rightArea.removeAllLineHighlights();
        clearInlineTags(leftArea, leftInlineTags);
        clearInlineTags(centerArea, centerInlineTags);
        clearInlineTags(rightArea, rightInlineTags);

        if (threeWay) {
            applyBlockHighlights(leftArea, centerArea, primaryBlocks, primaryInlineDiffs, leftInlineTags, centerInlineTags, dark, true);
            applyBlockHighlights(centerArea, rightArea, secondaryBlocks, secondaryInlineDiffs, centerInlineTags, rightInlineTags, dark, false);
            applyConflictHighlights(centerArea, conflictBlocks, dark);
        } else {
            applyBlockHighlights(leftArea, rightArea, primaryBlocks, primaryInlineDiffs, leftInlineTags, rightInlineTags, dark, true);
            applyFillerHighlights(leftArea, leftFillerMask, dark);
            applyFillerHighlights(rightArea, rightFillerMask, dark);
        }
        linkingCanvas.repaint();
        leftCenterCanvas.repaint();
        centerRightCanvas.repaint();
        overviewStrip.repaint();
    }

    private void applyFillerHighlights(RSyntaxTextArea area, List<Boolean> mask, boolean dark) {
        if (mask == null || mask.isEmpty()) return;
        Color fillerColor = dark ? new Color(28, 33, 40) : new Color(243, 244, 246);
        int maxLines = Math.min(area.getLineCount(), mask.size());
        for (int line = 0; line < maxLines; line++) {
            if (Boolean.TRUE.equals(mask.get(line))) {
                try {
                    area.addLineHighlight(line, fillerColor);
                } catch (BadLocationException ignored) {
                }
            }
        }
    }

    private void applyBlockHighlights(
        RSyntaxTextArea srcArea,
        RSyntaxTextArea dstArea,
        List<DiffEngine.DiffBlock> blocks,
        Map<Integer, DiffEngine.InlineDiffResult> inlineMap,
        List<Object> srcInlineTags,
        List<Object> dstInlineTags,
        boolean dark,
        boolean markActive
    ) {
        Color gitRemovedLine = dark ? new Color(73, 28, 34) : new Color(255, 235, 233);
        Color gitInsertedLine = dark ? new Color(23, 61, 39) : new Color(230, 255, 236);
        Color gitRemovedInline = dark ? new Color(138, 42, 48) : new Color(255, 206, 203);
        Color gitInsertedInline = dark ? new Color(36, 102, 57) : new Color(171, 242, 188);
        Color gitConflictLine = dark ? new Color(62, 50, 20) : new Color(255, 248, 197);

        List<Boolean> srcMask = (srcArea == leftArea) ? leftFillerMask : List.of();
        List<Boolean> dstMask = (dstArea == rightArea) ? rightFillerMask : List.of();

        for (int i = 0; i < blocks.size(); i++) {
            DiffEngine.DiffBlock b = blocks.get(i);
            boolean active = markActive && i == activeDiffIndex;

            Color leftColor = switch (b.type()) {
                case CONFLICT -> gitConflictLine;
                case REMOVED, CHANGED -> active ? (dark ? new Color(95, 34, 42) : new Color(255, 221, 218)) : gitRemovedLine;
                default -> null;
            };
            Color rightColor = switch (b.type()) {
                case CONFLICT -> gitConflictLine;
                case INSERTED, CHANGED -> active ? (dark ? new Color(28, 79, 49) : new Color(204, 255, 216)) : gitInsertedLine;
                default -> null;
            };

            if (leftColor != null) {
                highlightNonFillerLines(srcArea, b.leftStart(), b.leftEnd(), leftColor, srcMask);
            }
            if (rightColor != null) {
                highlightNonFillerLines(dstArea, b.rightStart(), b.rightEnd(), rightColor, dstMask);
            }

            DiffEngine.InlineDiffResult inline = inlineMap.get(i);
            if (inline != null) {
                applyInlineSpansGit(srcArea, b.leftStart(), inline.leftSpans(), gitRemovedInline, srcInlineTags);
                applyInlineSpansGit(dstArea, b.rightStart(), inline.rightSpans(), gitInsertedInline, dstInlineTags);
            }
        }
    }

    private void highlightNonFillerLines(RSyntaxTextArea area, int startLine, int endLine, Color color, List<Boolean> fillerMask) {
        int maxLines = area.getLineCount();
        int from = Math.max(0, startLine);
        int to = Math.min(maxLines, endLine);
        for (int line = from; line < to; line++) {
            boolean isFiller = line < fillerMask.size() && Boolean.TRUE.equals(fillerMask.get(line));
            if (isFiller) continue;
            try {
                area.addLineHighlight(line, color);
            } catch (BadLocationException ignored) {
            }
        }
    }

    private void applyConflictHighlights(RSyntaxTextArea area, List<DiffEngine.DiffBlock> conflicts, boolean dark) {
        Color lineColor = dark ? new Color(62, 50, 20) : new Color(255, 248, 197);
        for (DiffEngine.DiffBlock c : conflicts) {
            highlightNonFillerLines(area, c.baseStart(), c.baseEnd(), lineColor, List.of());
        }
    }

    private void applyInlineSpansGit(
        RSyntaxTextArea area,
        int blockStartLine,
        List<DiffEngine.InlineSpan> spans,
        Color color,
        List<Object> tagSink
    ) {
        Highlighter h = area.getHighlighter();
        int maxLines = area.getLineCount();
        for (DiffEngine.InlineSpan span : spans) {
            int line = blockStartLine + span.lineOffset();
            if (line < 0 || line >= maxLines) continue;
            try {
                int lineStart = area.getLineStartOffset(line);
                int lineLen = Math.max(0, area.getLineEndOffset(line) - lineStart);
                int s = Math.max(0, Math.min(span.startCol(), lineLen));
                int e = Math.max(s, Math.min(span.endCol(), lineLen));
                if (e > s) {
                    Object tag = h.addHighlight(lineStart + s, lineStart + e, new DefaultHighlighter.DefaultHighlightPainter(color));
                    tagSink.add(tag);
                }
            } catch (BadLocationException ignored) {
            }
        }
    }

    private void clearInlineTags(RSyntaxTextArea area, List<Object> tags) {
        Highlighter h = area.getHighlighter();
        for (Object tag : tags) {
            h.removeHighlight(tag);
        }
        tags.clear();
    }

    private void navigateDiff(int delta) {
        if (primaryBlocks.isEmpty()) return;
        int next = activeDiffIndex + delta;
        if (next < 0) next = primaryBlocks.size() - 1;
        if (next >= primaryBlocks.size()) next = 0;
        jumpToDiff(next, true);
    }

    private void jumpToDiff(int index, boolean scrollView) {
        if (index < 0 || index >= primaryBlocks.size()) return;
        activeDiffIndex = index;
        DiffEngine.DiffBlock b = primaryBlocks.get(index);

        if (threeWay) {
            leftCenterCanvas.setActiveBlockIndex(activeDiffIndex);
        } else {
            linkingCanvas.setActiveBlockIndex(activeDiffIndex);
        }
        overviewStrip.setActiveBlockIndex(activeDiffIndex);
        applyAllVisuals();
        updateStatsLabel();

        if (scrollView) {
            scrollLineIntoContext(leftArea, leftScroll, b.leftStart());
            if (threeWay && centerScroll != null) {
                scrollLineIntoContext(centerArea, centerScroll, b.rightStart());
            } else {
                scrollLineIntoContext(rightArea, rightScroll, b.rightStart());
            }
        }
    }

    private void navigateConflict() {
        if (!threeWay || conflictBlocks.isEmpty()) {
            setStatus(false, "Tidak ada marker konflik tersisa di panel Base.");
            return;
        }
        activeConflictIndex = (activeConflictIndex + 1) % conflictBlocks.size();
        DiffEngine.DiffBlock c = conflictBlocks.get(activeConflictIndex);
        scrollLineIntoContext(centerArea, centerScroll, c.baseStart());
        setStatus(false, "Konflik " + (activeConflictIndex + 1) + " / " + conflictBlocks.size());
    }

    private void scrollLineIntoContext(RSyntaxTextArea area, RTextScrollPane scroll, int line) {
        if (scroll == null) return;
        JScrollBar bar = scroll.getVerticalScrollBar();
        int maxVal = Math.max(0, bar.getMaximum() - bar.getMinimum() - bar.getVisibleAmount());
        int y = docYForLine(area, line);
        int contextOffset = (int) Math.round(scroll.getViewport().getExtentSize().height * 0.25);
        isSyncingScroll = true;
        try {
            bar.setValue(Math.max(0, Math.min(maxVal, y - contextOffset)));
        } finally {
            isSyncingScroll = false;
        }
    }

    private void scrollToRatio(double ratio) {
        double clamped = Math.max(0.0, Math.min(1.0, ratio));
        isSyncingScroll = true;
        try {
            scrollBarToCenteredRatio(leftScroll.getVerticalScrollBar(), clamped);
            if (threeWay && centerScroll != null) {
                scrollBarToCenteredRatio(centerScroll.getVerticalScrollBar(), clamped);
            }
            scrollBarToCenteredRatio(rightScroll.getVerticalScrollBar(), clamped);
        } finally {
            isSyncingScroll = false;
        }
        updateOverviewViewport(threeWay && centerScroll != null ? centerScroll : leftScroll);
    }

    private void scrollBarToCenteredRatio(JScrollBar bar, double ratio) {
        int range = Math.max(0, bar.getMaximum() - bar.getMinimum());
        int visible = bar.getVisibleAmount();
        int maxVal = Math.max(0, range - visible);
        int target = (int) Math.round(ratio * range - visible * 0.5);
        bar.setValue(Math.max(0, Math.min(maxVal, target)));
    }

    private void updateOverviewViewport(RTextScrollPane refScroll) {
        if (refScroll == null) return;
        JScrollBar bar = refScroll.getVerticalScrollBar();
        int range = Math.max(1, bar.getMaximum() - bar.getMinimum());
        double start = (double) bar.getValue() / range;
        double extent = (double) bar.getVisibleAmount() / range;
        overviewStrip.setViewportRatio(start, extent);
    }

    private void updateStatsLabel() {
        int totalDiff = threeWay ? (primaryBlocks.size() + secondaryBlocks.size()) : primaryBlocks.size();
        prevDiffBtn.setEnabled(!primaryBlocks.isEmpty());
        nextDiffBtn.setEnabled(!primaryBlocks.isEmpty());
        if (threeWay) {
            nextConflictBtn.setEnabled(!conflictBlocks.isEmpty());
            nextConflictBtn.setText(conflictBlocks.isEmpty() ? "Next Konflik" : "Next Konflik (" + conflictBlocks.size() + ")");
        }

        if (totalDiff == 0 && conflictBlocks.isEmpty()) {
            diffStatsLabel.setText("Identik");
        } else if (threeWay) {
            String base = "L↔B: " + primaryBlocks.size() + " | B↔R: " + secondaryBlocks.size();
            if (!conflictBlocks.isEmpty()) {
                base += " | Konflik: " + conflictBlocks.size();
            }
            diffStatsLabel.setText(base);
        } else {
            String idx = activeDiffIndex >= 0 ? (activeDiffIndex + 1) + "/" : "";
            diffStatsLabel.setText(idx + primaryBlocks.size() + " diff");
        }
    }

    private int docYForLine(RSyntaxTextArea area, int line) {
        int lineCount = Math.max(1, area.getLineCount());
        int clamped = clampLine(line, lineCount);
        try {
            Rectangle2D r = area.modelToView2D(area.getLineStartOffset(clamped));
            if (r != null) {
                return (int) Math.round(r.getY());
            }
        } catch (BadLocationException ignored) {
        }
        return clamped * Math.max(1, area.getLineHeight());
    }

    private int getCaretLine(RSyntaxTextArea area) {
        try {
            return area.getLineOfOffset(area.getCaretPosition());
        } catch (BadLocationException ex) {
            return 0;
        }
    }

    private int safeLineOfOffset(RSyntaxTextArea area, int offset) {
        try {
            return area.getLineOfOffset(Math.max(0, Math.min(offset, area.getDocument().getLength())));
        } catch (BadLocationException ex) {
            return 0;
        }
    }

    private int clampLine(int line, int lineCount) {
        return Math.max(0, Math.min(line, Math.max(0, lineCount - 1)));
    }

    private static List<String> splitLines(String text) {
        return List.of((text == null ? "" : text).split("\n", -1));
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

    private record ScrollState(int leftY, int leftX, int centerY, int centerX, int rightY, int rightX) {}

    private record DiffComputeResult(
        List<DiffEngine.DiffBlock> primaryBlocks,
        List<DiffEngine.DiffBlock> secondaryBlocks,
        List<DiffEngine.DiffBlock> conflictBlocks,
        Map<Integer, DiffEngine.InlineDiffResult> primaryInlineDiffs,
        Map<Integer, DiffEngine.InlineDiffResult> secondaryInlineDiffs,
        List<SyncLinkManager.SyncLink> syncLinks,
        int leftCount,
        int centerCount,
        int rightCount,
        DiffEngine.AlignedTwoWay alignedTwoWay
    ) {}
}