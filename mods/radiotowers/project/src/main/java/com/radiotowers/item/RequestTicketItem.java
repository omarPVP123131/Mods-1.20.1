package com.radiotowers.item;

import com.radiotowers.audio.AudioStreamManager;
import com.radiotowers.network.OpenRadioScreenPayload;
import com.radiotowers.radio.RadioNetworkManager;
import com.radiotowers.radio.Reception;
import com.radiotowers.util.RadioText;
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
 * Ticket de petición: clic derecho abre una pantalla mínima para escribir una canción,
 * enlace o archivo; la petición va a la bandeja de la estación sintonizada del jugador.
 */
public class RequestTicketItem extends Item {
    public RequestTicketItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
            Optional<Double> tuned = RadioNetworkManager.getPlayerFrequency(player.getUUID());
            double freq = tuned.orElse(98.5);
            Optional<Reception.Signal> sigOpt = Reception.find(player, level.dimension(), player.blockPosition(), freq);
            PacketDistributor.sendToPlayer(serverPlayer, new OpenRadioScreenPayload(
                    OpenRadioScreenPayload.Mode.REQUEST_TICKET,
                    player.blockPosition().immutable(),
                    freq,
                    tuned.isPresent(),
                    sigOpt.map(s -> s.node().antennaHeight()).orElse(0),
                    sigOpt.map(s -> s.node().hasTip()).orElse(false),
                    sigOpt.map(s -> s.node().range()).orElse(0.0),
                    sigOpt.map(Reception.Signal::quality).orElse(0.0),
                    RadioNetworkManager.getPlayerVolume(player.getUUID()),
                    0,
                    0,
                    AudioStreamManager.getQueueSize(freq),
                    sigOpt.map(Reception.Signal::distance).orElse(0),
                    sigOpt.map(s -> s.node().isRepeater()).orElse(false),
                    sigOpt.map(s -> s.node().stationName()).orElseGet(() -> RadioText.str("message.radiotowers.status.no_signal")),
                    "",
                    List.of()
            ));
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }

    /** Abre la pantalla de petición para el jugador (desde el item o la tecla rápida). */
    public static void openForPlayer(ServerPlayer serverPlayer) {
        Optional<Double> tuned = RadioNetworkManager.getPlayerFrequency(serverPlayer.getUUID());
        double freq = tuned.orElse(98.5);
        Optional<Reception.Signal> sigOpt = Reception.find(serverPlayer, serverPlayer.level().dimension(), serverPlayer.blockPosition(), freq);
        PacketDistributor.sendToPlayer(serverPlayer, new OpenRadioScreenPayload(
                OpenRadioScreenPayload.Mode.REQUEST_TICKET,
                serverPlayer.blockPosition().immutable(),
                freq,
                tuned.isPresent(),
                sigOpt.map(s -> s.node().antennaHeight()).orElse(0),
                sigOpt.map(s -> s.node().hasTip()).orElse(false),
                sigOpt.map(s -> s.node().range()).orElse(0.0),
                sigOpt.map(Reception.Signal::quality).orElse(0.0),
                RadioNetworkManager.getPlayerVolume(serverPlayer.getUUID()),
                0,
                0,
                AudioStreamManager.getQueueSize(freq),
                sigOpt.map(Reception.Signal::distance).orElse(0),
                sigOpt.map(s -> s.node().isRepeater()).orElse(false),
                sigOpt.map(s -> s.node().stationName()).orElseGet(() -> RadioText.str("message.radiotowers.status.no_signal")),
                AudioStreamManager.getActiveLabel(freq),
                List.of()
        ));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(RadioText.tr("tooltip.radiotowers.request_ticket.help")
                .withStyle(net.minecraft.ChatFormatting.GRAY));
    }
}
