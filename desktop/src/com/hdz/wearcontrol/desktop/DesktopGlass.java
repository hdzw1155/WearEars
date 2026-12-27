package com.hdz.wearcontrol.desktop;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.LinearGradientPaint;
import java.awt.RadialGradientPaint;
import java.awt.Shape;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;

/** Static vector material. Never samples the desktop or starts an animation clock. */
final class DesktopGlass {
    private DesktopGlass() {}

    static void backdrop(Graphics graphics, DesktopTheme theme, int width, int height) {
        if (width <= 0 || height <= 0) return;
        Graphics2D g = DesktopUi.graphics(graphics);
        try {
            boolean dark = theme.night();
            float w = width, h = Math.min(740, height);
            g.setPaint(new GradientPaint(0, 0, dark ? new Color(0x102A4D) : new Color(0xDDEFFC),
                    w * .18f, h, theme.page));
            g.fillRect(0, 0, width, height);
            haze(g, w * .88f, h * .18f, w * .91f, h * .65f, dark ? 0xD82774B7 : 0xEE6DBCFA);
            haze(g, w * .4f, h * .6f, w * .8f, h * .46f, dark ? 0xC712377F : 0xEA86A8FF);
            Path2D ray = new Path2D.Float();
            ray.moveTo(-1, h * .59f);
            ray.curveTo(w * .22f, h * .38f, w * .8f, h * .51f, w + 1, h * .085f);
            ray.lineTo(w + 1, h * .77f);
            ray.curveTo(w * .66f, h * .56f, w * .27f, h * .92f, -1, h * .86f);
            ray.closePath();
            g.setPaint(new GradientPaint(0, 0, new Color(dark ? 0x4A36E0FF : 0x886DEFFF, true),
                    w, h * .48f, new Color(dark ? 0x29135DAE : 0x578DA9FF, true)));
            g.fill(ray);
            g.setColor(new Color(dark ? 0x342ADFFF : 0xA5FFFFFF, true));
            g.draw(ray);
        } finally { g.dispose(); }
    }

    static void panel(Graphics graphics, DesktopTheme theme, boolean solid, int width, int height) {
        if (width < 4 || height < 4) return;
        Graphics2D g = DesktopUi.graphics(graphics);
        try {
            Shape body = DesktopUi.rounded(.75f, .75f, width - 1.5f, height - 2.5f, theme.radius);
            if (solid) {
                g.setColor(theme.card);
                g.fill(body);
                g.setColor(theme.border);
                g.draw(body);
                return;
            }
            boolean night = theme.night();
            g.setColor(new Color(night ? 0x3500112A : 0x263765AF, true));
            g.fill(DesktopUi.rounded(1, 3, width - 2, height - 3, theme.radius));
            g.setPaint(new LinearGradientPaint(0, 0, width * .20f, height,
                    new float[]{0, .48f, 1},
                    night ? colors(0xE4264568, 0xAC102748, 0xC8173255)
                            : colors(0xEFFFFFFF, 0xAFF2F9FF, 0xD7F5FAFF)));
            g.fill(body);
            g.setPaint(new GradientPaint(0, 0, new Color(night ? 0x849EC5EE : 0xFFFFFFFF, true),
                    width * .12f, height, new Color(night ? 0x40305C8C : 0x9DFFFFFF, true)));
            g.setStroke(new BasicStroke(1.45f));
            g.draw(body);
        } finally { g.dispose(); }
    }

    static void button(Graphics2D g, DesktopTheme theme, boolean solid, Shape shape, Color base,
                       boolean primary, boolean pressed, boolean focused) {
        Rectangle2D bounds = shape.getBounds2D();
        float y = (float) bounds.getMinY(), bottom = (float) bounds.getMaxY();
        if (solid || pressed || bottom <= y) {
            g.setColor(base);
        } else {
            Color top = DesktopTheme.mix(base, Color.WHITE, primary ? .045f : theme.night() ? .055f : .88f);
            Color end = primary ? base : DesktopTheme.alpha(base, 215);
            g.setPaint(new GradientPaint(0, y, top, 0, bottom, end));
        }
        g.fill(shape);
        if (focused) {
            g.setColor(theme.accent);
            g.setStroke(new BasicStroke(2));
        } else if (solid || primary) {
            g.setColor(primary ? base.darker() : theme.border);
        } else {
            g.setPaint(new GradientPaint(0, y, new Color(theme.night() ? 0x7197B7E2 : 0xFFFFFFFF, true),
                    0, bottom, theme.border));
        }
        g.draw(shape);
    }

    static void mark(Graphics2D g, DesktopTheme theme, int x, int y) {
        g.setColor(theme.accent);
        for (int i = 0; i < 5; i++) {
            float h = 22 - Math.abs(2 - i) * 8;
            g.fill(DesktopUi.rounded(x + 5 * i, y - h / 2, 3.2f, h, 2));
        }
    }

    private static Color[] colors(int... argb) {
        Color[] stops = new Color[argb.length];
        for (int i = 0; i < stops.length; i++) stops[i] = new Color(argb[i], true);
        return stops;
    }

    private static void haze(Graphics2D g, float x, float y, float rx, float ry, int argb) {
        Graphics2D layer = (Graphics2D) g.create();
        layer.translate(x, y);
        layer.scale(rx, ry);
        layer.setPaint(new RadialGradientPaint(0, 0, 1, new float[]{0, 1}, colors(argb, argb & 0xFFFFFF)));
        layer.fill(new Ellipse2D.Float(-1, -1, 2, 2));
        layer.dispose();
    }
}
