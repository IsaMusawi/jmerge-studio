package com.jmerge.ui;

import com.jmerge.core.DiffEngine;
import com.jmerge.core.SyncLinkManager;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rtextarea.RTextScrollPane;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.text.BadLocationException;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.CubicCurve2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.IntConsumer;

public class LinkingCanvas extends JPanel {

    public enum CopyDirection { LEFT_TO_RIGHT, RIGHT_TO_LEFT }

    private List<DiffEngine.DiffBlock> blocks = List.of();
    private List<SyncLinkManager.SyncLink> syncLinks = List.of();

    private RSyntaxTextArea leftArea;
    private RSyntaxTextArea rightArea;
    private boolean canCopyRight = false; // LEFT_TO_RIGHT button (->)
    private boolean canCopyLeft = false;  // RIGHT_TO_LEFT button (<-)

    private int activeBlockIndex = -1;
    private int hoveredBlockIndex = -1;
    private boolean hoveringToRightBtn = false;
    private boolean hoveringToLeftBtn = false;

    private final List<RenderedBlock> renderedBlocks = new ArrayList<>();
    private Rectangle2D.Float activeToRightBtn = null;
    private Rectangle2D.Float activeToLeftBtn = null;

    private BiConsumer<DiffEngine.DiffBlock, CopyDirection> onBlockAction;
    private IntConsumer onBlockClicked;

    public LinkingCanvas() {
        this(68);
    }

    public LinkingCanvas(int preferredWidth) {
        setPreferredSize(new Dimension(preferredWidth, 400));
        setMinimumSize(new Dimension(Math.min(48, preferredWidth), 100));
        setOpaque(true);

        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                updateHover(e.getPoint());
            }

