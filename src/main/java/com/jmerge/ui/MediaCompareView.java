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
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.function.BiConsumer;

public class MediaCompareView extends JPanel {
    private final JTextField leftPathField = new JTextField();
    private final JTextField rightPathField = new JTextField();
    private final JButton browseLeftBtn = new JButton("Browse...");
    private final JButton browseRightBtn = new JButton("Browse...");
    private final JButton compareBtn = new JButton("Bandingkan");
    private final JComboBox<String> hexLimitCombo = new JComboBox<>(new String[]{"16 KB", "64 KB", "256 KB", "1 MB"});
    private final JLabel infoLabel = new JLabel("Pilih dua file gambar atau biner untuk dibandingkan.");

    private final JTabbedPane tabs = new JTabbedPane();
    private final JLabel imageOverlayLabel = new JLabel("Image Diff Overlay", JLabel.CENTER);
    private final JTextArea hexLeft = new JTextArea();
    private final JTextArea hexRight = new JTextArea();

    private final ImageParser imageParser = new ImageParser();
    private final BinaryParser binaryParser = new BinaryParser();

    private Path leftPath;
    private Path rightPath;
    private File lastDirectory;
    private BiConsumer<Boolean, String> statusListener;

    public MediaCompareView() {
        super(new BorderLayout());

        JPanel north = new JPanel(new BorderLayout(0, 2));
        north.add(buildPathPanel(), BorderLayout.NORTH);
        JPanel actionBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 3));
        actionBar.add(compareBtn);
        actionBar.add(new JLabel("Batas Hex:"));
        hexLimitCombo.setSelectedItem("64 KB");
        actionBar.add(hexLimitCombo);
        actionBar.add(infoLabel);
        north.add(actionBar, BorderLayout.SOUTH);

        tabs.addTab("Image Diff", new JScrollPane(imageOverlayLabel));

        hexLeft.setEditable(false);
        hexRight.setEditable(false);
        Font mono = new Font(Font.MONOSPACED, Font.PLAIN, 12);
        hexLeft.setFont(mono);
        hexRight.setFont(mono);

        JSplitPane hexSplit = new JSplitPane(
            JSplitPane.HORIZONTAL_SPLIT,
            new JScrollPane(hexLeft),
            new JScrollPane(hexRight)
        );
        hexSplit.setResizeWeight(0.5);
        tabs.addTab("Binary Hex", hexSplit);

        add(north, BorderLayout.NORTH);
        add(tabs, BorderLayout.CENTER);

        browseLeftBtn.addActionListener(e -> chooseFile(true));
        browseRightBtn.addActionListener(e -> chooseFile(false));
        compareBtn.addActionListener(e -> runCompare());
    }

    private JPanel buildPathPanel() {
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 6, 2, 6);
        c.fill = GridBagConstraints.HORIZONTAL;

        c.gridx = 0;
        c.gridy = 0;
        c.weightx = 0;
        p.add(new JLabel("Left File:"), c);

        c.gridx = 1;
        c.weightx = 1.0;
        leftPathField.setEditable(false);
        p.add(leftPathField, c);

        c.gridx = 2;
        c.weightx = 0;
        p.add(browseLeftBtn, c);

        c.gridx = 0;
        c.gridy = 1;
        c.weightx = 0;
        p.add(new JLabel("Right File:"), c);

        c.gridx = 1;
        c.weightx = 1.0;
        rightPathField.setEditable(false);
        p.add(rightPathField, c);

        c.gridx = 2;
        c.weightx = 0;
        p.add(browseRightBtn, c);

        return p;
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

    private void runCompare() {
        if (leftPath == null && rightPath == null) {
            JOptionPane.showMessageDialog(this, "Pilih minimal satu file untuk diperiksa.");
            return;
        }
        int maxBytes = selectedHexBytes();
        setStatus(true, "Memproses perbandingan media/biner...");

        new SwingWorker<CompareResult, Void>() {
            @Override
            protected CompareResult doInBackground() throws Exception {
                String hexL = (leftPath != null && Files.isRegularFile(leftPath))
                    ? binaryParser.toHexDump(leftPath, maxBytes) : "";
                String hexR = (rightPath != null && Files.isRegularFile(rightPath))
                    ? binaryParser.toHexDump(rightPath, maxBytes) : "";

                ImageParser.ImageDiffResult imgDiff = null;
                String note;
                boolean canImageDiff = leftPath != null && rightPath != null
                    && Files.isRegularFile(leftPath) && Files.isRegularFile(rightPath)
                    && isImageFile(leftPath) && isImageFile(rightPath);

                if (canImageDiff) {
                    boolean validL = ImageIO.read(leftPath.toFile()) != null;
                    boolean validR = ImageIO.read(rightPath.toFile()) != null;
                    if (validL && validR) {
                        imgDiff = imageParser.diffImages(leftPath, rightPath);
                        double pct = imgDiff.totalPixels() > 0
                            ? (imgDiff.diffPixels() * 100.0) / imgDiff.totalPixels() : 0.0;
                        note = String.format(Locale.ROOT, "Perbedaan piksel: %,d / %,d (%.2f%%)",
                            imgDiff.diffPixels(), imgDiff.totalPixels(), pct);
                    } else {
                        note = "Salah satu file gagal didekode oleh ImageIO; menampilkan Hex Dump.";
                    }
                } else {
                    note = "Menampilkan Hex Dump (batas " + (maxBytes / 1024) + " KB per file).";
                }
                return new CompareResult(hexL, hexR, imgDiff, note);
            }

            @Override
            protected void done() {
                try {
                    CompareResult res = get();
                    hexLeft.setText(res.hexLeft());
                    hexRight.setText(res.hexRight());
                    hexLeft.setCaretPosition(0);
                    hexRight.setCaretPosition(0);

                    if (res.imageDiff() != null) {
                        imageOverlayLabel.setText(null);
                        imageOverlayLabel.setIcon(new ImageIcon(res.imageDiff().overlay()));
                        tabs.setSelectedIndex(0);
                    } else {
                        imageOverlayLabel.setIcon(null);
                        imageOverlayLabel.setText(res.note());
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
        String hexLeft,
        String hexRight,
        ImageParser.ImageDiffResult imageDiff,
        String note
    ) {}
}