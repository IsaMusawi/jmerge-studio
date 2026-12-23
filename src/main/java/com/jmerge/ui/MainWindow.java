package com.jmerge.ui;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.jmerge.core.FolderSyncEngine;
import com.jmerge.integrations.DatabaseManager;
import com.jmerge.integrations.ScmClient;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Insets;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class MainWindow extends JFrame {
    private final DatabaseManager db;
    private final JTabbedPane tabs = new JTabbedPane();
    private final JPanel loadingOverlay = new JPanel(new FlowLayout(FlowLayout.CENTER));
    private final JProgressBar statusProgress = new JProgressBar();
    private final JLabel statusLabel = new JLabel("Siap");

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

        loadingOverlay.setBackground(new Color(0, 0, 0, 120));
        JButton dismissBtn = new JButton("Sembunyikan");
        dismissBtn.addActionListener(e -> loadingOverlay.setVisible(false));
        loadingOverlay.add(new JLabel("Memuat sesi..."));
        loadingOverlay.add(dismissBtn);
        loadingOverlay.setVisible(false);

        JPanel centerWrap = new JPanel(new BorderLayout());
        centerWrap.add(tabs, BorderLayout.CENTER);
        centerWrap.add(loadingOverlay, BorderLayout.SOUTH);
        add(centerWrap, BorderLayout.CENTER);

        JPanel statusBar = new JPanel(new FlowLayout(FlowLayout.LEFT));
        statusBar.setBorder(BorderFactory.createEtchedBorder());
        statusProgress.setIndeterminate(false);
        JButton showBtn = new JButton("Tampilkan");
        showBtn.addActionListener(e -> loadingOverlay.setVisible(true));
        statusBar.add(statusLabel);
        statusBar.add(statusProgress);
        statusBar.add(showBtn);
        add(statusBar, BorderLayout.SOUTH);

        addLockedTab("Folder", folderView);
        addLockedTab("Two-Way", twoWayView);
        addLockedTab("Three-Way", threeWayView);
        addLockedTab("Media", mediaView);

        JPanel queuePlaceholder = new JPanel(new BorderLayout());
        queuePlaceholder.add(
            new JLabel("Antrean perbandingan (QueueDialog) belum diaktifkan.", JLabel.CENTER),
            BorderLayout.CENTER
        );
        addLockedTab("Queue", queuePlaceholder);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                for (FolderCompareView fv : managedFolderViews) {
                    fv.disposeTempClones();
                }
            }
        });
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
        addLockedTab(title, fv);
        tabs.setSelectedComponent(fv);
        return fv;
    }

    private void addLockedTab(String title, JPanel panel) {
        tabs.addTab(title, panel);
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
            addLockedTab("Merge CLI", dv);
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
            addLockedTab("Diff CLI", dv);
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
            addLockedTab("Merge CLI", dv);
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
                addLockedTab("Diff CLI", dv);
                tabs.setSelectedComponent(dv);
                dv.loadFiles(p0, null, p1);
            }
        }
    }
}