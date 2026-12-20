package com.hdz.wearcontrol.desktop;

import javax.swing.ButtonGroup;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JRootPane;
import javax.swing.SwingUtilities;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.KeyboardFocusManager;
import java.awt.event.ItemEvent;
import java.util.function.Consumer;

final class DesktopThemePicker {
    private DesktopThemePicker() { }

    static JComponent create(DesktopUi ui, Consumer<DesktopTheme> select) {
        JPanel grid = new JPanel(new GridLayout(0, 2, 8, 8));
        grid.setOpaque(false);
        grid.getAccessibleContext().setAccessibleName(ui.t("外观风格", "Appearance"));
        ButtonGroup group = new ButtonGroup();
        for (DesktopTheme theme : DesktopTheme.values()) {
            Swatch swatch = new Swatch(ui.t(theme.zh, theme.en), theme);
            group.add(swatch);
            swatch.setSelected(theme == ui.theme);
            swatch.addItemListener(e -> {
                if (e.getStateChange() != ItemEvent.SELECTED) return;
                JRootPane root = grid.getRootPane();
                Component focus = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
                boolean hadFocus = focus != null && SwingUtilities.isDescendingFrom(focus, grid);
                select.accept(theme);
                // Applying a theme replaces the settings page, including the focused radio button.
                if (hadFocus && root != null && grid.getRootPane() != root) {
                    SwingUtilities.invokeLater(() -> focusSelected(root, theme));
                }
            });
            grid.add(swatch);
        }
        return grid;
    }

    private static boolean focusSelected(Container parent, DesktopTheme theme) {
        for (Component child : parent.getComponents()) {
            if (!child.isShowing()) continue;
            if (child instanceof Swatch) {
                Swatch swatch = (Swatch) child;
                if (swatch.preview == theme && swatch.isSelected()) return swatch.requestFocusInWindow();
            } else if (child instanceof Container && focusSelected((Container) child, theme)) {
                return true;
            }
        }
        return false;
    }

    private static final class Swatch extends JRadioButton {
        private final DesktopTheme preview;

        Swatch(String label, DesktopTheme preview) {
            super(label);
            this.preview = preview;
            setFont(DesktopTheme.font(Font.BOLD, 13));
            setToolTipText(label);
            setOpaque(false);
            setBorderPainted(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setPreferredSize(new Dimension(130, 54));
        }

        @Override protected void paintComponent(Graphics graphics) {
            int w = getWidth(), h = getHeight();
            if (w < 8 || h < 8) return;
            Graphics2D g = DesktopUi.graphics(graphics);
            try {
                int radius = Math.min(10, preview.radius);
                g.setColor(preview.card);
                g.fill(DesktopUi.rounded(1, 1, w - 2, h - 2, radius));
                g.setColor(isSelected() || getModel().isRollover() ? preview.accent : preview.border);
                g.setStroke(new BasicStroke(isSelected() ? 2f : 1f));
                g.draw(DesktopUi.rounded(1, 1, w - 2, h - 2, radius));
                if (isFocusOwner()) {
                    g.setColor(preview.text);
                    g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND,
                            1f, new float[]{2f, 2f}, 0f));
                    g.draw(DesktopUi.rounded(4, 4, w - 8, h - 8, Math.max(1, radius - 3)));
                }
                int margin = Math.min(11, w / 10);
                int badge = isSelected() ? 17 : 0;
                DesktopUi.drawText(g, getText(), getFont(), preview.text, margin, 7,
                        w - margin * 2 - badge, 22, -1);
                if (isSelected()) {
                    int x = w - margin - 13;
                    g.setColor(preview.text);
                    g.fillOval(x, 11, 14, 14);
                    g.setColor(preview.card);
                    g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.drawLine(x + 3, 18, x + 6, 21);
                    g.drawLine(x + 6, 21, x + 11, 15);
                }
                int available = w - 2 * margin;
                int first = available / 2;
                int second = (available - first) / 2;
                boolean supreme = preview == DesktopTheme.SUPREME;
                drawChip(g, margin, h - 16, first - 2, supreme ? preview.danger : preview.track);
                drawChip(g, margin + first, h - 16, second - 2, supreme ? preview.accent : preview.muted);
                drawChip(g, margin + first + second, h - 16, available - first - second,
                        supreme ? preview.warning : preview.accent);
            } finally {
                g.dispose();
            }
        }

        private void drawChip(Graphics2D g, int x, int y, int width, Color color) {
            if (width < 1) return;
            g.setColor(color);
            if (preview == DesktopTheme.SUPREME) g.fill(DesktopUi.slanted(x, y, width, 7, Math.min(width / 3, 3)));
            else g.fillRoundRect(x, y, width, 7, 6, 6);
        }
    }
}
