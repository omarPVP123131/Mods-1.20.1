package com.radiotowers.audio;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class YoutubeToolsTest {
    @Test
    void ffmpegReleaseIsPinnedToAConcreteTagWithHashesAndAssets() {
        String tag = YoutubeTools.FFMPEG_RELEASE_TAG;
        assertNotNull(tag);
        assertFalse(tag.isBlank());
        assertNotEquals("latest", tag);
        assertTrue(tag.startsWith("autobuild-"), "FFmpeg builds should use a concrete autobuild tag: " + tag);

        assertTrue(YoutubeTools.FFMPEG_WINDOWS_ASSET.endsWith("-win64-gpl.zip"));
        assertTrue(YoutubeTools.FFMPEG_LINUX_ASSET.endsWith("-linux64-gpl.tar.xz"));
        assertTrue(YoutubeTools.FFMPEG_WINDOWS_SHA256.matches("[0-9a-f]{64}"));
        assertTrue(YoutubeTools.FFMPEG_LINUX_SHA256.matches("[0-9a-f]{64}"));
    }

    @Test
    void onlyWindowsAndLinuxX64AreSupported() {
        assertTrue(YoutubeTools.supportsPlatform("Windows 11", "amd64"));
        assertTrue(YoutubeTools.supportsPlatform("Linux", "x86_64"));
        assertFalse(YoutubeTools.supportsPlatform("Mac OS X", "aarch64"));
        assertFalse(YoutubeTools.supportsPlatform("Windows 11", "aarch64"));
    }
}
