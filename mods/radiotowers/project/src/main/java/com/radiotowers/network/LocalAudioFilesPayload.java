package com.radiotowers.network;

import com.radiotowers.RadioTowersMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

public record LocalAudioFilesPayload(BlockPos pos, List<String> files) implements CustomPacketPayload {
    public LocalAudioFilesPayload {
        files = List.copyOf(files);
    }

    public static final Type<LocalAudioFilesPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RadioTowersMod.MOD_ID, "local_audio_files"));

    public static final StreamCodec<ByteBuf, LocalAudioFilesPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, LocalAudioFilesPayload::pos,
            ByteBufCodecs.stringUtf8(1024).apply(ByteBufCodecs.list(128)), LocalAudioFilesPayload::files,
            LocalAudioFilesPayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
