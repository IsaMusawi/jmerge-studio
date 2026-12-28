package com.jmerge.ui;

import com.jmerge.parsers.BinaryParser;
import com.jmerge.parsers.ImageParser;

import javax.imageio.ImageIO;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JViewport;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultHighlighter;
import javax.swing.text.Highlighter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Image;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;

public class MediaCompareView extends JPanel {
    private static final int MAX_HIGHLIGHTS = 5000;
    private static final Color DIFF_LINE_COLOR = new Color(220, 80, 80, 75);
    private static final Color ACTIVE_DIFF_COLOR = new Color(245, 180, 50, 115);

    private final JTextField leftPathField = new JTextField();
    private final JTextField rightPathField = new JTextField();
    private final JButton browseLeftBtn = new JButton("Browse...");
    private final JButton browseRightBtn = new JButton("Browse...");
    private final JButton swapBtn = new JButton("Tukar ↔");
    private final JButton compareBtn = new JButton("Bandingkan");
    private final JButton exportBtn = new JButton("Ekspor HTML...");
    private final JComboBox<String> hexLimitCombo = new JComboBox<>(new String[]{"16 KB", "64 KB", "256 KB", "1 MB"});
    private final JLabel infoLabel = new JLabel("Pilih dua file gambar atau biner untuk dibandingkan.");

    private final JTabbedPane tabs = new JTabbedPane();

    // Image tab controls
    private final JComboBox<String> imageModeCombo = new JComboBox<>(new String[]{"Overlay", "Side-by-Side", "Heatmap", "Blink"});
    private final JComboBox<String> toleranceCombo = new JComboBox<>(new String[]{"0", "5", "15", "30", "50"});
    private final JComboBox<String> zoomCombo = new JComboBox<>(new String[]{"Fit", "50%", "100%", "200%", "400%"});
    private final JButton prevImgDiffBtn = new JButton("◀ Area Diff");
    private final JButton nextImgDiffBtn = new JButton("Area Diff ▶");
    private final JLabel regionStatusLabel = new JLabel("Area: -");
    private final JLabel imageMetaLabel = new JLabel(" ");
    private final JLabel imageCanvasLabel = new JLabel("Image Diff", JLabel.CENTER);
    private final JScrollPane imageScrollPane = new JScrollPane(imageCanvasLabel);

    // Binary hex tab controls
    private final JButton prevHexDiffBtn = new JButton("◀ Diff Hex");
    private final JButton nextHexDiffBtn = new JButton("Diff Hex ▶");
    private final JLabel hexInfoLabel = new JLabel(" ");
    private final JLabel shaLabel = new JLabel(" ");
    private final JTextArea hexLeft = new JTextArea();
    private final JTextArea hexRight = new JTextArea();
    private final JScrollPane hexLeftScroll;
    private final JScrollPane hexRightScroll;

    private final ImageParser imageParser = new ImageParser();
    private final BinaryParser binaryParser = new BinaryParser();

    private final Highlighter.HighlightPainter diffPainter = new DefaultHighlighter.DefaultHighlightPainter(DIFF_LINE_COLOR);
    private final Highlighter.HighlightPainter activePainter = new DefaultHighlighter.DefaultHighlightPainter(ACTIVE_DIFF_COLOR);

    private Path leftPath;
    private Path rightPath;
    private File lastDirectory;
    private BiConsumer<Boolean, String> statusListener;

    private ImageParser.DetailedImageDiffResult lastImageResult;
    private BinaryParser.HexDiffResult lastHexResult;
    private int currentRegionIdx = -1;
    private int currentHexDiffIdx = -1;
    private boolean blinkShowRight = false;
    private final Timer blinkTimer;
    private boolean syncingScroll = false;

