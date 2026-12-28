package com.jmerge.parsers;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;

public class ImageParser {
    private static final int MAX_DIFF_REGIONS = 200;

    public record ImageDiffResult(BufferedImage overlay, int diffPixels, int totalPixels) {}

    public record ImageMetadata(
        String format,
        int width,
        int height,
        int bitsPerPixel,
        boolean hasAlpha,
        long fileSizeBytes
    ) {}

    public record DetailedImageDiffResult(
        BufferedImage overlay,
        BufferedImage heatmap,
        BufferedImage sideBySide,
        BufferedImage leftImage,
        BufferedImage rightImage,
        int diffPixels,
        int totalPixels,
        int maxChannelDelta,
        List<Rectangle> diffRegions,
        ImageMetadata leftMeta,
        ImageMetadata rightMeta,
        boolean sizeMismatch
    ) {}

    public ImageDiffResult diffImages(Path leftPath, Path rightPath) throws IOException {
        DetailedImageDiffResult detailed = diffImagesDetailed(leftPath, rightPath, 0);
        return new ImageDiffResult(detailed.overlay(), detailed.diffPixels(), detailed.totalPixels());
    }

    public BufferedImage readImage(Path path) throws IOException {
        if (path == null || !Files.isRegularFile(path)) {
            throw new IOException("File gambar tidak ditemukan: " + path);
        }
        BufferedImage img = ImageIO.read(path.toFile());
        if (img == null) {
            throw new IOException("Format gambar tidak didukung atau file rusak: " + path.getFileName());
        }
        return img;
    }

    public ImageMetadata readMetadata(Path path, BufferedImage img) {
        String format = detectFormat(path);
        long size = 0L;
        if (path != null && Files.isRegularFile(path)) {
            try {
                size = Files.size(path);
            } catch (IOException ignored) {
            }
        }
        if (img == null) {
            return new ImageMetadata(format, 0, 0, 0, false, size);
        }
        int bpp = img.getColorModel() != null ? img.getColorModel().getPixelSize() : 0;
        boolean hasAlpha = img.getColorModel() != null && img.getColorModel().hasAlpha();
        return new ImageMetadata(format, img.getWidth(), img.getHeight(), bpp, hasAlpha, size);
    }

    public DetailedImageDiffResult diffImagesDetailed(Path leftPath, Path rightPath, int tolerance) throws IOException {
        int tol = Math.max(0, Math.min(255, tolerance));
        BufferedImage left = readImage(leftPath);
        BufferedImage right = readImage(rightPath);
        ImageMetadata leftMeta = readMetadata(leftPath, left);
        ImageMetadata rightMeta = readMetadata(rightPath, right);

        int w = Math.max(left.getWidth(), right.getWidth());
        int h = Math.max(left.getHeight(), right.getHeight());
        boolean sizeMismatch = left.getWidth() != right.getWidth() || left.getHeight() != right.getHeight();

        BufferedImage overlay = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        BufferedImage heatmap = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);

        int cellSize = Math.max(16, Math.max(w, h) / 48);
        int gridCols = (w + cellSize - 1) / cellSize;
        int gridRows = (h + cellSize - 1) / cellSize;
        boolean[][] diffGrid = new boolean[gridRows][gridCols];

        int diffPixels = 0;
        int maxDelta = 0;

        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                boolean inL = x < left.getWidth() && y < left.getHeight();
                boolean inR = x < right.getWidth() && y < right.getHeight();

                if (!inL || !inR) {
                    diffPixels++;
                    maxDelta = 255;
                    int outColor = inL ? 0xFFFF9800 : 0xFFE91E63;
                    overlay.setRGB(x, y, outColor);
                    heatmap.setRGB(x, y, 0xFFFF1744);
                    diffGrid[y / cellSize][x / cellSize] = true;
                    continue;
                }

                int pL = left.getRGB(x, y);
                int pR = right.getRGB(x, y);
                int aL = (pL >>> 24) & 0xFF, rL = (pL >>> 16) & 0xFF, gL = (pL >>> 8) & 0xFF, bL = pL & 0xFF;
                int aR = (pR >>> 24) & 0xFF, rR = (pR >>> 16) & 0xFF, gR = (pR >>> 8) & 0xFF, bR = pR & 0xFF;

                int dA = Math.abs(aL - aR);
                int dR = Math.abs(rL - rR);
                int dG = Math.abs(gL - gR);
                int dB = Math.abs(bL - bR);
                int pixelMaxDelta = Math.max(Math.max(dA, dR), Math.max(dG, dB));
                if (pixelMaxDelta > maxDelta) {
                    maxDelta = pixelMaxDelta;
                }

