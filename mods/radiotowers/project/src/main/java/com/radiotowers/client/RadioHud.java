package com.radiotowers.client;

import com.radiotowers.RadioTowersMod;
import com.radiotowers.item.CassetteTapeItem;
import com.radiotowers.registry.ModBlocks;
import com.radiotowers.registry.ModItems;
import com.radiotowers.network.StationStatePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import com.radiotowers.network.RadioActionPayload;
import com.radiotowers.util.RadioText;
import net.minecraft.core.BlockPos;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.network.PacketDistributor;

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
        private static final long MAX_STATE_AGE_MS = 10_000;
        private static long lastVolumeAdjustMs;
        private static long lastSpeakerCheckMs;
        private static double lastSpeakerFreq = Double.NaN;
        private static boolean speakerNearCache;
        private static long lastCarryCheckMs;
        private static boolean carriesCache;
        private static long lastCardClickMs;

        /** Lleva la radio portatil o el sintetizador encima (inventario/mano/cinturion), cacheado 1s
         *  para no recorrer el inventario en cada frame. */
        private static boolean carriesCached(Minecraft mc) {
            long now = System.currentTimeMillis();
            if (now - lastCarryCheckMs > 1000) {
                lastCarryCheckMs = now;
                carriesCache = RadioClientKeybinds.carries(mc.player, ModItems.PORTABLE_RADIO.get())
                        || RadioClientKeybinds.carries(mc.player, ModItems.DIMENSIONAL_SYNTHESIZER.get());
            }
            return carriesCache;
        }

        /** Hay un altavoz cerca (radio de 3, altura 2) en la frecuencia indicada, escaneado cada segundo. */
        private static boolean speakerNear(Minecraft mc, double freq) {
            long now = System.currentTimeMillis();
            if (now - lastSpeakerCheckMs > 1000 || Math.abs(freq - lastSpeakerFreq) > 0.001) {
                lastSpeakerCheckMs = now;
                lastSpeakerFreq = freq;
                speakerNearCache = false;
                if (mc.player != null && mc.level != null) {
                    var center = mc.player.blockPosition();
                    outer:
                    for (int dx = -3; dx <= 3; dx++) {
                        for (int dy = -2; dy <= 2; dy++) {
                            for (int dz = -3; dz <= 3; dz++) {
                                var pos = center.offset(dx, dy, dz);
                                if (mc.level.getBlockState(pos).is(ModBlocks.RADIO_SPEAKER.get())
                                        && mc.level.getBlockEntity(pos)
                                                instanceof com.radiotowers.blockentity.RadioSpeakerBlockEntity spk
                                        && Math.abs(spk.getFrequency() - freq) < 0.05) {
                                    speakerNearCache = true;
                                    break outer;
                                }
                            }
                        }
                    }
                }
            }
            return speakerNearCache;
        }

        @SubscribeEvent
        public static void onRenderGui(RenderGuiEvent.Post event) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.screen != null) return;
            StationStatePayload state = ClientScreenOpener.lastHudState();
            if (state == null) return;
            if (System.currentTimeMillis() - ClientScreenOpener.lastHudStamp() > MAX_STATE_AGE_MS) return;
            if (ClientStationAliases.hudHidden()) return;
            boolean hearing = state.signal() > 0.0 && state.current() != null && !state.current().isBlank();
            if (!carriesCached(mc) && !hearing && !speakerNear(mc, state.frequency())) return;

            GuiGraphics g = event.getGuiGraphics();
            var font = mc.font;
            int sw = mc.getWindow().getGuiScaledWidth();
            int sh = mc.getWindow().getGuiScaledHeight();
            int panelW = 240;
            int panelH = 40;
            int[] origin = cardOrigin(sw, sh);
            int x = origin[0];
            int y = origin[1];

            g.fill(x, y, x + panelW, y + panelH, 0xC010141C);
            g.fill(x, y, x + panelW, y + 1, 0xFFFFB454);
            g.fill(x, y + panelH - 1, x + panelW, y + panelH, 0xFF2A3444);
            g.fill(x, y, x + 1, y + panelH, 0xFF2A3444);
            g.fill(x + panelW - 1, y, x + panelW, y + panelH, 0xFF2A3444);

            String freq = String.format(Locale.ROOT, "%.1f", state.frequency());
            int chipW = font.width(freq) + 10;
            g.fill(x + 6, y + 5, x + 6 + chipW, y + 16, state.powered() ? 0xFF3A2A12 : 0xFF232B36);
            g.drawString(font, freq, x + 11, y + 6, state.powered() ? 0xFFFFB454 : 0xFF8FA3B8);

            int linkColor = switch (state.link()) {
                case DIMENSIONAL -> RadioUi.DIMENSIONAL;
                case REPEATER -> RadioUi.CYAN;
                case NONE -> 0xFF8FA3B8;
                default -> 0xFFFFB454;
            };
            int barsX = x + 10 + chipW;
            double[] thresholds = {0.05, 0.35, 0.65, 0.90};
            int[] heights = {4, 7, 10, 12};
            for (int i = 0; i < 4; i++) {
                int bx = barsX + i * 5;
                g.fill(bx, y + 16 - heights[i], bx + 3, y + 16,
                        state.signal() >= thresholds[i] ? linkColor : 0xFF2A3444);
            }
            int titleX = barsX + 24;

            long now = System.currentTimeMillis();
            boolean showVolume = state.volume() < 100 || now - lastVolumeAdjustMs < 2_000;
            String volText = state.volume() + "%";
            int rightReserve = 30 + (showVolume ? font.width(volText) + 6 : 0);
            String stationShown = ClientStationAliases.get(state.frequency());
            if (stationShown == null || stationShown.isBlank()) stationShown = state.stationName();
            String currentSrc = state.current() != null && !state.current().isBlank()
                    ? state.current() : stationShown;
            String current = RadioUi.trim(font, currentSrc == null ? "" : currentSrc,
                    Math.max(20, x + panelW - rightReserve - titleX));
            g.drawString(font, current, titleX, y + 6, state.powered() ? 0xFFE8EEF4 : 0xFF8FA3B8);

            if (showVolume) {
                g.drawString(font, volText, x + panelW - 26 - font.width(volText), y + 6, 0xFF8FA3B8);
            }

            if (state.paused()) {
                g.fill(x + panelW - 16, y + 6, x + panelW - 13, y + 13, 0xFFFF7777);
                g.fill(x + panelW - 10, y + 6, x + panelW - 7, y + 13, 0xFFFF7777);
            }

            String timeText = state.durationSeconds() > 0
                    ? CassetteTapeItem.formatDuration(state.positionSeconds())
                            + " / " + CassetteTapeItem.formatDuration(state.durationSeconds())
                    : "";
            StringBuilder sub = new StringBuilder();
            if (state.current() != null && !state.current().isBlank()
                    && stationShown != null && !stationShown.isBlank()) sub.append(stationShown);
            if (state.queue() != null && !state.queue().isEmpty()) {
                if (sub.length() > 0) sub.append("  ");
                sub.append("+").append(state.queue().size());
            }
            if (sub.length() > 0) {
                int subMaxW = panelW - 16 - (timeText.isEmpty() ? 0 : font.width(timeText) + 8);
                g.drawString(font, RadioUi.trim(font, sub.toString(), Math.max(20, subMaxW)), x + 8, y + 19, 0xFF8FA3B8);
            }
            if (!timeText.isEmpty()) {
                g.drawString(font, timeText, x + panelW - 8 - font.width(timeText), y + 19, 0xFF8FA3B8);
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

        /** Esquina elegida de la tarjetita (ver tecla J): {x, y} de su esquina superior izquierda. */
        private static int[] cardOrigin(int sw, int sh) {
            int pos = ClientStationAliases.hudPos();
            int x = (pos == 1 || pos == 3) ? 8 : sw - 240 - 8;
            int y = pos >= 2 ? 8 : sh - 70;
            return new int[]{x, y};
        }

        /** Clic derecho sobre la tarjetita: silencio/restaurar (como la tecla M).
         *  Clic central: copia la pista actual al portapapeles.
         *  Doble clic izquierdo: abre la radio portatil/sintetizador llevados encima. */
        @SubscribeEvent
        public static void onMouseClick(InputEvent.MouseButton.Pre event) {
            if (event.getButton() < 0 || event.getButton() > 2) return;
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.screen != null) return;
            StationStatePayload state = ClientScreenOpener.lastHudState();
            if (state == null || !state.powered()) return;
            if (System.currentTimeMillis() - ClientScreenOpener.lastHudStamp() > MAX_STATE_AGE_MS) return;
            if (ClientStationAliases.hudHidden()) return;
            int[] origin = cardOrigin(mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
            // MouseButton no trae coordenadas: se toman del raton y se escalan a GUI.
            var window = mc.getWindow();
            double mx = window.getWidth() > 0
                    ? mc.mouseHandler.xpos() * window.getGuiScaledWidth() / window.getWidth() : 0;
            double my = window.getHeight() > 0
                    ? mc.mouseHandler.ypos() * window.getGuiScaledHeight() / window.getHeight() : 0;
            if (mx < origin[0] || mx > origin[0] + 240 || my < origin[1] || my > origin[1] + 40) return;
            if (event.getButton() == 1) {
                RadioClientKeybinds.toggleMute();
            } else if (event.getButton() == 0) {
                long nowMs = System.currentTimeMillis();
                boolean doubleClick = nowMs - lastCardClickMs < 300;
                lastCardClickMs = doubleClick ? 0 : nowMs;
                if (!doubleClick) return;
                if (!RadioClientKeybinds.carries(mc.player, ModItems.PORTABLE_RADIO.get())
                        && !RadioClientKeybinds.carries(mc.player, ModItems.DIMENSIONAL_SYNTHESIZER.get())) {
                    return;
                }
                PacketDistributor.sendToServer(new RadioActionPayload(
                        RadioActionPayload.Action.OPEN_PORTABLE, BlockPos.ZERO, 98.5, true, 100, ""
                ));
            } else if (state.current() != null && !state.current().isBlank()) {
                mc.keyboardHandler.setClipboard(RadioUi.parseTrackLabel(state.current()).title());
                mc.player.displayClientMessage(
                        RadioText.tr("screen.radiotowers.receiver.copied"), false);
            } else {
                return;
            }
            event.setCanceled(true);
        }

        /** Rueda del ratón sobre el chip: ajusta el volumen de escucha (±5). */
        @SubscribeEvent
        public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.screen != null) return;
            StationStatePayload state = ClientScreenOpener.lastHudState();
            if (state == null || !state.powered()) return;
            if (System.currentTimeMillis() - ClientScreenOpener.lastHudStamp() > MAX_STATE_AGE_MS) return;
            if (ClientStationAliases.hudHidden()) return;
            int sw = mc.getWindow().getGuiScaledWidth();
            int sh = mc.getWindow().getGuiScaledHeight();
            int[] origin = cardOrigin(sw, sh);
            int x = origin[0];
            int y = origin[1];
            double mx = event.getMouseX();
            double my = event.getMouseY();
            if (mx < x || mx > x + 240 || my < y || my > y + 40) return;
            int delta = (int) Math.signum(event.getScrollDeltaY());
            if (delta == 0) return;
            int volume = Math.max(0, Math.min(100, state.volume() + delta * 5));
            if (volume == state.volume()) return;
            PacketDistributor.sendToServer(new RadioActionPayload(
                    RadioActionPayload.Action.UPDATE_PORTABLE, BlockPos.ZERO,
                    state.frequency(), state.powered(), volume, ""));
            lastVolumeAdjustMs = System.currentTimeMillis();
            RadioClientKeybinds.noteVolume(volume);
            event.setCanceled(true);
        }
    }
}
