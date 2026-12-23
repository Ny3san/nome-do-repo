package dev.pitufos.client.gui;

import dev.pitufos.client.config.ConfigManager;
import dev.pitufos.client.setting.ItemListSetting;
import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.render.Colors;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.lwjgl.glfw.GLFW;

/** Searchable item grid; click to select or unselect any number of entries. */
public final class ItemPickerScreen extends Screen {
    private static final int COLS = 12, ROWS = 7, CELL = 22;
    private static final int PAD = 12, GRID = 56, W = COLS * CELL + PAD * 2, H = GRID + ROWS * CELL + 26;

    private record Entry(String id, String name, ItemStack stack) {}

    private final Screen parent;
    private final ItemListSetting setting;
    private final List<Entry> all = new ArrayList<>(), shown = new ArrayList<>();
    private String search = "";
    private int row;
    private boolean selectedOnly;

    public ItemPickerScreen(Screen parent, ItemListSetting setting) {
        super(Component.literal(setting.name));
        this.parent = parent;
        this.setting = setting;
        for (var item : BuiltInRegistries.ITEM) {
            if (item == Items.AIR) continue;
            var stack = new ItemStack(item);
            all.add(new Entry(BuiltInRegistries.ITEM.getKey(item).toString(), stack.getHoverName().getString(), stack));
        }
        filter();
    }

    private void filter() {
        String q = search.toLowerCase(Locale.ROOT);
        shown.clear();
        for (Entry e : all) {
            if (selectedOnly && !setting.get().containsKey(e.id)) continue;
            if (e.id.contains(q) || e.name.toLowerCase(Locale.ROOT).contains(q)) shown.add(e);
        }
        row = 0;
    }

    private int maxRow() { return Math.max(0, (shown.size() + COLS - 1) / COLS - ROWS); }
    private int left() { return (width - W) / 2; }
    private int top() { return (height - H) / 2; }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { ConfigManager.save(); minecraft.gui.setScreen(parent); }

    @Override public void removed() { Layers.release(Layers.Layer.GUI); }

