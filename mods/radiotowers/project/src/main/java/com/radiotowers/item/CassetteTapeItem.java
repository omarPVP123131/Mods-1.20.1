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
    public static final String KEY_DURATION = "TrackDurationSeconds";
    public static final String KEY_SOURCE = "TrackSource";
    public static final String KEY_UPLOADER = "TrackUploader";

    public CassetteTapeItem(Properties properties) {
        super(properties);
    }

    public static void writeTrack(ItemStack stack, String target, String label) {
        writeTrackFull(stack, target, label, -1, "", "");
    }

    /** Escribe pista completa: destino, título, duración (-1 si no se sabe), origen y autor. */
    public static void writeTrackFull(ItemStack stack, String target, String label,
                                      long durationSeconds, String source, String uploader) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        String cleanTarget = target == null ? "" : target.trim();
        tag.putString(KEY_TARGET, cleanTarget);
        tag.putString(KEY_LABEL, (label == null || label.isBlank()) ? cleanTarget : label.trim());
        tag.putInt(KEY_DURATION, (int) Math.max(-1, Math.min(Integer.MAX_VALUE, durationSeconds)));
        tag.putString(KEY_SOURCE, source == null ? "" : source.trim());
        tag.putString(KEY_UPLOADER, uploader == null ? "" : uploader.trim());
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

    /** Duración grabada en segundos, o -1 si el casete no la conoce. */
    public static long getTrackDurationSeconds(ItemStack stack) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.contains(KEY_DURATION) ? tag.getInt(KEY_DURATION) : -1;
    }

    /** Código de origen grabado: "youtube", "link", "search", "local" o "". */
    public static String getTrackSource(ItemStack stack) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.contains(KEY_SOURCE) ? tag.getString(KEY_SOURCE) : "";
    }

    public static String getTrackUploader(ItemStack stack) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.contains(KEY_UPLOADER) ? tag.getString(KEY_UPLOADER) : "";
    }

    /** "m:ss" (u "h:mm:ss") para tooltips y progreso. */
    public static String formatDuration(long totalSeconds) {
        if (totalSeconds < 0) return "--:--";
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;
        return hours > 0
                ? String.format(java.util.Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
                : String.format(java.util.Locale.ROOT, "%d:%02d", minutes, seconds);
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
            long duration = getTrackDurationSeconds(stack);
            if (duration >= 0) {
                tooltip.add(com.radiotowers.util.RadioText.tr("tooltip.radiotowers.cassette.duration", formatDuration(duration))
                        .withStyle(net.minecraft.ChatFormatting.GRAY));
            }
            String source = getTrackSource(stack);
            if (!source.isBlank()) {
                tooltip.add(com.radiotowers.util.RadioText.tr("tooltip.radiotowers.cassette.source",
                                com.radiotowers.util.RadioText.str("tooltip.radiotowers.cassette.source." + source))
                        .withStyle(net.minecraft.ChatFormatting.GRAY));
            }
            String uploader = getTrackUploader(stack);
            if (!uploader.isBlank()) {
                tooltip.add(com.radiotowers.util.RadioText.tr("tooltip.radiotowers.cassette.uploader", uploader)
                        .withStyle(net.minecraft.ChatFormatting.GRAY));
            }
            tooltip.add(com.radiotowers.util.RadioText.tr("tooltip.radiotowers.cassette.use_hint")
                    .withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
        }
    }
}
