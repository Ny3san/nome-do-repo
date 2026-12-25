package dev.pitufos.client.gui;

import dev.pitufos.client.config.GuiSettings;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.font.TextFieldHelper;

/** Vanilla editing shortcuts, with the same glyph metrics for the mouse, selection and caret. */
final class MenuEdit {
    private String value;
    private int offset;
    final TextFieldHelper input;

    MenuEdit(String initial, int limit, Predicate<String> allowed) {
        value = initial;
        input = new TextFieldHelper(() -> value, s -> value = s,
            () -> TextFieldHelper.getClipboardContents(Minecraft.getInstance()).replaceAll("\\p{Cntrl}", "").strip(),
            s -> TextFieldHelper.setClipboardContents(Minecraft.getInstance(), s),
            s -> s.length() <= limit && allowed.test(s));
    }

    String value() { return value; }

    private int width(Font font, int end) {
        String prefix = value.substring(0, end);
        return UiAtlas.supports(value) ? UiAtlas.width(prefix, 1) : font.width(prefix);
    }

    void point(Font font, double x, boolean selecting) {
        double position = x + offset;
        int i = 0, left = 0;
        while (i < value.length()) {
            int next = value.offsetByCodePoints(i, 1);
            int right = width(font, next);
            if (position < (left + right) * 0.5) break;
            i = next;
            left = right;
        }
        input.setCursorPos(i, selecting);
    }

    void draw(GuiGraphicsExtractor c, Font font, int x, int y, int w, String hint, int color) {
        int caret = width(font, input.getCursorPos());
        offset = Math.clamp(offset, Math.max(0, caret - w + 2), caret);
        offset = Math.min(offset, Math.max(0, width(font, value.length()) - w + 2));
        int cursor = x + caret - offset;
        MenuBatch.clip(c, x, y - 2, x + w, y + 11);
        if (input.isSelecting()) {
            int anchor = x + width(font, input.getSelectionPos()) - offset;
            UiAtlas.fill(c, Math.min(cursor, anchor), y - 2, Math.max(cursor, anchor), y + 10, 0x4FFFFFFF);
        }
        if (value.isEmpty()) UiAtlas.text(c, hint, x + 2, y, 0xFFA3A4AA, 1);
        else if (UiAtlas.supports(value)) UiAtlas.text(c, value, x - offset, y, color, 1);
        else {
            MenuBatch.flush(c);
            c.text(font, value, x - offset, y, color, false);
        }
        if (!input.isSelecting() && (GuiSettings.reducedMotion() || System.currentTimeMillis() / 500 % 2 == 0))
            UiAtlas.fill(c, cursor, y - 1, cursor + 1, y + 10, color);
        MenuBatch.unclip(c);
    }
}
