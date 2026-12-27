package com.radiotowers.util;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Small helpers so every user-facing string goes through the language files. */
public final class RadioText {
    private RadioText() {}

    public static MutableComponent tr(String key, Object... args) {
        return Component.translatable(key, args);
    }

    /** Resolves a translation key on the current side (useful for NBT/labels drawn as plain strings). */
    public static String str(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }

    public static MutableComponent radio(Component message) {
        return Component.translatable("message.radiotowers.chat.radio", message).withStyle(ChatFormatting.GOLD);
    }

    public static MutableComponent radio(String key, Object... args) {
        return radio(tr(key, args));
    }

    public static MutableComponent error(Component message) {
        return Component.translatable("message.radiotowers.chat.radio", message).withStyle(ChatFormatting.RED);
    }

    public static MutableComponent error(String key, Object... args) {
        return error(tr(key, args));
    }

    public static MutableComponent remote(Component message) {
        return Component.translatable("message.radiotowers.chat.remote", message).withStyle(ChatFormatting.GOLD);
    }

    public static MutableComponent remote(String key, Object... args) {
        return remote(tr(key, args));
    }

    public static MutableComponent remoteError(String key, Object... args) {
        return Component.translatable("message.radiotowers.chat.remote", tr(key, args)).withStyle(ChatFormatting.RED);
    }

    public static MutableComponent cassette(Component message) {
        return Component.translatable("message.radiotowers.chat.cassette", message).withStyle(ChatFormatting.GOLD);
    }

    public static MutableComponent speaker(Component message) {
        return Component.translatable("message.radiotowers.chat.speaker", message).withStyle(ChatFormatting.GOLD);
    }

    public static MutableComponent repeater(Component message) {
        return Component.translatable("message.radiotowers.chat.repeater", message).withStyle(ChatFormatting.AQUA);
    }

    public static MutableComponent microphone(Component message) {
        return Component.translatable("message.radiotowers.chat.mic", message).withStyle(ChatFormatting.GOLD);
    }
}
