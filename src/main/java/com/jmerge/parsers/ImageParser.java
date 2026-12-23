package com.jmerge.parsers;

import javax.imageio.ImageIO;
import java.awt.AlphaComposite;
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
import java.util.List;
import java.util.Locale;

public class ImageParser {

    private static final int MAX_DIFF_REGIONS = 250;
    private static final int OVERLAY_DIFF_ARGB = new Color(255, 45, 85, 185).getRGB();
    private static final int OVERLAY_ONLY_LEFT_ARGB = new Color(235, 70, 90, 200).getRGB();
    private static final int OVERLAY_ONLY_RIGHT_ARGB = new Color(46, 204, 113, 195).getRGB();
    private static final int MASK_BG_DARK = new Color(28, 30, 36, 255).getRGB();
    private static final int MASK_DIFF = new Color(255, 70, 105, 255).getRGB();
    private static final int MASK_ONLY_RIGHT = new Color(64, 210, 130, 255).getRGB();

    public record ImageDiffResult(BufferedImage overlay, int diffPixels, int totalPixels) {}

    public record DetailedImageDiffResult(
        BufferedImage leftImage,
        BufferedImage rightImage,
        BufferedImage overlayImage,
        BufferedImage diffMaskImage,
        int width,
        int height,
        int leftWidth,
        int leftHeight,
        int rightWidth,
        int rightHeight,
        int diffPixels,
        int totalPixels,
        int tolerance,
        List<Rectangle> diffRegions
    ) {}

    public ImageDiffResult diffImages(Path leftPath, Path rightPath) throws IOException {
        DetailedImageDiffResult res = diffImagesDetailed(leftPath, rightPath, 0);
        return new ImageDiffResult(res.overlayImage(), res.diffPixels(), res.totalPixels());
    }

    public BufferedImage readImageOrThrow(Path path, String sideLabel) throws IOException {
        if (path == null || !Files.isRegularFile(path)) {
            throw new IOException("File gambar " + sideLabel + " tidak ditemukan: " + path);
        }
        BufferedImage img = ImageIO.read(path.toFile());
        if (img == null) {
            throw new IOException("Format gambar " + sideLabel + " tidak didukung atau rusak: " + path.getFileName());
        }
        return toArgb(img);
    }

    public DetailedImageDiffResult diffImagesDetailed(Path leftPath, Path rightPath, int tolerance) throws IOException {
        BufferedImage left = readImageOrThrow(leftPath, "Left");
        BufferedImage right = readImageOrThrow(rightPath, "Right");
        return diffLoadedImages(left, right, tolerance);
    }

