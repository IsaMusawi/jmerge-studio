package com.jmerge.parsers;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;

public class ImageParser {

    public record ImageDiffResult(BufferedImage overlay, int diffPixels, int totalPixels) {}

    public ImageDiffResult diffImages(Path leftPath, Path rightPath) throws IOException {
        BufferedImage left = ImageIO.read(leftPath.toFile());
        BufferedImage right = ImageIO.read(rightPath.toFile());

        int w = Math.max(left.getWidth(), right.getWidth());
        int h = Math.max(left.getHeight(), right.getHeight());
        BufferedImage overlay = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = overlay.createGraphics();
        g.drawImage(left, 0, 0, null);

        int diff = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int rgbL = (x < left.getWidth() && y < left.getHeight()) ? left.getRGB(x, y) : 0;
                int rgbR = (x < right.getWidth() && y < right.getHeight()) ? right.getRGB(x, y) : 0;
                if (rgbL != rgbR) {
                    diff++;
                    overlay.setRGB(x, y, new Color(255, 45, 85, 175).getRGB());
                }
            }
        }
        g.dispose();
        return new ImageDiffResult(overlay, diff, w * h);
    }
}