            @Override
            public void mouseExited(MouseEvent e) {
                if (hoveredBlockIndex != -1 || hoveringToRightBtn || hoveringToLeftBtn) {
                    hoveredBlockIndex = -1;
                    hoveringToRightBtn = false;
                    hoveringToLeftBtn = false;
                    setCursor(Cursor.getDefaultCursor());
                    repaint();
                }
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                Point pt = e.getPoint();
                if (hoveredBlockIndex >= 0 && hoveredBlockIndex < blocks.size()) {
                    DiffEngine.DiffBlock block = blocks.get(hoveredBlockIndex);
                    if (canCopyRight && activeToRightBtn != null && activeToRightBtn.contains(pt)) {
                        if (onBlockAction != null) {
                            onBlockAction.accept(block, CopyDirection.LEFT_TO_RIGHT);
                        }
                        return;
                    }
                    if (canCopyLeft && activeToLeftBtn != null && activeToLeftBtn.contains(pt)) {
                        if (onBlockAction != null) {
                            onBlockAction.accept(block, CopyDirection.RIGHT_TO_LEFT);
                        }
                        return;
                    }
                    if (onBlockClicked != null) {
                        onBlockClicked.accept(hoveredBlockIndex);
                    }
                }
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    public void bindEditors(
        RSyntaxTextArea leftArea,
        RTextScrollPane leftScroll,
        RSyntaxTextArea rightArea,
        RTextScrollPane rightScroll,
        boolean canCopyLeft,
        boolean canCopyRight
    ) {
        this.leftArea = leftArea;
        this.rightArea = rightArea;
        this.canCopyLeft = canCopyLeft;
        this.canCopyRight = canCopyRight;

        if (leftScroll != null) {
            leftScroll.getViewport().addChangeListener(e -> repaint());
        }
        if (rightScroll != null) {
            rightScroll.getViewport().addChangeListener(e -> repaint());
        }
        repaint();
    }

    public void setCopyPermissions(boolean canCopyLeft, boolean canCopyRight) {
        this.canCopyLeft = canCopyLeft;
        this.canCopyRight = canCopyRight;
        repaint();
    }

    public void setOnBlockAction(BiConsumer<DiffEngine.DiffBlock, CopyDirection> handler) {
        this.onBlockAction = handler;
    }

    public void setOnBlockClicked(IntConsumer handler) {
        this.onBlockClicked = handler;
    }

    public void setBlocks(List<DiffEngine.DiffBlock> blocks) {
        this.blocks = blocks == null ? List.of() : List.copyOf(blocks);
        if (hoveredBlockIndex >= this.blocks.size()) {
            hoveredBlockIndex = -1;
        }
        if (activeBlockIndex >= this.blocks.size()) {
            activeBlockIndex = -1;
        }
        repaint();
    }

    public void setSyncLinks(List<SyncLinkManager.SyncLink> links) {
        this.syncLinks = links == null ? List.of() : List.copyOf(links);
        repaint();
    }

    public void setActiveBlockIndex(int index) {
        if (this.activeBlockIndex != index) {
            this.activeBlockIndex = index;
            repaint();
        }
    }

    private void updateHover(Point pt) {
        int found = -1;
        boolean overRight = false;
        boolean overLeft = false;

        if (hoveredBlockIndex >= 0) {
            if (canCopyRight && activeToRightBtn != null && activeToRightBtn.contains(pt)) {
                found = hoveredBlockIndex;
                overRight = true;
            } else if (canCopyLeft && activeToLeftBtn != null && activeToLeftBtn.contains(pt)) {
                found = hoveredBlockIndex;
                overLeft = true;
            }
        }

        if (found < 0) {
            for (int i = renderedBlocks.size() - 1; i >= 0; i--) {
                RenderedBlock rb = renderedBlocks.get(i);
                if (rb.shape().contains(pt) || rb.hitBand().contains(pt)) {
                    found = rb.index();
                    break;
                }
            }
        }

        if (found != hoveredBlockIndex || overRight != hoveringToRightBtn || overLeft != hoveringToLeftBtn) {
            hoveredBlockIndex = found;
            hoveringToRightBtn = overRight;
            hoveringToLeftBtn = overLeft;
            setCursor(found >= 0 ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : Cursor.getDefaultCursor());
            setToolTipText(buildTooltip(found, overLeft, overRight));
            repaint();
        }
    }

    private String buildTooltip(int index, boolean overLeft, boolean overRight) {
        if (overRight) return "Salin blok ini ke kanan (→)";
        if (overLeft) return "Salin blok ini ke kiri (←)";
        if (index < 0 || index >= blocks.size()) return null;
        DiffEngine.DiffBlock b = blocks.get(index);
        return b.type().name() + "  L:" + (b.leftStart() + 1) + "-" + Math.max(b.leftStart() + 1, b.leftEnd())
            + " ↔ R:" + (b.rightStart() + 1) + "-" + Math.max(b.rightStart() + 1, b.rightEnd());
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        boolean dark = isDarkTheme();
        int w = getWidth();
        int h = Math.max(getHeight(), 1);

        g2.setColor(dark ? new Color(36, 40, 48) : new Color(240, 243, 247));
        g2.fillRect(0, 0, w, h);

        renderedBlocks.clear();
        activeToRightBtn = null;
        activeToLeftBtn = null;

        if (leftArea == null || rightArea == null) {
            g2.dispose();
            return;
        }

        // 1. Draw Sync Link anchor lines beneath diff ribbons
        if (!syncLinks.isEmpty()) {
            g2.setColor(dark ? new Color(227, 179, 65, 220) : new Color(180, 120, 0, 220));
            g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 10f, new float[]{4f, 3f}, 0f));
            for (SyncLinkManager.SyncLink link : syncLinks) {
                float yL = lineMidY(leftArea, link.leftLine());
                float yR = lineMidY(rightArea, link.rightLine());
                if ((yL < -20 && yR < -20) || (yL > h + 20 && yR > h + 20)) {
                    continue;
                }
                g2.draw(new CubicCurve2D.Float(0, yL, w * 0.45f, yL, w * 0.55f, yR, w, yR));
                drawDiamond(g2, 4, yL, 3);
                drawDiamond(g2, w - 4, yR, 3);
            }
        }

        // 2. Draw Bezier ribbons for each diff block
        float c1x = w * 0.45f;
        float c2x = w * 0.55f;

