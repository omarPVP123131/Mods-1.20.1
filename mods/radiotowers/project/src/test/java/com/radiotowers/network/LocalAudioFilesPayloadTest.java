package com.radiotowers.network;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LocalAudioFilesPayloadTest {
    @Test
    void roundTripsRefreshedAudioFilesAndTransmitterPosition() {
        LocalAudioFilesPayload payload = new LocalAudioFilesPayload(
                new BlockPos(4, 5, 6), List.of("song.mp3", "new-track.m4a"));
        ByteBuf buffer = Unpooled.buffer();
        try {
            LocalAudioFilesPayload.STREAM_CODEC.encode(buffer, payload);
            assertEquals(payload, LocalAudioFilesPayload.STREAM_CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }
}
