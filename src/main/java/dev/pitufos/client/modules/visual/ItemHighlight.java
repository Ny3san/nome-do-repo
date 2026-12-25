package dev.pitufos.client.modules.visual;

import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.ColorSetting;
import dev.pitufos.client.setting.ModeSetting;
import dev.pitufos.client.setting.NumberSetting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/** Border around worn-out items, in the hotbar and in every inventory screen. */
public final class ItemHighlight extends Module {
    private static ItemHighlight instance;

    private final NumberSetting threshold = add(new NumberSetting("ThresholdPercent", 15, 1, 100, 1).suffix("%"));
    private final ModeSetting applyTo = add(new ModeSetting("ApplyTo", "All", "All", "ArmorOnly", "ToolsOnly"));
    private final ColorSetting color = add(new ColorSetting("Color", "#FF0000"));
    private final BoolSetting tint = add(new BoolSetting("Tint", false).desc("Also tints the item softly."));
    private final BoolSetting pulse = add(new BoolSetting("Pulse", false).desc("Fades the highlight in and out."));

    public ItemHighlight() {
        super("Item Highlight", "Marks items that are about to break", Category.VISUAL, "Items");
        instance = this;
    }

    /** Called between an item's icon and its bar, cooldown and count. */
    public static void draw(GuiGraphicsExtractor gui, ItemStack stack, int x, int y) {
        ItemHighlight m = instance;
        if (m == null || !m.isEnabled() || !stack.isDamageableItem()) return;
        int max = stack.getMaxDamage();
        if ((max - stack.getDamageValue()) * 100L > (long) m.threshold.intValue() * max) return;
        if (!m.applyTo.is("All") && isArmor(stack) != m.applyTo.is("ArmorOnly")) return;
        float alpha = m.pulse.on() ? 0.65f + 0.35f * (float) Math.sin(System.currentTimeMillis() % 1500 / 1500.0 * 2 * Math.PI) : 1;
        if (m.tint.on()) gui.fill(x, y, x + 16, y + 16, m.color.argbScaled(alpha * 0.3f));
        gui.outline(x - 1, y - 1, 18, 18, m.color.argbScaled(alpha));
    }

    /** Everything else that wears out counts as a tool: weapons, bows, shields, rods. */
    private static boolean isArmor(ItemStack stack) {
        var worn = stack.get(DataComponents.EQUIPPABLE);
        return worn != null && worn.slot().getType() == EquipmentSlot.Type.HUMANOID_ARMOR;
    }
}
