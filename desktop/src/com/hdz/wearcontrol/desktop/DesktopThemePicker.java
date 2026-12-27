package com.hdz.wearcontrol.desktop;

import javax.swing.AbstractButton;
import javax.swing.ButtonGroup;
import javax.swing.JCheckBox;
import javax.swing.JToggleButton;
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
            if (theme.glass()) continue;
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

    static JComponent glassOptions(DesktopUi ui, DesktopPrefs prefs, Runnable apply) {
        DesktopUi.Stack options = ui.stack(6);
        JToggleButton glass = new JToggleButton(ui.t("玻璃", "Glass"), ui.theme.glass()) {
            @Override protected void paintComponent(Graphics graphics) {
                Graphics2D g = DesktopUi.graphics(graphics);
                try {
                    DesktopTheme tone = prefs.glassNight() ? DesktopTheme.GLASS_NIGHT : DesktopTheme.GLASS;
                    int w = getWidth(), h = getHeight(), y = h / 2;
                    g.clip(DesktopUi.rounded(0, 0, w, h, 15));
                    g.setColor(tone.page);
                    g.fillRect(0, 0, w, h);
                    if (!prefs.glassSolid()) DesktopGlass.backdrop(g, tone, w, h);
                    DesktopGlass.mark(g, tone, 15, y);
                    DesktopUi.drawText(g, getText(), DesktopTheme.font(Font.BOLD, 15), tone.text,
                            49, 0, w - 124, h, -1);
                    g.setColor(isSelected() ? tone.pill : new Color(0x64758B));
                    g.fill(DesktopUi.rounded(w - 60, y - 13, 46, 26, 13));
                    g.setColor(Color.WHITE);
                    g.fillOval(isSelected() ? w - 37 : w - 57, y - 10, 20, 20);
                    if (isFocusOwner() || getModel().isRollover()) {
                        g.setStroke(new BasicStroke(2));
                        g.setColor(tone.accent);
                        g.draw(DesktopUi.rounded(1, 1, w - 2, h - 2, 14));
                    }
                } finally { g.dispose(); }
            }
        };
        glass.setPreferredSize(new Dimension(182, 54));
        glass.setRolloverEnabled(true);
        glass.setOpaque(false);
        glass.setBorderPainted(false);
        glass.setContentAreaFilled(false);
        glass.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        bind(glass, "glass", prefs::setGlass, apply);
        options.add(glass);
        if (ui.theme.glass()) {
            JCheckBox night = ui.check(ui.t("深色玻璃", "Dark glass"), ui.theme.night());
            JCheckBox solid = ui.check(ui.t("减少透明效果", "Reduce transparency"), ui.solid);
            JCheckBox still = ui.check(ui.t("减少动态效果", "Reduce motion"), ui.still);
            bind(night, "night", prefs::setGlassNight, apply);
            bind(solid, "solid", prefs::setGlassSolid, apply);
            bind(still, "still", prefs::setGlassStill, apply);
            options.add(ui.row(night, solid, still));
        }
        return options;
    }

    private static void bind(AbstractButton button, String key, Consumer<Boolean> set, Runnable apply) {
        button.setName("appearance." + key);
        button.addActionListener(event -> {
            JRootPane root = button.getRootPane();
            boolean focused = button.isFocusOwner();
            set.accept(button.isSelected());
            apply.run();
            if (focused && root != null) SwingUtilities.invokeLater(() -> focusOption(root, button.getName()));
        });
    }

    private static boolean focusOption(Container parent, String key) {
        for (Component child : parent.getComponents()) {
            if (key.equals(child.getName())) return child.requestFocusInWindow();
            if (child instanceof Container && focusOption((Container) child, key)) return true;
        }
        return false;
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