    public DetailedImageDiffResult diffLoadedImages(BufferedImage leftRaw, BufferedImage rightRaw, int tolerance) {
        if (leftRaw == null || rightRaw == null) {
            throw new IllegalArgumentException("Gambar Left dan Right tidak boleh null.");
        }
        int tol = Math.max(0, Math.min(255, tolerance));
        BufferedImage left = toArgb(leftRaw);
        BufferedImage right = toArgb(rightRaw);

        int lw = left.getWidth();
        int lh = left.getHeight();
        int rw = right.getWidth();
        int rh = right.getHeight();

        int w = Math.max(lw, rw);
        int h = Math.max(lh, rh);

        int[] leftPixels = left.getRGB(0, 0, lw, lh, null, 0, lw);
        int[] rightPixels = right.getRGB(0, 0, rw, rh, null, 0, rw);

        int[] overlayBuf = new int[w * h];
        int[] maskBuf = new int[w * h];

        int tileSize = Math.max(8, Math.min(32, Math.max(w, h) / 64));
        int gridW = (w + tileSize - 1) / tileSize;
        int gridH = (h + tileSize - 1) / tileSize;
        boolean[] diffTiles = new boolean[gridW * gridH];

        int diffCount = 0;

        for (int y = 0; y < h; y++) {
            int rowBase = y * w;
            int ty = y / tileSize;
            for (int x = 0; x < w; x++) {
                boolean inL = x < lw && y < lh;
                boolean inR = x < rw && y < rh;
                int idx = rowBase + x;

                if (inL && inR) {
                    int pL = leftPixels[y * lw + x];
                    int pR = rightPixels[y * rw + x];
                    if (isDifferent(pL, pR, tol)) {
                        diffCount++;
                        overlayBuf[idx] = blendPixel(pL, OVERLAY_DIFF_ARGB);
                        maskBuf[idx] = MASK_DIFF;
                        diffTiles[ty * gridW + (x / tileSize)] = true;
                    } else {
                        overlayBuf[idx] = pL;
                        maskBuf[idx] = MASK_BG_DARK;
                    }
                } else if (inL) {
                    int pL = leftPixels[y * lw + x];
                    diffCount++;
                    overlayBuf[idx] = blendPixel(pL, OVERLAY_ONLY_LEFT_ARGB);
                    maskBuf[idx] = MASK_DIFF;
                    diffTiles[ty * gridW + (x / tileSize)] = true;
                } else if (inR) {
                    int pR = rightPixels[y * rw + x];
                    diffCount++;
                    overlayBuf[idx] = blendPixel(pR, OVERLAY_ONLY_RIGHT_ARGB);
                    maskBuf[idx] = MASK_ONLY_RIGHT;
                    diffTiles[ty * gridW + (x / tileSize)] = true;
                } else {
                    overlayBuf[idx] = 0;
                    maskBuf[idx] = MASK_BG_DARK;
                }
            }
        }

        BufferedImage overlay = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        overlay.setRGB(0, 0, w, h, overlayBuf, 0, w);

        BufferedImage diffMask = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        diffMask.setRGB(0, 0, w, h, maskBuf, 0, w);

        List<Rectangle> regions = extractDiffRegions(diffTiles, maskBuf, w, h, gridW, gridH, tileSize);

        return new DetailedImageDiffResult(
            left,
            right,
            overlay,
            diffMask,
            w,
            h,
            lw,
            lh,
            rw,
            rh,
            diffCount,
            w * h,
            tol,
            regions
        );
    }