        for (int i = 0; i < blocks.size(); i++) {
            DiffEngine.DiffBlock b = blocks.get(i);
            float lTop = lineTopY(leftArea, b.leftStart());
            float lBot = b.leftEnd() > b.leftStart() ? lineTopY(leftArea, b.leftEnd()) : lTop + 1.5f;
            float rTop = lineTopY(rightArea, b.rightStart());
            float rBot = b.rightEnd() > b.rightStart() ? lineTopY(rightArea, b.rightEnd()) : rTop + 1.5f;

            float minY = Math.min(lTop, rTop);
            float maxY = Math.max(lBot, rBot);
            if (maxY < -40 || minY > h + 40) {
                continue;
            }

            Path2D.Float ribbon = new Path2D.Float();
            ribbon.moveTo(0, lTop);
            ribbon.curveTo(c1x, lTop, c2x, rTop, w, rTop);
            ribbon.lineTo(w, rBot);
            ribbon.curveTo(c2x, rBot, c1x, lBot, 0, lBot);
            ribbon.closePath();

            boolean isActive = i == activeBlockIndex;
            boolean isHovered = i == hoveredBlockIndex;

            int fillAlpha = isHovered ? (dark ? 115 : 100) : (isActive ? (dark ? 95 : 85) : (dark ? 58 : 50));
            int strokeAlpha = (isHovered || isActive) ? 245 : 185;
            Color baseColor = colorForType(b.type(), dark);

            g2.setColor(withAlpha(baseColor, fillAlpha));
            g2.fill(ribbon);

            g2.setColor(withAlpha(baseColor, strokeAlpha));
            g2.setStroke(new BasicStroke((isHovered || isActive) ? 1.8f : 1.0f));
            g2.draw(new CubicCurve2D.Float(0, lTop, c1x, lTop, c2x, rTop, w, rTop));
            g2.draw(new CubicCurve2D.Float(0, lBot, c1x, lBot, c2x, rBot, w, rBot));

            float bandTop = Math.min(lTop, rTop) - 4f;
            float bandH = Math.max(18f, Math.max(lBot, rBot) - Math.min(lTop, rTop) + 8f);
            Rectangle2D.Float hitBand = new Rectangle2D.Float(0, bandTop, w, bandH);
            renderedBlocks.add(new RenderedBlock(i, ribbon, hitBand, lTop, lBot, rTop, rBot));
        }

        // 3. Draw hover action buttons (<- and ->) on the hovered block
        if (hoveredBlockIndex >= 0 && (canCopyLeft || canCopyRight)) {
            for (RenderedBlock rb : renderedBlocks) {
                if (rb.index() != hoveredBlockIndex) continue;
                float midY = ((rb.lTop() + rb.lBot()) * 0.5f + (rb.rTop() + rb.rBot()) * 0.5f) * 0.5f;
                float clampedY = Math.max(12f, Math.min(h - 12f, midY));
                drawCopyPills(g2, w, clampedY, dark);
                break;
            }
        }

