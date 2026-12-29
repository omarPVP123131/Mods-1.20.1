package com.radiotowers.registry;

import com.radiotowers.RadioTowersMod;
import com.radiotowers.block.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

public class ModBlocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(RadioTowersMod.MOD_ID);

    public static final DeferredBlock<Block> RADIO_TRANSMITTER = BLOCKS.register("radio_transmitter",
            () -> new RadioTransmitterBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(3.5F, 6.0F)
                    .sound(SoundType.METAL)
                    .lightLevel(state -> state.getValue(RadioTransmitterBlock.POWERED) ? 6 : 0)
                    .requiresCorrectToolForDrops()
                    .noOcclusion()));

    public static final DeferredBlock<Block> ANTENNA_SEGMENT = BLOCKS.register("antenna_segment",
            () -> new AntennaSegmentBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_LIGHT_GRAY)
                    .strength(2.0F, 4.0F)
                    .sound(SoundType.METAL)
                    .requiresCorrectToolForDrops()
                    .noOcclusion()));

    public static final DeferredBlock<Block> ANTENNA_TIP = BLOCKS.register("antenna_tip",
            () -> new AntennaTipBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_RED)
                    .strength(2.0F, 4.0F)
                    .sound(SoundType.METAL)
                    .lightLevel(state -> 9)
                    .requiresCorrectToolForDrops()
                    .noOcclusion()));

    public static final DeferredBlock<Block> SIGNAL_REPEATER = BLOCKS.register("signal_repeater",
            () -> new SignalRepeaterBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_CYAN)
                    .strength(3.0F, 5.0F)
                    .sound(SoundType.METAL)
                    .lightLevel(state -> state.getValue(SignalRepeaterBlock.ACTIVE) ? 5 : 0)
                    .requiresCorrectToolForDrops()
                    .noOcclusion()));

    public static final DeferredBlock<Block> RADIO_RECEIVER = BLOCKS.register("radio_receiver",
            () -> new RadioReceiverBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(2.5F, 4.0F)
                    .sound(SoundType.METAL)
                    .requiresCorrectToolForDrops()
                    .noOcclusion()));

    public static final DeferredBlock<Block> RADIO_SPEAKER = BLOCKS.register("radio_speaker",
            () -> new RadioSpeakerBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(2.5F, 4.0F)
                    .sound(SoundType.METAL)
                    .requiresCorrectToolForDrops()
                    .noOcclusion()));

    public static final DeferredBlock<Block> STUDIO_MIC = BLOCKS.register("studio_mic",
            () -> new StudioMicBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(1.5F, 2.0F)
                    .sound(SoundType.METAL)
                    .lightLevel(state -> state.getValue(StudioMicBlock.LIVE) ? 4 : 0)
                    .requiresCorrectToolForDrops()
                    .noOcclusion()));

    public static final DeferredBlock<Block> CASSETTE_RECORDER = BLOCKS.register("cassette_recorder",
            () -> new CassetteRecorderBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(2.5F, 4.0F)
                    .sound(SoundType.METAL)
                    .lightLevel(state -> state.getValue(CassetteRecorderBlock.RECORDING) ? 5 : 0)
                    .requiresCorrectToolForDrops()
                    .noOcclusion()));
}
