package com.jmerge.ui;

import com.jmerge.core.DiffEngine;

import javax.swing.JPanel;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.function.DoubleConsumer;

public class OverviewStrip extends JPanel {

    private List<DiffEngine.DiffBlock> blocks = List.of();
    private List<DiffEngine.DiffBlock> overlayConflicts = List.of();
    private int totalLines = 1;
    private double viewStartRatio = 0.0;
    private double viewExtentRatio = 1.0;
    private int activeBlockIndex = -1;
    private boolean useRightCoordinates = false;

    private final DoubleConsumer onJumpRatio;

    public OverviewStrip(DoubleConsumer onJumpRatio) {
        this.onJumpRatio = onJumpRatio;
        setPreferredSize(new Dimension(16, 400));
        setMinimumSize(new Dimension(14, 100));
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setToolTipText("Peta perubahan — klik atau seret untuk melompat");

        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                emitJump(e.getY());
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                emitJump(e.getY());
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    private void emitJump(int y) {
        if (onJumpRatio != null && getHeight() > 0) {
            double ratio = Math.max(0.0, Math.min(1.0, (double) y / getHeight()));
            onJumpRatio.accept(ratio);
        }
    }

    public void setBlocks(List<DiffEngine.DiffBlock> blocks) {
        this.blocks = blocks == null ? List.of() : List.copyOf(blocks);
        repaint();
    }

    public void setOverlayConflicts(List<DiffEngine.DiffBlock> conflicts) {
        this.overlayConflicts = conflicts == null ? List.of() : List.copyOf(conflicts);
        repaint();
    }

    public void setLineCounts(int leftLines, int rightLines) {
        this.totalLines = Math.max(1, Math.max(leftLines, rightLines));
        repaint();
    }

    public void setLineCounts(int leftLines, int centerLines, int rightLines) {
        this.totalLines = Math.max(1, Math.max(leftLines, Math.max(centerLines, rightLines)));
        repaint();
    }

    public void setUseRightCoordinates(boolean useRight) {
        this.useRightCoordinates = useRight;
        repaint();
    }

    public void setViewportRatio(double startRatio, double extentRatio) {
        double s = Math.max(0.0, Math.min(1.0, startRatio));
        double ext = Math.max(0.02, Math.min(1.0, extentRatio));
        if (Math.abs(this.viewStartRatio - s) > 0.001 || Math.abs(this.viewExtentRatio - ext) > 0.001) {
            this.viewStartRatio = s;
            this.viewExtentRatio = ext;
            repaint();
        }
    }

    public void setActiveBlockIndex(int index) {
        if (this.activeBlockIndex != index) {
            this.activeBlockIndex = index;
            repaint();
        }
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);

        boolean dark = LinkingCanvas.isDarkTheme();
        int w = getWidth();
        int h = Math.max(getHeight(), 1);

        // Background track
        g2.setColor(dark ? new Color(28, 32, 39) : new Color(230, 234, 240));
        g2.fillRect(0, 0, w, h);

        // Visible viewport box
        int vpY = (int) Math.round(viewStartRatio * h);
        int vpH = Math.max(8, (int) Math.round(viewExtentRatio * h));
        if (vpY + vpH > h) {
            vpY = Math.max(0, h - vpH);
        }
        g2.setColor(dark ? new Color(255, 255, 255, 24) : new Color(0, 0, 0, 20));
        g2.fillRect(0, vpY, w, vpH);
        g2.setColor(dark ? new Color(180, 195, 220, 75) : new Color(80, 95, 120, 75));
        g2.drawRect(0, vpY, w - 1, Math.max(1, vpH - 1));

        int denom = Math.max(1, totalLines);
        for (int i = 0; i < blocks.size(); i++) {
            DiffEngine.DiffBlock b = blocks.get(i);
            int startLine = resolveStartLine(b);
            int endLine = resolveEndLine(b, startLine);

            int y = (int) Math.floor((startLine / (double) denom) * h);
            int barH = Math.max(3, (int) Math.ceil(((endLine - startLine) / (double) denom) * h));
            if (y >= h) y = h - 3;

            Color c = LinkingCanvas.colorForType(b.type(), dark);
            g2.setColor(i == activeBlockIndex ? c.brighter() : c);
            g2.fillRect(2, y, Math.max(2, w - 4), barH);

            if (i == activeBlockIndex) {
                g2.setColor(dark ? Color.WHITE : Color.BLACK);
                g2.drawRect(1, Math.max(0, y - 1), Math.max(2, w - 3), barH + 1);
            }
        }

        // Unresolved 3-way conflict markers overlay
        if (!overlayConflicts.isEmpty()) {
            Color conflictColor = LinkingCanvas.colorForType(DiffEngine.ChangeType.CONFLICT, dark);
            g2.setColor(conflictColor);
            for (DiffEngine.DiffBlock cBlock : overlayConflicts) {
                int y = (int) Math.floor((cBlock.baseStart() / (double) denom) * h);
                int barH = Math.max(4, (int) Math.ceil(((cBlock.baseEnd() - cBlock.baseStart()) / (double) denom) * h));
                if (y >= h) y = h - 4;
                g2.fillRect(1, y, Math.max(2, w - 2), barH);
            }
        }

        g2.dispose();
    }

    private int resolveStartLine(DiffEngine.DiffBlock b) {
        if (b.type() == DiffEngine.ChangeType.INSERTED) {
            return b.rightStart();
        }
        return useRightCoordinates ? b.rightStart() : b.leftStart();
    }

    private int resolveEndLine(DiffEngine.DiffBlock b, int startLine) {
        int rawEnd;
        if (b.type() == DiffEngine.ChangeType.INSERTED) {
            rawEnd = b.rightEnd();
        } else if (b.type() == DiffEngine.ChangeType.REMOVED) {
            rawEnd = b.leftEnd();
        } else {
            int lSpan = Math.max(0, b.leftEnd() - b.leftStart());
            int rSpan = Math.max(0, b.rightEnd() - b.rightStart());
            rawEnd = startLine + Math.max(lSpan, rSpan);
        }
        return Math.max(startLine + 1, rawEnd);
    }
}