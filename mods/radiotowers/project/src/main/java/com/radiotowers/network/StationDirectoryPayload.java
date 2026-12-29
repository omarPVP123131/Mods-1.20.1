package com.radiotowers.network;

import com.radiotowers.RadioTowersMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/** Lista de estaciones activas enviadas al radar de la Radio Portatil / Receptor / Sintetizador. */
public record StationDirectoryPayload(boolean dimensionalActive, List<Entry> stations) implements CustomPacketPayload {
    public record Entry(
            double frequency,
            String name,
            int distance,
            int bars,
            boolean viaRepeater,
            boolean emergency,
            boolean dimensional,
            String dimensionLabel,
            int listeners
    ) {
        public static final StreamCodec<ByteBuf, Entry> STREAM_CODEC = StreamCodec.of(
                (buf, e) -> {
                    ByteBufCodecs.DOUBLE.encode(buf, e.frequency);
                    ByteBufCodecs.stringUtf8(48).encode(buf, e.name);
                    ByteBufCodecs.VAR_INT.encode(buf, e.distance);
                    ByteBufCodecs.VAR_INT.encode(buf, e.bars);
                    ByteBufCodecs.BOOL.encode(buf, e.viaRepeater);
                    ByteBufCodecs.BOOL.encode(buf, e.emergency);
                    ByteBufCodecs.BOOL.encode(buf, e.dimensional);
                    ByteBufCodecs.stringUtf8(32).encode(buf, e.dimensionLabel);
                    ByteBufCodecs.VAR_INT.encode(buf, e.listeners);
                },
                buf -> new Entry(
                        ByteBufCodecs.DOUBLE.decode(buf),
                        ByteBufCodecs.stringUtf8(48).decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        ByteBufCodecs.BOOL.decode(buf),
                        ByteBufCodecs.BOOL.decode(buf),
                        ByteBufCodecs.BOOL.decode(buf),
                        ByteBufCodecs.stringUtf8(32).decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf)
                )
        );
    }

    public static final Type<StationDirectoryPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RadioTowersMod.MOD_ID, "station_directory"));

    public static final StreamCodec<ByteBuf, StationDirectoryPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, StationDirectoryPayload::dimensionalActive,
            Entry.STREAM_CODEC.apply(ByteBufCodecs.list(64)), StationDirectoryPayload::stations,
            StationDirectoryPayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
