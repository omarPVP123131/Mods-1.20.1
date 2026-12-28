package com.radiotowers;

import com.mojang.logging.LogUtils;
import com.radiotowers.audio.AudioStreamManager;
import com.radiotowers.command.RadioCommands;
import com.radiotowers.network.ModNetworking;
import com.radiotowers.radio.RadioNetworkManager;
import com.radiotowers.radio.RadioNetworkSavedData;
import com.radiotowers.registry.ModBlockEntities;
import com.radiotowers.registry.ModBlocks;
import com.radiotowers.registry.ModItems;
import com.radiotowers.voice.RadioVoicechatPlugin;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.slf4j.Logger;

@Mod(RadioTowersMod.MOD_ID)
public class RadioTowersMod {
    public static final String MOD_ID = "radiotowers";
    public static final Logger LOGGER = LogUtils.getLogger();

    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MOD_ID);

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> RADIO_TAB =
            CREATIVE_MODE_TABS.register("radio_tab", () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.radiotowers"))
                    .withTabsBefore(CreativeModeTabs.REDSTONE_BLOCKS)
                    .icon(() -> ModItems.PORTABLE_RADIO.get().getDefaultInstance())
                    .displayItems((parameters, output) -> {
                        output.accept(ModItems.RADIO_MANUAL.get());
                        output.accept(ModItems.RADIO_TRANSMITTER.get());
                        output.accept(ModItems.ANTENNA_SEGMENT.get());
                        output.accept(ModItems.ANTENNA_TIP.get());
                        output.accept(ModItems.SIGNAL_REPEATER.get());
                        output.accept(ModItems.RADIO_RECEIVER.get());
                        output.accept(ModItems.RADIO_SPEAKER.get());
                        output.accept(ModItems.STUDIO_MIC.get());
                        output.accept(ModItems.CASSETTE_RECORDER.get());
                        output.accept(ModItems.REQUEST_TICKET.get());
                        output.accept(ModItems.TOWER_METER.get());
                        output.accept(ModItems.PORTABLE_RADIO.get());
                        output.accept(ModItems.REMOTE_CONTROL.get());
                        output.accept(ModItems.DIMENSIONAL_SYNTHESIZER.get());
                        output.accept(ModItems.CASSETTE_TAPE.get());
                    })
                    .build());

    public RadioTowersMod(IEventBus modEventBus, ModContainer modContainer) {
        modContainer.registerConfig(ModConfig.Type.COMMON, RadioTowersConfig.SPEC);

        ModBlocks.BLOCKS.register(modEventBus);
        ModItems.ITEMS.register(modEventBus);
        ModBlockEntities.BLOCK_ENTITIES.register(modEventBus);
        CREATIVE_MODE_TABS.register(modEventBus);

        modEventBus.addListener(ModNetworking::register);
        modEventBus.addListener(this::onRegisterCapabilities);

        NeoForge.EVENT_BUS.addListener(this::onRegisterCommands);
        NeoForge.EVENT_BUS.addListener(this::onServerStarted);
        NeoForge.EVENT_BUS.addListener(this::onServerStarting);
        NeoForge.EVENT_BUS.addListener(this::onServerStopping);
        NeoForge.EVENT_BUS.addListener(this::onServerTick);
        NeoForge.EVENT_BUS.addListener(this::onPlayerLogout);
    }

    private void onRegisterCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(
                Capabilities.EnergyStorage.BLOCK,
                ModBlockEntities.RADIO_TRANSMITTER.get(),
                (be, side) -> be.getEnergyStorage()
        );
    }

    private void onRegisterCommands(RegisterCommandsEvent event) {
        RadioCommands.register(event.getDispatcher());
    }

    private void onServerStarting(ServerStartingEvent event) {
        RadioNetworkManager.clear();
        RadioNetworkManager.bindStorage(RadioNetworkSavedData.get(event.getServer()));
        ModNetworking.clearOpenScreens();
        AudioStreamManager.stopAll();
    }

    private void onServerStarted(ServerStartedEvent event) {
        AudioStreamManager.ensureAudioDirectory();
        LOGGER.info("Radio Towers 5.1.4 inicializado. Carpeta de audio: {}", AudioStreamManager.AUDIO_DIR.toAbsolutePath());
    }

    private void onServerStopping(ServerStoppingEvent event) {
        AudioStreamManager.stopAll();
        ModNetworking.clearOpenScreens();
        RadioNetworkManager.clear();
    }

    private void onServerTick(ServerTickEvent.Post event) {
        RadioVoicechatPlugin.refreshRouting(event.getServer());
        ModNetworking.tickOpenScreens(event.getServer());
        com.radiotowers.audio.AudioStreamManager.tickAutoDj(event.getServer());
    }

    private void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        RadioNetworkManager.onPlayerDisconnect(event.getEntity().getUUID());
        ModNetworking.onPlayerDisconnect(event.getEntity().getUUID());
        if (event.getEntity().getServer() != null) {
            RadioVoicechatPlugin.refreshRouting(event.getEntity().getServer());
        }
    }
}
