package com.radiotowers.item;

import com.radiotowers.audio.AudioStreamManager;
import com.radiotowers.block.RadioTransmitterBlock;
import com.radiotowers.blockentity.RadioTransmitterBlockEntity;
import com.radiotowers.radio.Reception;
import com.radiotowers.registry.ModItems;
import com.radiotowers.util.RadioText;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Mando remoto que enlaza con una antena transmisora para abrir su consola
 * o realizar acciones rápidas a distancia (e interdimensionalmente con el Sintetizador).
 */
public class RemoteControlItem extends Item {
    public RemoteControlItem(Properties properties) {
        super(properties);
    }

    private static CompoundTag data(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
    }

    public static boolean hasLink(ItemStack stack) {
        if (!stack.is(ModItems.REMOTE_CONTROL.get())) return false;
        CompoundTag tag = data(stack);
        return tag.contains("Pos") && tag.contains("Dim");
    }

    private static boolean linkedTo(ItemStack stack, ResourceLocation dimId, BlockPos pos) {
        if (!stack.is(ModItems.REMOTE_CONTROL.get())) return false;
        CompoundTag tag = data(stack);
        return tag.contains("Pos") && tag.getLong("Pos") == pos.asLong()
                && tag.getString("Dim").equals(dimId.toString());
    }

    /** Verifica si el jugador lleva un mando enlazado a esta torre y tiene enlace permitido. */
    public static boolean canControl(Player player, BlockPos pos) {
        return findLinkedTransmitter(player, pos).isPresent();
    }

    /** Busca el transmisor enlazado si el jugador lleva un mando válido para esa posición. */
    public static Optional<RadioTransmitterBlockEntity> findLinkedTransmitter(Player player, BlockPos pos) {
        MinecraftServer server = player.getServer();
        if (server == null) return Optional.empty();
        boolean hasSynthesizer = Reception.hasSynthesizer(player);

        for (ItemStack stack : allCarriedItems(player)) {
            if (!stack.is(ModItems.REMOTE_CONTROL.get())) continue;
            CompoundTag tag = data(stack);
            if (!tag.contains("Pos") || !tag.contains("Dim")) continue;
            if (tag.getLong("Pos") != pos.asLong()) continue;

            ResourceLocation dimLoc = ResourceLocation.tryParse(tag.getString("Dim"));
            if (dimLoc == null) continue;
            ResourceKey<Level> dimKey = ResourceKey.create(Registries.DIMENSION, dimLoc);

            boolean sameDim = player.level().dimension().equals(dimKey);
            if (!sameDim && !hasSynthesizer) continue;

            ServerLevel targetLevel = server.getLevel(dimKey);
            if (targetLevel == null || !targetLevel.isLoaded(pos)) continue;
            if (targetLevel.getBlockEntity(pos) instanceof RadioTransmitterBlockEntity tx) {
                if (hasSynthesizer || (sameDim && inRange(player, tx))) {
                    return Optional.of(tx);
                }
            }
        }
        return Optional.empty();
    }

    /** Busca el primer mando enlazado en el inventario/offhand del jugador y abre su consola. */
    public static void openFirstLinkedConsole(ServerPlayer player) {
        for (ItemStack stack : allCarriedItems(player)) {
            if (hasLink(stack)) {
                activateRemote(player, stack, false);
                return;
            }
        }
        say(player, RadioText.remote("message.radiotowers.remote.no_equipped"));
    }

    private static List<ItemStack> allCarriedItems(Player player) {
        java.util.ArrayList<ItemStack> list = new java.util.ArrayList<>(player.getInventory().items.size() + 2);
        list.addAll(player.getInventory().offhand);
        list.addAll(player.getInventory().items);
        com.radiotowers.client.CuriosCompat.findCurioStack(player, ModItems.REMOTE_CONTROL.get()).ifPresent(list::add);
        return list;
    }

    private static boolean inRange(Player player, RadioTransmitterBlockEntity tx) {
        return Math.sqrt(player.blockPosition().distSqr(tx.getBlockPos())) <= tx.getRange();
    }

