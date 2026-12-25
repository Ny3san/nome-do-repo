package dev.pitufos.client.modules.visual;

import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.ColorSetting;
import java.util.List;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/** "Durability: 1234 / 1561 (79%)" in item tooltips. */
public final class DurabilityNumbers extends Module {
    private final BoolSetting numbers = add(new BoolSetting("ShowNumbers", true));
    private final BoolSetting max = add(new BoolSetting("ShowMaxDurability", true)).visibleWhen(numbers::on);
    private final BoolSetting percent = add(new BoolSetting("ShowPercent", true));
    private final BoolSetting onlyDamaged = add(new BoolSetting("OnlyWhenDamaged", false).desc("Hides the line on unused items."));
    private final ColorSetting color = add(new ColorSetting("Color", "#AAAAAA"));

    public DurabilityNumbers() {
        super("Durability Numbers", "Shows durability in item tooltips", Category.VISUAL, "Items");
        ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> { if (isEnabled()) addLine(stack, flag, lines); });
    }

    private void addLine(ItemStack stack, TooltipFlag flag, List<Component> lines) {
        if (!stack.isDamageableItem() || onlyDamaged.on() && !stack.isDamaged() || !numbers.on() && !percent.on()) return;
        int total = stack.getMaxDamage(), left = total - stack.getDamageValue();
        String text = numbers.on() ? left + (max.on() ? " / " + total : "") : "";
        if (percent.on()) {
            String p = left * 100L / total + "%";
            text += numbers.on() ? " (" + p + ")" : p;
        }
        Component line = Component.literal("Durability: " + text).withColor(color.rgb());
        // Advanced tooltips (F3+H) end with vanilla's own durability line and the item id.
        if (flag.isAdvanced()) {
            String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            for (int i = 0; i < lines.size(); i++) {
                if (lines.get(i).getContents() instanceof TranslatableContents t && t.getKey().equals("item.durability")) {
                    lines.set(i, line);
                    return;
                }
                if (lines.get(i).getString().equals(id)) {
                    lines.add(i, line);
                    return;
                }
            }
        }
        lines.add(line);
    }
}
