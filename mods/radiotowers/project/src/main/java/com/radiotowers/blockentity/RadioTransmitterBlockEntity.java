package com.radiotowers.blockentity;

import com.radiotowers.RadioTowersConfig;
import com.radiotowers.audio.AudioStreamManager;
import com.radiotowers.block.RadioTransmitterBlock;
import com.radiotowers.radio.RadioNetworkManager;
import com.radiotowers.registry.ModBlockEntities;
import com.radiotowers.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.energy.EnergyStorage;
import org.joml.Vector3f;
import java.util.UUID;

public class RadioTransmitterBlockEntity extends BlockEntity {
    private static final DustParticleOptions SIGNAL_PULSE =
            new DustParticleOptions(new Vector3f(1.0F, 0.22F, 0.18F), 1.35F);

    private double frequency = 98.5;
    private boolean powered = false;
    private boolean redstoneControlled = false;
    private int antennaHeight = 0;
    private boolean hasTip = false;
    private String stationName = "Radio Local";
    private UUID ownerId;
    private final EnergyStorage energyStorage = new EnergyStorage(
            RadioTowersConfig.ENERGY_CAPACITY.get(), 2000, 10000
    );
    private int tickCounter = 0;

    public RadioTransmitterBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.RADIO_TRANSMITTER.get(), pos, state);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, RadioTransmitterBlockEntity be) {
        be.tickCounter++;
        if (be.tickCounter >= 20) {
            be.tickCounter = 0;
            be.recalculateAntenna();
            be.syncBlockState();
            be.consumeEnergyIfPowered();
            be.syncNetwork();
            if (be.powered && be.hasTip && level instanceof ServerLevel serverLevel) {
                double tipY = pos.getY() + be.antennaHeight + 1.9;
                serverLevel.sendParticles(SIGNAL_PULSE,
                        pos.getX() + 0.5, tipY, pos.getZ() + 0.5,
                        3, 0.12, 0.08, 0.12, 0.01);
            }
        }
    }

    public void recalculateAntenna() {
        if (this.level == null) return;
        int maxH = RadioTowersConfig.MAX_ANTENNA_HEIGHT.get();
        int height = 0;
        boolean tip = false;
        BlockPos.MutableBlockPos cursor = this.worldPosition.mutable();
        for (int i = 1; i <= maxH; i++) {
            cursor.setY(this.worldPosition.getY() + i);
            BlockState above = this.level.getBlockState(cursor);
            if (above.is(ModBlocks.ANTENNA_SEGMENT.get())) {
                height++;
            } else if (above.is(ModBlocks.ANTENNA_TIP.get())) {
                tip = true;
                break;
            } else {
                break;
            }
        }
        boolean changed = height != this.antennaHeight || tip != this.hasTip;
        this.antennaHeight = height;
        this.hasTip = tip;
        if (changed) setChanged();
    }

    public double getRange() {
        double range = RadioTowersConfig.BASE_RANGE.get()
                + (antennaHeight * RadioTowersConfig.RANGE_PER_SEGMENT.get());
        if (hasTip) {
            range *= RadioTowersConfig.TIP_MULTIPLIER.get();
        }
        return range;
    }

    public double getFrequency() { return frequency; }
    public void setFrequency(double frequency) {
        this.frequency = RadioNetworkManager.normalizeFreq(frequency);
        setChanged();
        syncNetwork();
    }

    public boolean isPowered() { return powered; }
    public void setPowered(boolean powered) {
        this.powered = powered;
        recalculateAntenna();
        syncBlockState();
        setChanged();
        syncNetwork();
    }

    public boolean isRedstoneControlled() { return redstoneControlled; }
    public void setRedstoneControlled(boolean val) {
        this.redstoneControlled = val;
        setChanged();
    }

    public EnergyStorage getEnergyStorage() { return energyStorage; }
    public int getEnergyStored() { return energyStorage.getEnergyStored(); }
    public int getMaxEnergyStored() { return energyStorage.getMaxEnergyStored(); }

    public int getEnergyDrainPerTick() {
        int drain = RadioTowersConfig.BASE_ENERGY_DRAIN.get()
                + (antennaHeight * RadioTowersConfig.ENERGY_PER_SEGMENT.get());
        if (hasTip) drain = (int) Math.round(drain * 1.25);
        return drain;
    }

    private void consumeEnergyIfPowered() {
        if (!this.powered || !RadioTowersConfig.REQUIRE_ENERGY.get()) return;
        int needed = getEnergyDrainPerTick() * 20; // llamado cada 20 ticks
        if (this.energyStorage.extractEnergy(needed, true) >= needed) {
            this.energyStorage.extractEnergy(needed, false);
            setChanged();
        } else {
            this.powered = false;
            syncBlockState();
            syncNetwork();
            setChanged();
        }
    }

    public int getAntennaHeight() { return antennaHeight; }
    public boolean hasTip() { return hasTip; }
    public String getStationName() { return stationName; }
    public UUID getOwnerId() { return ownerId; }
    public void setOwnerIdIfAbsent(UUID uuid) {
        if (this.ownerId == null && uuid != null) {
            this.ownerId = uuid;
            setChanged();
        }
    }
    public boolean canEdit(UUID actorId, boolean isOp) {
        return isOp || this.ownerId == null || this.ownerId.equals(actorId);
    }

    public void setStationName(String stationName) {
        String clean = stationName == null ? "" : stationName.trim();
        if (clean.length() > 32) clean = clean.substring(0, 32);
        this.stationName = clean.isEmpty() ? "Radio Local" : clean;
        setChanged();
        syncNetwork();
    }

    private void syncBlockState() {
        if (this.level != null && !this.level.isClientSide) {
            BlockState state = getBlockState();
            boolean dirty = false;
            if (state.hasProperty(RadioTransmitterBlock.POWERED)
                    && state.getValue(RadioTransmitterBlock.POWERED) != this.powered) {
                state = state.setValue(RadioTransmitterBlock.POWERED, this.powered);
                dirty = true;
            }
            boolean playing = this.powered
                    && AudioStreamManager.getCurrentRequest(this.frequency).isPresent();
            if (state.hasProperty(RadioTransmitterBlock.PLAYING)
                    && state.getValue(RadioTransmitterBlock.PLAYING) != playing) {
                state = state.setValue(RadioTransmitterBlock.PLAYING, playing);
                dirty = true;
            }
            if (dirty) {
                this.level.setBlock(this.worldPosition, state, 3);
            }
        }
    }

    private String lastSyncSignature = "";

    private void syncNetwork() {
        if (this.level != null && !this.level.isClientSide) {
            String signature = powered + "|" + frequency + "|" + antennaHeight + "|" + hasTip
                    + "|" + stationName + "|" + ownerId;
            if (signature.equals(lastSyncSignature)) return;
            lastSyncSignature = signature;
            if (this.powered) {
                RadioNetworkManager.registerOrUpdateTransmitter(
                        this.level.dimension(), this.worldPosition, this.frequency,
                        getRange(), this.antennaHeight, this.hasTip, this.stationName, false, this.ownerId
                );
            } else {
                RadioNetworkManager.removeTransmitter(this.level.dimension(), this.worldPosition);
            }
        }
    }

    public void unregisterFromNetwork() {
        if (this.level != null && !this.level.isClientSide) {
            RadioNetworkManager.removeTransmitter(this.level.dimension(), this.worldPosition);
        }
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (this.level != null && !this.level.isClientSide) {
            recalculateAntenna();
            syncNetwork();
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("Frequency", frequency);
        tag.putBoolean("Powered", powered);
        tag.putBoolean("RedstoneControlled", redstoneControlled);
        tag.putInt("AntennaHeight", antennaHeight);
        tag.putBoolean("HasTip", hasTip);
        tag.putString("StationName", stationName);
        if (ownerId != null) tag.putUUID("OwnerId", ownerId);
        tag.put("Energy", energyStorage.serializeNBT(registries));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.frequency = tag.contains("Frequency") ? tag.getDouble("Frequency") : 98.5;
        this.powered = tag.getBoolean("Powered");
        this.redstoneControlled = tag.getBoolean("RedstoneControlled");
        this.antennaHeight = tag.getInt("AntennaHeight");
        this.hasTip = tag.getBoolean("HasTip");
        this.stationName = tag.contains("StationName") ? tag.getString("StationName") : "Radio Local";
        if (tag.hasUUID("OwnerId")) this.ownerId = tag.getUUID("OwnerId");
        if (tag.contains("Energy")) energyStorage.deserializeNBT(registries, tag.get("Energy"));
    }
}