    public MediaCompareView() {
        super(new BorderLayout());

        JPanel north = new JPanel(new BorderLayout(0, 2));
        north.add(buildPathPanel(), BorderLayout.NORTH);
        JPanel actionBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 3));
        actionBar.add(compareBtn);
        actionBar.add(swapBtn);
        actionBar.add(new JLabel("Batas Hex:"));
        hexLimitCombo.setSelectedItem("64 KB");
        actionBar.add(hexLimitCombo);
        actionBar.add(exportBtn);
        actionBar.add(infoLabel);
        north.add(actionBar, BorderLayout.SOUTH);

        // --- Tab 1: Image Diff ---
        JPanel imageTabPanel = new JPanel(new BorderLayout());
        JPanel imgToolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 3));
        imgToolbar.add(new JLabel("Mode:"));
        imgToolbar.add(imageModeCombo);
        imgToolbar.add(new JLabel("Toleransi:"));
        toleranceCombo.setSelectedItem("0");
        imgToolbar.add(toleranceCombo);
        imgToolbar.add(new JLabel("Zoom:"));
        zoomCombo.setSelectedItem("Fit");
        imgToolbar.add(zoomCombo);
        imgToolbar.add(prevImgDiffBtn);
        imgToolbar.add(nextImgDiffBtn);
        imgToolbar.add(regionStatusLabel);
        imageTabPanel.add(imgToolbar, BorderLayout.NORTH);
        imageTabPanel.add(imageScrollPane, BorderLayout.CENTER);
        imageTabPanel.add(imageMetaLabel, BorderLayout.SOUTH);
        tabs.addTab("Image Diff", imageTabPanel);

        // --- Tab 2: Binary Hex ---
        JPanel hexTabPanel = new JPanel(new BorderLayout());
        JPanel hexToolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 3));
        hexToolbar.add(prevHexDiffBtn);
        hexToolbar.add(nextHexDiffBtn);
        hexToolbar.add(hexInfoLabel);
        hexTabPanel.add(hexToolbar, BorderLayout.NORTH);

        hexLeft.setEditable(false);
        hexRight.setEditable(false);
        Font mono = new Font(Font.MONOSPACED, Font.PLAIN, 12);
        hexLeft.setFont(mono);
        hexRight.setFont(mono);

        hexLeftScroll = new JScrollPane(hexLeft);
        hexRightScroll = new JScrollPane(hexRight);
        bindSynchronizedScroll(hexLeftScroll, hexRightScroll);

        JSplitPane hexSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, hexLeftScroll, hexRightScroll);
        hexSplit.setResizeWeight(0.5);
        hexTabPanel.add(hexSplit, BorderLayout.CENTER);
        shaLabel.setFont(mono);
        hexTabPanel.add(shaLabel, BorderLayout.SOUTH);
        tabs.addTab("Binary Hex", hexTabPanel);

        add(north, BorderLayout.NORTH);
        add(tabs, BorderLayout.CENTER);

        blinkTimer = new Timer(650, e -> {
            blinkShowRight = !blinkShowRight;
            renderCurrentImage();
        });

        browseLeftBtn.addActionListener(e -> chooseFile(true));
        browseRightBtn.addActionListener(e -> chooseFile(false));
        swapBtn.addActionListener(e -> swapSides());
        compareBtn.addActionListener(e -> runCompare());
        exportBtn.addActionListener(e -> exportSummaryHtml());

        imageModeCombo.addActionListener(e -> updateBlinkTimerAndRender());
        zoomCombo.addActionListener(e -> renderCurrentImage());
        toleranceCombo.addActionListener(e -> {
            if (leftPath != null && rightPath != null && isImageFile(leftPath) && isImageFile(rightPath)) {
                runCompare();
            }
        });
        prevImgDiffBtn.addActionListener(e -> navigateImageRegion(-1));
        nextImgDiffBtn.addActionListener(e -> navigateImageRegion(1));

        prevHexDiffBtn.addActionListener(e -> navigateHexDiff(-1));
        nextHexDiffBtn.addActionListener(e -> navigateHexDiff(1));
    }

    @Override
    public void removeNotify() {
        blinkTimer.stop();
        super.removeNotify();
    }

    private JPanel buildPathPanel() {
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 6, 2, 6);
        c.fill = GridBagConstraints.HORIZONTAL;

        c.gridx = 0; c.gridy = 0; c.weightx = 0;
        p.add(new JLabel("Left File:"), c);

        c.gridx = 1; c.weightx = 1.0;
        leftPathField.setEditable(false);
        p.add(leftPathField, c);

        c.gridx = 2; c.weightx = 0;
        p.add(browseLeftBtn, c);

        c.gridx = 0; c.gridy = 1; c.weightx = 0;
        p.add(new JLabel("Right File:"), c);

        c.gridx = 1; c.weightx = 1.0;
        rightPathField.setEditable(false);
        p.add(rightPathField, c);

        c.gridx = 2; c.weightx = 0;
        p.add(browseRightBtn, c);

        return p;
    }

    private void bindSynchronizedScroll(JScrollPane a, JScrollPane b) {
        syncBarPair(a.getVerticalScrollBar(), b.getVerticalScrollBar());
        syncBarPair(a.getHorizontalScrollBar(), b.getHorizontalScrollBar());
    }

    private void syncBarPair(JScrollBar s1, JScrollBar s2) {
        s1.addAdjustmentListener(e -> {
            if (syncingScroll) return;
            syncingScroll = true;
            try {
                s2.setValue(s1.getValue());
            } finally {
                syncingScroll = false;
            }
        });
        s2.addAdjustmentListener(e -> {
            if (syncingScroll) return;
            syncingScroll = true;
            try {
                s1.setValue(s2.getValue());
            } finally {
                syncingScroll = false;
            }
        });
    }

    public void setStatusListener(BiConsumer<Boolean, String> listener) {
        this.statusListener = listener;
    }

    public void promptOpenFiles() {
        if (!chooseFile(true)) {
            return;
        }
        chooseFile(false);
    }

    public void loadFiles(Path left, Path right) {
        this.leftPath = left;
        this.rightPath = right;
        leftPathField.setText(left == null ? "" : left.toString());
        rightPathField.setText(right == null ? "" : right.toString());
        if (left != null || right != null) {
            runCompare();
        }
    }

    private void swapSides() {
        Path tmp = leftPath;
        leftPath = rightPath;
        rightPath = tmp;
        leftPathField.setText(leftPath == null ? "" : leftPath.toString());
        rightPathField.setText(rightPath == null ? "" : rightPath.toString());
        if (leftPath != null || rightPath != null) {
            runCompare();
        }
    }

    private boolean chooseFile(boolean isLeft) {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(isLeft ? "Pilih File Media/Biner Left" : "Pilih File Media/Biner Right");
        chooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
        Path current = isLeft ? leftPath : rightPath;
        if (current != null && current.getParent() != null && Files.isDirectory(current.getParent())) {
            chooser.setCurrentDirectory(current.getParent().toFile());
        } else if (lastDirectory != null && lastDirectory.exists()) {
            chooser.setCurrentDirectory(lastDirectory);
        }

        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            File selected = chooser.getSelectedFile();
            lastDirectory = selected.getParentFile();
            if (isLeft) {
                leftPath = selected.toPath();
                leftPathField.setText(selected.getAbsolutePath());
            } else {
                rightPath = selected.toPath();
                rightPathField.setText(selected.getAbsolutePath());
            }
            if (leftPath != null && rightPath != null) {
                runCompare();
            }
            return true;
        }
        return false;
    }

    private int selectedHexBytes() {
        String label = (String) hexLimitCombo.getSelectedItem();
        if ("16 KB".equals(label)) return 16 * 1024;
        if ("256 KB".equals(label)) return 256 * 1024;
        if ("1 MB".equals(label)) return 1024 * 1024;
        return 64 * 1024;
    }

    private int selectedTolerance() {
        String label = (String) toleranceCombo.getSelectedItem();
        try {
            return label == null ? 0 : Integer.parseInt(label);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private void runCompare() {
        if (leftPath == null && rightPath == null) {
            JOptionPane.showMessageDialog(this, "Pilih minimal satu file untuk diperiksa.");
            return;
        }
        int maxBytes = selectedHexBytes();
        int tolerance = selectedTolerance();
        blinkTimer.stop();
        setStatus(true, "Memproses perbandingan media/biner...");

        new SwingWorker<CompareResult, Void>() {
            @Override
            protected CompareResult doInBackground() throws Exception {
                BinaryParser.HexDiffResult hexDiff = binaryParser.compareHex(leftPath, rightPath, maxBytes);

                ImageParser.DetailedImageDiffResult imgDiff = null;
                String note;
                boolean canImageDiff = leftPath != null && rightPath != null
                    && Files.isRegularFile(leftPath) && Files.isRegularFile(rightPath)
                    && isImageFile(leftPath) && isImageFile(rightPath);

                if (canImageDiff) {
                    boolean validL = ImageIO.read(leftPath.toFile()) != null;
                    boolean validR = ImageIO.read(rightPath.toFile()) != null;
                    if (validL && validR) {
                        imgDiff = imageParser.diffImagesDetailed(leftPath, rightPath, tolerance);
                        double pct = imgDiff.totalPixels() > 0
                            ? (imgDiff.diffPixels() * 100.0) / imgDiff.totalPixels() : 0.0;
                        note = String.format(
                            Locale.ROOT,
                            "Perbedaan piksel (tol %d): %,d / %,d (%.2f%%)%s",
                            tolerance,
                            imgDiff.diffPixels(),
                            imgDiff.totalPixels(),
                            pct,
                            imgDiff.sizeMismatch() ? " [Ukuran berbeda]" : ""
                        );
                    } else {
                        note = "Salah satu file gagal didekode oleh ImageIO; menampilkan Hex Dump.";
                    }
                } else {
                    note = String.format(
                        Locale.ROOT,
                        "Hex Dump (%,d byte diperiksa, %,d byte berbeda).",
                        hexDiff.comparedBytes(),
                        hexDiff.diffByteCount()
                    );
                }
                return new CompareResult(hexDiff, imgDiff, note);
            }

            @Override
            protected void done() {
                try {
                    CompareResult res = get();
                    lastHexResult = res.hexDiff();
                    lastImageResult = res.imageDiff();
                    currentRegionIdx = -1;
                    currentHexDiffIdx = -1;

                    applyHexResult(res.hexDiff());

                    if (res.imageDiff() != null) {
                        ImageParser.ImageMetadata lm = res.imageDiff().leftMeta();
                        ImageParser.ImageMetadata rm = res.imageDiff().rightMeta();
                        imageMetaLabel.setText(String.format(
                            Locale.ROOT,
                            "Left: %s %dx%d (%d bpp, %,d B)  |  Right: %s %dx%d (%d bpp, %,d B)  |  Max Δ: %d  |  Area diff: %d",
                            lm.format(), lm.width(), lm.height(), lm.bitsPerPixel(), lm.fileSizeBytes(),
                            rm.format(), rm.width(), rm.height(), rm.bitsPerPixel(), rm.fileSizeBytes(),
                            res.imageDiff().maxChannelDelta(),
                            res.imageDiff().diffRegions().size()
                        ));
                        regionStatusLabel.setText(
                            res.imageDiff().diffRegions().isEmpty()
                                ? "Area: 0 / 0"
                                : "Area: 0 / " + res.imageDiff().diffRegions().size()
                        );
                        tabs.setSelectedIndex(0);
                        updateBlinkTimerAndRender();
                    } else {
                        imageCanvasLabel.setIcon(null);
                        imageCanvasLabel.setText(res.note());
                        imageMetaLabel.setText(" ");
                        regionStatusLabel.setText("Area: -");
                        tabs.setSelectedIndex(1);
                    }
                    infoLabel.setText(res.note());
                    setStatus(false, res.note());
                } catch (Exception ex) {
                    setStatus(false, "Gagal membandingkan media.");
                    JOptionPane.showMessageDialog(
                        MediaCompareView.this,
                        "Gagal membandingkan media: " + ex.getMessage(),
                        "Error Media",
                        JOptionPane.ERROR_MESSAGE
                    );
                }
            }
        }.execute();
    }

    private void applyHexResult(BinaryParser.HexDiffResult hex) {
        hexLeft.setText(hex.leftHex());
        hexRight.setText(hex.rightHex());
        hexLeft.setCaretPosition(0);
        hexRight.setCaretPosition(0);

        highlightHexLines(hexLeft, hex.diffLineIndices(), -1);
        highlightHexLines(hexRight, hex.diffLineIndices(), -1);

        String truncNote = (hex.leftTruncated() || hex.rightTruncated()) ? " [PREVIEW TERPOTONG]" : "";
        hexInfoLabel.setText(String.format(
            Locale.ROOT,
            "Baris beda: %,d | Byte beda: %,d / %,d%s",
            hex.diffLineIndices().size(),
            hex.diffByteCount(),
            hex.comparedBytes(),
            truncNote
        ));

        String shaState;
        if (hex.leftSha256().isEmpty() || hex.rightSha256().isEmpty()) {
            shaState = "SHA-256 parsial";
        } else if (hex.fullContentIdentical()) {
            shaState = "IDENTIK PENUH (SHA-256 cocok)";
        } else {
            shaState = "BERBEDA (SHA-256 tidak cocok)";
        }
        shaLabel.setText(String.format(
            " %s  |  L: %s  |  R: %s",
            shaState,
            shortHash(hex.leftSha256()),
            shortHash(hex.rightSha256())
        ));
    }

    private void highlightHexLines(JTextArea area, List<Integer> diffLines, int activeLine) {
        Highlighter hl = area.getHighlighter();
        hl.removeAllHighlights();
        int count = 0;
        for (int line : diffLines) {
            if (count >= MAX_HIGHLIGHTS && line != activeLine) {
                continue;
            }
            try {
                int start = area.getLineStartOffset(line);
                int end = area.getLineEndOffset(line);
                hl.addHighlight(start, end, line == activeLine ? activePainter : diffPainter);
                count++;
            } catch (BadLocationException ignored) {
            }
        }
    }

    private void navigateHexDiff(int step) {
        if (lastHexResult == null || lastHexResult.diffLineIndices().isEmpty()) {
            return;
        }
        List<Integer> lines = lastHexResult.diffLineIndices();
        if (currentHexDiffIdx < 0) {
            currentHexDiffIdx = step > 0 ? 0 : lines.size() - 1;
        } else {
            currentHexDiffIdx = (currentHexDiffIdx + step + lines.size()) % lines.size();
        }
        int targetLine = lines.get(currentHexDiffIdx);
        highlightHexLines(hexLeft, lines, targetLine);
        highlightHexLines(hexRight, lines, targetLine);
        try {
            int offset = hexLeft.getLineStartOffset(targetLine);
            hexLeft.setCaretPosition(offset);
            hexRight.setCaretPosition(Math.min(offset, hexRight.getDocument().getLength()));
            Rectangle view = hexLeft.modelToView2D(offset).getBounds();
            if (view != null) {
                hexLeft.scrollRectToVisible(new Rectangle(0, Math.max(0, view.y - 40), 10, 120));
            }
        } catch (BadLocationException ignored) {
        }
        hexInfoLabel.setText(String.format(
            Locale.ROOT,
            "Diff %d / %d (baris %d)",
            currentHexDiffIdx + 1,
            lines.size(),
            targetLine + 1
        ));
    }

    private void updateBlinkTimerAndRender() {
        String mode = (String) imageModeCombo.getSelectedItem();
        if ("Blink".equals(mode) && lastImageResult != null) {
            if (!blinkTimer.isRunning()) {
                blinkTimer.start();
            }
        } else {
            blinkTimer.stop();
        }
        renderCurrentImage();
    }

    private void renderCurrentImage() {
        if (lastImageResult == null) {
            return;
        }
        String mode = (String) imageModeCombo.getSelectedItem();
        BufferedImage source = switch (mode == null ? "Overlay" : mode) {
            case "Side-by-Side" -> lastImageResult.sideBySide();
            case "Heatmap" -> lastImageResult.heatmap();
            case "Blink" -> blinkShowRight ? lastImageResult.rightImage() : lastImageResult.leftImage();
            default -> lastImageResult.overlay();
        };

        String zoom = (String) zoomCombo.getSelectedItem();
        Image toShow = scaleImage(source, zoom == null ? "Fit" : zoom);
        imageCanvasLabel.setText(null);
        imageCanvasLabel.setIcon(new ImageIcon(toShow));
    }

    private Image scaleImage(BufferedImage source, String zoom) {
        int sw = source.getWidth();
        int sh = source.getHeight();
        if ("Fit".equals(zoom)) {
            int vw = Math.max(200, imageScrollPane.getViewport().getWidth() - 16);
            int vh = Math.max(200, imageScrollPane.getViewport().getHeight() - 16);
            double scale = Math.min(1.0, Math.min(vw / (double) sw, vh / (double) sh));
            int tw = Math.max(1, (int) Math.round(sw * scale));
            int th = Math.max(1, (int) Math.round(sh * scale));
            return (scale == 1.0) ? source : source.getScaledInstance(tw, th, Image.SCALE_SMOOTH);
        }
        double factor = switch (zoom) {
            case "50%" -> 0.5;
            case "200%" -> 2.0;
            case "400%" -> 4.0;
            default -> 1.0;
        };
        if (factor == 1.0) {
            return source;
        }
        int tw = Math.max(1, (int) Math.round(sw * factor));
        int th = Math.max(1, (int) Math.round(sh * factor));
        return source.getScaledInstance(tw, th, factor > 1.0 ? Image.SCALE_FAST : Image.SCALE_SMOOTH);
    }

    private void navigateImageRegion(int step) {
        if (lastImageResult == null || lastImageResult.diffRegions().isEmpty()) {
            return;
        }
        List<Rectangle> regions = lastImageResult.diffRegions();
        if (currentRegionIdx < 0) {
            currentRegionIdx = step > 0 ? 0 : regions.size() - 1;
        } else {
            currentRegionIdx = (currentRegionIdx + step + regions.size()) % regions.size();
        }
        Rectangle r = regions.get(currentRegionIdx);
        regionStatusLabel.setText(String.format(
            Locale.ROOT,
            "Area: %d / %d (%d,%d %dx%d)",
            currentRegionIdx + 1, regions.size(), r.x, r.y, r.width, r.height
        ));

        // Pastikan scroll ke area terlihat (zoom 100% agar koordinat piksel akurat)
        if ("Fit".equals(zoomCombo.getSelectedItem())) {
            zoomCombo.setSelectedItem("100%");
        }
        JViewport vp = imageScrollPane.getViewport();
        int vx = Math.max(0, r.x + r.width / 2 - vp.getWidth() / 2);
        int vy = Math.max(0, r.y + r.height / 2 - vp.getHeight() / 2);
        vp.setViewPosition(new Point(vx, vy));
    }

    private void exportSummaryHtml() {
        if (lastHexResult == null && lastImageResult == null) {
            JOptionPane.showMessageDialog(this, "Belum ada hasil perbandingan untuk diekspor.");
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Simpan Laporan HTML Media/Binary");
        chooser.setSelectedFile(new File("media-compare-report.html"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path out = chooser.getSelectedFile().toPath();
        StringBuilder sb = new StringBuilder(4096);
        sb.append("<!doctype html><html lang=\"id\"><head><meta charset=\"UTF-8\">")
          .append("<title>JMerge Studio — Media/Binary Report</title>")
          .append("<style>body{font-family:system-ui,sans-serif;background:#121417;color:#e6edf3;padding:20px}")
          .append("table{border-collapse:collapse;width:100%;margin-top:12px}td,th{border:1px solid #30363d;padding:8px;text-align:left}")
          .append("code{font-family:ui-monospace,Consolas,monospace}</style></head><body>")
          .append("<h1>Laporan Perbandingan Media / Binary</h1>")
          .append("<p><strong>Left:</strong> ").append(esc(leftPath == null ? "-" : leftPath.toString())).append("<br>")
          .append("<strong>Right:</strong> ").append(esc(rightPath == null ? "-" : rightPath.toString())).append("</p>");

        if (lastImageResult != null) {
            ImageParser.ImageMetadata lm = lastImageResult.leftMeta();
            ImageParser.ImageMetadata rm = lastImageResult.rightMeta();
            double pct = lastImageResult.totalPixels() > 0
                ? (lastImageResult.diffPixels() * 100.0) / lastImageResult.totalPixels() : 0.0;
            sb.append("<h2>Ringkasan Gambar</h2><table><tr><th>Atribut</th><th>Left</th><th>Right</th></tr>")
              .append("<tr><td>Format</td><td>").append(esc(lm.format())).append("</td><td>").append(esc(rm.format())).append("</td></tr>")
              .append("<tr><td>Dimensi</td><td>").append(lm.width()).append("x").append(lm.height()).append("</td><td>")
              .append(rm.width()).append("x").append(rm.height()).append("</td></tr>")
              .append("<tr><td>Ukuran File</td><td>").append(lm.fileSizeBytes()).append(" B</td><td>")
              .append(rm.fileSizeBytes()).append(" B</td></tr>")
              .append("</table><p>Piksel berbeda: <strong>").append(lastImageResult.diffPixels())
              .append("</strong> / ").append(lastImageResult.totalPixels())
              .append(String.format(Locale.ROOT, " (%.2f%%)", pct))
              .append(" | Area diff: ").append(lastImageResult.diffRegions().size()).append("</p>");
        }
        if (lastHexResult != null) {
            sb.append("<h2>Ringkasan Biner &amp; SHA-256</h2><table>")
              .append("<tr><th>Metrik</th><th>Nilai</th></tr>")
              .append("<tr><td>Identik Penuh</td><td>").append(lastHexResult.fullContentIdentical() ? "YA" : "TIDAK").append("</td></tr>")
              .append("<tr><td>SHA-256 Left</td><td><code>").append(esc(lastHexResult.leftSha256())).append("</code></td></tr>")
              .append("<tr><td>SHA-256 Right</td><td><code>").append(esc(lastHexResult.rightSha256())).append("</code></td></tr>")
              .append("<tr><td>Byte Diperiksa / Berbeda</td><td>").append(lastHexResult.comparedBytes())
              .append(" / ").append(lastHexResult.diffByteCount()).append("</td></tr>")
              .append("</table>");
        }
        sb.append("</body></html>");

        try {
            Files.writeString(out, sb.toString(), StandardCharsets.UTF_8);
            setStatus(false, "Laporan diekspor: " + out.getFileName());
            JOptionPane.showMessageDialog(this, "Laporan berhasil disimpan ke:\n" + out);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Gagal menyimpan laporan: " + ex.getMessage(), "Error Ekspor", JOptionPane.ERROR_MESSAGE);
        }
    }

    private static String shortHash(String hash) {
        if (hash == null || hash.isEmpty()) return "-";
        return hash.length() > 16 ? hash.substring(0, 16) + "…" : hash;
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static boolean isImageFile(Path path) {
        String lower = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")
            || lower.endsWith(".bmp") || lower.endsWith(".gif");
    }

    private void setStatus(boolean loading, String msg) {
        if (statusListener != null) {
            statusListener.accept(loading, msg);
        }
    }

    private record CompareResult(
        BinaryParser.HexDiffResult hexDiff,
        ImageParser.DetailedImageDiffResult imageDiff,
        String note
    ) {}
}