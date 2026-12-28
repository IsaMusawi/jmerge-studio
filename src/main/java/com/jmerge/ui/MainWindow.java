package com.jmerge.ui;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.jmerge.core.FolderSyncEngine;
import com.jmerge.integrations.DatabaseManager;
import com.jmerge.integrations.ScmClient;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class MainWindow extends JFrame {
    private final DatabaseManager db;
    private final JTabbedPane tabs = new JTabbedPane();
    private final JPanel loadingOverlay = new JPanel(new FlowLayout(FlowLayout.CENTER, 12, 6));
    private final JProgressBar statusProgress = new JProgressBar();
    private final JLabel statusLabel = new JLabel("Siap");
    private final JLabel statusDot = new JLabel("●");
    private final JPanel statusBar = new JPanel();

    private final FolderCompareView folderView = new FolderCompareView();
    private final DiffEditorView twoWayView = new DiffEditorView(false, true);
    private final DiffEditorView threeWayView = new DiffEditorView(true, false);
    private final MediaCompareView mediaView = new MediaCompareView();
    private final List<FolderCompareView> managedFolderViews = new ArrayList<>();

    private Path appRoot = Path.of("").toAbsolutePath();

    public MainWindow(DatabaseManager db) {
        super("JMerge Studio");
        this.db = db;
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(1280, 820);
        setLocationRelativeTo(null);

        folderView.setStatusListener(this::setLoading);
        folderView.setOnOpenFileDiff(this::openClosableFileTab);
        managedFolderViews.add(folderView);
        twoWayView.setStatusListener(this::setLoading);
        threeWayView.setStatusListener(this::setLoading);
        mediaView.setStatusListener(this::setLoading);

        RibbonBar ribbon = new RibbonBar(
            e -> {
                tabs.setSelectedComponent(folderView);
                folderView.promptOpenSourceAndTarget();
            },
            e -> {
                tabs.setSelectedComponent(twoWayView);
                twoWayView.promptOpenAll();
            },
            e -> {
                tabs.setSelectedComponent(threeWayView);
                threeWayView.promptOpenAll();
            },
            e -> {
                tabs.setSelectedComponent(mediaView);
                mediaView.promptOpenFiles();
            },
            e -> openScmFromRibbon(),
            e -> toggleTheme(),
            e -> loadingOverlay.setVisible(true)
        );
        add(ribbon, BorderLayout.NORTH);

        // Modern Tab Styling (FlatLaf)
        tabs.putClientProperty(FlatClientProperties.TABBED_PANE_TAB_TYPE, FlatClientProperties.TABBED_PANE_TAB_TYPE_UNDERLINED);
        tabs.putClientProperty(FlatClientProperties.TABBED_PANE_SHOW_TAB_SEPARATORS, false);
        tabs.putClientProperty(FlatClientProperties.TABBED_PANE_TAB_HEIGHT, 36);
        tabs.putClientProperty(FlatClientProperties.TABBED_PANE_TAB_INSETS, new Insets(4, 14, 4, 14));
        tabs.setFont(tabs.getFont().deriveFont(Font.PLAIN, 12.5f));

        // Loading Overlay
        loadingOverlay.setBackground(new Color(30, 41, 59, 230));
        JLabel overlayText = new JLabel("Memuat sesi...");
        overlayText.setForeground(Color.WHITE);
        JButton dismissBtn = new JButton("Sembunyikan");
        dismissBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 6; margin: 2,10,2,10;");
        dismissBtn.addActionListener(e -> loadingOverlay.setVisible(false));
        loadingOverlay.add(overlayText);
        loadingOverlay.add(dismissBtn);
        loadingOverlay.setVisible(false);

        JPanel centerWrap = new JPanel(new BorderLayout());
        centerWrap.add(tabs, BorderLayout.CENTER);
        centerWrap.add(loadingOverlay, BorderLayout.SOUTH);
        add(centerWrap, BorderLayout.CENTER);

        // Modern Status Bar
        statusBar.setLayout(new BoxLayout(statusBar, BoxLayout.X_AXIS));
        statusDot.setForeground(new Color(34, 197, 94));
        statusDot.setFont(statusDot.getFont().deriveFont(10f));
        statusLabel.setFont(statusLabel.getFont().deriveFont(Font.PLAIN, 12f));
        statusProgress.setIndeterminate(false);
        statusProgress.setPreferredSize(new Dimension(140, 8));
        statusProgress.setMaximumSize(new Dimension(140, 8));

        JButton showBtn = new JButton("Tampilkan Progress");
        showBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        showBtn.setFocusable(false);
        showBtn.setFont(showBtn.getFont().deriveFont(Font.PLAIN, 11.5f));
        showBtn.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_BORDERLESS);
        showBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 6; margin: 2,8,2,8;");
        showBtn.addActionListener(e -> loadingOverlay.setVisible(true));

        statusBar.add(Box.createHorizontalStrut(8));
        statusBar.add(statusDot);
        statusBar.add(Box.createHorizontalStrut(6));
        statusBar.add(statusLabel);
        statusBar.add(Box.createHorizontalGlue());
        statusBar.add(statusProgress);
        statusBar.add(Box.createHorizontalStrut(8));
        statusBar.add(showBtn);
        statusBar.add(Box.createHorizontalStrut(6));
        add(statusBar, BorderLayout.SOUTH);

        addLockedTab("Folder", TabIcon.FOLDER, folderView);
        addLockedTab("Two-Way", TabIcon.TWO_WAY, twoWayView);
        addLockedTab("Three-Way", TabIcon.THREE_WAY, threeWayView);
        addLockedTab("Media", TabIcon.MEDIA, mediaView);

        JPanel queuePlaceholder = new JPanel(new BorderLayout());
        queuePlaceholder.add(
            new JLabel("Antrean perbandingan (QueueDialog) belum diaktifkan.", JLabel.CENTER),
            BorderLayout.CENTER
        );
        addLockedTab("Queue", TabIcon.QUEUE, queuePlaceholder);

        applyWindowTheme();

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                for (FolderCompareView fv : managedFolderViews) {
                    fv.disposeTempClones();
                }
            }
        });
    }

    private void applyWindowTheme() {
        boolean dark = LinkingCanvas.isDarkTheme();
        Color border = dark ? new Color(46, 52, 62) : new Color(226, 232, 240);
        Color statusBg = dark ? new Color(22, 27, 34) : new Color(248, 250, 252);

        statusBar.setBackground(statusBg);
        statusBar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, border),
            BorderFactory.createEmptyBorder(4, 4, 4, 4)
        ));
    }

    public void setAppRoot(Path appRoot) {
        if (appRoot != null) {
            this.appRoot = appRoot;
            for (FolderCompareView fv : managedFolderViews) {
                fv.setAppRoot(appRoot);
            }
        }
    }

    private void openScmFromRibbon() {
        tabs.setSelectedComponent(folderView);
        folderView.openScmDialog();
    }

    private FolderCompareView createManagedFolderTab(String title) {
        FolderCompareView fv = new FolderCompareView();
        fv.setAppRoot(appRoot);
        fv.setStatusListener(this::setLoading);
        fv.setOnOpenFileDiff(this::openClosableFileTab);
        managedFolderViews.add(fv);
        addLockedTab(title, TabIcon.FOLDER, fv);
        tabs.setSelectedComponent(fv);
        return fv;
    }

    private void addLockedTab(String title, TabIcon iconType, JPanel panel) {
        tabs.addTab(title, new SimpleTabIcon(iconType), panel);
    }

    private void addClosableTab(String title, JPanel panel) {
        tabs.addTab(title, panel);
        int idx = tabs.indexOfComponent(panel);

        JPanel tabHeader = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        tabHeader.setOpaque(false);
        JLabel label = new JLabel(title);
        JButton closeBtn = new JButton("×");
        closeBtn.setMargin(new Insets(0, 4, 0, 4));
        closeBtn.setBorderPainted(false);
        closeBtn.setContentAreaFilled(false);
        closeBtn.setFocusable(false);
        closeBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        closeBtn.setToolTipText("Tutup tab");
        closeBtn.addActionListener(e -> {
            int currentIdx = tabs.indexOfComponent(panel);
            if (currentIdx >= 0) {
                tabs.removeTabAt(currentIdx);
            }
        });
        tabHeader.add(label);
        tabHeader.add(closeBtn);
        tabs.setTabComponentAt(idx, tabHeader);
        tabs.setSelectedComponent(panel);
    }

    public void openClosableFileTab(String title, Path left, Path right, boolean mediaMode) {
        if (mediaMode) {
            MediaCompareView mv = new MediaCompareView();
            mv.setStatusListener(this::setLoading);
            mv.loadFiles(left, right);
            addClosableTab(title, mv);
        } else {
            DiffEditorView dv = new DiffEditorView(false, true);
            dv.setStatusListener(this::setLoading);
            dv.loadFiles(left, null, right);
            addClosableTab(title, dv);
        }
    }

    public void setLoading(boolean visible, String message) {
        Runnable task = () -> {
            statusLabel.setText(message == null ? (visible ? "Memproses..." : "Siap") : message);
            statusDot.setForeground(visible ? new Color(59, 130, 246) : new Color(34, 197, 94));
            statusProgress.setIndeterminate(visible);
            loadingOverlay.setVisible(visible);
        };
        if (SwingUtilities.isEventDispatchThread()) {
            task.run();
        } else {
            SwingUtilities.invokeLater(task);
        }
    }

    private void toggleTheme() {
        String current = db.getSetting("theme", "dark");
        String next = "dark".equalsIgnoreCase(current) ? "light" : "dark";
        db.setSetting("theme", next);
        try {
            UIManager.setLookAndFeel("light".equals(next) ? new FlatLightLaf() : new FlatDarkLaf());
            SwingUtilities.updateComponentTreeUI(this);
            applyWindowTheme();
        } catch (Exception ignored) {
        }
    }

    private void rejectUnsupportedGitSlot(String slotName) {
        JOptionPane.showMessageDialog(
            this,
            "URL Git remote hanya didukung sebagai Source / Left (read-only), bukan pada slot " + slotName + ".",
            "Argumen Git Tidak Didukung",
            JOptionPane.WARNING_MESSAGE
        );
    }

    public void dispatchCliSession(
        List<String> diffPaths,
        List<String> mergePaths,
        String mergeOutput,
        List<String> folderPaths,
        String queuePath,
        String openOrPairPath,
        List<String> positional
    ) {
        if (folderPaths != null && folderPaths.size() == 2) {
            if (ScmClient.isGitRemoteUrl(folderPaths.get(1))) {
                rejectUnsupportedGitSlot("Target");
                return;
            }
            createManagedFolderTab("Folder CLI").loadPaths(folderPaths.get(0), folderPaths.get(1));
        } else if (mergePaths != null && mergePaths.size() == 3) {
            if (ScmClient.isGitRemoteUrl(mergePaths.get(1))) {
                rejectUnsupportedGitSlot("Base");
                return;
            }
            if (ScmClient.isGitRemoteUrl(mergePaths.get(2))) {
                rejectUnsupportedGitSlot("Right");
                return;
            }
            if (ScmClient.isGitRemoteUrl(mergePaths.get(0))) {
                createManagedFolderTab("Git CLI").loadPaths(mergePaths.get(0), mergePaths.get(2));
                return;
            }
            DiffEditorView dv = new DiffEditorView(true, false);
            dv.setStatusListener(this::setLoading);
            if (mergeOutput != null && !mergeOutput.isBlank()) {
                dv.setMergeOutputPath(Path.of(mergeOutput));
            }
            addLockedTab("Merge CLI", TabIcon.THREE_WAY, dv);
            tabs.setSelectedComponent(dv);
            dv.loadFiles(Path.of(mergePaths.get(0)), Path.of(mergePaths.get(1)), Path.of(mergePaths.get(2)));
        } else if (diffPaths != null && diffPaths.size() == 2) {
            if (ScmClient.isGitRemoteUrl(diffPaths.get(1))) {
                rejectUnsupportedGitSlot("Right");
                return;
            }
            if (ScmClient.isGitRemoteUrl(diffPaths.get(0))) {
                createManagedFolderTab("Git CLI").loadPaths(diffPaths.get(0), diffPaths.get(1));
                return;
            }
            DiffEditorView dv = new DiffEditorView(false, true);
            dv.setStatusListener(this::setLoading);
            addLockedTab("Diff CLI", TabIcon.TWO_WAY, dv);
            tabs.setSelectedComponent(dv);
            dv.loadFiles(Path.of(diffPaths.get(0)), null, Path.of(diffPaths.get(1)));
        } else if (positional != null && positional.size() == 3) {
            if (ScmClient.isGitRemoteUrl(positional.get(1))) {
                rejectUnsupportedGitSlot("Base");
                return;
            }
            if (ScmClient.isGitRemoteUrl(positional.get(2))) {
                rejectUnsupportedGitSlot("Right");
                return;
            }
            if (ScmClient.isGitRemoteUrl(positional.get(0))) {
                createManagedFolderTab("Git CLI").loadPaths(positional.get(0), positional.get(2));
                return;
            }
            DiffEditorView dv = new DiffEditorView(true, false);
            dv.setStatusListener(this::setLoading);
            if (mergeOutput != null && !mergeOutput.isBlank()) {
                dv.setMergeOutputPath(Path.of(mergeOutput));
            }
            addLockedTab("Merge CLI", TabIcon.THREE_WAY, dv);
            tabs.setSelectedComponent(dv);
            dv.loadFiles(Path.of(positional.get(0)), Path.of(positional.get(1)), Path.of(positional.get(2)));
        } else if (positional != null && positional.size() == 2) {
            if (ScmClient.isGitRemoteUrl(positional.get(1))) {
                rejectUnsupportedGitSlot("Right");
                return;
            }
            if (ScmClient.isGitRemoteUrl(positional.get(0))) {
                createManagedFolderTab("Git CLI").loadPaths(positional.get(0), positional.get(1));
                return;
            }
            Path p0 = Path.of(positional.get(0));
            Path p1 = Path.of(positional.get(1));
            boolean dirOrArchive0 = Files.isDirectory(p0) || FolderSyncEngine.isArchive(p0);
            boolean dirOrArchive1 = Files.isDirectory(p1) || FolderSyncEngine.isArchive(p1);
            if (dirOrArchive0 && dirOrArchive1) {
                createManagedFolderTab("Folder CLI").loadPaths(positional.get(0), positional.get(1));
            } else {
                DiffEditorView dv = new DiffEditorView(false, true);
                dv.setStatusListener(this::setLoading);
                addLockedTab("Diff CLI", TabIcon.TWO_WAY, dv);
                tabs.setSelectedComponent(dv);
                dv.loadFiles(p0, null, p1);
            }
        }
    }

    private enum TabIcon { FOLDER, TWO_WAY, THREE_WAY, MEDIA, QUEUE }

    private static class SimpleTabIcon implements Icon {
        private final TabIcon type;
        SimpleTabIcon(TabIcon type) { this.type = type; }

        @Override public int getIconWidth() { return 14; }
        @Override public int getIconHeight() { return 14; }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            boolean dark = LinkingCanvas.isDarkTheme();
            g2.setColor(dark ? new Color(148, 163, 184) : new Color(100, 116, 139));
            g2.setStroke(new BasicStroke(1.3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));

            switch (type) {
                case FOLDER -> g2.draw(new RoundRectangle2D.Float(x + 1f, y + 3f, 12f, 9f, 2f, 2f));
                case TWO_WAY -> {
                    g2.draw(new Rectangle2D.Float(x + 1f, y + 2f, 5f, 10f));
                    g2.draw(new Rectangle2D.Float(x + 8f, y + 2f, 5f, 10f));
                }
                case THREE_WAY -> {
                    g2.draw(new Rectangle2D.Float(x + 1f, y + 2f, 3f, 10f));
                    g2.draw(new Rectangle2D.Float(x + 5.5f, y + 2f, 3f, 10f));
                    g2.draw(new Rectangle2D.Float(x + 10f, y + 2f, 3f, 10f));
                }
                case MEDIA -> {
                    g2.draw(new RoundRectangle2D.Float(x + 1f, y + 2f, 12f, 10f, 2f, 2f));
                    g2.fill(new Ellipse2D.Float(x + 3f, y + 4f, 2f, 2f));
                }
                case QUEUE -> {
                    g2.draw(new Line2D.Float(x + 2f, y + 3.5f, x + 12f, y + 3.5f));
                    g2.draw(new Line2D.Float(x + 2f, y + 7f, x + 12f, y + 7f));
                    g2.draw(new Line2D.Float(x + 2f, y + 10.5f, x + 9f, y + 10.5f));
                }
            }
            g2.dispose();
        }
    }
}