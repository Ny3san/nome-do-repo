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
    private final MenuEdit search = new MenuEdit("", 64, s -> true);
    private boolean selecting, scrolling;
    private double scrollGrab;
    private static final int TRACK = ROWS * CELL - 2;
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
        String q = search.value().strip().toLowerCase(Locale.ROOT);
        shown.clear();
        for (Entry e : all) {
            if (selectedOnly && !setting.get().containsKey(e.id)) continue;
            if (e.id.contains(q) || e.name.toLowerCase(Locale.ROOT).contains(q)) shown.add(e);
        }
        row = 0;
    }

    private int maxRow() { return Math.max(0, (shown.size() + COLS - 1) / COLS - ROWS); }
    private int thumb() { return Math.max(10, TRACK * ROWS / (maxRow() + ROWS)); }
    private int thumbY() { return GRID + (TRACK - thumb()) * row / maxRow(); }

    private void dragScroll(double y) {
        row = Math.clamp(Math.round((y - GRID - scrollGrab) * maxRow() / (TRACK - thumb())), 0, maxRow());
    }
    private int left() { return (width - W) / 2; }
    private int top() { return (height - H) / 2; }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { ConfigManager.save(); minecraft.gui.setScreen(parent); }

    @Override public void removed() { Layers.release(Layers.Layer.GUI); }

    @Override public void extractRenderState(GuiGraphicsExtractor c, int mx, int my, float delta) {
        UiAtlas.prepare();
        int x = left(), y = top();
        Backdrop.dim(c, width, height);
        Backdrop.glass(c, x, y, W, H);
        UiAtlas.text(c, "Item ESP", x + PAD, y + 11, 0xFFF4F7FF, 1.35f);
        boolean buttons = my >= y + 6 && my < y + 26;
        boolean clear = buttons && mx >= x + W - 52 && mx < x + W - PAD;
        boolean filter = buttons && mx >= x + W - 143 && mx < x + W - 57;
        int tint = filter ? 0x4FFFFFFF : selectedOnly ? 0x38FFFFFF : 0x18FFFFFF;
        ClickGuiScreen.roundedSurface(c, x + W - 143, y + 6, 86, 20, 7, tint, tint, 0);
        String selected = selectedOnly ? "Show all" : setting.get().size() + " selected";
        UiAtlas.text(c, selected, x + W - 100 - UiAtlas.width(selected, 1.08f) / 2, y + 12, 0xFFF3F4F5, 1.08f);
        ClickGuiScreen.roundedSurface(c, x + W - 52, y + 6, 40, 20, 7, clear ? 0x42FFFFFF : 0x1AFFFFFF, clear ? 0x2EFFFFFF : 0x12FFFFFF, 0);
        UiAtlas.text(c, "Clear", x + W - 44, y + 12, 0xFFF3F4F5, 1.08f);
        ClickGuiScreen.roundedSurface(c, x + PAD, y + 31, W - PAD * 2, 20, 10, 0x48FFFFFF, 0x30FFFFFF, 0);
        ClickGuiScreen.roundedSurface(c, x + PAD + 1, y + 32, W - PAD * 2 - 2, 18, 9, 0xFF171819, 0xFF121314, 0);
        Icons.draw(c, Icons.SEARCH, x + PAD + 6, y + 37, 0xFFA3A4AA);
        String count = Integer.toString(shown.size());
        int right = x + W - PAD - 7 - UiAtlas.width(count, 1);
        UiAtlas.text(c, count, right, y + 37, 0xFFA3A4AA, 1);
        search.draw(c, font, x + PAD + 21, y + 37, right - x - PAD - 29, "Type to search items...", 0xFFFFFFFF);
        String hoverName = null;
        for (int i = 0; i < COLS * ROWS; i++) {
            int index = row * COLS + i;
            if (index >= shown.size()) break;
            Entry e = shown.get(index);
            int cx = x + PAD + i % COLS * CELL, cy = y + GRID + i / COLS * CELL;
            boolean hover = mx >= cx && mx < cx + CELL && my >= cy && my < cy + CELL;
            boolean chosen = setting.get().containsKey(e.id);
            int rgb = chosen ? setting.color(e.id) : 0xFFFFFFFF;
            int bg = Colors.alpha(rgb, hover ? 0x58 : chosen ? 0x36 : 0x11);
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
            int sy = y + thumbY();
            c.fill(x + W - 7, sy, x + W - 5, sy + thumb(), scrolling ? 0xFFFFFFFF : 0x89FFFFFF);
        }
        String hint = "Right-click for color";
        int hx = x + W - PAD - UiAtlas.width(hint, 1);
        UiAtlas.text(c, hint, hx, y + H - 17, 0xFFB0BBD1, 1);
        UiAtlas.text(c, UiAtlas.fit(hoverName == null ? "Click to select" : hoverName, hx - x - PAD - 8, 1.08f),
                x + PAD, y + H - 17, hoverName == null ? 0xFFB0BBD1 : 0xFFFFFFFF, 1.08f);
    }

    @Override public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        double mx = click.x() - left(), my = click.y() - top();
        if (my >= 31 && my < 51 && mx >= PAD && mx < W - PAD) {
            if (click.button() == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                search.input.selectAll();
                search.input.insertText("");
                filter();
            } else if (doubled) search.input.selectAll();
            else {
                search.point(font, mx - PAD - 21, click.hasShiftDown());
                selecting = true;
            }
            return true;
        }
        if (my >= 6 && my < 26 && click.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            if (mx >= W - 52 && mx < W - PAD) { setting.reset(); selectedOnly = false; filter(); return true; }
            if (mx >= W - 143 && mx < W - 57) { selectedOnly = !selectedOnly; filter(); return true; }
        }
        if (click.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT && maxRow() > 0 &&
                mx >= W - PAD && mx < W && my >= GRID && my < GRID + TRACK) {
            scrolling = true;
            scrollGrab = my >= thumbY() && my < thumbY() + thumb() ? my - thumbY() : thumb() / 2.0;
            dragScroll(my);
            return true;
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

    @Override public boolean mouseDragged(MouseButtonEvent click, double dx, double dy) {
        if (scrolling && maxRow() > 0) dragScroll(click.y() - top());
        if (selecting) search.point(font, click.x() - left() - PAD - 21, true);
        return selecting || scrolling;
    }

    @Override public boolean mouseReleased(MouseButtonEvent click) {
        selecting = scrolling = false;
        return super.mouseReleased(click);
    }

    @Override public boolean mouseScrolled(double mx, double my, double h, double v) {
        row = Math.max(0, Math.min(maxRow(), row - (int) Math.signum(v) * 2));
        return true;
    }

    @Override public boolean keyPressed(KeyEvent input) {
        String old = search.value();
        if (input.key() == GLFW.GLFW_KEY_ESCAPE) onClose();
        else if (input.hasControlDown() && input.key() == GLFW.GLFW_KEY_F) search.input.selectAll();
        else search.input.keyPressed(input);
        if (!old.equals(search.value())) filter();
        return true;
    }

    @Override public boolean charTyped(CharacterEvent input) {
        String old = search.value();
        search.input.charTyped(input);
        if (!old.equals(search.value())) filter();
        return true;
    }
}
