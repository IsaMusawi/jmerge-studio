package com.jmerge.ui;

import com.jmerge.core.DiffEngine;
import javax.swing.JPanel;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.CubicCurve2D;
import java.util.ArrayList;
import java.util.List;

public class LinkingCanvas extends JPanel {
    private List<DiffEngine.DiffBlock> blocks = new ArrayList<>();

    public LinkingCanvas() {
        setPreferredSize(new Dimension(64, 400));
        setOpaque(false);
    }

    public void setBlocks(List<DiffEngine.DiffBlock> blocks) {
        this.blocks = blocks == null ? List.of() : blocks;
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setStroke(new BasicStroke(2f));
        int w = getWidth();
        int h = Math.max(getHeight(), 1);
        for (DiffEngine.DiffBlock b : blocks) {
            float yL = ((b.leftStart() % 50) / 50f) * h;
            float yR = ((b.rightStart() % 50) / 50f) * h;
            g2.setColor(switch (b.type()) {
                case INSERTED -> new Color(46, 160, 67, 190);
                case REMOVED -> new Color(248, 81, 73, 190);
                case CHANGED, CONFLICT -> new Color(88, 166, 255, 190);
                default -> new Color(139, 148, 158, 120);
            });
            CubicCurve2D curve = new CubicCurve2D.Float(0, yL, w * 0.5f, yL, w * 0.5f, yR, w, yR);
            g2.draw(curve);
        }
        g2.dispose();
    }
}
