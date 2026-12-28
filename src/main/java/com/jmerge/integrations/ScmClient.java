package com.jmerge.integrations;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.DosFileAttributeView;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public class ScmClient {

    public record CommandResult(int exitCode, String stdout, String stderr) {}

    public static boolean isGitRemoteUrl(String input) {
        if (input == null) return false;
        String s = input.trim();
        return s.startsWith("https://") || s.startsWith("http://") || s.startsWith("ssh://")
            || s.startsWith("git://") || s.startsWith("file://") || s.startsWith("git@")
            || s.endsWith(".git");
    }

    private static void validateCloneUrl(String remoteUrl) {
        String trimmed = remoteUrl == null ? "" : remoteUrl.trim();
        if (!isGitRemoteUrl(trimmed)) {
            throw new IllegalArgumentException("URL Git remote tidak valid: " + remoteUrl);
        }
        if ((trimmed.startsWith("https://") || trimmed.startsWith("http://")) && !trimmed.endsWith(".git")) {
            if (trimmed.contains("/tree/") || trimmed.contains("/blob/") || trimmed.contains("/commit/")) {
                throw new IllegalArgumentException(
                    "URL tersebut terlihat seperti halaman browser Git. "
                    + "Gunakan URL clone repository (mis. https://host/org/repo.git) dan isi branch/tag di kolom 'Branch / Tag'."
                );
            }
        }
    }

    public Path shallowCloneGit(String remoteUrl, Path appRoot) throws IOException, InterruptedException {
        return shallowCloneGit(remoteUrl, null, appRoot);
    }

    public Path shallowCloneGit(String remoteUrl, String branchOrRef, Path appRoot) throws IOException, InterruptedException {
        validateCloneUrl(remoteUrl);
        Path tempRoot = resolveTempRoot(appRoot);
        Path dest = tempRoot.resolve("g_" + UUID.randomUUID().toString().substring(0, 8));

        List<String> cmd = new ArrayList<>();
        cmd.add("git");
        cmd.add("clone");
        cmd.add("--depth");
        cmd.add("1");
        cmd.add("--single-branch");
        if (branchOrRef != null && !branchOrRef.isBlank()) {
            cmd.add("--branch");
            cmd.add(branchOrRef.trim());
        }
        cmd.add("-c");
        cmd.add("core.longpaths=true");
        cmd.add(remoteUrl.trim());
        cmd.add(dest.toString());

        CommandResult res;
        try {
            res = runCliWithOutput(cmd, null);
        } catch (IOException ex) {
            deleteTreeForce(dest);
            throw new IOException(enrichProcessError("git", ex), ex);
        }

        if (res.exitCode() != 0) {
            deleteTreeForce(dest);
            String detail = !res.stderr().isBlank() ? res.stderr().trim() : res.stdout().trim();
            throw new IOException("Git shallow clone gagal (exit code " + res.exitCode() + ")"
                + (detail.isEmpty() ? "" : ": " + detail));
        }
        return dest;
    }

    public CommandResult runCliWithOutput(List<String> args, Path workingDir) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(args);
        if (workingDir != null && Files.isDirectory(workingDir)) {
            pb.directory(workingDir.toFile());
        }
        pb.redirectErrorStream(false);
        Process p = pb.start();

        try (ExecutorService vExec = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<String> outF = vExec.submit(() -> readStreamUtf8(p.getInputStream()));
            Future<String> errF = vExec.submit(() -> readStreamUtf8(p.getErrorStream()));
            int exit = p.waitFor();
            return new CommandResult(exit, awaitFuture(outF), awaitFuture(errF));
        } catch (InterruptedException ex) {
            p.destroyForcibly();
            Thread.currentThread().interrupt();
            throw ex;
        } catch (IOException ex) {
            p.destroyForcibly();
            throw ex;
        }
    }

    public String runCli(List<String> args) throws IOException, InterruptedException {
        return runCliWithOutput(args, null).stdout();
    }

    public Path resolveGitRepoRoot(Path startPath) throws IOException, InterruptedException {
        Path dir = Files.isDirectory(startPath) ? startPath : startPath.getParent();
        if (dir == null) return null;
        CommandResult res = runCliWithOutput(List.of("git", "rev-parse", "--show-toplevel"), dir);
        if (res.exitCode() != 0) return null;
        String root = res.stdout().trim();
        return root.isEmpty() ? null : Path.of(root);
    }

    public String resolveGitRevision(Path repoDir, String revision) throws IOException, InterruptedException {
        if (repoDir == null || !Files.isDirectory(repoDir)) {
            throw new IOException("Folder repository Git lokal tidak ditemukan: " + repoDir);
        }
        String rev = (revision == null || revision.isBlank()) ? "HEAD" : revision.trim();
        if ("PREV".equalsIgnoreCase(rev)) {
            rev = "HEAD~1";
        }
        CommandResult res;
        try {
            res = runCliWithOutput(List.of("git", "rev-parse", "--verify", rev), repoDir);
        } catch (IOException ex) {
            throw new IOException(enrichProcessError("git", ex), ex);
        }
        if (res.exitCode() != 0) {
            String detail = !res.stderr().isBlank() ? res.stderr().trim() : res.stdout().trim();
            throw new IOException("Revisi Git tidak valid (" + revision + ")" + (detail.isEmpty() ? "" : ": " + detail));
        }
        return res.stdout().trim();
    }

    public Path materializeGitRevisionTree(Path repoDir, String revision, Path appRoot) throws IOException, InterruptedException {
        String sha = resolveGitRevision(repoDir, revision);
        Path tempRoot = resolveTempRoot(appRoot);
        Path dest = tempRoot.resolve(
            "g_rev_" + sha.substring(0, Math.min(8, sha.length())) + "_" + UUID.randomUUID().toString().substring(0, 4)
        );
        Files.createDirectories(dest);

        Process archiveProc = null;
        Process tarProc = null;
        try (ExecutorService vExec = Executors.newVirtualThreadPerTaskExecutor()) {
            ProcessBuilder archivePb = new ProcessBuilder("git", "archive", "--format=tar", sha);
            archivePb.directory(repoDir.toFile());
            archiveProc = archivePb.start();

            ProcessBuilder tarPb = new ProcessBuilder("tar", "-xf", "-", "-C", dest.toString());
            tarProc = tarPb.start();

            Process finalArchive = archiveProc;
            Process finalTar = tarProc;
            Future<String> archiveErrF = vExec.submit(() -> readStreamUtf8(finalArchive.getErrorStream()));
            Future<String> tarOutF = vExec.submit(() -> readStreamUtf8(finalTar.getInputStream()));
            Future<String> tarErrF = vExec.submit(() -> readStreamUtf8(finalTar.getErrorStream()));

            IOException pipeError = null;
            try (InputStream in = archiveProc.getInputStream(); OutputStream out = tarProc.getOutputStream()) {
                in.transferTo(out);
            } catch (IOException ex) {
                pipeError = ex;
            }

            int aExit = archiveProc.waitFor();
            int tExit = tarProc.waitFor();
            String archiveErr = awaitFuture(archiveErrF).trim();
            awaitFuture(tarOutF);
            String tarErr = awaitFuture(tarErrF).trim();

            if (aExit != 0 || tExit != 0 || pipeError != null) {
                deleteTreeForce(dest);
                StringBuilder msg = new StringBuilder("Gagal mengekstrak revisi Git ").append(revision);
                if (!archiveErr.isEmpty()) msg.append(" [git]: ").append(archiveErr);
                if (!tarErr.isEmpty()) msg.append(" [tar]: ").append(tarErr);
                if (archiveErr.isEmpty() && tarErr.isEmpty() && pipeError != null) {
                    msg.append(": ").append(pipeError.getMessage());
                }
                throw new IOException(msg.toString());
            }
            return dest;
        } catch (InterruptedException ex) {
            if (archiveProc != null) archiveProc.destroyForcibly();
            if (tarProc != null) tarProc.destroyForcibly();
            deleteTreeForce(dest);
            Thread.currentThread().interrupt();
            throw ex;
        } catch (IOException ex) {
            if (archiveProc != null) archiveProc.destroyForcibly();
            if (tarProc != null) tarProc.destroyForcibly();
            deleteTreeForce(dest);
            throw new IOException(enrichProcessError("git/tar", ex), ex);
        }
    }

    private static String readStreamUtf8(InputStream is) throws IOException {
        try (InputStream stream = is) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String awaitFuture(Future<String> future) throws IOException, InterruptedException {
        try {
            return future.get();
        } catch (ExecutionException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof IOException io) throw io;
            throw new IOException(cause != null ? cause.getMessage() : ex.getMessage(), cause);
        }
    }

    private static String enrichProcessError(String tool, IOException ex) {
        String msg = ex.getMessage() == null ? "" : ex.getMessage();
        if (msg.contains("Cannot run program") || msg.contains("CreateProcess error=2")) {
            return "Perintah '" + tool + "' tidak ditemukan di PATH sistem. (" + msg + ")";
        }
        return msg.isEmpty() ? ex.getClass().getSimpleName() : msg;
    }

    public static Path resolveTempRoot(Path appRoot) throws IOException {
        Path base = (appRoot != null) ? appRoot : Path.of("").toAbsolutePath();
        Path tempRoot = base.resolve("temp");
        try {
            Files.createDirectories(tempRoot);
            return tempRoot;
        } catch (IOException ex) {
            Path fallback = Path.of(System.getProperty("java.io.tmpdir")).resolve("jmerge-temp");
            Files.createDirectories(fallback);
            return fallback;
        }
    }

    public static void cleanupStaleTempDirs(Path appRoot) {
        Path primary = (appRoot != null ? appRoot : Path.of("").toAbsolutePath()).resolve("temp");
        Path fallback = Path.of(System.getProperty("java.io.tmpdir")).resolve("jmerge-temp");
        Instant cutoff = Instant.now().minus(24, ChronoUnit.HOURS);
        cleanupTempDir(primary, cutoff);
        if (!fallback.normalize().equals(primary.normalize())) {
            cleanupTempDir(fallback, cutoff);
        }
    }

    private static void cleanupTempDir(Path tempRoot, Instant cutoff) {
        if (!Files.isDirectory(tempRoot)) return;
        try (var stream = Files.list(tempRoot)) {
            stream.filter(Files::isDirectory)
                  .filter(p -> p.getFileName().toString().startsWith("g_"))
                  .filter(p -> {
                      try {
                          return Files.getLastModifiedTime(p).toInstant().isBefore(cutoff);
                      } catch (IOException e) {
                          return false;
                      }
                  })
                  .forEach(ScmClient::deleteTreeForce);
        } catch (IOException ignored) {
        }
    }

    public static void deleteTreeForce(Path root) {
        if (root == null || !Files.exists(root)) return;
        try (var walk = Files.walk(root)) {
            walk.sorted((a, b) -> b.compareTo(a)).forEach(p -> {
                try {
                    DosFileAttributeView dos = Files.getFileAttributeView(p, DosFileAttributeView.class);
                    if (dos != null) dos.setReadOnly(false);
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }
}