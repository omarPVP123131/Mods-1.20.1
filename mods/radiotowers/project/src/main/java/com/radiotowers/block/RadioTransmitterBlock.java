package com.radiotowers.block;

import com.mojang.serialization.MapCodec;
import com.radiotowers.RadioTowersConfig;
import com.radiotowers.audio.AudioStreamManager;
import com.radiotowers.blockentity.RadioTransmitterBlockEntity;
import com.radiotowers.item.CassetteTapeItem;
import com.radiotowers.network.ModNetworking;
import com.radiotowers.network.OpenRadioScreenPayload;
import com.radiotowers.registry.ModBlockEntities;
import com.radiotowers.util.RadioText;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public class RadioTransmitterBlock extends BaseEntityBlock {
    public static final MapCodec<RadioTransmitterBlock> CODEC = simpleCodec(RadioTransmitterBlock::new);
    public static final BooleanProperty POWERED = BooleanProperty.create("powered");
    public static final BooleanProperty PLAYING = BooleanProperty.create("playing");

    public RadioTransmitterBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(POWERED, false)
                .setValue(PLAYING, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(POWERED, PLAYING);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new RadioTransmitterBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide && placer instanceof Player player
                && level.getBlockEntity(pos) instanceof RadioTransmitterBlockEntity transmitter) {
            transmitter.setOwnerIdIfAbsent(player.getUUID());
        }
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, ModBlockEntities.RADIO_TRANSMITTER.get(),
                RadioTransmitterBlockEntity::serverTick);
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighborBlock, BlockPos neighborPos, boolean movedByPiston) {
        if (!level.isClientSide && RadioTowersConfig.ALLOW_REDSTONE_CONTROL.get()
                && level.getBlockEntity(pos) instanceof RadioTransmitterBlockEntity transmitter) {
            boolean hasSignal = level.hasNeighborSignal(pos);
            if (hasSignal && !transmitter.isPowered()) {
                transmitter.setPowered(true);
            } else if (!hasSignal && transmitter.isPowered() && transmitter.isRedstoneControlled()) {
                transmitter.setPowered(false);
            }
            transmitter.setRedstoneControlled(hasSignal);
        }
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hitResult) {
        if (stack.getItem() instanceof CassetteTapeItem && !level.isClientSide
                && level.getBlockEntity(pos) instanceof RadioTransmitterBlockEntity tx) {
            String target = CassetteTapeItem.getTrackTarget(stack);
            if (target.isEmpty()) {
                player.displayClientMessage(RadioText.cassette(RadioText.tr("message.radiotowers.cassette.empty")), true);
                return ItemInteractionResult.SUCCESS;
            }
            if (!tx.canEdit(player.getUUID(), player.hasPermissions(2))) {
                player.displayClientMessage(RadioText.cassette(RadioText.tr("message.radiotowers.error.not_owner")), true);
                return ItemInteractionResult.FAIL;
            }
            Component msg = AudioStreamManager.enqueue(level.getServer(), tx.getFrequency(), target);
            player.displayClientMessage(RadioText.cassette(msg), true);
            return ItemInteractionResult.SUCCESS;
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer
                && level.getBlockEntity(pos) instanceof RadioTransmitterBlockEntity transmitter) {
            transmitter.setOwnerIdIfAbsent(player.getUUID());
            if (player.isShiftKeyDown()) {
                if (!transmitter.canEdit(player.getUUID(), player.hasPermissions(2))) {
                    player.displayClientMessage(RadioText.tr(
                            "message.radiotowers.error.not_owner"), true);
                } else {
                    transmitter.setPowered(!transmitter.isPowered());
                    player.displayClientMessage(RadioText.tr(transmitter.isPowered()
                            ? "message.radiotowers.status.active"
                            : "message.radiotowers.status.inactive"), true);
                }
            } else {
                openConsole(serverPlayer, transmitter);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public static void openConsole(ServerPlayer serverPlayer, RadioTransmitterBlockEntity transmitter) {
        transmitter.recalculateAntenna();
        BlockPos pos = transmitter.getBlockPos();
        double freq = transmitter.getFrequency();
        String streamLabel = AudioStreamManager.getActiveLabel(freq);
        int queueSize = AudioStreamManager.getQueueSize(freq);
        List<String> files = AudioStreamManager.listLocalAudioFiles();
        PacketDistributor.sendToPlayer(serverPlayer, new OpenRadioScreenPayload(
                OpenRadioScreenPayload.Mode.TRANSMITTER,
                pos,
                freq,
                transmitter.isPowered(),
                transmitter.getAntennaHeight(),
                transmitter.hasTip(),
                transmitter.getRange(),
                1.0,
                100,
                transmitter.getEnergyStored(),
                transmitter.getMaxEnergyStored(),
                queueSize,
                0,
                false,
                transmitter.getStationName(),
                streamLabel,
                files
        ));
        ModNetworking.trackAndPushScreen(serverPlayer, OpenRadioScreenPayload.Mode.TRANSMITTER, pos);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && !level.isClientSide
                && level.getBlockEntity(pos) instanceof RadioTransmitterBlockEntity transmitter) {
            transmitter.unregisterFromNetwork();
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
