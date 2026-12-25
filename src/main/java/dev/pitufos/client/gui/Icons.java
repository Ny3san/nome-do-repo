package dev.pitufos.client.gui;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.geom.Path2D;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Icons occupy the two rows before the printable characters. */
public enum Icons {
    COMBAT, MOVEMENT, MISC, VISUAL, DRDONUT, CONFIGS, FRIENDS,
    SETTINGS, GEAR, SEARCH, USER_ADD, ENTER, LOGO, DISC, DOWN, UP, CHECK, KEYBINDS, GLOW, PETAL, WIDGETS, SWORDS, BLOSSOM;

    static void draw(GuiGraphicsExtractor c, Icons icon, int x, int y, int color) {
        UiAtlas.sprite(c, icon.ordinal(), x, y, 9, icon == DRDONUT ? 0xFFFFFFFF : color);
    }

    void paint(Graphics2D g) {
        g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        switch (this) {
            case COMBAT -> {
                g.setStroke(new BasicStroke(2.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                for (int i = 0; i < 2; i++) {
                    g.fillPolygon(new int[]{2, 7, 18, 15, 3}, new int[]{2, 3, 15, 18, 7}, 5);
                    line(g, 13, 19, 19, 13);
                    line(g, 17, 17, 21, 21);
                    g.translate(24, 0);
                    g.scale(-1, 1);
                }
                g.setComposite(AlphaComposite.Clear);
                g.setStroke(new BasicStroke(1.25f));
                line(g, 8, 12, 12, 16);
                line(g, 12, 8, 16, 12);
            }
            case MOVEMENT -> {
                g.fillOval(14, 1, 5, 5);
                g.setStroke(new BasicStroke(2.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                line(g, 5, 10, 8, 6, 14, 8, 17, 12, 21, 12);
                line(g, 11, 12, 7, 18, 2, 17);
                line(g, 10, 13, 15, 16, 13, 22);
                g.setStroke(new BasicStroke(4.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                line(g, 13, 8, 10, 13);
            }
            case MISC -> {
                g.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                for (int row = 0; row < 3; row++) {
                    int y = 5 + row * 7;
                    int knob = row == 1 ? 16 : 8;
                    line(g, 3, y, 21, y);
                    g.fillOval(knob - 3, y - 3, 6, 6);
                }
            }
            case FRIENDS -> {
                g.setComposite(AlphaComposite.SrcOver.derive(0.6f));
                g.fillOval(14, 5, 8, 8);
                shoulders(g, 16);
                g.setComposite(AlphaComposite.SrcOver);
                g.fillOval(4, 2, 10, 10);
                shoulders(g, 9);
            }
            case VISUAL -> {
                Path2D eye = new Path2D.Float();
                eye.moveTo(1, 12);
                eye.curveTo(5, 1.5, 19, 1.5, 23, 12);
                eye.curveTo(19, 22.5, 5, 22.5, 1, 12);
                eye.closePath();
                g.fill(eye);
                g.setComposite(AlphaComposite.Clear);
                g.fillOval(6, 6, 12, 12);
                g.setComposite(AlphaComposite.SrcOver);
                g.fillOval(9, 9, 6, 6);
            }
            case DRDONUT -> {
                g.rotate(-Math.PI / 12, 12, 12);
                g.setComposite(AlphaComposite.SrcOver.derive(0.55f));
                g.fillOval(1, 4, 22, 18);
                g.setComposite(AlphaComposite.SrcOver);
                Path2D icing = new Path2D.Float();
                icing.moveTo(1, 12);
                icing.curveTo(1, 0, 23, 0, 23, 12);
                icing.curveTo(23, 16, 19, 13, 18, 16);
                icing.curveTo(17, 20, 14, 20, 13, 17);
                icing.curveTo(12, 14, 9, 19, 7, 16);
                icing.curveTo(5, 13, 1, 16, 1, 12);
                g.fill(icing);
                g.setComposite(AlphaComposite.Clear);
                g.fillOval(8, 8, 8, 5);
            }
            case CONFIGS -> {
                Path2D path = new Path2D.Float();
                path.moveTo(7, 18);
                path.curveTo(1, 18, 1, 10, 6, 10);
                path.curveTo(7, 4, 16, 4, 17, 10);
                path.curveTo(23, 10, 23, 18, 17, 18);
                path.closePath();
                g.fill(path);
            }
            case SETTINGS -> {
                g.fillOval(9, 2, 13, 13);
                g.setStroke(new BasicStroke(6, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                line(g, 5, 19, 14, 10);
                g.setComposite(AlphaComposite.Clear);
                g.fillPolygon(new int[]{18, 13, 13, 17, 23, 23}, new int[]{1, 6, 10, 10, 4, 1}, 6);
                g.fillOval(4, 18, 2, 2);
            }
            case USER_ADD -> {
                g.drawOval(5, 3, 6, 7);
                g.drawArc(1, 13, 14, 14, 0, 180);
                line(g, 16, 11, 22, 11);
                line(g, 19, 8, 19, 14);
            }
            case GEAR -> {
                g.drawOval(8, 8, 8, 8);
                for (int i = 0; i < 8; i++) {
                    g.drawLine(12, 2, 12, 5);
                    g.rotate(Math.PI / 4, 12, 12);
                }
            }
            case SEARCH -> {
                g.drawOval(4, 4, 12, 12);
                line(g, 15, 15, 21, 21);
            }
            case ENTER -> {
                line(g, 20, 6, 20, 14, 5, 14);
                line(g, 10, 9, 5, 14, 10, 19);
            }
            case LOGO -> {
                g.fillPolygon(new int[]{1, 7, 15, 13, 7, 5}, new int[]{17, 1, 19, 24, 11, 17}, 6);
                g.fillPolygon(new int[]{12, 15, 23, 18}, new int[]{7, 1, 17, 17}, 4);
            }
            case DISC -> g.fillOval(0, 0, 24, 24);
            case WIDGETS -> {
                g.fillRoundRect(2, 3, 9, 9, 1, 1);
                g.fillRoundRect(2, 14, 9, 9, 1, 1);
                g.fillRoundRect(13, 14, 9, 9, 1, 1);
                g.fillPolygon(new int[]{17, 23, 17, 11}, new int[]{2, 8, 14, 8}, 4);
            }
            case SWORDS -> {
                sword(g);
                // the sword in front leaves a gap in the one behind it
                g.translate(24, 0);
                g.scale(-1, 1);
                g.setComposite(AlphaComposite.Clear);
                g.setStroke(new BasicStroke(7, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
                line(g, 4, 4, 17, 17);
                g.setComposite(AlphaComposite.SrcOver);
                sword(g);
            }
            case BLOSSOM -> {
                Path2D leaf = new Path2D.Float();
                leaf.moveTo(12, 23.5);
                leaf.curveTo(5.5, 23.5, 2, 19.5, 2, 13.5);
                leaf.curveTo(8.5, 13.5, 12, 17.5, 12, 23.5);
                for (int i = 0; i < 2; i++) {
                    g.fill(leaf);
                    g.translate(24, 0);
                    g.scale(-1, 1);
                }
                for (int i = 0; i < 6; i++) {
                    g.fillOval(9, 1, 6, 6);
                    g.rotate(Math.PI / 3, 12, 8);
                }
                g.fillOval(7, 3, 10, 10);
                g.setComposite(AlphaComposite.Clear);
                g.fill(new java.awt.geom.Ellipse2D.Float(9.5f, 5.5f, 5, 5));
            }
            case GLOW -> {
                // smoothstep falloff, like the fog
                float[] at = new float[13];
                Color[] colors = new Color[13];
                for (int i = 0; i < 13; i++) {
                    at[i] = i / 12f;
                    colors[i] = new Color(1, 1, 1, (1 - at[i]) * (1 - at[i]) * (1 + 2 * at[i]));
                }
                g.setPaint(new RadialGradientPaint(12, 12, 12, at, colors));
                g.fillRect(0, 0, 24, 24);
            }
            case PETAL -> {
                Path2D petal = new Path2D.Float();
                petal.moveTo(12, 22);
                petal.curveTo(1, 16, 3, 5, 9, 2);
                petal.lineTo(12, 6);
                petal.lineTo(15, 2);
                petal.curveTo(21, 5, 23, 16, 12, 22);
                g.setPaint(new java.awt.GradientPaint(0, 2, Color.WHITE, 0, 22, new Color(255, 214, 236)));
                g.fill(petal);
            }
            case KEYBINDS -> {
                g.fillRoundRect(1, 5, 22, 14, 5, 5);
                g.setComposite(AlphaComposite.Clear);
                for (int i = 0; i < 4; i++) g.fillRect(4 + i * 4 + i / 2, 8, 3, 3);
                g.fillRect(7, 13, 10, 3);
            }
            case DOWN, UP, CHECK -> {
                g.setStroke(new BasicStroke(3, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                if (this == CHECK) line(g, 5, 12, 10, 17, 19, 7);
                else if (this == UP) line(g, 5, 15, 12, 8, 19, 15);
                else line(g, 5, 9, 12, 16, 19, 9);
            }
        }
    }

    /** Points to the upper left. */
    private static void sword(Graphics2D g) {
        g.fillPolygon(new int[]{1, 6, 17, 14, 2}, new int[]{1, 2, 14, 17, 6}, 5);
        g.setStroke(new BasicStroke(3, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
        line(g, 12, 21, 21, 12);
        line(g, 16, 16, 21, 21);
        g.fillOval(18, 18, 5, 5);
    }

    private static void shoulders(Graphics2D g, int x) {
        Path2D path = new Path2D.Float();
        path.moveTo(x - 8, 20);
        path.curveTo(x - 8, 12, x + 8, 12, x + 8, 20);
        path.curveTo(x + 8, 23, x - 8, 23, x - 8, 20);
        g.fill(path);
    }

    private static void line(Graphics2D g, int... points) {
        Path2D path = new Path2D.Float();
        path.moveTo(points[0], points[1]);
        for (int i = 2; i < points.length; i += 2) path.lineTo(points[i], points[i + 1]);
        g.draw(path);
    }
}
