package dev.pitufos.client.gui;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Graphics2D;
import java.awt.geom.Path2D;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Icons share the first row of the menu's glyph atlas. */
enum Icons {
    COMBAT, MOVEMENT, MISC, VISUAL, DRDONUT, CONFIGS, FRIENDS,
    SETTINGS, GEAR, SEARCH, USER_ADD, ENTER, LOGO, DISC;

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
        }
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