    public BufferedImage createBlendedImage(DetailedImageDiffResult diff, float rightRatio) {
        float ratio = Math.max(0.0f, Math.min(1.0f, rightRatio));
        BufferedImage blended = new BufferedImage(diff.width(), diff.height(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = blended.createGraphics();
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 1.0f - ratio));
        g.drawImage(diff.leftImage(), 0, 0, null);
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, ratio));
        g.drawImage(diff.rightImage(), 0, 0, null);
        g.dispose();
        return blended;
    }

    public static boolean isSupportedImageExtension(Path path) {
        if (path == null || path.getFileName() == null) {
            return false;
        }
        String lower = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")
            || lower.endsWith(".bmp") || lower.endsWith(".gif") || lower.endsWith(".wbmp");
    }

    private List<Rectangle> extractDiffRegions(
        boolean[] diffTiles,
        int[] maskBuf,
        int imgW,
        int imgH,
        int gridW,
        int gridH,
        int tileSize
    ) {
        boolean[] visited = new boolean[diffTiles.length];
        List<Rectangle> regions = new ArrayList<>();
        Deque<int[]> queue = new ArrayDeque<>();

        for (int ty = 0; ty < gridH; ty++) {
            for (int tx = 0; tx < gridW; tx++) {
                int startIdx = ty * gridW + tx;
                if (!diffTiles[startIdx] || visited[startIdx]) {
                    continue;
                }
                visited[startIdx] = true;
                queue.add(new int[]{tx, ty});

                int minTx = tx, maxTx = tx;
                int minTy = ty, maxTy = ty;

                while (!queue.isEmpty()) {
                    int[] cur = queue.poll();
                    int cx = cur[0];
                    int cy = cur[1];
                    if (cx < minTx) minTx = cx;
                    if (cx > maxTx) maxTx = cx;
                    if (cy < minTy) minTy = cy;
                    if (cy > maxTy) maxTy = cy;

                    for (int dy = -1; dy <= 1; dy++) {
                        int ny = cy + dy;
                        if (ny < 0 || ny >= gridH) continue;
                        for (int dx = -1; dx <= 1; dx++) {
                            if (dx == 0 && dy == 0) continue;
                            int nx = cx + dx;
                            if (nx < 0 || nx >= gridW) continue;
                            int nIdx = ny * gridW + nx;
                            if (diffTiles[nIdx] && !visited[nIdx]) {
                                visited[nIdx] = true;
                                queue.add(new int[]{nx, ny});
                            }
                        }
                    }
                }

                int bx0 = minTx * tileSize;
                int by0 = minTy * tileSize;
                int bx1 = Math.min(imgW - 1, (maxTx + 1) * tileSize - 1);
                int by1 = Math.min(imgH - 1, (maxTy + 1) * tileSize - 1);

                Rectangle tightened = tightenBounds(maskBuf, imgW, bx0, by0, bx1, by1);
                if (tightened != null) {
                    regions.add(tightened);
                }
            }
        }

        regions.sort(Comparator.comparingInt((Rectangle r) -> r.y).thenComparingInt(r -> r.x));
        if (regions.size() > MAX_DIFF_REGIONS) {
            return new ArrayList<>(regions.subList(0, MAX_DIFF_REGIONS));
        }
        return regions;
    }

    private Rectangle tightenBounds(int[] maskBuf, int imgW, int x0, int y0, int x1, int y1) {
        int minX = x1, maxX = x0, minY = y1, maxY = y0;
        boolean found = false;
        for (int y = y0; y <= y1; y++) {
            int rowBase = y * imgW;
            for (int x = x0; x <= x1; x++) {
                if (maskBuf[rowBase + x] != MASK_BG_DARK) {
                    found = true;
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (!found) {
            return null;
        }
        return new Rectangle(minX, minY, (maxX - minX) + 1, (maxY - minY) + 1);
    }

    private static boolean isDifferent(int pL, int pR, int tolerance) {
        if (pL == pR) {
            return false;
        }
        if (tolerance == 0) {
            return true;
        }
        int da = Math.abs(((pL >>> 24) & 0xFF) - ((pR >>> 24) & 0xFF));
        int dr = Math.abs(((pL >>> 16) & 0xFF) - ((pR >>> 16) & 0xFF));
        int dg = Math.abs(((pL >>> 8) & 0xFF) - ((pR >>> 8) & 0xFF));
        int db = Math.abs((pL & 0xFF) - (pR & 0xFF));
        return da > tolerance || dr > tolerance || dg > tolerance || db > tolerance;
    }

    private static int blendPixel(int dst, int src) {
        int sa = (src >>> 24) & 0xFF;
        if (sa == 0) return dst;
        if (sa == 255) return src;
        int invA = 255 - sa;
        int da = (dst >>> 24) & 0xFF;
        int dr = (dst >>> 16) & 0xFF;
        int dg = (dst >>> 8) & 0xFF;
        int db = dst & 0xFF;

        int sr = (src >>> 16) & 0xFF;
        int sg = (src >>> 8) & 0xFF;
        int sb = src & 0xFF;

        int outA = sa + ((da * invA + 127) / 255);
        int outR = (sr * sa + dr * invA + 127) / 255;
        int outG = (sg * sa + dg * invA + 127) / 255;
        int outB = (sb * sa + db * invA + 127) / 255;
        return (Math.min(255, outA) << 24)
            | (Math.min(255, outR) << 16)
            | (Math.min(255, outG) << 8)
            | Math.min(255, outB);
    }

    private static BufferedImage toArgb(BufferedImage src) {
        if (src.getType() == BufferedImage.TYPE_INT_ARGB) {
            return src;
        }
        BufferedImage copy = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = copy.createGraphics();
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return copy;
    }
}