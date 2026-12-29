package com.radiotowers.item;

import com.radiotowers.audio.AudioStreamManager;
import com.radiotowers.network.ModNetworking;
import com.radiotowers.network.OpenRadioScreenPayload;
import com.radiotowers.radio.RadioNetworkManager;
import com.radiotowers.radio.Reception;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;
import java.util.Optional;

/**
 * Sintetizador Multidimensional: permite sintonizar y recibir frecuencias activas
 * desde cualquier dimensión y distancia mientras esté en el inventario o ranura Curios.
 */
public class DimensionalSynthesizerItem extends Item {
    public DimensionalSynthesizerItem(Properties properties) {
        super(properties);
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return true;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
            if (player.isShiftKeyDown()) {
                PortableRadioItem.seekNearest(serverPlayer, true);
                return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
            }
            Optional<Double> currentFreq = RadioNetworkManager.getPlayerFrequency(player.getUUID());
            double freq = currentFreq.orElse(98.5);
            boolean powered = currentFreq.isPresent();
            int vol = RadioNetworkManager.getPlayerVolume(player.getUUID());
            Optional<Reception.Signal> signalOpt =
                    Reception.find(player, level.dimension(), player.blockPosition(), freq);

            double signal = signalOpt.map(Reception.Signal::quality).orElse(0.0);
            int dist = signalOpt.map(Reception.Signal::distance).orElse(0);
            boolean viaRepeater = signalOpt.map(s -> s.node().isRepeater()).orElse(false);

            PacketDistributor.sendToPlayer(serverPlayer, new OpenRadioScreenPayload(
                    OpenRadioScreenPayload.Mode.DIMENSIONAL,
                    BlockPos.ZERO,
                    freq,
                    powered,
                    signalOpt.map(s -> s.node().antennaHeight()).orElse(0),
                    signalOpt.map(s -> s.node().hasTip()).orElse(false),
                    signalOpt.map(s -> s.node().range()).orElse(0.0),
                    signal,
                    vol,
                    0,
                    0,
                    AudioStreamManager.getQueueSize(freq),
                    dist,
                    viaRepeater,
                    signalOpt.map(s -> s.node().stationName()).orElseGet(() -> com.radiotowers.util.RadioText.str("message.radiotowers.status.no_signal")),
                    AudioStreamManager.getActiveLabel(freq),
                    List.of()
            ));
            ModNetworking.trackAndPushScreen(serverPlayer, OpenRadioScreenPayload.Mode.DIMENSIONAL, BlockPos.ZERO);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(com.radiotowers.util.RadioText.tr("tooltip.radiotowers.dimensional_synthesizer.line1")
                .withStyle(ChatFormatting.LIGHT_PURPLE));
        lines.add(com.radiotowers.util.RadioText.tr("tooltip.radiotowers.dimensional_synthesizer.line2")
                .withStyle(ChatFormatting.GRAY));
        lines.add(com.radiotowers.util.RadioText.tr("tooltip.radiotowers.dimensional_synthesizer.line3")
                .withStyle(ChatFormatting.DARK_AQUA));
        lines.add(com.radiotowers.util.RadioText.tr("tooltip.radiotowers.dimensional_synthesizer.line4")
                .withStyle(ChatFormatting.DARK_GRAY));
    }
}
