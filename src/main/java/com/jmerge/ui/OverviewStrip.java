package com.jmerge.ui;

import com.jmerge.core.DiffEngine;
import javax.swing.JPanel;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleConsumer;

public class OverviewStrip extends JPanel {
    private List<DiffEngine.DiffBlock> blocks = new ArrayList<>();
    private final DoubleConsumer onJumpRatio;

    public OverviewStrip(DoubleConsumer onJumpRatio) {
        this.onJumpRatio = onJumpRatio;
        setPreferredSize(new Dimension(14, 400));
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (onJumpRatio != null && getHeight() > 0) {
                    onJumpRatio.accept((double) e.getY() / getHeight());
                }
            }
        });
    }

    public void setBlocks(List<DiffEngine.DiffBlock> blocks) {
        this.blocks = blocks == null ? List.of() : blocks;
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        g.setColor(new Color(30, 34, 42));
        g.fillRect(0, 0, getWidth(), getHeight());
        int h = Math.max(getHeight(), 1);
        for (DiffEngine.DiffBlock b : blocks) {
            int y = (int) (((b.leftStart() % 100) / 100.0) * h);
            g.setColor(switch (b.type()) {
                case INSERTED -> new Color(46, 160, 67);
                case REMOVED -> new Color(248, 81, 73);
                case CHANGED, CONFLICT -> new Color(88, 166, 255);
                default -> Color.GRAY;
            });
            g.fillRect(1, y, getWidth() - 2, 4);
        }
    }
}