                if (pixelMaxDelta > tol) {
                    diffPixels++;
                    // Merah terang untuk perbedaan besar, magenta/kuning-oranye agar tetap terlihat di latar gelap
                    int alpha = Math.min(255, 160 + (pixelMaxDelta * 95) / 255);
                    int rOut = 255;
                    int gOut = Math.max(0, 80 - pixelMaxDelta / 4);
                    int bOut = (dA > dR && dA > dG && dA > dB) ? 200 : 40;
                    overlay.setRGB(x, y, (alpha << 24) | (rOut << 16) | (gOut << 8) | bOut);
                    heatmap.setRGB(x, y, heatColor(pixelMaxDelta));
                    diffGrid[y / cellSize][x / cellSize] = true;
                } else {
                    int gray = (rL * 299 + gL * 587 + bL * 114) / 1000;
                    int dimmed = (gray + 255) / 3;
                    int alpha = Math.max(70, aL);
                    overlay.setRGB(x, y, (alpha << 24) | (dimmed << 16) | (dimmed << 8) | dimmed);
                    heatmap.setRGB(x, y, 0xFF0D1B2A);
                }
            }
        }

        BufferedImage sideBySide = createSideBySide(left, right);
        List<Rectangle> regions = extractDiffRegions(diffGrid, gridRows, gridCols, cellSize, w, h);

        return new DetailedImageDiffResult(
            overlay,
            heatmap,
            sideBySide,
            left,
            right,
            diffPixels,
            w * h,
            maxDelta,
            regions,
            leftMeta,
            rightMeta,
            sizeMismatch
        );
    }

    private BufferedImage createSideBySide(BufferedImage left, BufferedImage right) {
        int divider = 6;
        int totalW = left.getWidth() + divider + right.getWidth();
        int totalH = Math.max(left.getHeight(), right.getHeight());
        BufferedImage canvas = new BufferedImage(totalW, totalH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = canvas.createGraphics();
        try {
            g.setColor(new Color(45, 45, 48));
            g.fillRect(0, 0, totalW, totalH);
            g.drawImage(left, 0, 0, null);
            g.setColor(new Color(120, 144, 156));
            g.fillRect(left.getWidth(), 0, divider, totalH);
            g.drawImage(right, left.getWidth() + divider, 0, null);
        } finally {
            g.dispose();
        }
        return canvas;
    }

    private int heatColor(int delta) {
        float t = Math.max(0f, Math.min(1f, delta / 255f));
        int r, g, b;
        if (t < 0.33f) {
            float k = t / 0.33f;
            r = 0;
            g = Math.round(120 + 135 * k);
            b = 255;
        } else if (t < 0.66f) {
            float k = (t - 0.33f) / 0.33f;
            r = Math.round(255 * k);
            g = 255;
            b = Math.round(255 * (1f - k));
        } else {
            float k = (t - 0.66f) / 0.34f;
            r = 255;
            g = Math.round(255 * (1f - k));
            b = 0;
        }
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private List<Rectangle> extractDiffRegions(
        boolean[][] grid,
        int rows,
        int cols,
        int cellSize,
        int imgWidth,
        int imgHeight
    ) {
        boolean[][] visited = new boolean[rows][cols];
        List<Rectangle> regions = new ArrayList<>();
        int[][] dirs = {{-1, -1}, {-1, 0}, {-1, 1}, {0, -1}, {0, 1}, {1, -1}, {1, 0}, {1, 1}};

        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                if (!grid[r][c] || visited[r][c]) {
                    continue;
                }
                int minR = r, maxR = r, minC = c, maxC = c;
                Deque<int[]> queue = new ArrayDeque<>();
                queue.add(new int[]{r, c});
                visited[r][c] = true;

                while (!queue.isEmpty()) {
                    int[] cur = queue.poll();
                    int cr = cur[0], cc = cur[1];
                    if (cr < minR) minR = cr;
                    if (cr > maxR) maxR = cr;
                    if (cc < minC) minC = cc;
                    if (cc > maxC) maxC = cc;
                    for (int[] d : dirs) {
                        int nr = cr + d[0], nc = cc + d[1];
                        if (nr >= 0 && nr < rows && nc >= 0 && nc < cols && grid[nr][nc] && !visited[nr][nc]) {
                            visited[nr][nc] = true;
                            queue.add(new int[]{nr, nc});
                        }
                    }
                }

                int x = minC * cellSize;
                int y = minR * cellSize;
                int rw = Math.min(imgWidth - x, (maxC - minC + 1) * cellSize);
                int rh = Math.min(imgHeight - y, (maxR - minR + 1) * cellSize);
                regions.add(new Rectangle(x, y, Math.max(1, rw), Math.max(1, rh)));
            }
        }

        regions.sort(Comparator.comparingInt((Rectangle rect) -> rect.y).thenComparingInt(rect -> rect.x));
        if (regions.size() > MAX_DIFF_REGIONS) {
            return new ArrayList<>(regions.subList(0, MAX_DIFF_REGIONS));
        }
        return regions;
    }

    private String detectFormat(Path path) {
        if (path == null || !Files.isRegularFile(path)) {
            return "Unknown";
        }
        try (ImageInputStream iis = ImageIO.createImageInputStream(path.toFile())) {
            if (iis != null) {
                Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
                if (readers.hasNext()) {
                    ImageReader reader = readers.next();
                    try {
                        return reader.getFormatName().toUpperCase();
                    } finally {
                        reader.dispose();
                    }
                }
            }
        } catch (IOException ignored) {
        }
        String name = path.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot >= 0 ? name.substring(dot + 1).toUpperCase() : "Unknown";
    }
}