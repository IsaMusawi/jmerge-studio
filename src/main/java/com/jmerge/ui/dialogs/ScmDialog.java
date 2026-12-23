package com.jmerge.ui.dialogs;

import com.jmerge.integrations.ScmClient;

import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JTextField;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.File;
import java.nio.file.Path;

public class ScmDialog extends JDialog {

    public enum SourceMode {
        REMOTE_CLONE,
        LOCAL_REVISION
    }

    private final JRadioButton remoteRadio = new JRadioButton("Git Remote URL (Shallow Clone, Read-Only)", true);
    private final JRadioButton localRevRadio = new JRadioButton("Revisi Lokal Git (HEAD / PREV / Commit SHA)");

    private final JTextField urlField = new JTextField();
    private final JTextField branchField = new JTextField();

    private final JTextField repoDirField = new JTextField();
    private final JButton browseRepoBtn = new JButton("Browse...");
    private final JComboBox<String> revisionCombo = new JComboBox<>(new String[]{"HEAD", "PREV", "HEAD~2"});

    private boolean confirmed = false;
    private SourceMode selectedMode = SourceMode.REMOTE_CLONE;

    public ScmDialog(JFrame owner) {
        super(owner, "Git / SCM Source", true);
        setLayout(new BorderLayout(8, 8));

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(6, 8, 4, 8);
        c.fill = GridBagConstraints.HORIZONTAL;

        ButtonGroup bg = new ButtonGroup();
        bg.add(remoteRadio);
        bg.add(localRevRadio);

        int row = 0;
        c.gridx = 0; c.gridy = row; c.gridwidth = 3;
        form.add(remoteRadio, c);

        row++;
        c.gridwidth = 1; c.gridx = 0; c.gridy = row; c.weightx = 0;
        form.add(new JLabel("Remote URL:"), c);
        c.gridx = 1; c.gridwidth = 2; c.weightx = 1.0;
        urlField.setToolTipText("Contoh: https://github.com/org/repo.git atau git@github.com:org/repo.git");
        form.add(urlField, c);

        row++;
        c.gridx = 0; c.gridy = row; c.weightx = 0;
        form.add(new JLabel("Branch / Tag:"), c);
        c.gridx = 1; c.gridwidth = 2; c.weightx = 1.0;
        branchField.setToolTipText("Opsional — kosongkan untuk default branch");
        form.add(branchField, c);

        row++;
        c.gridx = 0; c.gridy = row; c.gridwidth = 3;
        form.add(localRevRadio, c);

        row++;
        c.gridwidth = 1; c.gridx = 0; c.gridy = row; c.weightx = 0;
        form.add(new JLabel("Repo Lokal:"), c);
        c.gridx = 1; c.weightx = 1.0;
        form.add(repoDirField, c);
        c.gridx = 2; c.weightx = 0;
        form.add(browseRepoBtn, c);

        row++;
        c.gridx = 0; c.gridy = row; c.weightx = 0;
        form.add(new JLabel("Revisi:"), c);
        c.gridx = 1; c.gridwidth = 2; c.weightx = 1.0;
        revisionCombo.setEditable(true);
        form.add(revisionCombo, c);

        add(form, BorderLayout.CENTER);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton okBtn = new JButton("Gunakan");
        JButton cancelBtn = new JButton("Batal");
        actions.add(okBtn);
        actions.add(cancelBtn);
        add(actions, BorderLayout.SOUTH);

        remoteRadio.addActionListener(e -> updateModeState());
        localRevRadio.addActionListener(e -> updateModeState());
        browseRepoBtn.addActionListener(e -> browseRepo());
        okBtn.addActionListener(e -> onConfirm());
        cancelBtn.addActionListener(e -> dispose());

        updateModeState();
        setSize(560, 290);
        setLocationRelativeTo(owner);
    }

    private void updateModeState() {
        boolean remote = remoteRadio.isSelected();
        urlField.setEnabled(remote);
        branchField.setEnabled(remote);
        repoDirField.setEnabled(!remote);
        browseRepoBtn.setEnabled(!remote);
        revisionCombo.setEnabled(!remote);
    }

    private void browseRepo() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Pilih Folder Repository Git Lokal");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (!repoDirField.getText().isBlank()) {
            File cur = new File(repoDirField.getText().trim());
            if (cur.exists()) chooser.setCurrentDirectory(cur);
        }
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            repoDirField.setText(chooser.getSelectedFile().getAbsolutePath());
        }
    }

    private void onConfirm() {
        if (remoteRadio.isSelected()) {
            String url = urlField.getText().trim();
            if (!ScmClient.isGitRemoteUrl(url)) {
                JOptionPane.showMessageDialog(this, "Masukkan URL Git remote yang valid.", "URL Tidak Valid", JOptionPane.WARNING_MESSAGE);
                return;
            }
            selectedMode = SourceMode.REMOTE_CLONE;
        } else {
            String repo = repoDirField.getText().trim();
            if (repo.isEmpty()) {
                JOptionPane.showMessageDialog(this, "Pilih folder repository Git lokal terlebih dahulu.", "Repo Kosong", JOptionPane.WARNING_MESSAGE);
                return;
            }
            selectedMode = SourceMode.LOCAL_REVISION;
        }
        confirmed = true;
        dispose();
    }

    public boolean isConfirmed() {
        return confirmed;
    }

    public SourceMode getSelectedMode() {
        return selectedMode;
    }

    public String getRemoteUrl() {
        return urlField.getText().trim();
    }

    public String getBranchOrRef() {
        return branchField.getText().trim();
    }

    public Path getLocalRepoDir() {
        return Path.of(repoDirField.getText().trim());
    }

    public String getRevision() {
        Object val = revisionCombo.getEditor().getItem();
        return val == null ? "HEAD" : val.toString().trim();
    }
}