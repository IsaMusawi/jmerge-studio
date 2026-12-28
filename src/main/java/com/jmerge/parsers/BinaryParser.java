package com.jmerge.parsers;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class BinaryParser {
    private static final int BYTES_PER_LINE = 16;

    public record HexDiffResult(
        String leftHex,
        String rightHex,
        List<Integer> diffLineIndices,
        long leftFileSize,
        long rightFileSize,
        int comparedBytes,
        long diffByteCount,
        boolean leftTruncated,
        boolean rightTruncated,
        String leftSha256,
        String rightSha256,
        boolean fullContentIdentical
    ) {}

    public String toHexDump(Path file, int maxBytes) throws IOException {
        if (file == null || !Files.isRegularFile(file)) {
            return "";
        }
        int limit = Math.max(0, maxBytes);
        long fileSize = Files.size(file);
        byte[] data = readPrefixBytes(file, limit);
        StringBuilder sb = formatBytes(data);
        if (fileSize > data.length) {
            sb.append(String.format(
                Locale.ROOT,
                "%n... [terpotong: menampilkan %,d dari %,d byte]",
                data.length,
                fileSize
            ));
        }
        return sb.toString();
    }

    public HexDiffResult compareHex(Path leftFile, Path rightFile, int maxBytes) throws IOException {
        int limit = Math.max(0, maxBytes);
        boolean hasLeft = leftFile != null && Files.isRegularFile(leftFile);
        boolean hasRight = rightFile != null && Files.isRegularFile(rightFile);

        long leftSize = hasLeft ? Files.size(leftFile) : 0L;
        long rightSize = hasRight ? Files.size(rightFile) : 0L;

        byte[] leftBytes = hasLeft ? readPrefixBytes(leftFile, limit) : new byte[0];
        byte[] rightBytes = hasRight ? readPrefixBytes(rightFile, limit) : new byte[0];

        boolean leftTruncated = hasLeft && leftSize > leftBytes.length;
        boolean rightTruncated = hasRight && rightSize > rightBytes.length;

        String leftSha = hasLeft ? computeSha256(leftFile) : "";
        String rightSha = hasRight ? computeSha256(rightFile) : "";
        boolean fullIdentical = hasLeft && hasRight && leftSize == rightSize && leftSha.equals(rightSha);

        int maxLen = Math.max(leftBytes.length, rightBytes.length);
        List<Integer> diffLines = new ArrayList<>();
        long diffBytes = 0L;

        StringBuilder leftSb = new StringBuilder(Math.max(64, (leftBytes.length / BYTES_PER_LINE + 1) * 78));
        StringBuilder rightSb = new StringBuilder(Math.max(64, (rightBytes.length / BYTES_PER_LINE + 1) * 78));

        int lineIdx = 0;
        for (int offset = 0; offset < maxLen; offset += BYTES_PER_LINE) {
            boolean lineHasDiff = false;
            int lineEnd = Math.min(maxLen, offset + BYTES_PER_LINE);
            for (int i = offset; i < lineEnd; i++) {
                boolean presentL = i < leftBytes.length;
                boolean presentR = i < rightBytes.length;
                if (presentL != presentR || (presentL && leftBytes[i] != rightBytes[i])) {
                    diffBytes++;
                    lineHasDiff = true;
                }
            }
            if (lineHasDiff) {
                diffLines.add(lineIdx);
            }

            if (offset < leftBytes.length) {
                appendHexLine(leftSb, offset, leftBytes, offset, Math.min(BYTES_PER_LINE, leftBytes.length - offset));
            } else {
                appendEmptyLine(leftSb, offset);
            }

            if (offset < rightBytes.length) {
                appendHexLine(rightSb, offset, rightBytes, offset, Math.min(BYTES_PER_LINE, rightBytes.length - offset));
            } else {
                appendEmptyLine(rightSb, offset);
            }
            lineIdx++;
        }

        if (maxLen == 0) {
            leftSb.append(hasLeft ? "(file kosong)" : "(tidak ada file Left)");
            rightSb.append(hasRight ? "(file kosong)" : "(tidak ada file Right)");
        } else {
            if (leftTruncated) {
                leftSb.append(String.format(
                    Locale.ROOT,
                    "... [terpotong: menampilkan %,d dari %,d byte]",
                    leftBytes.length,
                    leftSize
                ));
            }
            if (rightTruncated) {
                rightSb.append(String.format(
                    Locale.ROOT,
                    "... [terpotong: menampilkan %,d dari %,d byte]",
                    rightBytes.length,
                    rightSize
                ));
            }
        }

        return new HexDiffResult(
            leftSb.toString(),
            rightSb.toString(),
            diffLines,
            leftSize,
            rightSize,
            maxLen,
            diffBytes,
            leftTruncated,
            rightTruncated,
            leftSha,
            rightSha,
            fullIdentical
        );
    }

    public String computeSha256(Path file) throws IOException {
        if (file == null || !Files.isRegularFile(file)) {
            return "";
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[64 * 1024];
            try (InputStream is = Files.newInputStream(file)) {
                int read;
                while ((read = is.read(buf)) >= 0) {
                    md.update(buf, 0, read);
                }
            }
            byte[] digest = md.digest();
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(String.format(Locale.ROOT, "%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 tidak tersedia pada JVM", ex);
        }
    }

    private byte[] readPrefixBytes(Path file, int maxBytes) throws IOException {
        if (maxBytes <= 0) {
            return new byte[0];
        }
        try (InputStream is = Files.newInputStream(file)) {
            return is.readNBytes(maxBytes);
        }
    }

    private StringBuilder formatBytes(byte[] data) {
        StringBuilder sb = new StringBuilder(Math.max(64, (data.length / BYTES_PER_LINE + 1) * 78));
        for (int i = 0; i < data.length; i += BYTES_PER_LINE) {
            appendHexLine(sb, i, data, i, Math.min(BYTES_PER_LINE, data.length - i));
        }
        return sb;
    }

    private void appendHexLine(StringBuilder sb, long offset, byte[] data, int start, int length) {
        sb.append(String.format(Locale.ROOT, "%08X  ", offset));
        for (int j = 0; j < BYTES_PER_LINE; j++) {
            if (j == 8) {
                sb.append(' ');
            }
            if (j < length) {
                sb.append(String.format(Locale.ROOT, "%02X ", data[start + j]));
            } else {
                sb.append("   ");
            }
        }
        sb.append(" |");
        for (int j = 0; j < BYTES_PER_LINE; j++) {
            if (j < length) {
                int c = data[start + j] & 0xFF;
                sb.append(c >= 32 && c < 127 ? (char) c : '.');
            } else {
                sb.append(' ');
            }
        }
        sb.append("|\n");
    }

    private void appendEmptyLine(StringBuilder sb, long offset) {
        sb.append(String.format(Locale.ROOT, "%08X  ", offset));
        for (int j = 0; j < BYTES_PER_LINE; j++) {
            if (j == 8) {
                sb.append(' ');
            }
            sb.append("-- ");
        }
        sb.append(" |                |\n");
    }
}