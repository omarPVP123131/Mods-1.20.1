package com.radiotowers.network;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StationPayloadsTest {
    @Test
    void roundTripsStationStateAndDirectoryAndOpenScreenPayloads() {
        StationStatePayload state = new StationStatePayload(
                98.5,
                true,
                "Quantum FM",
                "YT: Synthwave Mix",
                false,
                List.of("MP3: track1.mp3", "OGG: track2.ogg"),
                0.92,
                -1,
                StationStatePayload.Link.DIMENSIONAL,
                87,
                14,
                true,
                1714.5,
                1,
                true,
                true,
                "yt-dlp no pudo obtener el audio",
                42,
                212,
                true,
                List.of("Steve: cancion.mp3"),
                80,
                List.of("cancion.mp3\u0001Canción"),
                3
        );

        StationDirectoryPayload directory = new StationDirectoryPayload(
                true,
                List.of(
                        new StationDirectoryPayload.Entry(98.5, "Quantum FM", -1, 5, false, false, true, "Nether", 4),
                        new StationDirectoryPayload.Entry(91.1, "SOS", 42, 4, true, true, false, "", 0)
                )
        );

        OpenRadioScreenPayload open = new OpenRadioScreenPayload(
                OpenRadioScreenPayload.Mode.DIMENSIONAL,
                BlockPos.ZERO,
                98.5,
                true,
                14,
                true,
                1714.5,
                1.0,
                80,
                0,
                0,
                2,
                -1,
                false,
                "Quantum FM",
                "MP3: track1.mp3",
                List.of()
        );

        ByteBuf buf = Unpooled.buffer();
        try {
            StationStatePayload.STREAM_CODEC.encode(buf, state);
            assertEquals(state, StationStatePayload.STREAM_CODEC.decode(buf));

            buf.clear();
            StationDirectoryPayload.STREAM_CODEC.encode(buf, directory);
            assertEquals(directory, StationDirectoryPayload.STREAM_CODEC.decode(buf));

            buf.clear();
            OpenRadioScreenPayload.STREAM_CODEC.encode(buf, open);
            assertEquals(open, OpenRadioScreenPayload.STREAM_CODEC.decode(buf));
        } finally {
            buf.release();
        }
    }
}
