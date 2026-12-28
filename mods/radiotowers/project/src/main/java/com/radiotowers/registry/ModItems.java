package com.radiotowers.registry;

import com.radiotowers.RadioTowersMod;
import com.radiotowers.item.CassetteTapeItem;
import com.radiotowers.item.DimensionalSynthesizerItem;
import com.radiotowers.item.PortableRadioItem;
import com.radiotowers.item.RadioManualItem;
import com.radiotowers.item.RequestTicketItem;
import com.radiotowers.item.TowerMeterItem;
import com.radiotowers.item.RemoteControlItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public class ModItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(RadioTowersMod.MOD_ID);

    public static final DeferredItem<BlockItem> RADIO_TRANSMITTER =
            ITEMS.registerSimpleBlockItem("radio_transmitter", ModBlocks.RADIO_TRANSMITTER);
    public static final DeferredItem<BlockItem> ANTENNA_SEGMENT =
            ITEMS.registerSimpleBlockItem("antenna_segment", ModBlocks.ANTENNA_SEGMENT);
    public static final DeferredItem<BlockItem> ANTENNA_TIP =
            ITEMS.registerSimpleBlockItem("antenna_tip", ModBlocks.ANTENNA_TIP);
    public static final DeferredItem<BlockItem> SIGNAL_REPEATER =
            ITEMS.registerSimpleBlockItem("signal_repeater", ModBlocks.SIGNAL_REPEATER);
    public static final DeferredItem<BlockItem> RADIO_RECEIVER =
            ITEMS.registerSimpleBlockItem("radio_receiver", ModBlocks.RADIO_RECEIVER);
    public static final DeferredItem<BlockItem> RADIO_SPEAKER =
            ITEMS.registerSimpleBlockItem("radio_speaker", ModBlocks.RADIO_SPEAKER);
    public static final DeferredItem<BlockItem> STUDIO_MIC =
            ITEMS.registerSimpleBlockItem("studio_mic", ModBlocks.STUDIO_MIC);
    public static final DeferredItem<BlockItem> CASSETTE_RECORDER =
            ITEMS.registerSimpleBlockItem("cassette_recorder", ModBlocks.CASSETTE_RECORDER);

    public static final DeferredItem<Item> PORTABLE_RADIO = ITEMS.register("portable_radio",
            () -> new PortableRadioItem(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<Item> REMOTE_CONTROL = ITEMS.register("remote_control",
            () -> new RemoteControlItem(new Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON)));
    public static final DeferredItem<Item> DIMENSIONAL_SYNTHESIZER = ITEMS.register("dimensional_synthesizer",
            () -> new DimensionalSynthesizerItem(new Item.Properties().stacksTo(1).rarity(Rarity.EPIC).fireResistant()));
    public static final DeferredItem<Item> CASSETTE_TAPE = ITEMS.register("cassette_tape",
            () -> new CassetteTapeItem(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<Item> RADIO_MANUAL = ITEMS.register("radio_manual",
            () -> new RadioManualItem(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<Item> REQUEST_TICKET = ITEMS.register("request_ticket",
            () -> new RequestTicketItem(new Item.Properties().stacksTo(16).rarity(Rarity.UNCOMMON)));
    public static final DeferredItem<Item> TOWER_METER = ITEMS.register("tower_meter",
            () -> new TowerMeterItem(new Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON)));
}
