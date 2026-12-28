package com.jmerge.ui.dialogs;

import com.jmerge.integrations.DatabaseManager;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class QueueDialog extends JDialog {

    @FunctionalInterface
    public interface PairCompareHandler {
        void comparePair(Path left, Path right, boolean folderMode);
    }

    private final QueuePanel queuePanel;
    private boolean confirmed = false;
    private Path[] selectedPair = null;

    public QueueDialog(JFrame owner) {
        this(owner, DatabaseManager.getInstance(), null);
    }

    public QueueDialog(JFrame owner, DatabaseManager db) {
        this(owner, db, null);
    }

    public QueueDialog(JFrame owner, DatabaseManager db, PairCompareHandler onPairCompare) {
        super(owner, "Antrean Perbandingan (Queue)", true);
        DatabaseManager safeDb = (db != null) ? db : DatabaseManager.getInstance();

        PairCompareHandler wrappedHandler = (left, right, folderMode) -> {
            selectedPair = new Path[]{left, right};
            confirmed = true;
            if (onPairCompare != null) {
                onPairCompare.comparePair(left, right, folderMode);
            }
            dispose();
        };

        this.queuePanel = new QueuePanel(safeDb, wrappedHandler);

        setLayout(new BorderLayout(6, 6));
        add(queuePanel, BorderLayout.CENTER);

        JPanel closeBar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 6));
        JButton closeBtn = new JButton("Tutup");
        closeBtn.addActionListener(e -> dispose());
        closeBar.add(closeBtn);
        add(closeBar, BorderLayout.SOUTH);

        setSize(820, 480);
        setLocationRelativeTo(owner);
    }

    public boolean isConfirmed() {
        return confirmed;
    }

    public Path[] getSelectedPair() {
        return selectedPair;
    }

    public void refresh() {
        queuePanel.refresh();
    }

    public static class QueuePanel extends JPanel {
        private final DatabaseManager db;
        private PairCompareHandler onPairCompare;

        private final DefaultTableModel model = new DefaultTableModel(
            new Object[]{"ID", "Path", "Tipe", "Status", "Ditambahkan"}, 0
        ) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        private final JTable table = new JTable(model);
        private final JLabel infoLabel = new JLabel("Pilih 2 item lalu klik Pasangkan 2 Terpilih.");
        private final List<DatabaseManager.QueueItem> rows = new ArrayList<>();
        private File lastDir;

        public QueuePanel(DatabaseManager db, PairCompareHandler onPairCompare) {
            super(new BorderLayout(6, 6));
            this.db = (db != null) ? db : DatabaseManager.getInstance();
            this.onPairCompare = onPairCompare;
            setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

            JPanel topBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
            JButton addFileBtn = new JButton("Tambah File...");
            JButton addFolderBtn = new JButton("Tambah Folder...");
            JButton pairSelectedBtn = new JButton("Pasangkan 2 Terpilih");
            JButton pairTopBtn = new JButton("Pasangkan 2 Pending Teratas");
            JButton refreshBtn = new JButton("Refresh");

            topBar.add(addFileBtn);
            topBar.add(addFolderBtn);
            topBar.add(pairSelectedBtn);
            topBar.add(pairTopBtn);
            topBar.add(refreshBtn);

            table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
            table.getColumnModel().getColumn(0).setMaxWidth(55);
            table.getColumnModel().getColumn(2).setMaxWidth(80);
            table.getColumnModel().getColumn(3).setMaxWidth(95);
            table.getColumnModel().getColumn(4).setPreferredWidth(145);

            JPanel bottomBar = new JPanel(new BorderLayout(6, 4));
            JPanel manageBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
            JButton markDoneBtn = new JButton("Tandai DONE");
            JButton removeBtn = new JButton("Hapus Terpilih");
            JButton clearDoneBtn = new JButton("Bersihkan DONE/PAIRED");
            JButton clearAllBtn = new JButton("Kosongkan Semua");

            manageBtns.add(markDoneBtn);
            manageBtns.add(removeBtn);
            manageBtns.add(clearDoneBtn);
            manageBtns.add(clearAllBtn);

            bottomBar.add(manageBtns, BorderLayout.WEST);
            bottomBar.add(infoLabel, BorderLayout.EAST);

            add(topBar, BorderLayout.NORTH);
            add(new JScrollPane(table), BorderLayout.CENTER);
            add(bottomBar, BorderLayout.SOUTH);

            addFileBtn.addActionListener(e -> browseAndEnqueue(JFileChooser.FILES_ONLY));
            addFolderBtn.addActionListener(e -> browseAndEnqueue(JFileChooser.DIRECTORIES_ONLY));
            pairSelectedBtn.addActionListener(e -> pairSelected());
            pairTopBtn.addActionListener(e -> pairTopTwoPending());
            refreshBtn.addActionListener(e -> refresh());
            markDoneBtn.addActionListener(e -> markSelectedDone());
            removeBtn.addActionListener(e -> removeSelected());
            clearDoneBtn.addActionListener(e -> clearCompleted());
            clearAllBtn.addActionListener(e -> clearAll());

            table.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2 && table.getSelectedRowCount() == 2) {
                        pairSelected();
                    }
                }
            });

            refresh();
        }

        public void setOnPairCompare(PairCompareHandler handler) {
            this.onPairCompare = handler;
        }

        public void refresh() {
            rows.clear();
            model.setRowCount(0);
            try {
                rows.addAll(db.listQueueItems());
                int pending = 0;
                for (DatabaseManager.QueueItem item : rows) {
                    if ("PENDING".equalsIgnoreCase(item.status())) {
                        pending++;
                    }
                    model.addRow(new Object[]{
                        item.id(),
                        item.filePath(),
                        item.itemType(),
                        item.status(),
                        item.addedAt()
                    });
                }
                infoLabel.setText("Total: " + rows.size() + " | Pending: " + pending);
            } catch (Exception ex) {
                infoLabel.setText("Gagal memuat antrean: " + ex.getMessage());
            }
        }

        public void enqueuePaths(List<Path> paths) {
            for (Path p : paths) {
                if (p == null) continue;
                String type = Files.isDirectory(p) ? "FOLDER" : "FILE";
                db.enqueueItem(p.toAbsolutePath().normalize().toString(), type);
            }
            refresh();
        }

        private void browseAndEnqueue(int selectionMode) {
            JFileChooser chooser = new JFileChooser();
            chooser.setDialogTitle(selectionMode == JFileChooser.DIRECTORIES_ONLY
                ? "Tambahkan Folder ke Antrean"
                : "Tambahkan File ke Antrean");
            chooser.setFileSelectionMode(selectionMode);
            chooser.setMultiSelectionEnabled(true);
            if (lastDir != null && lastDir.exists()) {
                chooser.setCurrentDirectory(lastDir);
            }
            if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                File[] selected = chooser.getSelectedFiles();
                if (selected == null || selected.length == 0) {
                    selected = new File[]{chooser.getSelectedFile()};
                }
                List<Path> toAdd = new ArrayList<>();
                for (File f : selected) {
                    lastDir = f.isDirectory() ? f : f.getParentFile();
                    toAdd.add(f.toPath());
                }
                enqueuePaths(toAdd);
            }
        }

        public void pairSelected() {
            int[] selectedRows = table.getSelectedRows();
            if (selectedRows.length != 2) {
                JOptionPane.showMessageDialog(
                    this,
                    "Pilih tepat 2 baris dari tabel antrean untuk dibandingkan.",
                    "Pilih 2 Item",
                    JOptionPane.WARNING_MESSAGE
                );
                return;
            }
            DatabaseManager.QueueItem first = rows.get(selectedRows[0]);
            DatabaseManager.QueueItem second = rows.get(selectedRows[1]);
            dispatchPair(first, second);
        }

        public void pairTopTwoPending() {
            List<DatabaseManager.QueueItem> pending = db.listPendingQueueItems();
            if (pending.size() < 2) {
                JOptionPane.showMessageDialog(
                    this,
                    "Minimal diperlukan 2 item berstatus PENDING untuk dipasangkan otomatis.",
                    "Antrean Kurang",
                    JOptionPane.INFORMATION_MESSAGE
                );
                return;
            }
            dispatchPair(pending.get(0), pending.get(1));
        }

        private void dispatchPair(DatabaseManager.QueueItem first, DatabaseManager.QueueItem second) {
            Path p1 = Path.of(first.filePath());
            Path p2 = Path.of(second.filePath());
            boolean folderMode = Files.isDirectory(p1) || Files.isDirectory(p2)
                || "FOLDER".equalsIgnoreCase(first.itemType())
                || "FOLDER".equalsIgnoreCase(second.itemType());

            db.updateQueueStatus(first.id(), "PAIRED");
            db.updateQueueStatus(second.id(), "PAIRED");
            refresh();

            if (onPairCompare != null) {
                onPairCompare.comparePair(p1, p2, folderMode);
            } else {
                JOptionPane.showMessageDialog(
                    this,
                    "Dipasangkan:\nLeft: " + p1 + "\nRight: " + p2,
                    "Pasangan Siap",
                    JOptionPane.INFORMATION_MESSAGE
                );
            }
        }

        private void markSelectedDone() {
            int[] selectedRows = table.getSelectedRows();
            if (selectedRows.length == 0) return;
            for (int r : selectedRows) {
                db.updateQueueStatus(rows.get(r).id(), "DONE");
            }
            refresh();
        }

        private void removeSelected() {
            int[] selectedRows = table.getSelectedRows();
            if (selectedRows.length == 0) return;
            for (int r : selectedRows) {
                db.deleteQueueItem(rows.get(r).id());
            }
            refresh();
        }

        private void clearCompleted() {
            int removed = db.clearCompletedQueue();
            refresh();
            infoLabel.setText("Dibersihkan: " + removed + " item.");
        }

        private void clearAll() {
            if (rows.isEmpty()) return;
            int confirm = JOptionPane.showConfirmDialog(
                this,
                "Kosongkan seluruh item di antrean perbandingan?",
                "Konfirmasi Kosongkan",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE
            );
            if (confirm == JOptionPane.YES_OPTION) {
                db.clearAllQueue();
                refresh();
            }
        }
    }
}