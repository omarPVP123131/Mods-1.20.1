package com.radiotowers.item;

import com.radiotowers.audio.AudioStreamManager;
import com.radiotowers.block.SignalRepeaterBlock;
import com.radiotowers.block.StudioMicBlock;
import com.radiotowers.blockentity.CassetteRecorderBlockEntity;
import com.radiotowers.blockentity.RadioReceiverBlockEntity;
import com.radiotowers.blockentity.RadioSpeakerBlockEntity;
import com.radiotowers.blockentity.RadioTransmitterBlockEntity;
import com.radiotowers.blockentity.SignalRepeaterBlockEntity;
import com.radiotowers.radio.RadioNetworkManager;
import com.radiotowers.registry.ModBlocks;
import com.radiotowers.util.RadioText;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import java.util.List;
import java.util.Locale;

/**
 * Medidor de torre: clic derecho en cualquier bloque de radio para ver su diagnóstico
 * (frecuencia, alcance, energía, dueño, qué suena) sin abrir pantallas.
 */
public class TowerMeterItem extends Item {

    public TowerMeterItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        BlockPos pos = context.getClickedPos();
        BlockState state = level.getBlockState(pos);
        if (level.isClientSide) return InteractionResult.sidedSuccess(true);
        if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.PASS;

        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof RadioTransmitterBlockEntity tx) {
            describeTransmitter(serverPlayer, tx);
            return InteractionResult.SUCCESS;
        }
        if (be instanceof SignalRepeaterBlockEntity repeater) {
            boolean active = state.hasProperty(SignalRepeaterBlock.ACTIVE)
                    && state.getValue(SignalRepeaterBlock.ACTIVE);
            say(serverPlayer, RadioText.tr("message.radiotowers.meter.repeater.title", freqText(repeater.getFrequency())), false);
            say(serverPlayer, RadioText.tr("message.radiotowers.meter.repeater.state", yesNo(active)), false);
            return InteractionResult.SUCCESS;
        }
        if (be instanceof RadioReceiverBlockEntity receiver) {
            double freq = receiver.getFrequency();
            long listeners = serverPlayer.getServer().getPlayerList().getPlayers().stream()
                    .filter(p -> RadioNetworkManager.getPlayerFrequency(p.getUUID())
                            .map(f -> Math.abs(f - freq) < 0.05).orElse(false))
                    .count();
            say(serverPlayer, RadioText.tr("message.radiotowers.meter.receiver.title", freqText(freq)), false);
            say(serverPlayer, RadioText.tr("message.radiotowers.meter.listeners", listeners), false);
            return InteractionResult.SUCCESS;
        }
        if (be instanceof RadioSpeakerBlockEntity speaker) {
            say(serverPlayer, RadioText.tr("message.radiotowers.meter.speaker.title", freqText(speaker.getFrequency())), false);
            return InteractionResult.SUCCESS;
        }
        if (be instanceof CassetteRecorderBlockEntity recorder) {
            say(serverPlayer, RadioText.tr("message.radiotowers.meter.recorder.title"), false);
            if (recorder.isRecording()) {
                say(serverPlayer, RadioText.tr("message.radiotowers.meter.recording",
                        recorder.getLabel(), freqText(recorder.getFrequency())), false);
            } else {
                say(serverPlayer, RadioText.tr("message.radiotowers.meter.recorder_idle"), false);
            }
            return InteractionResult.SUCCESS;
        }
        if (state.is(ModBlocks.STUDIO_MIC.get())) {
            boolean live = state.hasProperty(StudioMicBlock.LIVE) && state.getValue(StudioMicBlock.LIVE);
            say(serverPlayer, RadioText.tr("message.radiotowers.meter.mic.title"), false);
            say(serverPlayer, RadioText.tr("message.radiotowers.meter.mic.state", yesNo(live)), false);
            return InteractionResult.SUCCESS;
        }
        if (state.is(ModBlocks.ANTENNA_SEGMENT.get()) || state.is(ModBlocks.ANTENNA_TIP.get())) {
            BlockPos.MutableBlockPos cursor = pos.mutable();
            for (int i = 1; i <= 129; i++) {
                cursor.setY(pos.getY() - i);
                if (level.getBlockState(cursor).is(ModBlocks.RADIO_TRANSMITTER.get())) {
                    if (level.getBlockEntity(cursor) instanceof RadioTransmitterBlockEntity tx) {
                        describeTransmitter(serverPlayer, tx);
                    }
                    return InteractionResult.SUCCESS;
                }
            }
            say(serverPlayer, RadioText.tr("message.radiotowers.meter.no_tower"), false);
            return InteractionResult.SUCCESS;
        }
        return InteractionResult.PASS;
    }

    private void describeTransmitter(ServerPlayer player, RadioTransmitterBlockEntity tx) {
        double freq = tx.getFrequency();
        say(player, RadioText.tr("message.radiotowers.meter.transmitter.title",
                tx.getStationName(), freqText(freq)), false);
        say(player, RadioText.tr("message.radiotowers.meter.range",
                (int) tx.getRange(), tx.getAntennaHeight(), tx.hasTip() ? "+P" : ""), false);
        int pct = (int) Math.round(tx.getEnergyStored() * 100.0 / Math.max(1, tx.getMaxEnergyStored()));
        say(player, RadioText.tr("message.radiotowers.meter.energy", pct), false);
        String ownerName = "—";
        if (tx.getOwnerId() != null && player.getServer() != null) {
            var owner = player.getServer().getPlayerList().getPlayer(tx.getOwnerId());
            if (owner != null) ownerName = owner.getName().getString();
            else ownerName = RadioText.str("message.radiotowers.meter.owner_unknown");
        }
        say(player, RadioText.tr("message.radiotowers.meter.owner", ownerName), false);
        String playing = AudioStreamManager.getActiveLabel(freq);
        if (playing == null || playing.isBlank()) {
            say(player, RadioText.tr("message.radiotowers.meter.nothing"), false);
        } else {
            say(player, RadioText.tr("message.radiotowers.meter.now_playing", playing), false);
        }
        say(player, RadioText.tr("message.radiotowers.meter.queue", AudioStreamManager.getQueueSize(freq)), false);
        long listeners = player.getServer().getPlayerList().getPlayers().stream()
                .filter(p -> RadioNetworkManager.getPlayerFrequency(p.getUUID())
                        .map(f -> Math.abs(f - freq) < 0.05).orElse(false))
                .count();
        say(player, RadioText.tr("message.radiotowers.meter.listeners", listeners), false);
        say(player, RadioText.tr("message.radiotowers.meter.actionbar", tx.getStationName(), freqText(freq)), true);
    }

    private static void say(ServerPlayer player, Component message, boolean overlay) {
        player.displayClientMessage(message, overlay);
    }

    private static String yesNo(boolean value) {
        return RadioText.str(value ? "message.radiotowers.meter.yes" : "message.radiotowers.meter.no");
    }

    private static String freqText(double freq) {
        return String.format(Locale.ROOT, "%.1f MHz", freq);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(RadioText.tr("tooltip.radiotowers.tower_meter.help")
                .withStyle(net.minecraft.ChatFormatting.GRAY));
    }
}