    @Override public void extractRenderState(GuiGraphicsExtractor c, int mx, int my, float delta) {
        UiAtlas.prepare();
        int x = left(), y = top();
        c.fill(0, 0, width, height, 0x76040810);
        ClickGuiScreen.roundedSurface(c, x, y, W, H, 11, 0xFF222937, 0xFF10141E, 0);
        UiAtlas.text(c, "Item ESP", x + PAD, y + 11, 0xFFF4F7FF, 1.35f);
        int tint = selectedOnly ? 0x4354E4C0 : 0x18FFFFFF;
        ClickGuiScreen.roundedSurface(c, x + W - 143, y + 6, 86, 20, 7, tint, tint, 0);
        String selected = selectedOnly ? "Show all" : setting.get().size() + " selected";
        UiAtlas.text(c, selected, x + W - 100 - UiAtlas.width(selected, 1.08f) / 2, y + 12, 0xFFA6F8E0, 1.08f);
        ClickGuiScreen.roundedSurface(c, x + W - 52, y + 6, 40, 20, 7, 0x24FF8294, 0x14FF8294, 0);
        UiAtlas.text(c, "Clear", x + W - 44, y + 12, 0xFFFFA7AF, 1.08f);
        ClickGuiScreen.roundedSurface(c, x + PAD, y + 31, W - PAD * 2, 20, 6, 0xAA080C14, 0x82080C14, 0);
        Icons.draw(c, Icons.SEARCH, x + PAD + 6, y + 37, 0xFFABB9D0);
        String count = Integer.toString(shown.size());
        int right = x + W - PAD - 7 - UiAtlas.width(count, 1);
        UiAtlas.text(c, count, right, y + 37, 0xFF9AAEC5, 1);
        String query = search.isEmpty() ? "Type to search items..." : search + "_";
        UiAtlas.text(c, UiAtlas.fit(query, right - x - PAD - 29, 1.1f), x + PAD + 21, y + 37,
                search.isEmpty() ? 0xFFABB9D0 : 0xFFFFFFFF, 1.1f);
        String hoverName = null;
        for (int i = 0; i < COLS * ROWS; i++) {
            int index = row * COLS + i;
            if (index >= shown.size()) break;
            Entry e = shown.get(index);
            int cx = x + PAD + i % COLS * CELL, cy = y + GRID + i / COLS * CELL;
            boolean hover = mx >= cx && mx < cx + CELL && my >= cy && my < cy + CELL;
            boolean chosen = setting.get().containsKey(e.id);
            int rgb = chosen ? setting.color(e.id) : 0xFFFFFFFF;
            int bg = Colors.alpha(rgb, hover ? 0x58 : chosen ? 0x36 : 0x09);
            ClickGuiScreen.roundedSurface(c, cx, cy, CELL - 1, CELL - 1, 4, bg, bg, 0);
            c.item(e.stack, cx + 2, cy + 2);
            if (chosen) c.fill(cx + 4, cy + 18, cx + 17, cy + 20, rgb);
            if (hover) hoverName = e.name;
        }
        if (shown.isEmpty()) {
            String empty = selectedOnly && setting.get().isEmpty() ? "No selected items" : "No matching items";
            UiAtlas.text(c, empty, x + (W - UiAtlas.width(empty, 1.2f)) / 2, y + GRID + 70, 0xFFB4BFD0, 1.2f);
        }
        if (maxRow() > 0) {
            int track = ROWS * CELL - 2;
            int thumb = Math.max(10, track * ROWS / (maxRow() + ROWS));
            int sy = y + GRID + (track - thumb) * row / maxRow();
            c.fill(x + W - 7, sy, x + W - 5, sy + thumb, 0x80C1CFEB);
        }
        String hint = "Right-click for color";
        int hx = x + W - PAD - UiAtlas.width(hint, 1);
        UiAtlas.text(c, hint, hx, y + H - 17, 0xFFB0BBD1, 1);
        UiAtlas.text(c, UiAtlas.fit(hoverName == null ? "Click to select" : hoverName, hx - x - PAD - 8, 1.08f),
                x + PAD, y + H - 17, hoverName == null ? 0xFFB0BBD1 : 0xFFFFFFFF, 1.08f);
    }

    @Override public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        double mx = click.x() - left(), my = click.y() - top();
        if (my >= 6 && my < 26 && click.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            if (mx >= W - 52 && mx < W - PAD) { setting.reset(); selectedOnly = false; filter(); return true; }
            if (mx >= W - 143 && mx < W - 57) { selectedOnly = !selectedOnly; filter(); return true; }
        }
        int col = (int) Math.floor((mx - PAD) / CELL), line = (int) Math.floor((my - GRID) / CELL);
        if (col < 0 || col >= COLS || line < 0 || line >= ROWS) return false;
        int index = (row + line) * COLS + col;
        if (index < shown.size()) {
            String id = shown.get(index).id;
            if (click.button() == GLFW.GLFW_MOUSE_BUTTON_RIGHT) setting.cycleColor(id);
            else if (click.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                setting.toggle(id);
                if (selectedOnly) {
                    shown.remove(index);
                    row = Math.min(row, maxRow());
                }
            }
        }
        return true;
    }

    @Override public boolean mouseScrolled(double mx, double my, double h, double v) {
        row = Math.max(0, Math.min(maxRow(), row - (int) Math.signum(v) * 2));
        return true;
    }

    @Override public boolean keyPressed(KeyEvent input) {
        if (input.key() == GLFW.GLFW_KEY_ESCAPE) onClose();
        else if (input.key() == GLFW.GLFW_KEY_BACKSPACE && !search.isEmpty()) { search = search.substring(0, search.offsetByCodePoints(search.length(), -1)); filter(); }
        return true;
    }

    @Override public boolean charTyped(CharacterEvent input) {
        if (search.length() < 32) { search += new String(Character.toChars(input.codepoint())); filter(); }
        return true;
    }
}