        g2.dispose();
    }

    private void drawCopyPills(Graphics2D g2, int w, float midY, boolean dark) {
        float btnW = 19f;
        float btnH = 18f;
        float gap = 3f;

        if (canCopyLeft && canCopyRight) {
            float totalW = btnW * 2 + gap;
            float startX = (w - totalW) * 0.5f;
            activeToLeftBtn = new Rectangle2D.Float(startX, midY - btnH * 0.5f, btnW, btnH);
            activeToRightBtn = new Rectangle2D.Float(startX + btnW + gap, midY - btnH * 0.5f, btnW, btnH);
            drawPillButton(g2, activeToLeftBtn, "←", hoveringToLeftBtn, dark);
            drawPillButton(g2, activeToRightBtn, "→", hoveringToRightBtn, dark);
        } else if (canCopyRight) {
            activeToRightBtn = new Rectangle2D.Float((w - btnW) * 0.5f, midY - btnH * 0.5f, btnW, btnH);
            drawPillButton(g2, activeToRightBtn, "→", hoveringToRightBtn, dark);
        } else if (canCopyLeft) {
            activeToLeftBtn = new Rectangle2D.Float((w - btnW) * 0.5f, midY - btnH * 0.5f, btnW, btnH);
            drawPillButton(g2, activeToLeftBtn, "←", hoveringToLeftBtn, dark);
        }
    }

    private void drawPillButton(Graphics2D g2, Rectangle2D.Float rect, String arrow, boolean hot, boolean dark) {
        Color bg = hot
            ? (dark ? new Color(65, 132, 228) : new Color(33, 102, 210))
            : (dark ? new Color(55, 62, 74, 240) : new Color(255, 255, 255, 240));
        Color border = dark ? new Color(130, 145, 165) : new Color(120, 130, 145);
        Color fg = hot ? Color.WHITE : (dark ? new Color(235, 240, 248) : new Color(35, 40, 50));

        g2.setColor(bg);
        g2.fillRoundRect((int) rect.x, (int) rect.y, (int) rect.width, (int) rect.height, 6, 6);
        g2.setColor(border);
        g2.setStroke(new BasicStroke(1f));
        g2.drawRoundRect((int) rect.x, (int) rect.y, (int) rect.width, (int) rect.height, 6, 6);

        g2.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 11));
        FontMetrics fm = g2.getFontMetrics();
        int tx = (int) (rect.x + (rect.width - fm.stringWidth(arrow)) * 0.5f);
        int ty = (int) (rect.y + (rect.height + fm.getAscent() - fm.getDescent()) * 0.5f);
        g2.setColor(fg);
        g2.drawString(arrow, tx, ty);
    }

    private void drawDiamond(Graphics2D g2, float cx, float cy, float r) {
        Path2D.Float d = new Path2D.Float();
        d.moveTo(cx, cy - r);
        d.lineTo(cx + r, cy);
        d.lineTo(cx, cy + r);
        d.lineTo(cx - r, cy);
        d.closePath();
        g2.fill(d);
    }

    private float lineTopY(RSyntaxTextArea area, int line) {
        int lineCount = Math.max(1, area.getLineCount());
        int lh = Math.max(1, area.getLineHeight());
        try {
            double yDoc;
            if (line <= 0) {
                Rectangle2D r = area.modelToView2D(0);
                yDoc = r != null ? r.getY() : 0.0;
            } else if (line >= lineCount) {
                int lastStart = area.getLineStartOffset(lineCount - 1);
                int lastEnd = Math.max(lastStart, area.getLineEndOffset(lineCount - 1) - 1);
                Rectangle2D r = area.modelToView2D(lastEnd);
                yDoc = r != null ? r.getY() + r.getHeight() : (lineCount * (double) lh);
            } else {
                int startOff = area.getLineStartOffset(line);
                Rectangle2D r = area.modelToView2D(startOff);
                yDoc = r != null ? r.getY() : (line * (double) lh);
            }
            Point converted = SwingUtilities.convertPoint(area, 0, (int) Math.round(yDoc), this);
            return converted.y;
        } catch (BadLocationException ex) {
            return SwingUtilities.convertPoint(area, 0, line * lh, this).y;
        }
    }

    private float lineMidY(RSyntaxTextArea area, int line) {
        return (lineTopY(area, line) + lineTopY(area, line + 1)) * 0.5f;
    }

    static Color colorForType(DiffEngine.ChangeType type, boolean dark) {
        return switch (type) {
            case INSERTED -> dark ? new Color(46, 160, 67) : new Color(34, 134, 58);
            case REMOVED -> dark ? new Color(248, 81, 73) : new Color(207, 34, 46);
            case CONFLICT -> dark ? new Color(240, 136, 62) : new Color(210, 95, 10);
            case CHANGED -> dark ? new Color(88, 166, 255) : new Color(9, 105, 218);
            case UNCHANGED -> new Color(139, 148, 158);
        };
    }

    static Color withAlpha(Color c, int alpha) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.max(0, Math.min(255, alpha)));
    }

    static boolean isDarkTheme() {
        Color bg = UIManager.getColor("Panel.background");
        if (bg == null) return true;
        double luminance = 0.299 * bg.getRed() + 0.587 * bg.getGreen() + 0.114 * bg.getBlue();
        return luminance < 128.0;
    }

    private record RenderedBlock(
        int index,
        Path2D.Float shape,
        Rectangle2D.Float hitBand,
        float lTop,
        float lBot,
        float rTop,
        float rBot
    ) {}
}