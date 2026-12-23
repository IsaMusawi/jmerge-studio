package com.jmerge.ui;

import com.jmerge.parsers.BinaryParser;
import com.jmerge.parsers.ImageParser;

import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumnModel;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;

public class MediaCompareView extends JPanel {

    private static final int SIDE_BY_SIDE_GAP = 14;

    private final JTextField leftPathField = new JTextField();
    private final JTextField rightPathField = new JTextField();
    private final JButton browseLeftBtn = new JButton("Browse...");
    private final JButton browseRightBtn = new JButton("Browse...");
    private final JButton swapBtn = new JButton("L ↔ R");
    private final JButton compareBtn = new JButton("Bandingkan");
    private final JButton exportOverlayBtn = new JButton("Export Overlay PNG...");
    private final JLabel infoLabel = new JLabel("Pilih dua file gambar atau biner untuk dibandingkan.");

    private final JTabbedPane tabs = new JTabbedPane();

    // Image controls
    private final JComboBox<String> viewModeCombo = new JComboBox<>(new String[]{
        "Overlay", "Diff Mask", "Blend", "Side-by-Side"
    });
    private final JSlider blendSlider = new JSlider(0, 100, 50);
    private final JSlider toleranceSlider = new JSlider(0, 64, 0);
    private final JLabel toleranceValLabel = new JLabel("0");
    private final JComboBox<String> zoomCombo = new JComboBox<>(new String[]{
        "Fit", "50%", "100%", "200%", "400%"
    });
    private final JButton prevImgDiffBtn = new JButton("◀ Prev Diff");
    private final JButton nextImgDiffBtn = new JButton("Next Diff ▶");
    private final JLabel imgRegionLabel = new JLabel("0 area");
    private final ImageCanvas imageCanvas = new ImageCanvas();
    private final JScrollPane imageScroll = new JScrollPane(imageCanvas);

    // Binary hex controls
    private final JComboBox<String> hexLimitCombo = new JComboBox<>(new String[]{"16 KB", "64 KB", "256 KB", "1 MB"});
    private final JButton prevBlockBtn = new JButton("◀ Blok");
    private final JButton nextBlockBtn = new JButton("Blok ▶");
    private final JLabel offsetLabel = new JLabel("Offset: 0x00000000");
    private final JButton prevHexDiffBtn = new JButton("◀ Prev Byte");
    private final JButton nextHexDiffBtn = new JButton("Next Byte ▶");
    private final JLabel hexStatsLabel = new JLabel("0 byte beda");
    private final BinaryDiffTableModel hexModel = new BinaryDiffTableModel();
    private final JTable hexTable = new JTable(hexModel);
    private final JScrollPane hexScroll = new JScrollPane(hexTable);

    private final ImageParser imageParser = new ImageParser();
    private final BinaryParser binaryParser = new BinaryParser();
    private final AtomicLong compareGen = new AtomicLong(0);
    private final Timer toleranceDebounce;

    private Path leftPath;
    private Path rightPath;
    private File lastDirectory;
    private BiConsumer<Boolean, String> statusListener;

    private ImageParser.DetailedImageDiffResult currentImgDiff;
    private BufferedImage singlePreviewImage;
    private int activeRegionIndex = -1;

    private BinaryParser.BinaryDiffResult currentBinDiff;
    private long currentHexOffset = 0L;
    private int activeHexDiffPos = -1;

