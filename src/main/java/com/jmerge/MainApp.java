package com.jmerge;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.jmerge.integrations.DatabaseManager;
import com.jmerge.integrations.ScmClient;
import com.jmerge.integrations.WinExplorerIntegrator;
import com.jmerge.ui.MainWindow;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;

@Command(name = "jmerge-studio", mixinStandardHelpOptions = true, version = "JMerge Studio 1.0.0")
public class MainApp implements Callable<Integer> {

    @Option(names = "--diff", arity = "2", paramLabel = "<L> <R>", description = "Two-way diff")
    private List<String> diffPaths;

    @Option(names = "--merge", arity = "3", paramLabel = "<L> <BASE> <R>", description = "Three-way merge")
    private List<String> mergePaths;

    @Option(names = {"-o", "--output"}, description = "Output path for merge")
    private String mergeOutput;

    @Option(names = "--folder", arity = "2", paramLabel = "<SRC> <DST>", description = "Folder comparison")
    private List<String> folderPaths;

    @Option(names = "--queue", description = "Queue path for comparison")
    private String queuePath;

    @Option(names = "--open-or-pair", description = "Open file or pair with queued item")
    private String openOrPairPath;

    @Option(names = "--register-explorer", description = "Register Windows HKCU context menu")
    private boolean registerExplorer;

    @Option(names = "--unregister-explorer", description = "Unregister Windows HKCU context menu")
    private boolean unregisterExplorer;

    @Parameters(arity = "0..3", description = "Positional paths [L R] or [L BASE R]")
    private List<String> positional;

    public static void main(String[] args) {
        int exitCode = new CommandLine(new MainApp()).execute(args);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    public static Path detectAppRoot() {
        try {
            URI uri = MainApp.class.getProtectionDomain().getCodeSource().getLocation().toURI();
            Path loc = Path.of(uri).toAbsolutePath().normalize();
            if (Files.isRegularFile(loc) && loc.getParent() != null) {
                return loc.getParent();
            }
            if (Files.isDirectory(loc)) {
                return Path.of("").toAbsolutePath().normalize();
            }
        } catch (Exception ignored) {
        }
        return Path.of("").toAbsolutePath().normalize();
    }

    @Override
    public Integer call() {
        Path appRoot = detectAppRoot();
        DatabaseManager db = DatabaseManager.getInstance();
        db.initialize(appRoot);
        ScmClient.cleanupStaleTempDirs(appRoot);

        if (registerExplorer) {
            return WinExplorerIntegrator.registerContextMenu(appRoot) ? 0 : 1;
        }
        if (unregisterExplorer) {
            return WinExplorerIntegrator.unregisterContextMenu() ? 0 : 1;
        }

        String theme = db.getSetting("theme", "dark");
        SwingUtilities.invokeLater(() -> {
            try {
                if ("light".equalsIgnoreCase(theme)) {
                    UIManager.setLookAndFeel(new FlatLightLaf());
                } else {
                    UIManager.setLookAndFeel(new FlatDarkLaf());
                }
            } catch (Exception ignored) {
            }
            MainWindow window = new MainWindow(db);
            window.setAppRoot(appRoot);
            window.dispatchCliSession(diffPaths, mergePaths, mergeOutput, folderPaths, queuePath, openOrPairPath, positional);
            window.setVisible(true);
        });
        return 0;
    }
}