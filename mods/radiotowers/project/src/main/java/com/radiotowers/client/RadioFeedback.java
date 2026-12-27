package com.radiotowers.client;

import com.radiotowers.RadioTowersMod;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;

/**
 * El servidor responde en la barra de acción, que queda desenfocada detrás de una
 * pantalla abierta. Aquí se copia la respuesta al pie del panel.
 */
@EventBusSubscriber(modid = RadioTowersMod.MOD_ID, value = Dist.CLIENT)
public final class RadioFeedback {
    private static final String[] PREFIX_KEYS = {
            "message.radiotowers.chat.radio",
            "message.radiotowers.chat.remote",
            "message.radiotowers.chat.cassette",
            "message.radiotowers.chat.speaker",
            "message.radiotowers.chat.repeater",
            "message.radiotowers.chat.mic"
    };

    private RadioFeedback() {}

    @SubscribeEvent
    public static void onSystemMessage(ClientChatReceivedEvent.System event) {
        if (!event.isOverlay() || !(Minecraft.getInstance().screen instanceof RadioScreenBase screen)) return;
        Component message = event.getMessage();
        String text = ChatFormatting.stripFormatting(message.getString());
        for (String key : PREFIX_KEYS) {
            String prefix = Component.translatable(key, "").getString().trim();
            if (!prefix.isEmpty() && text.startsWith(prefix)) {
                screen.showFeedback(text, containsErrorColor(message));
                return;
            }
        }
    }

    private static boolean containsErrorColor(Component component) {
        if (isError(component.getStyle())) return true;
        for (Component sibling : component.getSiblings()) {
            if (containsErrorColor(sibling)) return true;
        }
        return false;
    }

    private static boolean isError(Style style) {
        TextColor color = style.getColor();
        return color != null && color.getValue() == 0xFF5555;
    }
}
