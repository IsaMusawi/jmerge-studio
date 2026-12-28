package com.jmerge.integrations;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

public class WinExplorerIntegrator {

    private static final String BASE_KEY = "HKCU\\Software\\Classes";
    private static final String[] REGISTERED_KEYS = {
        BASE_KEY + "\\*\\shell\\JMergeCompare",
        BASE_KEY + "\\*\\shell\\JMergeQueue",
        BASE_KEY + "\\Directory\\shell\\JMergeCompare",
        BASE_KEY + "\\Directory\\shell\\JMergeQueue",
        BASE_KEY + "\\Directory\\Background\\shell\\JMergeCompare",
        BASE_KEY + "\\Directory\\Background\\shell\\JMergeQueue"
    };

    public static boolean registerContextMenu(Path appRoot) {
        if (!isWindows()) {
            System.err.println("[ERROR] Registrasi menu konteks Explorer hanya didukung di Windows.");
            return false;
        }
        Path launcherPath = resolveLauncher(appRoot);
        if (launcherPath == null) {
            System.err.println("[ERROR] Launcher run.bat atau run-dev.bat tidak ditemukan di: " + appRoot);
            return false;
        }
        String launcher = launcherPath.toString();

        boolean ok = true;
        ok &= registerEntry(BASE_KEY + "\\*\\shell\\JMergeCompare", "Compare with JMerge Studio", "\"" + launcher + "\" --open-or-pair \"%1\"");
        ok &= registerEntry(BASE_KEY + "\\*\\shell\\JMergeQueue", "Queue for Comparison", "\"" + launcher + "\" --queue \"%1\"");
        ok &= registerEntry(BASE_KEY + "\\Directory\\shell\\JMergeCompare", "Compare with JMerge Studio", "\"" + launcher + "\" --open-or-pair \"%1\"");
        ok &= registerEntry(BASE_KEY + "\\Directory\\shell\\JMergeQueue", "Queue for Comparison", "\"" + launcher + "\" --queue \"%1\"");
        ok &= registerEntry(BASE_KEY + "\\Directory\\Background\\shell\\JMergeCompare", "Compare with JMerge Studio", "\"" + launcher + "\" --open-or-pair \"%V\"");
        ok &= registerEntry(BASE_KEY + "\\Directory\\Background\\shell\\JMergeQueue", "Queue for Comparison", "\"" + launcher + "\" --queue \"%V\"");
        return ok;
    }

    public static boolean unregisterContextMenu() {
        if (!isWindows()) {
            System.err.println("[ERROR] Penghapusan menu konteks Explorer hanya didukung di Windows.");
            return false;
        }
        boolean ok = true;
        for (String key : REGISTERED_KEYS) {
            if (runReg("query", key).exitCode() == 0) {
                RegResult res = runReg("delete", key, "/f");
                if (res.exitCode() != 0) {
                    System.err.println("[ERROR] Gagal menghapus " + key + ": " + res.output().trim());
                    ok = false;
                }
            }
        }
        return ok;
    }

    private static boolean registerEntry(String key, String label, String command) {
        RegResult r1 = runReg("add", key, "/ve", "/d", label, "/f");
        if (r1.exitCode() != 0) {
            System.err.println("[ERROR] Gagal menambah " + key + ": " + r1.output().trim());
            return false;
        }
        RegResult r2 = runReg("add", key + "\\command", "/ve", "/d", command, "/f");
        if (r2.exitCode() != 0) {
            System.err.println("[ERROR] Gagal menambah command untuk " + key + ": " + r2.output().trim());
            return false;
        }
        return true;
    }

    private static Path resolveLauncher(Path appRoot) {
        Path base = (appRoot != null ? appRoot : Path.of("")).toAbsolutePath().normalize();
        Path portable = base.resolve("run.bat");
        if (Files.isRegularFile(portable)) return portable;
        Path dev = base.resolve("run-dev.bat");
        if (Files.isRegularFile(dev)) return dev;
        return null;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    private static RegResult runReg(String... args) {
        try {
            String[] cmd = new String[args.length + 1];
            cmd[0] = "reg.exe";
            System.arraycopy(args, 0, cmd, 1, args.length);
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            String output;
            try (InputStream is = p.getInputStream()) {
                output = new String(is.readAllBytes(), StandardCharsets.UTF_8);
            }
            int exit = p.waitFor();
            return new RegResult(exit, output);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return new RegResult(-1, "Dibatalkan");
        } catch (IOException ex) {
            return new RegResult(-1, ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName());
        }
    }

    private record RegResult(int exitCode, String output) {}
}