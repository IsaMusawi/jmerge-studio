package com.jmerge.parsers;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public class BinaryParser {

    public static final int BYTES_PER_ROW = 16;

    public record HexDiffRow(
        long offset,
        byte[] leftBytes,
        byte[] rightBytes,
        boolean[] diffMask,
        boolean hasDiff
    ) {}

    public record BinaryDiffResult(
        List<HexDiffRow> rows,
        long leftSize,
        long rightSize,
        long offset,
        int maxBytes,
        long diffByteCountInSlice,
        List<Integer> diffRowIndices,
        boolean truncated
    ) {}

    public String toHexDump(Path file, int maxBytes) throws IOException {
        if (file == null || !Files.isRegularFile(file) || maxBytes <= 0) {
            return "";
        }
        long fileSize = Files.size(file);
        byte[] data = readSlice(file, 0L, maxBytes);
        StringBuilder sb = new StringBuilder(data.length * 4 + 64);

        for (int i = 0; i < data.length; i += BYTES_PER_ROW) {
            int count = Math.min(BYTES_PER_ROW, data.length - i);
            sb.append(String.format(Locale.ROOT, "%08X  ", i));
            StringBuilder ascii = new StringBuilder(BYTES_PER_ROW);
            for (int j = 0; j < BYTES_PER_ROW; j++) {
                if (j < count) {
                    int v = data[i + j] & 0xFF;
                    sb.append(String.format(Locale.ROOT, "%02X ", v));
                    ascii.append((v >= 32 && v < 127) ? (char) v : '.');
                } else {
                    sb.append("   ");
                    ascii.append(' ');
                }
                if (j == 7) {
                    sb.append(' ');
                }
            }
            sb.append(" |").append(ascii).append("|\n");
        }
        if (fileSize > data.length) {
            sb.append(String.format(
                Locale.ROOT,
                "... (dipotong: menampilkan %,d dari %,d byte)\n",
                data.length,
                fileSize
            ));
        }
        return sb.toString();
    }

    public byte[] readSlice(Path file, long offset, int maxBytes) throws IOException {
        if (file == null || !Files.isRegularFile(file) || maxBytes <= 0) {
            return new byte[0];
        }
        long safeOffset = Math.max(0L, offset);
        try (FileChannel ch = FileChannel.open(file, StandardOpenOption.READ)) {
            long size = ch.size();
            if (safeOffset >= size) {
                return new byte[0];
            }
            int toRead = (int) Math.min(size - safeOffset, maxBytes);
            byte[] buffer = new byte[toRead];
            ByteBuffer bb = ByteBuffer.wrap(buffer);
            ch.position(safeOffset);
            while (bb.hasRemaining()) {
                int n = ch.read(bb);
                if (n < 0) {
                    break;
                }
            }
            int actual = bb.position();
            return actual == buffer.length ? buffer : Arrays.copyOf(buffer, actual);
        }
    }

    public BinaryDiffResult compareSlices(Path leftPath, Path rightPath, long offset, int maxBytes) throws IOException {
        long safeOffset = Math.max(0L, offset);
        int safeLimit = Math.max(BYTES_PER_ROW, maxBytes);

        long leftSize = (leftPath != null && Files.isRegularFile(leftPath)) ? Files.size(leftPath) : 0L;
        long rightSize = (rightPath != null && Files.isRegularFile(rightPath)) ? Files.size(rightPath) : 0L;

        byte[] left = readSlice(leftPath, safeOffset, safeLimit);
        byte[] right = readSlice(rightPath, safeOffset, safeLimit);

        int sliceLen = Math.max(left.length, right.length);
        int rowCount = (sliceLen + BYTES_PER_ROW - 1) / BYTES_PER_ROW;

        List<HexDiffRow> rows = new ArrayList<>(Math.max(1, rowCount));
        List<Integer> diffRows = new ArrayList<>();
        long diffBytes = 0L;

        for (int r = 0; r < rowCount; r++) {
            int start = r * BYTES_PER_ROW;
            int lEnd = Math.min(left.length, start + BYTES_PER_ROW);
            int rEnd = Math.min(right.length, start + BYTES_PER_ROW);

            byte[] lRow = start < lEnd ? Arrays.copyOfRange(left, start, lEnd) : new byte[0];
            byte[] rRow = start < rEnd ? Arrays.copyOfRange(right, start, rEnd) : new byte[0];
            int maxCols = Math.max(lRow.length, rRow.length);

            boolean[] mask = new boolean[BYTES_PER_ROW];
            boolean rowHasDiff = false;
            for (int c = 0; c < maxCols; c++) {
                boolean hasL = c < lRow.length;
                boolean hasR = c < rRow.length;
                boolean diff = !hasL || !hasR || lRow[c] != rRow[c];
                if (diff) {
                    mask[c] = true;
                    rowHasDiff = true;
                    diffBytes++;
                }
            }

            if (rowHasDiff) {
                diffRows.add(r);
            }
            rows.add(new HexDiffRow(safeOffset + start, lRow, rRow, mask, rowHasDiff));
        }

        boolean truncated = (safeOffset + safeLimit < leftSize) || (safeOffset + safeLimit < rightSize);
        return new BinaryDiffResult(rows, leftSize, rightSize, safeOffset, safeLimit, diffBytes, diffRows, truncated);
    }

    public static String formatOffset(long offset) {
        return String.format(Locale.ROOT, "%08X", Math.max(0L, offset));
    }

    public static String formatHexRow(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder(BYTES_PER_ROW * 3);
        for (int i = 0; i < BYTES_PER_ROW; i++) {
            if (i < bytes.length) {
                sb.append(String.format(Locale.ROOT, "%02X ", bytes[i] & 0xFF));
            } else {
                sb.append("   ");
            }
            if (i == 7) {
                sb.append(' ');
            }
        }
        return sb.toString();
    }

    public static String formatAsciiRow(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder(BYTES_PER_ROW);
        for (byte b : bytes) {
            int v = b & 0xFF;
            sb.append((v >= 32 && v < 127) ? (char) v : '.');
        }
        return sb.toString();
    }
}