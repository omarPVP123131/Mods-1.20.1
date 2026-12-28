package com.radiotowers.network;

import com.radiotowers.RadioTowersMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/** Resultados de una búsqueda web devueltos a la consola del transmisor (sin reproducir nada aún). */
public record StationSearchPayload(
        BlockPos pos,
        String query,
        List<SearchEntry> results
) implements CustomPacketPayload {

    public record SearchEntry(String url, String title, long durationSeconds, String uploader) {}

    public static final int MAX_RESULTS = 8;

    public static final Type<StationSearchPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RadioTowersMod.MOD_ID, "station_search"));

    private static final StreamCodec<ByteBuf, SearchEntry> ENTRY_CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(256), SearchEntry::url,
            ByteBufCodecs.stringUtf8(128), SearchEntry::title,
            ByteBufCodecs.VAR_INT.map(
                    value -> (long) value,
                    value -> (int) Math.max(-1, Math.min(Integer.MAX_VALUE, value))),
            SearchEntry::durationSeconds,
            ByteBufCodecs.stringUtf8(128), SearchEntry::uploader,
            SearchEntry::new
    );

    public static final StreamCodec<ByteBuf, StationSearchPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, StationSearchPayload::pos,
            ByteBufCodecs.stringUtf8(200), StationSearchPayload::query,
            ENTRY_CODEC.apply(ByteBufCodecs.list(MAX_RESULTS)), StationSearchPayload::results,
            StationSearchPayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
