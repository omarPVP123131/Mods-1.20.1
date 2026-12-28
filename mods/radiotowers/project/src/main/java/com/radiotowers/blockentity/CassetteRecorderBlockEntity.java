package com.radiotowers.blockentity;

import com.radiotowers.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Estado de la grabadora de casetes: qué estación/frecuencia está grabando, desde cuándo
 * y qué pista (destino/etiqueta/origen) sonaba al empezar. La escritura al casete la hace
 * el bloque usando el casete que el jugador tenga en la mano al parar.
 */
public class CassetteRecorderBlockEntity extends BlockEntity {
    private boolean recording;
    private double frequency = 98.5;
    private long startMillis;
    private String target = "";
    private String label = "";
    private String source = "";

    public CassetteRecorderBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.CASSETTE_RECORDER.get(), pos, state);
    }

    public boolean isRecording() {
        return recording;
    }

    public double getFrequency() {
        return frequency;
    }

    public long getStartMillis() {
        return startMillis;
    }

    public String getTarget() {
        return target;
    }

    public String getLabel() {
        return label;
    }

    public String getSource() {
        return source;
    }

    public void startRecording(double frequency, String target, String label, String source) {
        this.recording = true;
        this.frequency = frequency;
        this.startMillis = System.currentTimeMillis();
        this.target = target == null ? "" : target;
        this.label = label == null ? "" : label;
        this.source = source == null ? "" : source;
        setChanged();
    }

    public void stopRecording() {
        this.recording = false;
        this.target = "";
        this.label = "";
        this.source = "";
        setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putBoolean("Recording", recording);
        tag.putDouble("Frequency", frequency);
        tag.putLong("StartMillis", startMillis);
        tag.putString("Target", target);
        tag.putString("Label", label);
        tag.putString("Source", source);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.recording = tag.getBoolean("Recording");
        this.frequency = tag.getDouble("Frequency");
        this.startMillis = tag.getLong("StartMillis");
        this.target = tag.getString("Target");
        this.label = tag.getString("Label");
        this.source = tag.getString("Source");
    }
}
