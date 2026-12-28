package com.radiotowers.network;

import com.radiotowers.RadioTowersMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

public record OpenRadioScreenPayload(
        Mode mode,
        BlockPos pos,
        double frequency,
        boolean powered,
        int antennaHeight,
        boolean hasTip,
        double range,
        double signalQuality,
        int volume,
        int energyStored,
        int maxEnergy,
        int queueSize,
        int distanceMeters,
        boolean viaRepeater,
        String stationName,
        String streamLabel,
        List<String> localFiles
) implements CustomPacketPayload {

    public enum Mode {
        TRANSMITTER, RECEIVER, PORTABLE, DIMENSIONAL, REQUEST_TICKET;

        public static final StreamCodec<ByteBuf, Mode> STREAM_CODEC =
                ByteBufCodecs.VAR_INT.map(i -> Mode.values()[Math.max(0, Math.min(Mode.values().length - 1, i))], Enum::ordinal);
    }

    public static final Type<OpenRadioScreenPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RadioTowersMod.MOD_ID, "open_radio_screen"));

    public static final StreamCodec<ByteBuf, OpenRadioScreenPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public OpenRadioScreenPayload decode(ByteBuf buf) {
            return new OpenRadioScreenPayload(
                    Mode.STREAM_CODEC.decode(buf),
                    BlockPos.STREAM_CODEC.decode(buf),
                    ByteBufCodecs.DOUBLE.decode(buf),
                    ByteBufCodecs.BOOL.decode(buf),
                    ByteBufCodecs.VAR_INT.decode(buf),
                    ByteBufCodecs.BOOL.decode(buf),
                    ByteBufCodecs.DOUBLE.decode(buf),
                    ByteBufCodecs.DOUBLE.decode(buf),
                    ByteBufCodecs.VAR_INT.decode(buf),
                    ByteBufCodecs.VAR_INT.decode(buf),
                    ByteBufCodecs.VAR_INT.decode(buf),
                    ByteBufCodecs.VAR_INT.decode(buf),
                    ByteBufCodecs.VAR_INT.decode(buf),
                    ByteBufCodecs.BOOL.decode(buf),
                    ByteBufCodecs.stringUtf8(64).decode(buf),
                    ByteBufCodecs.stringUtf8(128).decode(buf),
                    ByteBufCodecs.stringUtf8(1024).apply(ByteBufCodecs.list(512)).decode(buf)
            );
        }

        @Override
        public void encode(ByteBuf buf, OpenRadioScreenPayload p) {
            Mode.STREAM_CODEC.encode(buf, p.mode);
            BlockPos.STREAM_CODEC.encode(buf, p.pos);
            ByteBufCodecs.DOUBLE.encode(buf, p.frequency);
            ByteBufCodecs.BOOL.encode(buf, p.powered);
            ByteBufCodecs.VAR_INT.encode(buf, p.antennaHeight);
            ByteBufCodecs.BOOL.encode(buf, p.hasTip);
            ByteBufCodecs.DOUBLE.encode(buf, p.range);
            ByteBufCodecs.DOUBLE.encode(buf, p.signalQuality);
            ByteBufCodecs.VAR_INT.encode(buf, p.volume);
            ByteBufCodecs.VAR_INT.encode(buf, p.energyStored);
            ByteBufCodecs.VAR_INT.encode(buf, p.maxEnergy);
            ByteBufCodecs.VAR_INT.encode(buf, p.queueSize);
            ByteBufCodecs.VAR_INT.encode(buf, p.distanceMeters);
            ByteBufCodecs.BOOL.encode(buf, p.viaRepeater);
            ByteBufCodecs.stringUtf8(64).encode(buf, p.stationName);
            ByteBufCodecs.stringUtf8(128).encode(buf, p.streamLabel);
            ByteBufCodecs.stringUtf8(1024).apply(ByteBufCodecs.list(512)).encode(buf, p.localFiles);
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
