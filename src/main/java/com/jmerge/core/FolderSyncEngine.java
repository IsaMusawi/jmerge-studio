package com.jmerge.core;

import org.apache.commons.compress.archivers.ArchiveEntry;
import org.apache.commons.compress.archivers.ArchiveInputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class FolderSyncEngine {

    public enum EntryStatus { UNCHANGED, CHANGED, INSERTED, REMOVED, FOLDER }

    public record CompareEntry(String relativePath, EntryStatus status, long sourceSize, long targetSize) {}

    public static boolean isArchive(Path path) {
        if (path == null || path.getFileName() == null) return false;
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".zip") || name.endsWith(".tar") || name.endsWith(".tar.gz")
            || name.endsWith(".tgz") || name.endsWith(".tar.bz2") || name.endsWith(".tbz2")
            || name.endsWith(".tar.xz") || name.endsWith(".txz");
    }

    public List<CompareEntry> compare(Path source, Path target, boolean useGitIgnore, List<String> ignorePatterns) throws IOException {
        Set<String> srcFiles = collectPaths(source);
        Set<String> dstFiles = collectPaths(target);
        Set<String> all = new TreeSet<>();
        all.addAll(srcFiles);
        all.addAll(dstFiles);

        List<CompareEntry> result = new ArrayList<>();
        for (String rel : all) {
            if (isIgnored(rel, ignorePatterns)) continue;
            boolean inSrc = srcFiles.contains(rel);
            boolean inDst = dstFiles.contains(rel);

            Path sPath = source.resolve(rel);
            Path dPath = target.resolve(rel);

            if (Files.isDirectory(sPath) || Files.isDirectory(dPath)) {
                result.add(new CompareEntry(rel, EntryStatus.FOLDER, 0, 0));
            } else if (inSrc && !inDst) {
                result.add(new CompareEntry(rel, EntryStatus.REMOVED, safeSize(sPath), 0));
            } else if (!inSrc && inDst) {
                result.add(new CompareEntry(rel, EntryStatus.INSERTED, 0, safeSize(dPath)));
            } else {
                long sSize = safeSize(sPath);
                long dSize = safeSize(dPath);
                EntryStatus st = (sSize == dSize && bytesEqual(sPath, dPath)) ? EntryStatus.UNCHANGED : EntryStatus.CHANGED;
                result.add(new CompareEntry(rel, st, sSize, dSize));
            }
        }
        return result;
    }

    public void syncOneWaySourceToTarget(Path source, Path target, boolean deleteExtraInTarget, boolean isGitSource) throws IOException {
        if (isGitSource) {
            throw new IOException("Sync dinonaktifkan karena Source berupa Git Remote atau Revisi Git (read-only).");
        }
        if (Files.exists(target) && isArchive(target)) {
            throw new IOException("Target arsip bersifat read-only.");
        }
        if (Files.exists(target) && !Files.isDirectory(target)) {
            throw new IOException("Target harus berupa folder lokal.");
        }

        Files.createDirectories(target);
        Set<String> srcFiles = collectPaths(source);
        for (String rel : srcFiles) {
            Path s = source.resolve(rel);
            Path d = target.resolve(rel);
            if (Files.isDirectory(s)) {
                Files.createDirectories(d);
            } else {
                if (d.getParent() != null) {
                    Files.createDirectories(d.getParent());
                }
                Files.copy(s, d, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        if (deleteExtraInTarget) {
            List<String> extras = new ArrayList<>();
            for (String rel : collectPaths(target)) {
                if (!srcFiles.contains(rel)) {
                    extras.add(rel);
                }
            }
            extras.sort(Comparator.reverseOrder());
            for (String rel : extras) {
                Files.deleteIfExists(target.resolve(rel));
            }
        }
    }

    public List<String> listArchiveEntries(Path archive) throws IOException {
        List<String> entries = new ArrayList<>();
        String name = archive.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".zip")) {
            try (ZipFile zf = new ZipFile(archive.toFile())) {
                Enumeration<? extends ZipEntry> en = zf.entries();
                while (en.hasMoreElements()) {
                    entries.add(en.nextElement().getName());
                }
            }
        } else {
            try (InputStream fis = new BufferedInputStream(Files.newInputStream(archive));
                 InputStream dec = wrapCompressor(name, fis);
                 ArchiveInputStream<? extends ArchiveEntry> ais = new TarArchiveInputStream(dec)) {
                ArchiveEntry entry;
                while ((entry = ais.getNextEntry()) != null) {
                    entries.add(entry.getName());
                }
            }
        }
        return entries;
    }

    private InputStream wrapCompressor(String lowerName, InputStream in) throws IOException {
        if (lowerName.endsWith(".tar.gz") || lowerName.endsWith(".tgz")) return new GzipCompressorInputStream(in);
        if (lowerName.endsWith(".tar.bz2") || lowerName.endsWith(".tbz2")) return new BZip2CompressorInputStream(in);
        if (lowerName.endsWith(".tar.xz") || lowerName.endsWith(".txz")) return new XZCompressorInputStream(in);
        return in;
    }

    private Set<String> collectPaths(Path root) throws IOException {
        Set<String> set = new TreeSet<>();
        if (root == null || !Files.exists(root)) return set;
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                if (!dir.equals(root)) {
                    Path name = dir.getFileName();
                    if (name != null && ".git".equals(name.toString())) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    set.add(root.relativize(dir).toString().replace('\\', '/'));
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (!file.equals(root)) {
                    set.add(root.relativize(file).toString().replace('\\', '/'));
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException exc) {
                return FileVisitResult.CONTINUE;
            }
        });
        return set;
    }

    private boolean isIgnored(String rel, List<String> patterns) {
        if (patterns == null || patterns.isEmpty()) return false;
        String normRel = normalizePattern(rel);
        for (String pat : patterns) {
            String clean = normalizePattern(pat);
            if (clean.isEmpty()) continue;
            if (normRel.equals(clean)
                || normRel.startsWith(clean + "/")
                || normRel.endsWith("/" + clean)
                || normRel.contains("/" + clean + "/")) {
                return true;
            }
        }
        return false;
    }

    private static String normalizePattern(String raw) {
        String s = raw == null ? "" : raw.trim().replace('\\', '/');
        while (s.startsWith("./")) s = s.substring(2);
        while (s.startsWith("/")) s = s.substring(1);
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    private long safeSize(Path p) {
        try { return Files.size(p); } catch (IOException e) { return 0L; }
    }

    private boolean bytesEqual(Path a, Path b) {
        try {
            return Files.mismatch(a, b) == -1L;
        } catch (IOException e) {
            return false;
        }
    }
}