package com.radiotowers.network;

import com.radiotowers.RadioTowersMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/** Estado en vivo de una estacion, enviado mientras una pantalla esta abierta. */
public record StationStatePayload(
        double frequency,
        boolean powered,
        String stationName,
        String current,
        boolean paused,
        List<String> queue,
        double signal,
        int distance,
        Link link,
        int energyPercent,
        int antennaHeight,
        boolean hasTip,
        double range,
        int loopMode,
        boolean hasHistory,
        boolean remote,
        String lastError,
        int positionSeconds,
        int durationSeconds,
        boolean shuffle,
        List<String> requests,
        int volume,
        List<String> recent,
        int listeners
) implements CustomPacketPayload {

    public enum Link { NONE, TOWER, REPEATER, DIMENSIONAL }

    public static final int MAX_QUEUE = 128;
    public static final int MAX_REQUESTS = 16;
    public static final int MAX_RECENT = 8;

    public static final Type<StationStatePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RadioTowersMod.MOD_ID, "station_state"));

    public static final StreamCodec<ByteBuf, StationStatePayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                ByteBufCodecs.DOUBLE.encode(buf, p.frequency);
                ByteBufCodecs.BOOL.encode(buf, p.powered);
                ByteBufCodecs.STRING_UTF8.encode(buf, p.stationName);
                ByteBufCodecs.STRING_UTF8.encode(buf, p.current);
                ByteBufCodecs.BOOL.encode(buf, p.paused);
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list(MAX_QUEUE)).encode(buf, p.queue);
                ByteBufCodecs.DOUBLE.encode(buf, p.signal);
                ByteBufCodecs.VAR_INT.encode(buf, p.distance);
                ByteBufCodecs.VAR_INT.encode(buf, p.link.ordinal());
                ByteBufCodecs.VAR_INT.encode(buf, p.energyPercent);
                ByteBufCodecs.VAR_INT.encode(buf, p.antennaHeight);
                ByteBufCodecs.BOOL.encode(buf, p.hasTip);
                ByteBufCodecs.DOUBLE.encode(buf, p.range);
                ByteBufCodecs.VAR_INT.encode(buf, p.loopMode);
                ByteBufCodecs.BOOL.encode(buf, p.hasHistory);
                ByteBufCodecs.BOOL.encode(buf, p.remote);
                ByteBufCodecs.STRING_UTF8.encode(buf, p.lastError == null ? "" : p.lastError);
                ByteBufCodecs.VAR_INT.encode(buf, p.positionSeconds);
                ByteBufCodecs.VAR_INT.encode(buf, p.durationSeconds);
                ByteBufCodecs.BOOL.encode(buf, p.shuffle);
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list(MAX_REQUESTS))
                        .encode(buf, p.requests == null ? List.of() : p.requests);
                ByteBufCodecs.VAR_INT.encode(buf, p.volume);
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list(MAX_RECENT))
                        .encode(buf, p.recent == null ? List.of() : p.recent);
                ByteBufCodecs.VAR_INT.encode(buf, p.listeners);
            },
            buf -> new StationStatePayload(
                    ByteBufCodecs.DOUBLE.decode(buf),
                    ByteBufCodecs.BOOL.decode(buf),
                    ByteBufCodecs.STRING_UTF8.decode(buf),
                    ByteBufCodecs.STRING_UTF8.decode(buf),
                    ByteBufCodecs.BOOL.decode(buf),
                    ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list(MAX_QUEUE)).decode(buf),
                    ByteBufCodecs.DOUBLE.decode(buf),
                    ByteBufCodecs.VAR_INT.decode(buf),
                    Link.values()[Math.max(0, Math.min(Link.values().length - 1, ByteBufCodecs.VAR_INT.decode(buf)))],
                    ByteBufCodecs.VAR_INT.decode(buf),
                    ByteBufCodecs.VAR_INT.decode(buf),
                    ByteBufCodecs.BOOL.decode(buf),
                    ByteBufCodecs.DOUBLE.decode(buf),
                    ByteBufCodecs.VAR_INT.decode(buf),
                    ByteBufCodecs.BOOL.decode(buf),
                    ByteBufCodecs.BOOL.decode(buf),
                    ByteBufCodecs.STRING_UTF8.decode(buf),
                    Math.max(-1, ByteBufCodecs.VAR_INT.decode(buf)),
                    Math.max(-1, ByteBufCodecs.VAR_INT.decode(buf)),
                    ByteBufCodecs.BOOL.decode(buf),
                    ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list(MAX_REQUESTS)).decode(buf),
                    ByteBufCodecs.VAR_INT.decode(buf),
                    ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list(MAX_RECENT)).decode(buf),
                    ByteBufCodecs.VAR_INT.decode(buf)
            ));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