    private static void saveLink(ItemStack stack, Level level, BlockPos pos, RadioTransmitterBlockEntity tx) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            tag.putLong("Pos", pos.asLong());
            tag.putString("Dim", level.dimension().location().toString());
            tag.putString("StationName", tx.getStationName());
            tag.putDouble("Frequency", tx.getFrequency());
        });
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        if (!(level.getBlockEntity(pos) instanceof RadioTransmitterBlockEntity tx)) return InteractionResult.PASS;
        Player player = context.getPlayer();
        if (!level.isClientSide && player != null) {
            if (!tx.canEdit(player.getUUID(), player.hasPermissions(2))) {
                say(player, RadioText.remoteError("message.radiotowers.remote.not_owner"));
            } else {
                tx.recalculateAntenna();
                saveLink(stack, level, pos, tx);
                level.playSound(null, player.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP,
                        SoundSource.PLAYERS, 0.5F, 1.35F);
                say(player, RadioText.remote("message.radiotowers.remote.linked",
                        tx.getStationName(),
                        String.format(Locale.ROOT, "%.1f", tx.getFrequency())));
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player instanceof ServerPlayer serverPlayer) {
            activateRemote(serverPlayer, stack, player.isShiftKeyDown());
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }

    private static void activateRemote(ServerPlayer player, ItemStack stack, boolean quickToggle) {
        CompoundTag tag = data(stack);
        if (!tag.contains("Pos") || !tag.contains("Dim")) {
            say(player, RadioText.remote("message.radiotowers.remote.unlinked_hint"));
            return;
        }
        ResourceLocation dimLoc = ResourceLocation.tryParse(tag.getString("Dim"));
        if (dimLoc == null) {
            say(player, RadioText.remoteError("message.radiotowers.remote.invalid_link"));
            return;
        }
        ResourceKey<Level> dimKey = ResourceKey.create(Registries.DIMENSION, dimLoc);
        boolean sameDim = player.level().dimension().equals(dimKey);
        boolean hasSynth = Reception.hasSynthesizer(player);

        if (!sameDim && !hasSynth) {
            say(player, RadioText.remoteError("message.radiotowers.remote.other_dimension"));
            return;
        }

        MinecraftServer server = player.getServer();
        ServerLevel targetLevel = server == null ? null : server.getLevel(dimKey);
        if (targetLevel == null) {
            say(player, RadioText.remoteError("message.radiotowers.remote.dimension_missing"));
            return;
        }

        BlockPos pos = BlockPos.of(tag.getLong("Pos"));
        if (!targetLevel.isLoaded(pos)) {
            say(player, RadioText.remoteError("message.radiotowers.remote.chunk_unloaded"));
            return;
        }
        if (!(targetLevel.getBlockEntity(pos) instanceof RadioTransmitterBlockEntity tx)) {
            say(player, RadioText.remoteError("message.radiotowers.remote.tower_missing"));
            return;
        }

        tx.recalculateAntenna();
        if (!hasSynth && !inRange(player, tx)) {
            say(player, RadioText.remoteError("message.radiotowers.remote.out_of_range", (int) tx.getRange()));
            return;
        }
        if (!tx.canEdit(player.getUUID(), player.hasPermissions(2))) {
            say(player, RadioText.remoteError("message.radiotowers.remote.no_permission"));
            return;
        }

        // Actualiza nombre/frecuencia guardados en el tooltip del mando
        saveLink(stack, targetLevel, pos, tx);

        if (quickToggle) {
            double freq = tx.getFrequency();
            String current = AudioStreamManager.getActiveLabel(freq);
            if (!current.isEmpty()) {
                if (AudioStreamManager.isPaused(freq)) {
                    AudioStreamManager.resume(freq);
                    say(player, RadioText.remote("message.radiotowers.remote.resumed", current));
                } else {
                    AudioStreamManager.pause(freq);
                    say(player, RadioText.remote("message.radiotowers.remote.paused", current));
                }
            } else {
                boolean next = !tx.isPowered();
                tx.setPowered(next);
                say(player, next
                        ? RadioText.remote("message.radiotowers.remote.powered_on")
                        : RadioText.remoteError("message.radiotowers.remote.powered_off"));
            }
            player.level().playSound(null, player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(),
                    SoundSource.PLAYERS, 0.5F, 1.2F);
            return;
        }

        RadioTransmitterBlock.openConsole(player, tx);
    }

    private static void say(Player player, Component message) {
        player.displayClientMessage(message, true);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        CompoundTag tag = data(stack);
        if (tag.contains("Pos")) {
            BlockPos pos = BlockPos.of(tag.getLong("Pos"));
            String station = tag.contains("StationName")
                    ? tag.getString("StationName")
                    : RadioText.str("message.radiotowers.remote.default_station");
            double freq = tag.contains("Frequency") ? tag.getDouble("Frequency") : 98.5;
            String dim = tag.getString("Dim").replace("minecraft:", "");
            lines.add(RadioText.tr("tooltip.radiotowers.remote_control.linked",
                            station, String.format(Locale.ROOT, "%.1f", freq))
                    .withStyle(ChatFormatting.GOLD));
            lines.add(RadioText.tr("tooltip.radiotowers.remote_control.coords",
                            dim, pos.getX(), pos.getY(), pos.getZ())
                    .withStyle(ChatFormatting.AQUA));
            lines.add(RadioText.tr("tooltip.radiotowers.remote_control.help_linked")
                    .withStyle(ChatFormatting.GRAY));
        } else {
            lines.add(RadioText.tr("tooltip.radiotowers.remote_control.help_unlinked")
                    .withStyle(ChatFormatting.GRAY));
        }
    }
}
