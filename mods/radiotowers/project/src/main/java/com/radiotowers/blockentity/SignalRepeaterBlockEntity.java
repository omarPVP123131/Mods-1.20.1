package com.radiotowers.blockentity;

import com.radiotowers.RadioTowersConfig;
import com.radiotowers.block.SignalRepeaterBlock;
import com.radiotowers.radio.RadioNetworkManager;
import com.radiotowers.registry.ModBlockEntities;
import com.radiotowers.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Optional;

public class SignalRepeaterBlockEntity extends BlockEntity {
    private double frequency = 98.5;
    private boolean linked = false;
    private int antennaHeight = 0;
    private boolean hasTip = false;
    private int tickCounter = 0;
    private String lastSyncSignature = "";

    public SignalRepeaterBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.SIGNAL_REPEATER.get(), pos, state);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, SignalRepeaterBlockEntity be) {
        be.tickCounter++;
        if (be.tickCounter >= 40) {
            be.tickCounter = 0;
            be.refreshLink();
        }
    }

    public void refreshLink() {
        if (this.level == null || this.level.isClientSide) return;
        int h = 0;
        boolean tip = false;
        BlockPos.MutableBlockPos cursor = this.worldPosition.mutable();
        for (int i = 1; i <= RadioTowersConfig.MAX_ANTENNA_HEIGHT.get(); i++) {
            cursor.setY(this.worldPosition.getY() + i);
            BlockState above = this.level.getBlockState(cursor);
            if (above.is(ModBlocks.ANTENNA_SEGMENT.get())) h++;
            else if (above.is(ModBlocks.ANTENNA_TIP.get())) { tip = true; break; }
            else break;
        }
        boolean antennaChanged = h != this.antennaHeight || tip != this.hasTip;
        this.antennaHeight = h;
        this.hasTip = tip;

        Optional<RadioNetworkManager.TransmitterNode> parent =
                RadioNetworkManager.findParentNode(this.level.dimension(), this.worldPosition, this.frequency, this.worldPosition);
        boolean wasLinked = this.linked;
        this.linked = parent.isPresent();

        BlockState state = getBlockState();
        if (state.hasProperty(SignalRepeaterBlock.ACTIVE) && state.getValue(SignalRepeaterBlock.ACTIVE) != this.linked) {
            this.level.setBlock(this.worldPosition, state.setValue(SignalRepeaterBlock.ACTIVE, this.linked), 3);
        }

        String stationName = parent.map(RadioNetworkManager.TransmitterNode::stationName).orElse("");
        String signature = this.linked + "|" + this.frequency + "|" + this.antennaHeight + "|" + this.hasTip
                + "|" + stationName + "|" + parent.map(node -> node.pos().asLong()).orElse(0L);
        if (!signature.equals(lastSyncSignature)) {
            lastSyncSignature = signature;
            if (this.linked) {
                RadioNetworkManager.registerOrUpdateTransmitter(
                        this.level.dimension(), this.worldPosition, this.frequency,
                        getRange(), this.antennaHeight, this.hasTip, stationName, true, null
                );
            } else {
                RadioNetworkManager.removeTransmitter(this.level.dimension(), this.worldPosition);
            }
        }
        if (antennaChanged || wasLinked != this.linked) setChanged();
    }

    public double getRange() {
        double r = RadioTowersConfig.REPEATER_BASE_RANGE.get() + (antennaHeight * RadioTowersConfig.RANGE_PER_SEGMENT.get() * 0.5);
        if (hasTip) r *= RadioTowersConfig.TIP_MULTIPLIER.get();
        return r;
    }

    public double getFrequency() { return frequency; }
    public boolean isLinked() { return linked; }

    public void stepFrequency(double delta) {
        double next = frequency + delta;
        if (next > 108.0) next = 88.0;
        if (next < 88.0) next = 108.0;
        this.frequency = RadioNetworkManager.normalizeFreq(next);
        unregister();
        refreshLink();
    }

    public void unregister() {
        lastSyncSignature = "";
        if (this.level != null && !this.level.isClientSide) {
            RadioNetworkManager.removeTransmitter(this.level.dimension(), this.worldPosition);
        }
    }

    @Override
    public void onLoad() {
        super.onLoad();
        refreshLink();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("Frequency", frequency);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.frequency = tag.contains("Frequency") ? tag.getDouble("Frequency") : 98.5;
    }
}
