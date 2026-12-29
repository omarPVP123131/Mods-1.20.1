package com.radiotowers.client;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.radiotowers.RadioTowersMod;
import com.radiotowers.radio.RadioNetworkManager;
import com.radiotowers.util.RadioText;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

import java.util.Locale;

/** Comandos solo-cliente: /radioalias (nombres locales de emisora) y /radiosleep (apagado temporizado).
 *  No viajan al servidor: los resuelve el propio cliente antes de enviar el chat. */
@EventBusSubscriber(modid = RadioTowersMod.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientRadioCommands {
    private ClientRadioCommands() {}

    @SubscribeEvent
    public static void register(RegisterClientCommandsEvent event) {
        var dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("radioalias")
                .then(Commands.argument("frequency", DoubleArgumentType.doubleArg(88.0, 108.0))
                        .then(Commands.argument("name", StringArgumentType.greedyString())
                                .executes(ctx -> {
                                    double freq = RadioNetworkManager.normalizeFreq(
                                            DoubleArgumentType.getDouble(ctx, "frequency"));
                                    String name = StringArgumentType.getString(ctx, "name").trim();
                                    String freqText = String.format(Locale.ROOT, "%.1f", freq);
                                    Minecraft mc = Minecraft.getInstance();
                                    if (mc.player != null) {
                                        if (name.equalsIgnoreCase("clear")) {
                                            ClientStationAliases.set(freq, "");
                                            mc.player.displayClientMessage(
                                                    RadioText.tr("message.radiotowers.alias_cleared", freqText), false);
                                        } else {
                                            ClientStationAliases.set(freq, name);
                                            mc.player.displayClientMessage(
                                                    RadioText.tr("message.radiotowers.alias_set", freqText, name), false);
                                        }
                                    }
                                    return 1;
                                }))));
        dispatcher.register(Commands.literal("radiosleep")
                .then(Commands.argument("minutes", IntegerArgumentType.integer(0, 240))
                        .executes(ctx -> {
                            int minutes = IntegerArgumentType.getInteger(ctx, "minutes");
                            RadioClientKeybinds.setSleepTimer(minutes);
                            Minecraft mc = Minecraft.getInstance();
                            if (mc.player != null) {
                                mc.player.displayClientMessage(RadioText.tr(minutes <= 0
                                        ? "message.radiotowers.sleep_off"
                                        : "message.radiotowers.sleep_set", minutes), false);
                            }
                            return 1;
                        })));
    }
}
