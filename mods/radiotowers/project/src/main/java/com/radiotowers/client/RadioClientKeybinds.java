package com.radiotowers.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.radiotowers.RadioTowersMod;
import com.radiotowers.network.RadioActionPayload;
import com.radiotowers.network.StationStatePayload;
import com.radiotowers.util.RadioText;
import com.radiotowers.registry.ModItems;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = RadioTowersMod.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class RadioClientKeybinds {
    public static final KeyMapping OPEN_RADAR = new KeyMapping(
            "key.radiotowers.open_radar",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_R,
            "key.categories.radiotowers"
    );

    public static final KeyMapping OPEN_REQUEST = new KeyMapping(
            "key.radiotowers.open_request",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_B,
            "key.categories.radiotowers"
    );

    public static final KeyMapping OPEN_REMOTE = new KeyMapping(
            "key.radiotowers.open_remote",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_K,
            "key.categories.radiotowers"
    );

    public static final KeyMapping TOGGLE_MUTE = new KeyMapping(
            "key.radiotowers.toggle_mute",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_M,
            "key.categories.radiotowers"
    );

    public static final KeyMapping TOGGLE_HUD = new KeyMapping(
            "key.radiotowers.toggle_hud",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_H,
            "key.categories.radiotowers"
    );

    public static final KeyMapping MOVE_HUD = new KeyMapping(
            "key.radiotowers.move_hud",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_J,
            "key.categories.radiotowers"
    );

    public static final KeyMapping OPEN_PORTABLE_RADIO = new KeyMapping(
            "key.radiotowers.open_portable",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_O,
            "key.categories.radiotowers"
    );

    private static int lastVolume = 100;
    private static boolean muted;

    /** La rueda del HUD y el propio mute mantienen el ultimo volumen conocido (>0). */
    public static void noteVolume(int volume) {
        if (volume > 0) {
            lastVolume = volume;
            muted = false;
        } else if (!muted) {
            muted = true;
        }
    }

    private static long sleepDeadlineMs;
    private static int sleepSetMinutes;

    /** Temporizador de apagado (cliente): minutos <= 0 lo cancela. Al vencer desintoniza. */
    public static void setSleepTimer(int minutes) {
        sleepSetMinutes = Math.max(0, minutes);
        sleepDeadlineMs = minutes <= 0 ? 0 : System.currentTimeMillis() + minutes * 60_000L;
    }

    /** Paso elegido del temporizador (15/30/60); 0 si no hay ninguno o ya vencio. */
    public static int sleepTimerMinutes() {
        if (sleepDeadlineMs <= 0 || System.currentTimeMillis() >= sleepDeadlineMs) return 0;
        return sleepSetMinutes;
    }

    private RadioClientKeybinds() {}

    @SubscribeEvent
    public static void registerKeys(RegisterKeyMappingsEvent event) {
        event.register(OPEN_RADAR);
        event.register(OPEN_REQUEST);
        event.register(OPEN_REMOTE);
        event.register(TOGGLE_MUTE);
        event.register(TOGGLE_HUD);
        event.register(MOVE_HUD);
        event.register(OPEN_PORTABLE_RADIO);
    }

    static boolean carries(Player player, Item item) {
        return player.getInventory().hasAnyMatching(s -> s.is(item))
                || player.getOffhandItem().is(item)
                || CuriosCompat.hasCurio(player, item);
    }

    /** Alterna silencio/restaurar volumen sin resintonizar (SET_VOLUME no toca la sintonia).
     *  Lo usan la tecla M y el clic derecho en la tarjetita del HUD. */
    public static void toggleMute() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        StationStatePayload hud = ClientScreenOpener.lastHudState();
        boolean fresh = hud != null
                && System.currentTimeMillis() - ClientScreenOpener.lastHudStamp() < 10_000;
        double freq = fresh ? hud.frequency() : 98.5;
        if (muted) {
            muted = false;
            PacketDistributor.sendToServer(new RadioActionPayload(
                    RadioActionPayload.Action.SET_VOLUME, BlockPos.ZERO, freq, false, lastVolume, ""));
            mc.player.displayClientMessage(
                    RadioText.tr("message.radiotowers.unmuted", lastVolume), false);
        } else {
            if (fresh && hud.volume() > 0) lastVolume = hud.volume();
            muted = true;
            PacketDistributor.sendToServer(new RadioActionPayload(
                    RadioActionPayload.Action.SET_VOLUME, BlockPos.ZERO, freq, false, 0, ""));
            mc.player.displayClientMessage(
                    RadioText.tr("message.radiotowers.muted"), false);
        }
    }

    @EventBusSubscriber(modid = RadioTowersMod.MOD_ID, value = Dist.CLIENT)
    public static class TickHandler {
        @SubscribeEvent
        public static void onClientTick(ClientTickEvent.Post event) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null) return;
            if (sleepDeadlineMs > 0 && System.currentTimeMillis() >= sleepDeadlineMs) {
                sleepDeadlineMs = 0;
                sleepSetMinutes = 0;
                StationStatePayload hud = ClientScreenOpener.lastHudState();
                boolean wasTuned = hud != null
                        && System.currentTimeMillis() - ClientScreenOpener.lastHudStamp() < 10_000;
                if (wasTuned) {
                    PacketDistributor.sendToServer(new RadioActionPayload(
                            RadioActionPayload.Action.UPDATE_PORTABLE, BlockPos.ZERO,
                            hud.frequency(), false, -1, ""));
                    mc.player.displayClientMessage(
                            RadioText.tr("message.radiotowers.sleep_done"), false);
                }
            }
            if (mc.screen != null) {
                // Descarta las pulsaciones hechas con la pantalla abierta: si no,
                // quedarian en cola y se dispararian justo al cerrarla.
                while (OPEN_RADAR.consumeClick()) { }
                while (OPEN_REQUEST.consumeClick()) { }
                while (OPEN_REMOTE.consumeClick()) { }
                while (TOGGLE_MUTE.consumeClick()) { }
                while (TOGGLE_HUD.consumeClick()) { }
                while (MOVE_HUD.consumeClick()) { }
                while (OPEN_PORTABLE_RADIO.consumeClick()) { }
                return;
            }
            while (OPEN_RADAR.consumeClick()) {
                boolean hasRadio = carries(mc.player, ModItems.PORTABLE_RADIO.get())
                        || carries(mc.player, ModItems.DIMENSIONAL_SYNTHESIZER.get());
                if (hasRadio) {
                    PacketDistributor.sendToServer(new RadioActionPayload(
                            RadioActionPayload.Action.OPEN_DIRECTORY, BlockPos.ZERO, 98.5, true, 100, ""
                    ));
                }
            }
            while (OPEN_REMOTE.consumeClick()) {
                if (carries(mc.player, ModItems.REMOTE_CONTROL.get())) {
                    PacketDistributor.sendToServer(new RadioActionPayload(
                            RadioActionPayload.Action.OPEN_REMOTE_CONSOLE, BlockPos.ZERO, 98.5, true, 100, ""
                    ));
                }
            }
            while (OPEN_REQUEST.consumeClick()) {
                if (carries(mc.player, ModItems.REQUEST_TICKET.get())) {
                    PacketDistributor.sendToServer(new RadioActionPayload(
                            RadioActionPayload.Action.OPEN_REQUEST_TICKET, BlockPos.ZERO, 98.5, true, 100, ""
                    ));
                }
            }
            while (TOGGLE_MUTE.consumeClick()) {
                toggleMute();
            }
            while (TOGGLE_HUD.consumeClick()) {
                boolean hidden = ClientStationAliases.setHudHidden(!ClientStationAliases.hudHidden());
                mc.player.displayClientMessage(RadioText.tr(hidden
                        ? "message.radiotowers.hud_hidden"
                        : "message.radiotowers.hud_shown"), false);
            }
            while (MOVE_HUD.consumeClick()) {
                int corner = ClientStationAliases.cycleHudPos();
                mc.player.displayClientMessage(
                        RadioText.tr("message.radiotowers.hud_position", corner + 1), false);
            }
            while (OPEN_PORTABLE_RADIO.consumeClick()) {
                if (carries(mc.player, ModItems.PORTABLE_RADIO.get())
                        || carries(mc.player, ModItems.DIMENSIONAL_SYNTHESIZER.get())) {
                    PacketDistributor.sendToServer(new RadioActionPayload(
                            RadioActionPayload.Action.OPEN_PORTABLE, BlockPos.ZERO, 98.5, true, 100, ""
                    ));
                }
            }
        }
    }
}
