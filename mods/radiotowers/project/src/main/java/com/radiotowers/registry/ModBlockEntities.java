package com.radiotowers.registry;

import com.radiotowers.RadioTowersMod;
import com.radiotowers.blockentity.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public class ModBlockEntities {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, RadioTowersMod.MOD_ID);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<RadioTransmitterBlockEntity>> RADIO_TRANSMITTER =
            BLOCK_ENTITIES.register("radio_transmitter", () ->
                    BlockEntityType.Builder.of(RadioTransmitterBlockEntity::new, ModBlocks.RADIO_TRANSMITTER.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<RadioReceiverBlockEntity>> RADIO_RECEIVER =
            BLOCK_ENTITIES.register("radio_receiver", () ->
                    BlockEntityType.Builder.of(RadioReceiverBlockEntity::new, ModBlocks.RADIO_RECEIVER.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SignalRepeaterBlockEntity>> SIGNAL_REPEATER =
            BLOCK_ENTITIES.register("signal_repeater", () ->
                    BlockEntityType.Builder.of(SignalRepeaterBlockEntity::new, ModBlocks.SIGNAL_REPEATER.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<RadioSpeakerBlockEntity>> RADIO_SPEAKER =
            BLOCK_ENTITIES.register("radio_speaker", () ->
                    BlockEntityType.Builder.of(RadioSpeakerBlockEntity::new, ModBlocks.RADIO_SPEAKER.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<StudioMicBlockEntity>> STUDIO_MIC =
            BLOCK_ENTITIES.register("studio_mic", () ->
                    BlockEntityType.Builder.of(StudioMicBlockEntity::new, ModBlocks.STUDIO_MIC.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CassetteRecorderBlockEntity>> CASSETTE_RECORDER =
            BLOCK_ENTITIES.register("cassette_recorder", () ->
                    BlockEntityType.Builder.of(CassetteRecorderBlockEntity::new, ModBlocks.CASSETTE_RECORDER.get()).build(null));
}
