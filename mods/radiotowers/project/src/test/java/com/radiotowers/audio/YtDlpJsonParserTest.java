package com.radiotowers.audio;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class YtDlpJsonParserTest {

    @Test
    void parseSingleExtractsByFieldName() throws IOException {
        String json = """
                {"url":"https://rr.example.com/videoplayback?expire=1","title":"Never Gonna Give You Up",
                 "http_headers":{"User-Agent":"UA/1.0","Accept":"*/*"},"duration":212.6,
                 "uploader":"Rick Astley","webpage_url":"https://www.youtube.com/watch?v=dQw4w9WgXcQ"}
                """;
        YtDlpJsonParser.Media media = YtDlpJsonParser.parseSingle(json);
        assertEquals("Never Gonna Give You Up", media.title());
        assertEquals("https://rr.example.com/videoplayback?expire=1", media.url());
        assertTrue(media.httpHeadersJson().contains("UA/1.0"));
        assertEquals(213, media.durationSeconds());
        assertEquals("Rick Astley", media.uploader());
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", media.webpageUrl());
    }

    @Test
    void parseSingleRejectsMissingUrlAndGarbage() {
        assertThrows(IOException.class, () -> YtDlpJsonParser.parseSingle("{\"title\":\"x\"}"));
        assertThrows(IOException.class, () -> YtDlpJsonParser.parseSingle("not json"));
    }

    @Test
    void parsePlaylistReadsEntriesAndFallsBackToWatchUrl() {
        String json = """
                {"entries":[
                  {"webpage_url":"https://soundcloud.com/a/b","title":"One","duration":61},
                  {"id":"dQw4w9WgXcQ","title":"Two"},
                  {"title":"sin url"}
                ]}
                """;
        List<YtDlpJsonParser.Entry> entries = YtDlpJsonParser.parsePlaylist(json, 50);
        assertEquals(2, entries.size());
        assertEquals("https://soundcloud.com/a/b", entries.get(0).url());
        assertEquals(61, entries.get(0).durationSeconds());
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", entries.get(1).url());
        assertEquals("Two", entries.get(1).title());
        assertEquals("", entries.get(0).uploader());
    }

    @Test
    void parsePlaylistRespectsLimitAndGarbage() {
        assertTrue(YtDlpJsonParser.parsePlaylist("garbage", 5).isEmpty());
        assertTrue(YtDlpJsonParser.parsePlaylist("{}", 5).isEmpty());
        String many = "{\"entries\":[{\"webpage_url\":\"https://e.com/1\",\"title\":\"a\"},"
                + "{\"webpage_url\":\"https://e.com/2\",\"title\":\"b\"}]}";
        assertEquals(1, YtDlpJsonParser.parsePlaylist(many, 1).size());
    }

    @Test
    void resolveCacheExpiresAfterTtl() {
        AtomicLong now = new AtomicLong(1_000);
        YoutubeResolveCache cache = new YoutubeResolveCache(5_000, now::get);
        cache.putMedia("https://youtu.be/x",
                new YoutubeResolveCache.CachedMedia("t", "u", "h", 10, "auth"));
        assertTrue(cache.media("https://youtu.be/x").isPresent());
        now.set(7_000); // TTL de 5 s desde t=1000: vence en 6000.
        assertTrue(cache.media("https://youtu.be/x").isEmpty());

        cache.putEntries("https://example.com/list",
                List.of(new YtDlpJsonParser.Entry("https://example.com/1", "One", 3, "canal")));
        assertEquals(1, cache.entries("https://example.com/list").orElseThrow().size());
        assertTrue(cache.entries("https://example.com/otra").isEmpty());
    }
}
