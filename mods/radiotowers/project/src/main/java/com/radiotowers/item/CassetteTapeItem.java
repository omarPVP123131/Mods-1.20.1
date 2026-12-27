package com.radiotowers.item;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;

import java.util.List;

/**
 * Casete grabable: almacena un archivo MP3 local o una URL de YouTube
 * para compartir mixtapes entre jugadores e insertarlos en el transmisor.
 */
public class CassetteTapeItem extends Item {
    public static final String KEY_TARGET = "TrackTarget";
    public static final String KEY_LABEL = "TrackLabel";

    public CassetteTapeItem(Properties properties) {
        super(properties);
    }

    public static void writeTrack(ItemStack stack, String target, String label) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        tag.putString(KEY_TARGET, target == null ? "" : target.trim());
        tag.putString(KEY_LABEL, (label == null || label.isBlank()) ? target : label.trim());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    public static String getTrackTarget(ItemStack stack) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.contains(KEY_TARGET) ? tag.getString(KEY_TARGET) : "";
    }

    public static String getTrackLabel(ItemStack stack) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.contains(KEY_LABEL) ? tag.getString(KEY_LABEL)
                : com.radiotowers.util.RadioText.str("tooltip.radiotowers.cassette.empty_label");
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        String target = getTrackTarget(stack);
        if (target.isEmpty()) {
            tooltip.add(com.radiotowers.util.RadioText.tr("tooltip.radiotowers.cassette.empty")
                    .withStyle(net.minecraft.ChatFormatting.GRAY));
        } else {
            tooltip.add(com.radiotowers.util.RadioText.tr("tooltip.radiotowers.cassette.track", getTrackLabel(stack))
                    .withStyle(net.minecraft.ChatFormatting.AQUA));
            tooltip.add(com.radiotowers.util.RadioText.tr("tooltip.radiotowers.cassette.use_hint")
                    .withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
        }
    }
}
