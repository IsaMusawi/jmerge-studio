package com.jmerge.ui;

import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JToolBar;
import javax.swing.SwingUtilities;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.ActionListener;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;

public class RibbonBar extends JToolBar {

    private final JButton themeBtn;
    private final JLabel brandSubtitle;

    public RibbonBar(ActionListener onToggleTheme, ActionListener onShowOverlay) {
        this(null, null, null, null, null, onToggleTheme, onShowOverlay);
    }

    public RibbonBar(
        ActionListener onOpenFolder,
        ActionListener onOpenTwoWay,
        ActionListener onOpenThreeWay,
        ActionListener onOpenMedia,
        ActionListener onToggleTheme,
        ActionListener onShowOverlay
    ) {
        this(onOpenFolder, onOpenTwoWay, onOpenThreeWay, onOpenMedia, null, onToggleTheme, onShowOverlay);
    }

    public RibbonBar(
        ActionListener onOpenFolder,
        ActionListener onOpenTwoWay,
        ActionListener onOpenThreeWay,
        ActionListener onOpenMedia,
        ActionListener onOpenScm,
        ActionListener onToggleTheme,
        ActionListener onShowOverlay
    ) {
        super("Ribbon");
        setFloatable(false);
        setLayout(new BoxLayout(this, BoxLayout.X_AXIS));

        // 1. Brand Badge (Kiri)
        JPanel brandPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        brandPanel.setOpaque(false);
        brandPanel.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 10));
        brandPanel.setMaximumSize(new Dimension(160, 32));

        JLabel logoIcon = new JLabel(new BrandLogoIcon());
        JLabel brandTitle = new JLabel("JMerge");
        brandTitle.setFont(brandTitle.getFont().deriveFont(Font.BOLD, 13.5f));
        brandSubtitle = new JLabel("Studio");
        brandSubtitle.setFont(brandSubtitle.getFont().deriveFont(Font.PLAIN, 12.5f));

        brandPanel.add(logoIcon);
        brandPanel.add(brandTitle);
        brandPanel.add(brandSubtitle);
        add(brandPanel);

        add(createDivider());

        // 2. Dropdown "Open..." (Menggantikan 4 tombol redundant)
        JPopupMenu openMenu = new JPopupMenu();
        openMenu.add(createMenuItem("Buka Folder...", "Buka & bandingkan folder atau arsip .zip/.tar", IconType.FOLDER, onOpenFolder));
        openMenu.addSeparator();
        openMenu.add(createMenuItem("Two-Way File...", "Perbandingan dua file (Left ↔ Right)", IconType.TWO_WAY, onOpenTwoWay));
        openMenu.add(createMenuItem("Three-Way Merge...", "Penggabungan tiga arah (Left | Base | Right)", IconType.THREE_WAY, onOpenThreeWay));
        openMenu.add(createMenuItem("Media / Binary...", "Perbandingan gambar (pixel diff) & biner (hex)", IconType.MEDIA, onOpenMedia));

        JButton openBtn = createActionButton("Open... ▾", "Buka sesi perbandingan baru", IconType.OPEN, false, null);
        boolean hasAnyOpenAction = onOpenFolder != null || onOpenTwoWay != null || onOpenThreeWay != null || onOpenMedia != null;
        openBtn.setEnabled(hasAnyOpenAction);
        if (hasAnyOpenAction) {
            openBtn.addActionListener(e -> openMenu.show(openBtn, 0, openBtn.getHeight() + 2));
        }
        add(openBtn);

        add(Box.createHorizontalStrut(6));

        // 3. Tombol Aksi Git / SCM (Beraksen biru)
        add(createActionButton("Git / SCM", "Clone repositori Git remote atau pilih revisi lokal", IconType.GIT, true, onOpenScm));

        // Spacer fleksibel ke kanan
        add(Box.createHorizontalGlue());

        // 4. Grup Utilitas (Kanan)
        themeBtn = createActionButton("Tema", "Ganti tema FlatLaf Dark / Light", IconType.THEME, false, onToggleTheme);
        add(themeBtn);
        add(Box.createHorizontalStrut(4));
        add(createActionButton("Progress", "Tampilkan kembali panel progress pemuatan", IconType.PROGRESS, false, onShowOverlay));
        add(Box.createHorizontalStrut(8));

        applyRibbonTheme();
    }

    @Override
    public void updateUI() {
        super.updateUI();
        SwingUtilities.invokeLater(this::applyRibbonTheme);
    }

    private void applyRibbonTheme() {
        boolean dark = LinkingCanvas.isDarkTheme();
        Color bg = dark ? new Color(24, 28, 34) : new Color(248, 250, 252);
        Color border = dark ? new Color(46, 52, 62) : new Color(226, 232, 240);
        Color muted = dark ? new Color(148, 163, 184) : new Color(100, 116, 139);

        setBackground(bg);
        setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, border),
            BorderFactory.createEmptyBorder(6, 6, 6, 6)
        ));
        if (brandSubtitle != null) {
            brandSubtitle.setForeground(muted);
        }
        if (themeBtn != null) {
            themeBtn.setText(dark ? "Light Mode" : "Dark Mode");
        }
        repaint();
    }

    private Component createDivider() {
        JPanel wrap = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 2));
        wrap.setOpaque(false);
        wrap.setMaximumSize(new Dimension(20, 28));
        JPanel line = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                boolean dark = LinkingCanvas.isDarkTheme();
                g.setColor(dark ? new Color(56, 63, 75) : new Color(203, 213, 225));
                g.fillRect(0, 0, getWidth(), getHeight());
            }
        };
        line.setOpaque(false);
        line.setPreferredSize(new Dimension(1, 22));
        wrap.add(line);
        return wrap;
    }

    private JMenuItem createMenuItem(String label, String tooltip, IconType iconType, ActionListener listener) {
        JMenuItem item = new JMenuItem(label, new VectorIcon(iconType, false));
        item.setToolTipText(tooltip);
        item.setIconTextGap(8);
        item.setFont(item.getFont().deriveFont(Font.PLAIN, 12.5f));
        if (listener != null) {
            item.addActionListener(listener);
        } else {
            item.setEnabled(false);
        }
        return item;
    }

    private JButton createActionButton(String label, String tooltip, IconType iconType, boolean accent, ActionListener listener) {
        JButton btn = new JButton(label, new VectorIcon(iconType, accent));
        btn.setToolTipText(tooltip);
        btn.setFocusable(false);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.setIconTextGap(6);
        btn.setFont(btn.getFont().deriveFont(Font.PLAIN, 12.5f));

        String style = accent
            ? "arc: 8; margin: 5,11,5,11; borderWidth: 1; background: #2563EB24; hoverBackground: #2563EB40; pressedBackground: #2563EB55; borderColor: #3B82F680;"
            : "arc: 8; margin: 5,10,5,10; borderWidth: 0; background: #00000000;";

        btn.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_BORDERLESS);
        btn.putClientProperty(FlatClientProperties.STYLE, style);

        if (listener != null) {
            btn.addActionListener(listener);
        }
        return btn;
    }

    private enum IconType {
        OPEN, FOLDER, TWO_WAY, THREE_WAY, MEDIA, GIT, THEME, PROGRESS
    }

    private static class BrandLogoIcon implements Icon {
        @Override public int getIconWidth() { return 20; }
        @Override public int getIconHeight() { return 20; }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            g2.setColor(new Color(59, 130, 246));
            g2.fill(new RoundRectangle2D.Float(x, y, 20, 20, 6, 6));

            g2.setColor(Color.WHITE);
            g2.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.draw(new Line2D.Float(x + 6f, y + 6f, x + 6f, y + 14f));
            g2.draw(new Line2D.Float(x + 14f, y + 6f, x + 14f, y + 10f));
            g2.draw(new Line2D.Float(x + 14f, y + 10f, x + 6f, y + 14f));
            g2.dispose();
        }
    }

    private static class VectorIcon implements Icon {
        private final IconType type;
        private final boolean accent;

        VectorIcon(IconType type, boolean accent) {
            this.type = type;
            this.accent = accent;
        }

        @Override public int getIconWidth() { return 16; }
        @Override public int getIconHeight() { return 16; }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            boolean dark = LinkingCanvas.isDarkTheme();
            Color fg = accent
                ? (dark ? new Color(96, 165, 250) : new Color(37, 99, 235))
                : (dark ? new Color(203, 213, 225) : new Color(71, 85, 105));
            g2.setColor(fg);
            g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));

            switch (type) {
                case OPEN -> {
                    Path2D p = new Path2D.Float();
                    p.moveTo(x + 1.5f, y + 4f);
                    p.lineTo(x + 6f, y + 4f);
                    p.lineTo(x + 7.5f, y + 5.5f);
                    p.lineTo(x + 14.5f, y + 5.5f);
                    p.lineTo(x + 14.5f, y + 13f);
                    p.lineTo(x + 1.5f, y + 13f);
                    p.closePath();
                    g2.draw(p);
                    g2.draw(new Line2D.Float(x + 8f, y + 7.5f, x + 8f, y + 11.2f));
                    g2.draw(new Line2D.Float(x + 6.2f, y + 9.35f, x + 9.8f, y + 9.35f));
                }
                case FOLDER -> {
                    Path2D p = new Path2D.Float();
                    p.moveTo(x + 1.5f, y + 4f);
                    p.lineTo(x + 6f, y + 4f);
                    p.lineTo(x + 7.5f, y + 5.5f);
                    p.lineTo(x + 14.5f, y + 5.5f);
                    p.lineTo(x + 14.5f, y + 13f);
                    p.lineTo(x + 1.5f, y + 13f);
                    p.closePath();
                    g2.draw(p);
                }
                case TWO_WAY -> {
                    g2.draw(new RoundRectangle2D.Float(x + 1.5f, y + 2.5f, 5.5f, 11f, 2f, 2f));
                    g2.draw(new RoundRectangle2D.Float(x + 9f, y + 2.5f, 5.5f, 11f, 2f, 2f));
                }
                case THREE_WAY -> {
                    g2.draw(new RoundRectangle2D.Float(x + 1f, y + 2.5f, 3.8f, 11f, 1.5f, 1.5f));
                    g2.draw(new RoundRectangle2D.Float(x + 6.1f, y + 2.5f, 3.8f, 11f, 1.5f, 1.5f));
                    g2.draw(new RoundRectangle2D.Float(x + 11.2f, y + 2.5f, 3.8f, 11f, 1.5f, 1.5f));
                }
                case MEDIA -> {
                    g2.draw(new RoundRectangle2D.Float(x + 1.5f, y + 2.5f, 13f, 11f, 2f, 2f));
                    g2.fill(new Ellipse2D.Float(x + 4f, y + 5f, 2.5f, 2.5f));
                    g2.draw(new Line2D.Float(x + 2f, y + 11f, x + 6f, y + 7.5f));
                    g2.draw(new Line2D.Float(x + 6f, y + 7.5f, x + 9.5f, y + 10.5f));
                    g2.draw(new Line2D.Float(x + 9.5f, y + 10.5f, x + 12f, y + 8.5f));
                    g2.draw(new Line2D.Float(x + 12f, y + 8.5f, x + 14f, y + 11f));
                }
                case GIT -> {
                    g2.draw(new Ellipse2D.Float(x + 2.5f, y + 2f, 3f, 3f));
                    g2.draw(new Ellipse2D.Float(x + 2.5f, y + 11f, 3f, 3f));
                    g2.draw(new Ellipse2D.Float(x + 10.5f, y + 4.5f, 3f, 3f));
                    g2.draw(new Line2D.Float(x + 4f, y + 5f, x + 4f, y + 11f));
                    Path2D curve = new Path2D.Float();
                    curve.moveTo(x + 12f, y + 7.5f);
                    curve.curveTo(x + 12f, y + 11f, x + 7.5f, y + 11f, x + 5.5f, y + 12.2f);
                    g2.draw(curve);
                }
                case THEME -> {
                    if (dark) {
                        g2.draw(new Ellipse2D.Float(x + 4.5f, y + 4.5f, 7f, 7f));
                        g2.draw(new Line2D.Float(x + 8f, y + 1.5f, x + 8f, y + 2.8f));
                        g2.draw(new Line2D.Float(x + 8f, y + 13.2f, x + 8f, y + 14.5f));
                        g2.draw(new Line2D.Float(x + 1.5f, y + 8f, x + 2.8f, y + 8f));
                        g2.draw(new Line2D.Float(x + 13.2f, y + 8f, x + 14.5f, y + 8f));
                    } else {
                        g2.draw(new Arc2D.Float(x + 3f, y + 2.5f, 10f, 10.5f, 65f, 230f, Arc2D.OPEN));
                        g2.draw(new Arc2D.Float(x + 5.5f, y + 2.5f, 7f, 10f, 90f, 180f, Arc2D.OPEN));
                    }
                }
                case PROGRESS -> {
                    g2.draw(new RoundRectangle2D.Float(x + 1.5f, y + 5.5f, 13f, 5f, 4f, 4f));
                    g2.fill(new RoundRectangle2D.Float(x + 2.5f, y + 6.5f, 7f, 3f, 2f, 2f));
                }
            }
            g2.dispose();
        }
    }
}