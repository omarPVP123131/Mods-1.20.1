package com.radiotowers.client;

import com.radiotowers.network.OpenRadioScreenPayload;
import com.radiotowers.network.StationSearchPayload;
import com.radiotowers.network.StationDirectoryPayload;
import com.radiotowers.network.StationStatePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.List;

public final class ClientScreenOpener {
    private ClientScreenOpener() {}

    public static void open(OpenRadioScreenPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (payload.mode() == OpenRadioScreenPayload.Mode.TRANSMITTER) {
            mc.setScreen(new RadioTransmitterScreen(payload));
        } else {
            mc.setScreen(new RadioReceiverScreen(payload));
        }
    }

    public static void openDirectory(StationDirectoryPayload payload) {
        Minecraft.getInstance().setScreen(new StationDirectoryScreen(payload));
    }

    public static void updateLocalAudio(BlockPos pos, List<String> files) {
        var screen = Minecraft.getInstance().screen;
        if (screen instanceof LocalAudioBrowserScreen browser) {
            browser.updateFiles(pos, files);
        } else if (screen instanceof RadioTransmitterScreen txScreen) {
            txScreen.updateLocalFiles(pos, files);
        }
    }

    public static void updateStationState(StationStatePayload payload) {
        var screen = Minecraft.getInstance().screen;
        if (screen instanceof RadioTransmitterScreen txScreen) {
            txScreen.applyState(payload);
        } else if (screen instanceof RadioReceiverScreen rxScreen) {
            rxScreen.applyState(payload);
        }
    }

    public static void showSearchResults(StationSearchPayload payload) {
        var screen = Minecraft.getInstance().screen;
        if (screen instanceof RadioTransmitterScreen txScreen) {
            txScreen.showSearchResults(payload);
        }
    }

    public static void openManual() {
        Minecraft.getInstance().setScreen(new RadioManualScreen());
    }
}