    public MediaCompareView() {
        super(new BorderLayout());

        JPanel north = new JPanel(new BorderLayout(0, 2));
        north.add(buildPathPanel(), BorderLayout.NORTH);
        JPanel actionBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 3));
        exportOverlayBtn.setEnabled(false);
        actionBar.add(compareBtn);
        actionBar.add(swapBtn);
        actionBar.add(exportOverlayBtn);
        actionBar.add(infoLabel);
        north.add(actionBar, BorderLayout.SOUTH);

        tabs.addTab("Image Diff", buildImageTab());
        tabs.addTab("Binary Hex", buildHexTab());

        add(north, BorderLayout.NORTH);
        add(tabs, BorderLayout.CENTER);

        toleranceDebounce = new Timer(180, e -> recomputeImageToleranceOnly());
        toleranceDebounce.setRepeats(false);

        wireEvents();
        updateImageControlState();
        updateHexControlState();
    }

    @Override
    public void updateUI() {
        super.updateUI();
        if (hexTable != null && imageCanvas != null) {
            SwingUtilities.invokeLater(() -> {
                applyHexTableStyle();
                hexTable.repaint();
                imageCanvas.repaint();
            });
        }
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

    private JPanel buildImageTab() {
        JPanel panel = new JPanel(new BorderLayout());
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 3));
        bar.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(128, 128, 128, 60)));

        blendSlider.setPreferredSize(new Dimension(100, 22));
        blendSlider.setToolTipText("Geser rasio transparansi Left (0%) ↔ Right (100%)");
        toleranceSlider.setPreferredSize(new Dimension(100, 22));
        toleranceSlider.setToolTipText("Toleransi perbedaan warna per kanal RGB (0 = eksak)");

        bar.add(new JLabel("Mode:"));
        bar.add(viewModeCombo);
        bar.add(new JLabel("Blend:"));
        bar.add(blendSlider);
        bar.add(new JLabel("Toleransi:"));
        bar.add(toleranceSlider);
        bar.add(toleranceValLabel);
        bar.add(new JLabel("Zoom:"));
        bar.add(zoomCombo);
        bar.add(prevImgDiffBtn);
        bar.add(nextImgDiffBtn);
        bar.add(imgRegionLabel);

        imageScroll.getViewport().addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                if ("Fit".equals(zoomCombo.getSelectedItem())) {
                    imageCanvas.revalidate();
                    imageCanvas.repaint();
                }
            }
        });

        panel.add(bar, BorderLayout.NORTH);
        panel.add(imageScroll, BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildHexTab() {
        JPanel panel = new JPanel(new BorderLayout());
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 3));
        bar.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(128, 128, 128, 60)));

        hexLimitCombo.setSelectedItem("64 KB");
        bar.add(new JLabel("Batas Hex:"));
        bar.add(hexLimitCombo);
        bar.add(prevBlockBtn);
        bar.add(nextBlockBtn);
        bar.add(offsetLabel);
        bar.add(prevHexDiffBtn);
        bar.add(nextHexDiffBtn);
        bar.add(hexStatsLabel);

        hexTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        hexTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        hexTable.setShowGrid(false);
        hexTable.setIntercellSpacing(new Dimension(0, 0));
        hexTable.getTableHeader().setReorderingAllowed(false);

        hexTable.setDefaultRenderer(Object.class, new HexDiffCellRenderer());
        applyHexTableStyle();

        panel.add(bar, BorderLayout.NORTH);
        panel.add(hexScroll, BorderLayout.CENTER);
        return panel;
    }

    private void applyHexTableStyle() {
        Font mono = new Font(Font.MONOSPACED, Font.PLAIN, 12);
        hexTable.setFont(mono);
        FontMetrics fm = hexTable.getFontMetrics(mono);
        hexTable.setRowHeight(fm.getHeight() + 4);

        TableColumnModel cm = hexTable.getColumnModel();
        if (cm.getColumnCount() == 5) {
            int charW = Math.max(7, fm.charWidth('W'));
            cm.getColumn(0).setPreferredWidth(charW * 10 + 12); // Offset
            cm.getColumn(1).setPreferredWidth(charW * 49 + 16); // Left Hex
            cm.getColumn(2).setPreferredWidth(charW * 16 + 16); // Left ASCII
            cm.getColumn(3).setPreferredWidth(charW * 49 + 16); // Right Hex
            cm.getColumn(4).setPreferredWidth(charW * 16 + 16); // Right ASCII
        }
    }

    private void wireEvents() {
        browseLeftBtn.addActionListener(e -> chooseFile(true));
        browseRightBtn.addActionListener(e -> chooseFile(false));
        swapBtn.addActionListener(e -> swapSides());
        compareBtn.addActionListener(e -> runCompare(true));
        exportOverlayBtn.addActionListener(e -> exportOverlayPng());

        viewModeCombo.addActionListener(e -> {
            updateImageControlState();
            imageCanvas.revalidate();
            imageCanvas.repaint();
        });
        blendSlider.addChangeListener(e -> imageCanvas.repaint());
        toleranceSlider.addChangeListener(e -> {
            toleranceValLabel.setText(String.valueOf(toleranceSlider.getValue()));
            if (currentImgDiff != null) {
                toleranceDebounce.restart();
            }
        });
        zoomCombo.addActionListener(e -> {
            imageCanvas.revalidate();
            imageCanvas.repaint();
        });
        prevImgDiffBtn.addActionListener(e -> navigateImageDiff(-1));
        nextImgDiffBtn.addActionListener(e -> navigateImageDiff(1));

        hexLimitCombo.addActionListener(e -> {
            if (leftPath != null || rightPath != null) {
                runCompare(false);
            }
        });
        prevBlockBtn.addActionListener(e -> shiftHexOffset(-selectedHexBytes()));
        nextBlockBtn.addActionListener(e -> shiftHexOffset(selectedHexBytes()));
        prevHexDiffBtn.addActionListener(e -> navigateHexDiff(-1));
        nextHexDiffBtn.addActionListener(e -> navigateHexDiff(1));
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
        currentHexOffset = 0L;
        if (left != null || right != null) {
            runCompare(true);
        }
    }

    private void swapSides() {
        Path tmp = leftPath;
        leftPath = rightPath;
        rightPath = tmp;
        leftPathField.setText(leftPath == null ? "" : leftPath.toString());
        rightPathField.setText(rightPath == null ? "" : rightPath.toString());
        if (leftPath != null || rightPath != null) {
            runCompare(true);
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
            currentHexOffset = 0L;
            if (leftPath != null && rightPath != null) {
                runCompare(true);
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

    private void shiftHexOffset(long delta) {
        long maxLen = currentBinDiff == null ? 0L : Math.max(currentBinDiff.leftSize(), currentBinDiff.rightSize());
        long target = currentHexOffset + delta;
        if (target < 0L) target = 0L;
        if (target >= maxLen && maxLen > 0) {
            int limit = selectedHexBytes();
            target = ((maxLen - 1) / limit) * limit;
        }
        if (target != currentHexOffset) {
            currentHexOffset = target;
            runCompare(false);
        }
    }

    private void runCompare(boolean resetTabSelection) {
        if (leftPath == null && rightPath == null) {
            JOptionPane.showMessageDialog(this, "Pilih minimal satu file untuk diperiksa.");
            return;
        }
        long gen = compareGen.incrementAndGet();
        int maxBytes = selectedHexBytes();
        long offset = currentHexOffset;
        int tolerance = toleranceSlider.getValue();
        setStatus(true, "Memproses perbandingan media/biner...");

        new SwingWorker<CompareResult, Void>() {
            @Override
            protected CompareResult doInBackground() throws Exception {
                BinaryParser.BinaryDiffResult binDiff = binaryParser.compareSlices(leftPath, rightPath, offset, maxBytes);

                ImageParser.DetailedImageDiffResult imgDiff = null;
                BufferedImage singleImg = null;
                String note;

                boolean hasL = leftPath != null && Files.isRegularFile(leftPath);
                boolean hasR = rightPath != null && Files.isRegularFile(rightPath);

                if (hasL && hasR && ImageParser.isSupportedImageExtension(leftPath) && ImageParser.isSupportedImageExtension(rightPath)) {
                    try {
                        imgDiff = imageParser.diffImagesDetailed(leftPath, rightPath, tolerance);
                        double pct = imgDiff.totalPixels() > 0
                            ? (imgDiff.diffPixels() * 100.0) / imgDiff.totalPixels() : 0.0;
                        String dimInfo = String.format(
                            Locale.ROOT,
                            "L:%dx%d R:%dx%d | Diff: %,d/%,d px (%.2f%%) | %d area",
                            imgDiff.leftWidth(), imgDiff.leftHeight(),
                            imgDiff.rightWidth(), imgDiff.rightHeight(),
                            imgDiff.diffPixels(), imgDiff.totalPixels(), pct,
                            imgDiff.diffRegions().size()
                        );
                        note = dimInfo;
                    } catch (Exception ex) {
                        note = "Gagal mendekode gambar (" + ex.getMessage() + "); menampilkan Binary Hex.";
                    }
                } else if (hasL ^ hasR) {
                    Path present = hasL ? leftPath : rightPath;
                    if (ImageParser.isSupportedImageExtension(present)) {
                        try {
                            singleImg = imageParser.readImageOrThrow(present, hasL ? "Left" : "Right");
                            note = String.format(
                                Locale.ROOT,
                                "Pratinjau satu gambar (%s: %dx%d). Pilih pasangan untuk pixel diff.",
                                hasL ? "Left" : "Right", singleImg.getWidth(), singleImg.getHeight()
                            );
                        } catch (Exception ex) {
                            note = "Menampilkan Binary Hex (gambar tidak dapat didekode).";
                        }
                    } else {
                        note = String.format(
                            Locale.ROOT,
                            "Binary Hex satu file | L: %,d B | R: %,d B",
                            binDiff.leftSize(), binDiff.rightSize()
                        );
                    }
                } else {
                    note = String.format(
                        Locale.ROOT,
                        "Binary Hex | L: %,d B | R: %,d B | %,d byte beda pada blok ini%s",
                        binDiff.leftSize(), binDiff.rightSize(), binDiff.diffByteCountInSlice(),
                        binDiff.truncated() ? " (file lebih besar dari batas — gunakan ◀/▶ Blok)" : ""
                    );
                }

                return new CompareResult(binDiff, imgDiff, singleImg, note);
            }

            @Override
            protected void done() {
                if (gen != compareGen.get()) {
                    return;
                }
                try {
                    CompareResult res = get();
                    currentBinDiff = res.binDiff();
                    hexModel.setRows(res.binDiff().rows());
                    activeHexDiffPos = -1;
                    if (hexTable.getRowCount() > 0) {
                        hexTable.scrollRectToVisible(hexTable.getCellRect(0, 0, true));
                    }
                    updateHexControlState();

                    currentImgDiff = res.imageDiff();
                    singlePreviewImage = res.singleImage();
                    activeRegionIndex = (currentImgDiff != null && !currentImgDiff.diffRegions().isEmpty()) ? 0 : -1;
                    updateImageControlState();
                    imageCanvas.revalidate();
                    imageCanvas.repaint();

                    if (resetTabSelection) {
                        tabs.setSelectedIndex((currentImgDiff != null || singlePreviewImage != null) ? 0 : 1);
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

    private void recomputeImageToleranceOnly() {
        ImageParser.DetailedImageDiffResult prev = currentImgDiff;
        if (prev == null) {
            return;
        }
        long gen = compareGen.incrementAndGet();
        int tol = toleranceSlider.getValue();
        new SwingWorker<ImageParser.DetailedImageDiffResult, Void>() {
            @Override
            protected ImageParser.DetailedImageDiffResult doInBackground() {
                return imageParser.diffLoadedImages(prev.leftImage(), prev.rightImage(), tol);
            }

            @Override
            protected void done() {
                if (gen != compareGen.get()) {
                    return;
                }
                try {
                    currentImgDiff = get();
                    activeRegionIndex = currentImgDiff.diffRegions().isEmpty() ? -1 : 0;
                    double pct = currentImgDiff.totalPixels() > 0
                        ? (currentImgDiff.diffPixels() * 100.0) / currentImgDiff.totalPixels() : 0.0;
                    String note = String.format(
                        Locale.ROOT,
                        "Toleransi %d | Diff: %,d/%,d px (%.2f%%) | %d area",
                        tol, currentImgDiff.diffPixels(), currentImgDiff.totalPixels(), pct,
                        currentImgDiff.diffRegions().size()
                    );
                    infoLabel.setText(note);
                    updateImageControlState();
                    imageCanvas.repaint();
                } catch (Exception ignored) {
                }
            }
        }.execute();
    }

    private void exportOverlayPng() {
        if (currentImgDiff == null) {
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Simpan Gambar Diff Overlay (PNG)");
        chooser.setFileFilter(new FileNameExtensionFilter("PNG Image (*.png)", "png"));
        chooser.setSelectedFile(new File(lastDirectory != null ? lastDirectory : new File("."), "image-diff-overlay.png"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File target = chooser.getSelectedFile();
        if (!target.getName().toLowerCase(Locale.ROOT).endsWith(".png")) {
            target = new File(target.getParentFile(), target.getName() + ".png");
        }
        try {
            String mode = (String) viewModeCombo.getSelectedItem();
            BufferedImage outImg = "Diff Mask".equals(mode)
                ? currentImgDiff.diffMaskImage()
                : "Blend".equals(mode)
                    ? imageParser.createBlendedImage(currentImgDiff, blendSlider.getValue() / 100.0f)
                    : currentImgDiff.overlayImage();
            ImageIO.write(outImg, "png", target);
            lastDirectory = target.getParentFile();
            setStatus(false, "Overlay disimpan: " + target.getName());
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Gagal menyimpan PNG: " + ex.getMessage(), "Error Export", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void navigateImageDiff(int delta) {
        if (currentImgDiff == null || currentImgDiff.diffRegions().isEmpty()) {
            return;
        }
        List<Rectangle> regions = currentImgDiff.diffRegions();
        activeRegionIndex = ((activeRegionIndex + delta) % regions.size() + regions.size()) % regions.size();
        updateImageControlState();
        imageCanvas.repaint();
        imageCanvas.scrollToRegion(regions.get(activeRegionIndex));
    }

    private void navigateHexDiff(int delta) {
        if (currentBinDiff == null || currentBinDiff.diffRowIndices().isEmpty()) {
            return;
        }
        List<Integer> diffRows = currentBinDiff.diffRowIndices();
        activeHexDiffPos = ((activeHexDiffPos + delta) % diffRows.size() + diffRows.size()) % diffRows.size();
        int tableRow = diffRows.get(activeHexDiffPos);
        hexTable.setRowSelectionInterval(tableRow, tableRow);
        hexTable.scrollRectToVisible(hexTable.getCellRect(tableRow, 0, true));
        updateHexControlState();
    }

    private void updateImageControlState() {
        boolean hasDiff = currentImgDiff != null;
        String mode = (String) viewModeCombo.getSelectedItem();
        viewModeCombo.setEnabled(hasDiff);
        blendSlider.setEnabled(hasDiff && "Blend".equals(mode));
        toleranceSlider.setEnabled(hasDiff);
        exportOverlayBtn.setEnabled(hasDiff);
        zoomCombo.setEnabled(hasDiff || singlePreviewImage != null);

        int count = hasDiff ? currentImgDiff.diffRegions().size() : 0;
        prevImgDiffBtn.setEnabled(count > 0);
        nextImgDiffBtn.setEnabled(count > 0);
        if (count > 0) {
            imgRegionLabel.setText("Area " + (activeRegionIndex + 1) + "/" + count);
        } else {
            imgRegionLabel.setText(hasDiff ? "Identik" : "0 area");
        }
    }

    private void updateHexControlState() {
        if (currentBinDiff == null) {
            prevBlockBtn.setEnabled(false);
            nextBlockBtn.setEnabled(false);
            prevHexDiffBtn.setEnabled(false);
            nextHexDiffBtn.setEnabled(false);
            offsetLabel.setText("Offset: 0x00000000");
            hexStatsLabel.setText("0 byte beda");
            return;
        }
        long maxSize = Math.max(currentBinDiff.leftSize(), currentBinDiff.rightSize());
        prevBlockBtn.setEnabled(currentHexOffset > 0L);
        nextBlockBtn.setEnabled(currentHexOffset + currentBinDiff.maxBytes() < maxSize);
        offsetLabel.setText(String.format(
            Locale.ROOT,
            "Offset: 0x%08X (%,d / %,d B)",
            currentHexOffset, currentHexOffset, maxSize
        ));

        int diffRowCount = currentBinDiff.diffRowIndices().size();
        prevHexDiffBtn.setEnabled(diffRowCount > 0);
        nextHexDiffBtn.setEnabled(diffRowCount > 0);
        if (diffRowCount > 0) {
            String pos = activeHexDiffPos >= 0 ? ((activeHexDiffPos + 1) + "/" + diffRowCount + " baris | ") : (diffRowCount + " baris | ");
            hexStatsLabel.setText(String.format(Locale.ROOT, "%s%,d byte beda", pos, currentBinDiff.diffByteCountInSlice()));
        } else {
            hexStatsLabel.setText("Identik pada blok ini");
        }
    }

    private boolean isDarkTheme() {
        Color bg = UIManager.getColor("Panel.background");
        if (bg == null) return true;
        double lum = 0.2126 * bg.getRed() + 0.7152 * bg.getGreen() + 0.0722 * bg.getBlue();
        return lum < 128;
    }

    private void setStatus(boolean loading, String msg) {
        if (statusListener != null) {
            statusListener.accept(loading, msg);
        }
    }

    private class ImageCanvas extends JPanel {
        ImageCanvas() {
            setOpaque(true);
        }

        private Dimension baseLogicalSize() {
            if (currentImgDiff != null) {
                if ("Side-by-Side".equals(viewModeCombo.getSelectedItem())) {
                    return new Dimension(
                        currentImgDiff.leftWidth() + SIDE_BY_SIDE_GAP + currentImgDiff.rightWidth(),
                        Math.max(currentImgDiff.leftHeight(), currentImgDiff.rightHeight())
                    );
                }
                return new Dimension(currentImgDiff.width(), currentImgDiff.height());
            }
            if (singlePreviewImage != null) {
                return new Dimension(singlePreviewImage.getWidth(), singlePreviewImage.getHeight());
            }
            return new Dimension(400, 260);
        }

        private double resolveScale(Dimension base) {
            String z = (String) zoomCombo.getSelectedItem();
            if ("50%".equals(z)) return 0.5;
            if ("100%".equals(z)) return 1.0;
            if ("200%".equals(z)) return 2.0;
            if ("400%".equals(z)) return 4.0;
            Dimension vp = imageScroll.getViewport().getExtentSize();
            if (vp.width <= 20 || vp.height <= 20 || base.width <= 0 || base.height <= 0) {
                return 1.0;
            }
            double sx = (vp.width - 20.0) / base.width;
            double sy = (vp.height - 20.0) / base.height;
            return Math.max(0.05, Math.min(8.0, Math.min(sx, sy)));
        }

        @Override
        public Dimension getPreferredSize() {
            Dimension base = baseLogicalSize();
            double scale = resolveScale(base);
            return new Dimension(
                Math.max(100, (int) Math.round(base.width * scale) + 16),
                Math.max(100, (int) Math.round(base.height * scale) + 16)
            );
        }

        void scrollToRegion(Rectangle r) {
            if (r == null || currentImgDiff == null) {
                return;
            }
            Dimension base = baseLogicalSize();
            double scale = resolveScale(base);
            int pad = 24;
            Rectangle scaled = new Rectangle(
                Math.max(0, (int) Math.round(r.x * scale) - pad),
                Math.max(0, (int) Math.round(r.y * scale) - pad),
                (int) Math.round(r.width * scale) + pad * 2,
                (int) Math.round(r.height * scale) + pad * 2
            );
            scrollRectToVisible(scaled);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                boolean dark = isDarkTheme();
                g2.setColor(dark ? new Color(30, 32, 38) : new Color(238, 241, 245));
                g2.fillRect(0, 0, getWidth(), getHeight());

                if (currentImgDiff == null && singlePreviewImage == null) {
                    g2.setColor(dark ? new Color(165, 172, 185) : new Color(90, 96, 108));
                    String msg = "Pilih dua gambar untuk Image Diff, atau buka tab Binary Hex.";
                    FontMetrics fm = g2.getFontMetrics();
                    g2.drawString(msg, (getWidth() - fm.stringWidth(msg)) / 2, getHeight() / 2);
                    return;
                }

                Dimension base = baseLogicalSize();
                double scale = resolveScale(base);
                int ox = 8;
                int oy = 8;

                g2.setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION,
                    scale >= 2.0 ? RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR : RenderingHints.VALUE_INTERPOLATION_BILINEAR
                );

                if (currentImgDiff == null) {
                    int dw = (int) Math.round(singlePreviewImage.getWidth() * scale);
                    int dh = (int) Math.round(singlePreviewImage.getHeight() * scale);
                    paintCheckerboard(g2, ox, oy, dw, dh, dark);
                    g2.drawImage(singlePreviewImage, ox, oy, dw, dh, null);
                    return;
                }

                String mode = (String) viewModeCombo.getSelectedItem();
                if ("Side-by-Side".equals(mode)) {
                    int lw = (int) Math.round(currentImgDiff.leftWidth() * scale);
                    int lh = (int) Math.round(currentImgDiff.leftHeight() * scale);
                    int rw = (int) Math.round(currentImgDiff.rightWidth() * scale);
                    int rh = (int) Math.round(currentImgDiff.rightHeight() * scale);
                    int gap = (int) Math.round(SIDE_BY_SIDE_GAP * scale);

                    paintCheckerboard(g2, ox, oy, lw, lh, dark);
                    g2.drawImage(currentImgDiff.leftImage(), ox, oy, lw, lh, null);

                    int rx = ox + lw + gap;
                    paintCheckerboard(g2, rx, oy, rw, rh, dark);
                    g2.drawImage(currentImgDiff.rightImage(), rx, oy, rw, rh, null);

                    if (activeRegionIndex >= 0 && activeRegionIndex < currentImgDiff.diffRegions().size()) {
                        Rectangle r = currentImgDiff.diffRegions().get(activeRegionIndex);
                        drawRegionBox(g2, ox, oy, r, scale);
                        drawRegionBox(g2, rx, oy, r, scale);
                    }
                } else {
                    int dw = (int) Math.round(currentImgDiff.width() * scale);
                    int dh = (int) Math.round(currentImgDiff.height() * scale);
                    paintCheckerboard(g2, ox, oy, dw, dh, dark);

                    if ("Diff Mask".equals(mode)) {
                        g2.drawImage(currentImgDiff.diffMaskImage(), ox, oy, dw, dh, null);
                    } else if ("Blend".equals(mode)) {
                        float ratio = blendSlider.getValue() / 100.0f;
                        int lw = (int) Math.round(currentImgDiff.leftWidth() * scale);
                        int lh = (int) Math.round(currentImgDiff.leftHeight() * scale);
                        int rw = (int) Math.round(currentImgDiff.rightWidth() * scale);
                        int rh = (int) Math.round(currentImgDiff.rightHeight() * scale);
                        g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 1.0f - ratio));
                        g2.drawImage(currentImgDiff.leftImage(), ox, oy, lw, lh, null);
                        g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, ratio));
                        g2.drawImage(currentImgDiff.rightImage(), ox, oy, rw, rh, null);
                        g2.setComposite(AlphaComposite.SrcOver);
                    } else {
                        g2.drawImage(currentImgDiff.overlayImage(), ox, oy, dw, dh, null);
                    }

                    if (activeRegionIndex >= 0 && activeRegionIndex < currentImgDiff.diffRegions().size()) {
                        Rectangle r = currentImgDiff.diffRegions().get(activeRegionIndex);
                        drawRegionBox(g2, ox, oy, r, scale);
                    }
                }
            } finally {
                g2.dispose();
            }
        }

        private void paintCheckerboard(Graphics2D g2, int x, int y, int w, int h, boolean dark) {
            Color c1 = dark ? new Color(46, 50, 58) : new Color(220, 224, 230);
            Color c2 = dark ? new Color(36, 39, 46) : new Color(245, 247, 250);
            int cell = 10;
            g2.setClip(x, y, w, h);
            for (int py = y; py < y + h; py += cell) {
                for (int px = x; px < x + w; px += cell) {
                    boolean even = (((px - x) / cell) + ((py - y) / cell)) % 2 == 0;
                    g2.setColor(even ? c1 : c2);
                    g2.fillRect(px, py, cell, cell);
                }
            }
            g2.setClip(null);
        }

        private void drawRegionBox(Graphics2D g2, int ox, int oy, Rectangle r, double scale) {
            int x = ox + (int) Math.round(r.x * scale) - 2;
            int y = oy + (int) Math.round(r.y * scale) - 2;
            int w = Math.max(8, (int) Math.round(r.width * scale) + 4);
            int h = Math.max(8, (int) Math.round(r.height * scale) + 4);
            g2.setColor(new Color(0, 0, 0, 170));
            g2.setStroke(new BasicStroke(4f));
            g2.drawRect(x, y, w, h);
            g2.setColor(new Color(255, 224, 60));
            g2.setStroke(new BasicStroke(2f));
            g2.drawRect(x, y, w, h);
        }
    }

    private static class BinaryDiffTableModel extends AbstractTableModel {
        private static final String[] COLS = {"Offset", "Left Hex", "Left ASCII", "Right Hex", "Right ASCII"};
        private List<BinaryParser.HexDiffRow> rows = List.of();

        void setRows(List<BinaryParser.HexDiffRow> rows) {
            this.rows = rows == null ? List.of() : rows;
            fireTableDataChanged();
        }

        BinaryParser.HexDiffRow getRow(int idx) {
            return rows.get(idx);
        }

        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return COLS.length; }
        @Override public String getColumnName(int col) { return COLS[col]; }
        @Override public Object getValueAt(int row, int col) { return rows.get(row); }
    }

    private class HexDiffCellRenderer extends Component implements TableCellRenderer {
        private BinaryParser.HexDiffRow row;
        private int column;
        private boolean selected;
        private Font cellFont;

        HexDiffCellRenderer() {
            cellFont = new Font(Font.MONOSPACED, Font.PLAIN, 12);
        }

        @Override
        public Component getTableCellRendererComponent(
            JTable table, Object value, boolean isSelected, boolean hasFocus, int rowIdx, int colIdx
        ) {
            this.row = (BinaryParser.HexDiffRow) value;
            this.column = colIdx;
            this.selected = isSelected;
            this.cellFont = table.getFont();
            return this;
        }

        @Override
        public void paint(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                boolean dark = isDarkTheme();
                Color baseBg = selected
                    ? (dark ? new Color(56, 78, 114) : new Color(204, 224, 255))
                    : (dark ? new Color(32, 35, 42) : Color.WHITE);
                Color baseFg = dark ? new Color(224, 228, 235) : new Color(30, 34, 42);
                Color mutedFg = dark ? new Color(135, 145, 160) : new Color(110, 118, 130);
                Color changedBg = dark ? new Color(68, 92, 165, 200) : new Color(190, 220, 255, 220);
                Color removedBg = dark ? new Color(155, 58, 72, 205) : new Color(255, 205, 210, 230);
                Color insertedBg = dark ? new Color(46, 130, 82, 200) : new Color(195, 240, 210, 230);

                g2.setColor(baseBg);
                g2.fillRect(0, 0, getWidth(), getHeight());

                if (row == null) return;

                g2.setFont(cellFont);
                FontMetrics fm = g2.getFontMetrics();
                int baseline = ((getHeight() - fm.getHeight()) / 2) + fm.getAscent();
                int charW = Math.max(7, fm.charWidth('W'));
                int padX = 6;

                if (column == 0) {
                    g2.setColor(row.hasDiff() ? (dark ? new Color(120, 180, 255) : new Color(18, 90, 190)) : mutedFg);
                    g2.drawString(BinaryParser.formatOffset(row.offset()), padX, baseline);
                    drawDivider(g2, dark);
                    return;
                }

                boolean isLeft = (column == 1 || column == 2);
                boolean isHex = (column == 1 || column == 3);
                byte[] bytes = isLeft ? row.leftBytes() : row.rightBytes();
                byte[] other = isLeft ? row.rightBytes() : row.leftBytes();
                boolean[] mask = row.diffMask();

                for (int i = 0; i < BinaryParser.BYTES_PER_ROW; i++) {
                    boolean hasHere = i < bytes.length;
                    boolean hasOther = i < other.length;
                    if (!hasHere && !hasOther) break;

                    int x = padX + (isHex ? (i * 3 * charW + (i >= 8 ? charW : 0)) : (i * charW));
                    int w = isHex ? (2 * charW + 2) : charW;

                    if (mask[i]) {
                        Color hl = (!hasOther && hasHere)
                            ? (isLeft ? removedBg : insertedBg)
                            : (!hasHere ? (isLeft ? removedBg : insertedBg) : changedBg);
                        g2.setColor(hl);
                        g2.fillRect(x - 1, 1, w, getHeight() - 2);
                    }

                    if (hasHere) {
                        g2.setColor(baseFg);
                        if (isHex) {
                            g2.drawString(String.format(Locale.ROOT, "%02X", bytes[i] & 0xFF), x, baseline);
                        } else {
                            int v = bytes[i] & 0xFF;
                            g2.drawString(String.valueOf((v >= 32 && v < 127) ? (char) v : '.'), x, baseline);
                        }
                    }
                }
                if (column == 2) {
                    drawDivider(g2, dark);
                }
            } finally {
                g2.dispose();
            }
        }

        private void drawDivider(Graphics2D g2, boolean dark) {
            g2.setColor(dark ? new Color(68, 74, 86) : new Color(210, 214, 222));
            g2.drawLine(getWidth() - 1, 0, getWidth() - 1, getHeight());
        }
    }

    private record CompareResult(
        BinaryParser.BinaryDiffResult binDiff,
        ImageParser.DetailedImageDiffResult imageDiff,
        BufferedImage singleImage,
        String note
    ) {}
}