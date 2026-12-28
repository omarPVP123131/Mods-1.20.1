package com.radiotowers.client;

import com.radiotowers.RadioTowersMod;
import com.radiotowers.network.StationStatePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

import java.util.Locale;

/**
 * HUD "ahora suena": chip centrado sobre el hotbar con frecuencia, tema actual y progreso
 * cuando el jugador está sintonizado a una estación con algo sonando. Se alimenta de los
 * estados que el servidor empuja cada segundo a los jugadores sintonizados.
 */
public final class RadioHud {
    private RadioHud() {}

    @EventBusSubscriber(modid = RadioTowersMod.MOD_ID, value = Dist.CLIENT)
    public static class Handler {
        private static final long MAX_STATE_AGE_MS = 6_000;

        @SubscribeEvent
        public static void onRenderGui(RenderGuiEvent.Post event) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.screen != null) return;
            StationStatePayload state = ClientScreenOpener.lastHudState();
            if (state == null || state.current() == null || state.current().isBlank()) return;
            if (System.currentTimeMillis() - ClientScreenOpener.lastHudStamp() > MAX_STATE_AGE_MS) return;

            GuiGraphics g = event.getGuiGraphics();
            var font = mc.font;
            int sw = mc.getWindow().getGuiScaledWidth();
            int sh = mc.getWindow().getGuiScaledHeight();
            int panelW = 236;
            int panelH = 34;
            int x = (sw - panelW) / 2;
            int y = sh - 66;

            g.fill(x, y, x + panelW, y + panelH, 0xC010141C);
            g.fill(x, y, x + panelW, y + 1, 0xFFFFB454);
            g.fill(x, y + panelH - 1, x + panelW, y + panelH, 0xFF2A3444);
            g.fill(x, y, x + 1, y + panelH, 0xFF2A3444);
            g.fill(x + panelW - 1, y, x + panelW, y + panelH, 0xFF2A3444);

            String freq = String.format(Locale.ROOT, "%.1f", state.frequency());
            int chipW = font.width(freq) + 10;
            g.fill(x + 6, y + 5, x + 6 + chipW, y + 16, 0xFF3A2A12);
            g.drawString(font, freq, x + 11, y + 6, 0xFFFFB454);
            int titleX = x + 12 + chipW;
            String current = font.plainSubstrByWidth(state.current(), Math.max(20, x + panelW - 30 - titleX));
            g.drawString(font, current, titleX, y + 6, 0xFFE8EEF4);

            if (state.paused()) {
                g.fill(x + panelW - 16, y + 6, x + panelW - 13, y + 13, 0xFFFF7777);
                g.fill(x + panelW - 10, y + 6, x + panelW - 7, y + 13, 0xFFFF7777);
            }

            if (state.durationSeconds() > 0) {
                int barX = x + 8;
                int barY = y + panelH - 8;
                int barW = panelW - 16;
                g.fill(barX, barY, barX + barW, barY + 3, 0xFF2A3444);
                int filled = (int) Math.round(barW * Math.max(0.0,
                        Math.min(1.0, state.positionSeconds() / (double) state.durationSeconds())));
                if (filled > 0) g.fill(barX, barY, barX + filled, barY + 3, 0xFFFFB454);
            }
        }
    }
}
