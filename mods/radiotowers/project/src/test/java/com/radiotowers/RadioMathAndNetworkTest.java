package com.radiotowers;

import com.radiotowers.radio.RadioNetworkManager;
import com.radiotowers.radio.RadioNetworkSavedData;
import com.radiotowers.network.RadioPolicy;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class RadioMathAndNetworkTest {

    @AfterEach
    void cleanup() {
        RadioNetworkManager.clear();
    }

    @Test
    void testFrequencyNormalizationAndBounds() {
        assertEquals(88.0, RadioNetworkManager.normalizeFreq(50.0));
        assertEquals(108.0, RadioNetworkManager.normalizeFreq(150.0));
        assertEquals(98.5, RadioNetworkManager.normalizeFreq(98.54));
        assertEquals(98.6, RadioNetworkManager.normalizeFreq(98.56));
        assertEquals(91.1, RadioNetworkManager.normalizeFreq(91.1));
        assertEquals(98.5, RadioNetworkManager.normalizeFreq(Double.NaN));
    }

    @Test
    void testDeterministicChannelUuidIsStableAndUnique() {
        UUID a1 = RadioNetworkManager.frequencyChannelUuid(98.5);
        UUID a2 = RadioNetworkManager.frequencyChannelUuid(98.5);
        UUID b = RadioNetworkManager.frequencyChannelUuid(99.0);
        assertEquals(a1, a2, "Misma frecuencia debe producir el mismo UUID Opus");
        assertNotEquals(a1, b, "Frecuencias distintas deben tener UUIDs distintos");
    }

    @Test
    void microphoneChannelIdsDoNotCollideWithMusicOrOtherSpeakers() {
        UUID firstSpeaker = UUID.randomUUID();
        UUID secondSpeaker = UUID.randomUUID();
        UUID musicChannel = RadioNetworkManager.frequencyChannelUuid(98.5);
        UUID voiceChannel = RadioNetworkManager.microphoneChannelUuid(firstSpeaker);

        assertEquals(voiceChannel, RadioNetworkManager.microphoneChannelUuid(firstSpeaker));
        assertNotEquals(musicChannel, voiceChannel);
        assertNotEquals(voiceChannel, RadioNetworkManager.microphoneChannelUuid(secondSpeaker));
    }

    @Test
    void testSpeakerChannelUuidIsUniquePerPosition() {
        RadioNetworkManager.SpeakerNode s1 = new RadioNetworkManager.SpeakerNode(Level.OVERWORLD, new BlockPos(0, 64, 0), 98.5);
        RadioNetworkManager.SpeakerNode s2 = new RadioNetworkManager.SpeakerNode(Level.OVERWORLD, new BlockPos(10, 64, 0), 98.5);
        assertEquals(s1.channelUuid(), s1.channelUuid());
        assertNotEquals(s1.channelUuid(), s2.channelUuid());
        UUID speaker = UUID.randomUUID();
        assertNotEquals(s1.channelUuid(), s1.microphoneChannelUuid(speaker));
        assertNotEquals(s1.microphoneChannelUuid(speaker), s1.microphoneChannelUuid(UUID.randomUUID()));
    }

    @Test
    void testFrequencyOwnershipPreventsHijackingInMultiplayer() {
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        BlockPos aliceTower = new BlockPos(0, 64, 0);
        BlockPos bobTower = new BlockPos(500, 64, 0);

        RadioNetworkManager.registerOrUpdateTransmitter(
                Level.OVERWORLD, aliceTower, 98.5, 1000.0, 10, false, "Alice FM", false, alice
        );

        assertTrue(RadioNetworkManager.canClaimFrequency(Level.OVERWORLD, aliceTower, 98.5, alice, false));
        assertFalse(RadioNetworkManager.canClaimFrequency(Level.OVERWORLD, bobTower, 98.5, bob, false));
        assertTrue(RadioNetworkManager.canClaimFrequency(Level.OVERWORLD, bobTower, 98.5, bob, true), "OP debe poder gestionar");
        assertTrue(RadioNetworkManager.canClaimFrequency(Level.OVERWORLD, bobTower, 101.3, bob, false), "Otra frecuencia libre");
    }

    @Test
    void testPlayerDisconnectClearsState() {
        UUID player = UUID.randomUUID();
        RadioNetworkManager.tunePlayer(player, 102.5);
        RadioNetworkManager.setPlayerVolume(player, 45);
        assertTrue(RadioNetworkManager.getPlayerFrequency(player).isPresent());
        assertEquals(45, RadioNetworkManager.getPlayerVolume(player));

        RadioNetworkManager.onPlayerDisconnect(player);
        assertTrue(RadioNetworkManager.getPlayerFrequency(player).isEmpty());
        assertEquals(100, RadioNetworkManager.getPlayerVolume(player));
    }

    @Test
    void testSignalQualityAndRangeBoundaries() {
        RadioNetworkManager.TransmitterNode node = new RadioNetworkManager.TransmitterNode(
                Level.OVERWORLD, new BlockPos(0, 64, 0), 98.5, 1000.0, 10, false, "Test FM", false, null
        );
        assertTrue(node.inRange(Level.OVERWORLD, new BlockPos(0, 64, 0)));
        assertTrue(node.inRange(Level.OVERWORLD, new BlockPos(1000, 64, 0)));
        assertFalse(node.inRange(Level.OVERWORLD, new BlockPos(1001, 64, 0)));
        assertFalse(node.inRange(Level.NETHER, new BlockPos(0, 64, 0)));
    }

    @Test
    void mediaPolicyEnforcesOwnersOperatorsAndEmergencyFrequency() {
        UUID owner = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        assertTrue(RadioPolicy.canEditTransmitter(owner, owner, false));
        assertFalse(RadioPolicy.canEditTransmitter(owner, other, false));
        assertTrue(RadioPolicy.canEditTransmitter(owner, other, true));
        assertFalse(RadioPolicy.canControlMedia(false, true));
        assertTrue(RadioPolicy.canControlMedia(false, false));
        assertFalse(RadioPolicy.canUseFrequency(91.1, 91.1, false));
        assertTrue(RadioPolicy.canUseFrequency(91.1, 91.1, true));
        assertTrue(RadioPolicy.canUseFrequency(98.5, 91.1, false));
    }

    @Test
    void repeaterCanFindAnotherRepeaterAsParentButNotItself() {
        BlockPos tower = new BlockPos(0, 64, 0);
        BlockPos repeater = new BlockPos(20, 64, 0);
        BlockPos child = new BlockPos(40, 64, 0);
        RadioNetworkManager.registerOrUpdateTransmitter(
                Level.OVERWORLD, tower, 98.5, 30, 0, false, "Tower", false, null
        );
        RadioNetworkManager.registerOrUpdateTransmitter(
                Level.OVERWORLD, repeater, 98.5, 30, 0, false, "Tower", true, null
        );
        assertEquals(repeater,
                RadioNetworkManager.findParentNode(Level.OVERWORLD, child, 98.5, child).orElseThrow().pos());
        assertEquals(tower,
                RadioNetworkManager.findParentNode(Level.OVERWORLD, repeater, 98.5, repeater).orElseThrow().pos());
    }

    @Test
    void networkManagerTracksSpeakersMicsAndNearestTransmitter() {
        assertFalse(RadioNetworkManager.hasAnyListenersOrSpeakers());

        BlockPos tower = new BlockPos(0, 64, 0);
        BlockPos speaker = new BlockPos(10, 64, 0);
        BlockPos mic = new BlockPos(2, 64, 0);
        RadioNetworkManager.registerOrUpdateTransmitter(
                Level.OVERWORLD, tower, 98.5, 50.0, 0, false, "Tower", false, null
        );
        RadioNetworkManager.registerSpeaker(Level.OVERWORLD, speaker, 98.5);
        RadioNetworkManager.registerStudioMic(Level.OVERWORLD, mic);

        assertTrue(RadioNetworkManager.hasAnyListenersOrSpeakers());
        assertEquals(1, RadioNetworkManager.getAllSpeakers().size());
        assertEquals(tower, RadioNetworkManager.findNearestTransmitterInRange(
                Level.OVERWORLD, speaker, 98.5).orElseThrow().pos());
        assertTrue(RadioNetworkManager.isNearLiveMic(Level.OVERWORLD, new BlockPos(4, 64, 0), 6.0));
        assertFalse(RadioNetworkManager.isNearLiveMic(Level.OVERWORLD, new BlockPos(20, 64, 0), 6.0));
        assertEquals(tower, RadioNetworkManager.findStudioTransmitterNear(
                Level.OVERWORLD, new BlockPos(4, 64, 0), 6.0).orElseThrow().pos());

        RadioNetworkManager.removeSpeaker(Level.OVERWORLD, speaker);
        assertFalse(RadioNetworkManager.hasAnyListenersOrSpeakers());
    }

    @Test
    void savedDataRoundTripsStationsAndSurvivesRestart() {
        UUID owner = UUID.fromString("12345678-1234-5678-1234-567812345678");
        BlockPos tower = new BlockPos(10, 70, -5);
        BlockPos repeater = new BlockPos(40, 70, -5);
        BlockPos speaker = new BlockPos(20, 70, -5);
        BlockPos mic = new BlockPos(11, 70, -5);

        RadioNetworkSavedData data = new RadioNetworkSavedData();
        data.putTransmitter(new RadioNetworkManager.TransmitterNode(
                Level.OVERWORLD, tower, 98.5, 410.0, 3, true, "Puerto FM", false, owner));
        data.putTransmitter(new RadioNetworkManager.TransmitterNode(
                Level.NETHER, repeater, 101.0, 700.0, 0, false, "Repeater", true, null));
        data.putSpeaker(new RadioNetworkManager.SpeakerNode(Level.OVERWORLD, speaker, 98.5));
        data.putStudioMic(new RadioNetworkManager.MicNode(Level.END, mic));

        CompoundTag saved = data.save(new CompoundTag(), null);
        RadioNetworkSavedData loaded = RadioNetworkSavedData.load(saved, null);

        List<RadioNetworkManager.TransmitterNode> transmitters = loaded.transmitters();
        assertEquals(2, transmitters.size());
        RadioNetworkManager.TransmitterNode loadedTower = transmitters.stream()
                .filter(node -> node.pos().equals(tower)).findFirst().orElseThrow();
        assertEquals(Level.OVERWORLD, loadedTower.dimension());
        assertEquals(98.5, loadedTower.frequency(), 1e-9);
        assertEquals(410.0, loadedTower.range(), 1e-9);
        assertEquals(3, loadedTower.antennaHeight());
        assertTrue(loadedTower.hasTip());
        assertEquals("Puerto FM", loadedTower.stationName());
        assertFalse(loadedTower.isRepeater());
        assertEquals(owner, loadedTower.ownerId());

        RadioNetworkManager.TransmitterNode loadedRepeater = transmitters.stream()
                .filter(node -> node.pos().equals(repeater)).findFirst().orElseThrow();
        assertEquals(Level.NETHER, loadedRepeater.dimension());
        assertTrue(loadedRepeater.isRepeater());
        assertNull(loadedRepeater.ownerId());

        assertEquals(1, loaded.speakers().size());
        assertEquals(speaker, loaded.speakers().getFirst().pos());
        assertEquals(1, loaded.studioMics().size());
        assertEquals(Level.END, loaded.studioMics().getFirst().dimension());
    }

    @Test
    void savedDataPlaylistsRoundTripPerFrequency() {
        RadioNetworkSavedData data = new RadioNetworkSavedData();
        data.savePlaylist(98.5, "", List.of(
                new RadioNetworkSavedData.PlaylistEntry("cancion.mp3", "MP3: cancion.mp3"),
                new RadioNetworkSavedData.PlaylistEntry("https://youtu.be/abc123", "YT: Song")));
        data.savePlaylist(98.5, "Rock", List.of(
                new RadioNetworkSavedData.PlaylistEntry("rock/tema.flac", "FLAC: tema.flac")));
        data.savePlaylist(101.0, "night", List.of(
                new RadioNetworkSavedData.PlaylistEntry("noche.mp3", "MP3: noche.mp3")));

        CompoundTag saved = data.save(new CompoundTag(), null);
        RadioNetworkSavedData loaded = RadioNetworkSavedData.load(saved, null);

        List<RadioNetworkSavedData.PlaylistInfo> all = loaded.listPlaylists();
        assertEquals(3, all.size());
        assertEquals(98.5, all.get(0).frequency(), 1e-9);
        assertEquals("", all.get(0).name());
        assertEquals(2, all.get(0).size());
        assertEquals("Rock", all.get(1).name());
        assertEquals(101.0, all.get(2).frequency(), 1e-9);
        assertEquals("night", all.get(2).name());

        assertEquals("cancion.mp3", loaded.getPlaylist(98.5, "").getFirst().target());
        // El nombre busca sin importar mayúsculas.
        assertEquals("rock/tema.flac", loaded.getPlaylist(98.5, "rock").getFirst().target());
        assertTrue(loaded.getPlaylist(99.9, "").isEmpty());

        assertTrue(loaded.deletePlaylist(98.5, "ROCK"));
        assertFalse(loaded.deletePlaylist(98.5, "rock"));
        assertEquals(2, loaded.listPlaylists().size());
    }

    @Test
    void networkManagerWritesMutationsThroughToSavedData() {
        RadioNetworkSavedData data = new RadioNetworkSavedData();
        RadioNetworkManager.bindStorage(data);

        BlockPos tower = new BlockPos(0, 64, 0);
        BlockPos speaker = new BlockPos(10, 64, 0);
        RadioNetworkManager.registerOrUpdateTransmitter(
                Level.OVERWORLD, tower, 98.5, 150.0, 0, false, "Tower", false, null);
        RadioNetworkManager.registerSpeaker(Level.OVERWORLD, speaker, 98.5);
        RadioNetworkManager.registerStudioMic(Level.OVERWORLD, new BlockPos(2, 64, 0));

        assertEquals(1, data.transmitters().size());
        assertEquals(1, data.speakers().size());
        assertEquals(1, data.studioMics().size());

        // Simulate a server restart: clear memory, rebind from the saved directory.
        RadioNetworkManager.clear();
        assertTrue(RadioNetworkManager.getActiveTransmitters().isEmpty());
        RadioNetworkManager.bindStorage(data);
        assertEquals(1, RadioNetworkManager.getActiveTransmitters().size());
        assertEquals(1, RadioNetworkManager.getAllSpeakers().size());
        assertTrue(RadioNetworkManager.isNearLiveMic(Level.OVERWORLD, new BlockPos(2, 64, 0), 6.0));

        RadioNetworkManager.removeSpeaker(Level.OVERWORLD, speaker);
        RadioNetworkManager.removeStudioMic(Level.OVERWORLD, new BlockPos(2, 64, 0));
        RadioNetworkManager.removeTransmitter(Level.OVERWORLD, tower);
        assertTrue(data.transmitters().isEmpty());
        assertTrue(data.speakers().isEmpty());
        assertTrue(data.studioMics().isEmpty());
    }
}
