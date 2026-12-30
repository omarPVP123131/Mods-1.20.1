package com.radiotowers.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.radiotowers.RadioTowersConfig;
import com.radiotowers.audio.AudioStreamManager;
import com.radiotowers.item.CassetteTapeItem;
import com.radiotowers.network.OpenRadioScreenPayload;
import com.radiotowers.network.StationSearchPayload;
import com.radiotowers.network.RadioActionPayload;
import com.radiotowers.network.StationStatePayload;
import com.radiotowers.util.RadioText;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Consola de estudio moderna para el transmisor (local o vía mando remoto).
 * Permite explorar y reproducir todas las canciones locales, saltar libremente
 * dentro de la cola, reordenar pistas, activar bucles y enviar enlaces de YouTube.
 */
public class RadioTransmitterScreen extends RadioScreenBase {
    private static final String KEY = "screen.radiotowers.transmitter.";
    private enum Tab { SONGS, QUEUE, LINK, RECENTS }

    private static final int LIST_ROWS = 5;
    private static final int SEARCH_ROWS = 3;
    private static final int ROW_STEP = 15;

    private final BlockPos pos;
    private double frequency;
    private boolean powered;
    private int antennaHeight;
    private boolean hasTip;
    private double range;
    private int listeners;
    private int energyPercent;
    private String stationName;
    private String sentName;
    private String nowPlaying;
    private long lastDialClickMs;
    private boolean paused;
    private int loopMode;
    private boolean hasHistory;
    private boolean remote;
    private StationStatePayload.Link link = StationStatePayload.Link.TOWER;
    private int remoteDistance;
    private boolean shuffle;
    private int positionSeconds = -1;
    private int durationSeconds = -1;
    private String lastError = "";
    private List<String> requests = List.of();
    private List<RecentEntry> recents = List.of();
    private int recentOffset;

    private record RecentEntry(String target, String label) {}
    private List<StationSearchPayload.SearchEntry> searchResults = List.of();
    private String searchQuery = "";
    private int searchOffset;

    private List<String> queue = List.of();
    private List<String> localFiles;
    private List<String> filteredFiles = List.of();
    private String songQuery = "";
    private String selectedFolder;
    private String mediaValue = "";
    private Tab activeTab = Tab.SONGS;
    private int songsOffset;
    private int queueOffset;

    private FrequencyDial dial;
    private EditBox stationInput;
    private EditBox songSearchInput;
    private EditBox mediaInput;

    private RadioButton powerButton;
    private RadioButton prevButton;
    private RadioButton rewindButton;
    private RadioButton pauseResumeButton;
    private RadioButton forwardButton;
    private RadioButton skipButton;
    private RadioButton stopButton;
    private RadioButton loopButton;
    private RadioButton shuffleButton;

    private RadioButton tabSongsButton;
    private RadioButton tabQueueButton;
    private RadioButton tabLinkButton;
    private RadioButton tabRecentButton;

    private RadioButton enqueueAllButton;
    private RadioButton folderButton;
    private RadioButton scrollUpButton;
    private RadioButton scrollDownButton;
    private RadioButton refreshButton;
    private RadioButton clearQueueButton;
    private RadioButton approveRequestButton;
    private RadioButton denyRequestButton;
    private RadioButton playLinkButton;
    private RadioButton enqueueLinkButton;
    private RadioButton searchLinkButton;

    private final List<AbstractWidget> songWidgets = new ArrayList<>();
    private final List<AbstractWidget> queueWidgets = new ArrayList<>();
    private final List<AbstractWidget> linkWidgets = new ArrayList<>();
    private final List<AbstractWidget> recentWidgets = new ArrayList<>();

    private final SongPlayButton[] songPlayButtons = new SongPlayButton[LIST_ROWS];
    private final RadioButton[] songAddButtons = new RadioButton[LIST_ROWS];
    private final RadioButton[] songNextButtons = new RadioButton[LIST_ROWS];
    private final QueuePlayButton[] queuePlayButtons = new QueuePlayButton[LIST_ROWS];
    private final RadioButton[] queueUpButtons = new RadioButton[LIST_ROWS];
    private final RadioButton[] queueDownButtons = new RadioButton[LIST_ROWS];
    private final RadioButton[] queueRemoveButtons = new RadioButton[LIST_ROWS];
    private final SearchPlayButton[] searchPlayButtons = new SearchPlayButton[SEARCH_ROWS];
    private final RadioButton[] searchNextButtons = new RadioButton[SEARCH_ROWS];
    private final RadioButton[] searchAddButtons = new RadioButton[SEARCH_ROWS];
    private final RecentPlayButton[] recentPlayButtons = new RecentPlayButton[LIST_ROWS];
    private final RadioButton[] recentNextButtons = new RadioButton[LIST_ROWS];
    private final RadioButton[] recentAddButtons = new RadioButton[LIST_ROWS];

    public RadioTransmitterScreen(OpenRadioScreenPayload data) {
        super(RadioText.tr(KEY + "title"), 372, 300);
        this.pos = data.pos();
        this.frequency = data.frequency();
        this.powered = data.powered();
        this.antennaHeight = data.antennaHeight();
        this.hasTip = data.hasTip();
        this.range = data.range();
        this.energyPercent = (int) Math.round(data.energyStored() * 100.0 / Math.max(1, data.maxEnergy()));
        this.stationName = data.stationName();
        this.sentName = data.stationName();
        this.nowPlaying = data.streamLabel();
        this.localFiles = List.copyOf(data.localFiles());
        this.filteredFiles = this.localFiles;
        this.mediaValue = localFiles.isEmpty() ? "" : localFiles.get(0);
    }

    private static boolean youtubeEnabled() {
        try {
            return RadioTowersConfig.ALLOW_YOUTUBE.get();
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    @Override
    protected void init() {
        super.init();
        songWidgets.clear();
        queueWidgets.clear();
        linkWidgets.clear();
        recentWidgets.clear();

        powerButton = addRenderableWidget(new RadioButton(left + 298, top + 4, 64, 16, "", RadioButton.Style.NORMAL, b -> {
            powered = !powered;
            refreshHeaderAndControls();
            sendTransmitterUpdate();
        }));

        // Banda superior: dial y telemetría de torre
        addRenderableWidget(new RadioButton(left + 10, top + 28, 20, 48, "<", RadioButton.Style.NORMAL,
                b -> dial.step(-0.1)).tip("-0.1 MHz"));
        dial = addRenderableWidget(new FrequencyDial(left + 32, top + 28, 166, 48, frequency, value -> {
            frequency = value;
            sendTransmitterUpdate();
        }));
        addRenderableWidget(new RadioButton(left + 200, top + 28, 20, 48, ">", RadioButton.Style.NORMAL,
                b -> dial.step(0.1)).tip("+0.1 MHz"));

        stationInput = addRenderableWidget(new EditBox(font, left + 228, top + 31, 130, 16,
                RadioText.tr(KEY + "station.title")));
        stationInput.setMaxLength(32);
        stationInput.setValue(stationName);
        stationInput.setHint(RadioText.tr(KEY + "station.hint"));
        stationInput.setResponder(value -> stationName = value);

        // Tarjeta "Sonando ahora" + controles de transporte
        loopButton = addRenderableWidget(new RadioButton(left + 206, top + 106, 76, 13, "", RadioButton.Style.GHOST,
                b -> send(RadioActionPayload.Action.CYCLE_LOOP, ""))
                .tip(RadioText.tr(KEY + "loop.tooltip")));

        shuffleButton = addRenderableWidget(new RadioButton(left + 286, top + 106, 76, 13, "", RadioButton.Style.GHOST,
                b -> send(RadioActionPayload.Action.TOGGLE_SHUFFLE, ""))
                .tip(RadioText.tr(KEY + "shuffle.tooltip")));

        int ctrlY = top + 128;
        prevButton = addRenderableWidget(new RadioButton(left + 10, ctrlY, 36, 16, "|<", RadioButton.Style.NORMAL,
                b -> send(RadioActionPayload.Action.PREVIOUS_MEDIA, "")).tip(RadioText.tr(KEY + "prev.tooltip")));
        rewindButton = addRenderableWidget(new RadioButton(left + 50, ctrlY, 48, 16, "-10 s", RadioButton.Style.NORMAL,
                b -> send(RadioActionPayload.Action.REWIND_MEDIA, "")).tip(RadioText.tr(KEY + "rewind.tooltip")));
        pauseResumeButton = addRenderableWidget(new RadioButton(left + 102, ctrlY, 72, 16, "", RadioButton.Style.NORMAL,
                b -> send(paused ? RadioActionPayload.Action.RESUME_MEDIA : RadioActionPayload.Action.PAUSE_MEDIA, "")));
        forwardButton = addRenderableWidget(new RadioButton(left + 178, ctrlY, 48, 16, "+10 s", RadioButton.Style.NORMAL,
                b -> send(RadioActionPayload.Action.FORWARD_MEDIA, "")).tip(RadioText.tr(KEY + "forward.tooltip")));
        skipButton = addRenderableWidget(new RadioButton(left + 230, ctrlY, 56, 16, RadioText.str(KEY + "skip"), RadioButton.Style.NORMAL,
                b -> send(RadioActionPayload.Action.SKIP_MEDIA, "")).tip(RadioText.tr(KEY + "skip.tooltip")));
        stopButton = addRenderableWidget(new RadioButton(left + 290, ctrlY, 72, 16, RadioText.tr(KEY + "stop"), RadioButton.Style.DANGER,
                b -> {
                    nowPlaying = "";
                    queue = List.of();
                    send(RadioActionPayload.Action.STOP_MEDIA, "");
                }).tip(RadioText.tr(KEY + "stop.tooltip")));

        // Pestañas
        int tabY = top + 150;
        tabSongsButton = addRenderableWidget(new RadioButton(left + 10, tabY, 100, 18, "", RadioButton.Style.TAB_ACTIVE,
                b -> switchTab(Tab.SONGS)));
        tabQueueButton = addRenderableWidget(new RadioButton(left + 114, tabY, 68, 18, "", RadioButton.Style.TAB_IDLE,
                b -> switchTab(Tab.QUEUE)));
        tabLinkButton = addRenderableWidget(new RadioButton(left + 186, tabY, 92, 18, RadioText.tr(KEY + "tab.link"), RadioButton.Style.TAB_IDLE,
                b -> switchTab(Tab.LINK)));
        tabRecentButton = addRenderableWidget(new RadioButton(left + 282, tabY, 80, 18, "", RadioButton.Style.TAB_IDLE,
                b -> switchTab(Tab.RECENTS)));

        // Pestaña Canciones (biblioteca local completa)
        songSearchInput = addRenderableWidget(new EditBox(font, left + 14, top + 176, 130, 16, RadioText.tr(KEY + "search.title")));
        songSearchInput.setMaxLength(64);
        songSearchInput.setValue(songQuery);
        songSearchInput.setHint(RadioText.tr(KEY + "search.hint"));
        songSearchInput.setResponder(val -> {
            songQuery = val;
            songsOffset = 0;
            refreshSongRows();
        });
        songWidgets.add(songSearchInput);

        folderButton = addRenderableWidget(new RadioButton(left + 148, top + 176, 52, 16, "", RadioButton.Style.NORMAL,
                b -> cycleFolder()).tip(RadioText.tr(KEY + "folder.tooltip", folderLabel())));
        songWidgets.add(folderButton);

        enqueueAllButton = addRenderableWidget(new RadioButton(left + 204, top + 176, 84, 16, RadioText.tr(KEY + "enqueue_all"), RadioButton.Style.CYAN,
                b -> send(RadioActionPayload.Action.ENQUEUE_ALL_LOCAL, enqueueAllFilter()))
                .tip(RadioText.tr(KEY + "enqueue_all.tooltip")));
        songWidgets.add(enqueueAllButton);

        refreshButton = addRenderableWidget(new RadioButton(left + 292, top + 176, 66, 16, RadioText.tr(KEY + "refresh"), RadioButton.Style.NORMAL,
                b -> send(RadioActionPayload.Action.REFRESH_LOCAL_AUDIO, ""))
                .tip(RadioText.tr(KEY + "refresh.tooltip")));
        songWidgets.add(refreshButton);

        for (int i = 0; i < LIST_ROWS; i++) {
            int rowY = top + 200 + i * ROW_STEP;
            final int slot = i;
            songPlayButtons[i] = addRenderableWidget(new SongPlayButton(slot, left + 14, rowY, 270, 14));
            songNextButtons[i] = addRenderableWidget(new RadioButton(left + 288, rowY, 16, 14, "»", RadioButton.Style.NORMAL,
                    b -> enqueueNextSongSlot(slot)).tip(RadioText.tr(KEY + "song.next.tooltip")));
            songAddButtons[i] = addRenderableWidget(new RadioButton(left + 307, rowY, 18, 14, "+", RadioButton.Style.CYAN,
                    b -> enqueueSongSlot(slot)).tip(RadioText.tr(KEY + "add.tooltip")));
            songWidgets.add(songPlayButtons[i]);
            songWidgets.add(songNextButtons[i]);
            songWidgets.add(songAddButtons[i]);
        }

        // Pestaña Cola (ver y cambiar cualquier canción de la cola a voluntad)
        approveRequestButton = addRenderableWidget(new RadioButton(left + 178, top + 176, 56, 16, RadioText.tr(KEY + "queue.approve"), RadioButton.Style.SUCCESS,
                b -> send(RadioActionPayload.Action.APPROVE_REQUEST, "")).tip(RadioText.tr(KEY + "queue.approve.tooltip")));
        denyRequestButton = addRenderableWidget(new RadioButton(left + 236, top + 176, 56, 16, RadioText.tr(KEY + "queue.deny"), RadioButton.Style.DANGER,
                b -> send(RadioActionPayload.Action.DENY_REQUEST, "")).tip(RadioText.tr(KEY + "queue.deny.tooltip")));
        queueWidgets.add(approveRequestButton);
        queueWidgets.add(denyRequestButton);

        clearQueueButton = addRenderableWidget(new RadioButton(left + 294, top + 176, 62, 16, RadioText.tr(KEY + "clear"), RadioButton.Style.DANGER,
                b -> send(RadioActionPayload.Action.CLEAR_QUEUE, ""))
                .tip(RadioText.tr(KEY + "clear.tooltip")));
        queueWidgets.add(clearQueueButton);

        for (int i = 0; i < LIST_ROWS; i++) {
            int rowY = top + 200 + i * ROW_STEP;
            final int slot = i;
            queuePlayButtons[i] = addRenderableWidget(new QueuePlayButton(slot, left + 14, rowY, 240, 14));
            queueUpButtons[i] = addRenderableWidget(new RadioButton(left + 258, rowY, 18, 14, "^", RadioButton.Style.NORMAL,
                    b -> sendIndex(RadioActionPayload.Action.MOVE_QUEUE_UP, queueOffset + slot)).tip(RadioText.tr(KEY + "move_up.tooltip")));
            queueDownButtons[i] = addRenderableWidget(new RadioButton(left + 279, rowY, 18, 14, "v", RadioButton.Style.NORMAL,
                    b -> sendIndex(RadioActionPayload.Action.MOVE_QUEUE_DOWN, queueOffset + slot)).tip(RadioText.tr(KEY + "move_down.tooltip")));
            queueRemoveButtons[i] = addRenderableWidget(new RadioButton(left + 300, rowY, 18, 14, "x", RadioButton.Style.DANGER,
                    b -> sendIndex(RadioActionPayload.Action.REMOVE_QUEUE_INDEX, queueOffset + slot)).tip(RadioText.tr(KEY + "remove.tooltip")));
            queueWidgets.add(queuePlayButtons[i]);
            queueWidgets.add(queueUpButtons[i]);
            queueWidgets.add(queueDownButtons[i]);
            queueWidgets.add(queueRemoveButtons[i]);
        }

        // Pestaña YouTube / URL
        mediaInput = addRenderableWidget(new EditBox(font, left + 16, top + 178, 340, 17,
                RadioText.tr(KEY + "media.title")));
        mediaInput.setMaxLength(256);
        mediaInput.setValue(mediaValue);
        mediaInput.setHint(RadioText.tr(youtubeEnabled() ? KEY + "media.hint" : KEY + "media.hint_no_youtube"));
        mediaInput.setResponder(value -> {
            mediaValue = value;
            refreshLinkButtons();
        });
        linkWidgets.add(mediaInput);

        playLinkButton = addRenderableWidget(new RadioButton(left + 16, top + 199, 110, 18, RadioText.tr(KEY + "play_now"),
                RadioButton.Style.PRIMARY, b -> playMediaInput()).tip(RadioText.tr(KEY + "play_now.tooltip")));
        enqueueLinkButton = addRenderableWidget(new RadioButton(left + 130, top + 199, 110, 18, RadioText.tr(KEY + "enqueue"),
                RadioButton.Style.CYAN, b -> enqueueMediaInput()).tip(RadioText.tr(KEY + "enqueue.tooltip")));
        searchLinkButton = addRenderableWidget(new RadioButton(left + 244, top + 199, 112, 18, RadioText.tr(KEY + "search_web"),
                RadioButton.Style.NORMAL, b -> searchMediaInput()).tip(RadioText.tr(KEY + "search_web.tooltip")));
        linkWidgets.add(playLinkButton);
        linkWidgets.add(enqueueLinkButton);
        linkWidgets.add(searchLinkButton);

        for (int i = 0; i < SEARCH_ROWS; i++) {
            int rowY = top + 226 + i * 16;
            final int slot = i;
            searchPlayButtons[i] = addRenderableWidget(new SearchPlayButton(slot, left + 16, rowY, 292, 16));
            searchNextButtons[i] = addRenderableWidget(new RadioButton(left + 310, rowY, 18, 16, "»", RadioButton.Style.NORMAL,
                    b -> nextSearchSlot(slot)).tip(RadioText.tr(KEY + "song.next.tooltip")));
            searchAddButtons[i] = addRenderableWidget(new RadioButton(left + 330, rowY, 20, 16, "+", RadioButton.Style.CYAN,
                    b -> enqueueSearchSlot(slot)).tip(RadioText.tr(KEY + "add.tooltip")));
            linkWidgets.add(searchPlayButtons[i]);
            linkWidgets.add(searchNextButtons[i]);
            linkWidgets.add(searchAddButtons[i]);
        }

        for (int i = 0; i < LIST_ROWS; i++) {
            int rowY = top + 200 + i * ROW_STEP;
            final int slot = i;
            recentPlayButtons[i] = addRenderableWidget(new RecentPlayButton(slot, left + 14, rowY, 270, 14));
            recentNextButtons[i] = addRenderableWidget(new RadioButton(left + 288, rowY, 16, 14, "»", RadioButton.Style.NORMAL,
                    b -> nextRecentSlot(slot)).tip(RadioText.tr(KEY + "song.next.tooltip")));
            recentAddButtons[i] = addRenderableWidget(new RadioButton(left + 307, rowY, 18, 14, "+", RadioButton.Style.CYAN,
                    b -> enqueueRecentSlot(slot)).tip(RadioText.tr(KEY + "add.tooltip")));
            recentWidgets.add(recentPlayButtons[i]);
            recentWidgets.add(recentNextButtons[i]);
            recentWidgets.add(recentAddButtons[i]);
        }

        scrollUpButton = addRenderableWidget(new RadioButton(left + 330, top + 200, 16, 14, "↑", RadioButton.Style.NORMAL,
                b -> scrollActive(-1)).tip(RadioText.tr(KEY + "scroll_up")));
        scrollDownButton = addRenderableWidget(new RadioButton(left + 330, top + 260, 16, 14, "↓", RadioButton.Style.NORMAL,
                b -> scrollActive(1)).tip(RadioText.tr(KEY + "scroll_down")));

        addRenderableWidget(new RadioButton(left + 306, top + 278, 56, 16, RadioText.tr(KEY + "done"), RadioButton.Style.NORMAL, b -> {
            sendTransmitterUpdate();
            onClose();
        }).tip(RadioText.tr(KEY + "done.tooltip")));

        refreshSongRows();
        refreshQueueRows();
        refreshLinkButtons();
        refreshSearchRows();
        refreshHeaderAndControls();
        switchTab(activeTab);
    }

    private void switchTab(Tab tab) {
        activeTab = tab;
        tabSongsButton.setStyle(tab == Tab.SONGS ? RadioButton.Style.TAB_ACTIVE : RadioButton.Style.TAB_IDLE);
        tabQueueButton.setStyle(tab == Tab.QUEUE ? RadioButton.Style.TAB_ACTIVE : RadioButton.Style.TAB_IDLE);
        tabLinkButton.setStyle(tab == Tab.LINK ? RadioButton.Style.TAB_ACTIVE : RadioButton.Style.TAB_IDLE);
        tabRecentButton.setStyle(tab == Tab.RECENTS ? RadioButton.Style.TAB_ACTIVE : RadioButton.Style.TAB_IDLE);

        for (AbstractWidget w : songWidgets) w.visible = tab == Tab.SONGS;
        for (AbstractWidget w : queueWidgets) w.visible = tab == Tab.QUEUE;
        for (AbstractWidget w : linkWidgets) w.visible = tab == Tab.LINK;
        for (AbstractWidget w : recentWidgets) w.visible = tab == Tab.RECENTS;
        scrollUpButton.visible = tab != Tab.LINK;
        scrollDownButton.visible = tab != Tab.LINK;
        refreshScrollButtons();

        if (tab == Tab.SONGS) refreshSongRows();
        else if (tab == Tab.QUEUE) refreshQueueRows();
        else if (tab == Tab.RECENTS) refreshRecentRows();
        else {
            refreshLinkButtons();
            refreshSearchRows();
        }
    }

    public void updateLocalFiles(BlockPos updatedPos, List<String> files) {
        if (!pos.equals(updatedPos)) return;
        this.localFiles = List.copyOf(files);
        refreshSongRows();
        refreshHeaderAndControls();
        showFeedback(RadioText.tr(KEY + "library_updated", localFiles.size()), false);
    }

    public void applyState(StationStatePayload state) {
        this.frequency = state.frequency();
        this.powered = state.powered();
        this.nowPlaying = state.current();
        this.paused = state.paused();
        this.queue = List.copyOf(state.queue());
        this.energyPercent = state.energyPercent();
        this.antennaHeight = state.antennaHeight();
        this.hasTip = state.hasTip();
        this.range = state.range();
        this.listeners = state.listeners();
        this.loopMode = state.loopMode();
        this.hasHistory = state.hasHistory();
        this.remote = state.remote();
        this.link = state.link();
        this.remoteDistance = state.distance();
        this.shuffle = state.shuffle();
        this.positionSeconds = state.positionSeconds();
        this.durationSeconds = state.durationSeconds();
        this.lastError = state.lastError() == null ? "" : state.lastError();
        this.requests = state.requests() == null ? List.of() : List.copyOf(state.requests());
        {
            List<RecentEntry> parsed = new ArrayList<>();
            if (state.recent() != null) {
                for (String raw : state.recent()) {
                    int sep = raw.indexOf('\u0001');
                    parsed.add(sep > 0 ? new RecentEntry(raw.substring(0, sep), raw.substring(sep + 1))
                            : new RecentEntry(raw, raw));
                }
            }
            this.recents = List.copyOf(parsed);
        }

        if (dial != null) {
            dial.setValueExternal(state.frequency());
        }
        if (stationInput != null && !stationInput.isFocused() && stationName.equals(sentName)) {
            this.stationName = state.stationName();
            this.sentName = state.stationName();
            if (!stationInput.getValue().equals(state.stationName())) {
                stationInput.setValue(state.stationName());
            }
        }
        refreshHeaderAndControls();
        refreshQueueRows();
    }

    void chooseFile(String file) {
        mediaValue = file;
        if (mediaInput != null) mediaInput.setValue(file);
        refreshLinkButtons();
    }

    void setLocalFiles(List<String> files) {
        this.localFiles = List.copyOf(files);
        refreshSongRows();
        refreshHeaderAndControls();
    }

    private void refreshHeaderAndControls() {
        headerAccent = !remote ? RadioUi.ACCENT
                : (link == StationStatePayload.Link.DIMENSIONAL ? RadioUi.DIMENSIONAL : RadioUi.CYAN);
        if (dial != null) {
            dial.lit = powered;
            dial.accentColor = headerAccent;
        }
        if (powerButton != null) {
            powerButton.setMessage(RadioText.tr(KEY + (powered ? "power.turn_off" : "power.turn_on")));
            powerButton.setStyle(powered ? RadioButton.Style.DANGER : RadioButton.Style.PRIMARY);
        }
        if (tabSongsButton != null) {
            tabSongsButton.setMessage(RadioText.tr(KEY + "tab.songs", localFiles.size()));
        }
        if (tabQueueButton != null) {
            tabQueueButton.setMessage(RadioText.tr(KEY + "tab.queue", queue.size()));
        }
        if (tabRecentButton != null) {
            tabRecentButton.setMessage(RadioText.tr(KEY + "tab.recent", recents.size()));
        }

        boolean hasCurrent = !nowPlaying.isEmpty();
        if (prevButton != null) prevButton.active = hasHistory;
        if (rewindButton != null) rewindButton.active = hasCurrent;
        if (pauseResumeButton != null) {
            pauseResumeButton.active = hasCurrent;
            pauseResumeButton.setMessage(RadioText.tr(KEY + (paused ? "resume" : "pause")));
            pauseResumeButton.setStyle(paused ? RadioButton.Style.SUCCESS : RadioButton.Style.NORMAL);
        }
        if (forwardButton != null) forwardButton.active = hasCurrent;
        if (skipButton != null) skipButton.active = hasCurrent || !queue.isEmpty();
        if (stopButton != null) stopButton.active = hasCurrent || !queue.isEmpty();
        if (loopButton != null) {
            String loopKey = switch (loopMode) {
                case 1 -> KEY + "loop.queue";
                case 2 -> KEY + "loop.track";
                default -> KEY + "loop.off";
            };
            loopButton.setMessage(RadioText.tr(loopKey));
            loopButton.setStyle(loopMode == 0 ? RadioButton.Style.GHOST : RadioButton.Style.CYAN);
        }
        if (shuffleButton != null) {
            shuffleButton.setMessage(RadioText.tr(KEY + (shuffle ? "shuffle.on" : "shuffle.off")));
            shuffleButton.setStyle(shuffle ? RadioButton.Style.CYAN : RadioButton.Style.GHOST);
        }
    }

    private void refreshSongRows() {
        String needle = songQuery.trim().toLowerCase(Locale.ROOT);
        if (selectedFolder != null && !songFolders().contains(selectedFolder)) {
            selectedFolder = null;
        }
        filteredFiles = localFiles.stream()
                .filter(name -> needle.isEmpty() || name.toLowerCase(Locale.ROOT).contains(needle))
                .filter(name -> selectedFolder == null
                        || parentOfLocal(name).equalsIgnoreCase(selectedFolder))
                .toList();
        int maxOffset = Math.max(0, filteredFiles.size() - LIST_ROWS);
        songsOffset = Math.max(0, Math.min(songsOffset, maxOffset));

        if (enqueueAllButton != null) {
            enqueueAllButton.active = !filteredFiles.isEmpty();
        }
        if (folderButton != null) {
            String label = folderLabel();
            folderButton.setMessage(Component.literal(label));
            folderButton.tip(RadioText.tr(KEY + "folder.tooltip", label));
        }
        for (int i = 0; i < LIST_ROWS; i++) {
            int idx = songsOffset + i;
            boolean vis = activeTab == Tab.SONGS && idx < filteredFiles.size();
            if (songPlayButtons[i] != null) songPlayButtons[i].visible = vis;
            if (songNextButtons[i] != null) songNextButtons[i].visible = vis;
            if (songAddButtons[i] != null) songAddButtons[i].visible = vis;
        }
        refreshScrollButtons();
    }

    private static String parentOfLocal(String name) {
        int slash = name.lastIndexOf('/');
        return slash > 0 ? name.substring(0, slash) : "";
    }

    private List<String> songFolders() {
        return localFiles.stream()
                .map(RadioTransmitterScreen::parentOfLocal)
                .distinct()
                .sorted((a, b) -> a.isEmpty() ? -1 : b.isEmpty() ? 1 : a.compareToIgnoreCase(b))
                .toList();
    }

    private String folderLabel() {
        if (selectedFolder == null) return RadioText.str(KEY + "folder.all");
        return selectedFolder.isEmpty() ? RadioText.str(KEY + "folder.root") : selectedFolder;
    }

    private String enqueueAllFilter() {
        return selectedFolder == null ? songQuery : selectedFolder + "\u0001" + songQuery;
    }

    private void cycleFolder() {
        List<String> folders = songFolders();
        if (folders.isEmpty()) {
            selectedFolder = null;
            songsOffset = 0;
            refreshSongRows();
            return;
        }
        int idx = selectedFolder == null ? -1 : folders.indexOf(selectedFolder);
        idx++;
        selectedFolder = idx >= folders.size() ? null : folders.get(idx);
        songsOffset = 0;
        refreshSongRows();
        showFeedback(RadioText.tr(KEY + "folder.now", folderLabel()), false);
    }

    private void scrollActive(int delta) {
        if (activeTab == Tab.SONGS) {
            songsOffset += delta;
            refreshSongRows();
        } else if (activeTab == Tab.QUEUE) {
            queueOffset += delta;
            refreshQueueRows();
        } else if (activeTab == Tab.RECENTS) {
            recentOffset += delta;
            refreshRecentRows();
        } else if (activeTab == Tab.LINK) {
            searchOffset += delta;
            refreshSearchRows();
        }
    }

    private void refreshScrollButtons() {
        if (scrollUpButton == null || scrollDownButton == null) return;
        int offset;
        int total;
        switch (activeTab) {
            case QUEUE -> { offset = queueOffset; total = queue.size(); }
            case RECENTS -> { offset = recentOffset; total = recents.size(); }
            case LINK -> { offset = searchOffset; total = searchResults.size(); }
            default -> { offset = songsOffset; total = filteredFiles.size(); }
        }
        int visible = activeTab == Tab.LINK ? SEARCH_ROWS : LIST_ROWS;
        int maxOffset = Math.max(0, total - visible);
        scrollUpButton.active = offset > 0;
        scrollDownButton.active = offset < maxOffset;
    }

    private void refreshQueueRows() {
        int maxOffset = Math.max(0, queue.size() - LIST_ROWS);
        queueOffset = Math.max(0, Math.min(queueOffset, maxOffset));

        if (clearQueueButton != null) {
            clearQueueButton.active = !queue.isEmpty();
        }
        if (approveRequestButton != null) approveRequestButton.active = !requests.isEmpty();
        if (denyRequestButton != null) denyRequestButton.active = !requests.isEmpty();
        for (int i = 0; i < LIST_ROWS; i++) {
            int idx = queueOffset + i;
            boolean vis = activeTab == Tab.QUEUE && idx < queue.size();
            if (queuePlayButtons[i] != null) queuePlayButtons[i].visible = vis;
            if (queueUpButtons[i] != null) {
                queueUpButtons[i].visible = vis;
                queueUpButtons[i].active = vis && idx > 0;
            }
            if (queueDownButtons[i] != null) {
                queueDownButtons[i].visible = vis;
                queueDownButtons[i].active = vis && idx + 1 < queue.size();
            }
            if (queueRemoveButtons[i] != null) queueRemoveButtons[i].visible = vis;
        }
        refreshScrollButtons();
    }

    private void refreshRecentRows() {
        int maxOffset = Math.max(0, recents.size() - LIST_ROWS);
        recentOffset = Math.max(0, Math.min(recentOffset, maxOffset));
        for (int i = 0; i < LIST_ROWS; i++) {
            boolean vis = activeTab == Tab.RECENTS && recentOffset + i < recents.size();
            if (recentPlayButtons[i] != null) recentPlayButtons[i].visible = vis;
            if (recentNextButtons[i] != null) recentNextButtons[i].visible = vis;
            if (recentAddButtons[i] != null) recentAddButtons[i].visible = vis;
        }
        refreshScrollButtons();
    }

    private void playRecentSlot(int slot) {
        int idx = recentOffset + slot;
        if (idx < 0 || idx >= recents.size()) return;
        RecentEntry entry = recents.get(idx);
        nowPlaying = entry.label();
        paused = false;
        if ("local".equals(AudioStreamManager.sourceOf(entry.target()))) {
            send(RadioActionPayload.Action.PLAY_LOCAL, entry.target());
        } else {
            send(RadioActionPayload.Action.STREAM_YOUTUBE, entry.target());
        }
    }

    private void nextRecentSlot(int slot) {
        int idx = recentOffset + slot;
        if (idx < 0 || idx >= recents.size()) return;
        send(RadioActionPayload.Action.PLAY_NEXT_MEDIA, recents.get(idx).target());
    }

    private void enqueueRecentSlot(int slot) {
        int idx = recentOffset + slot;
        if (idx < 0 || idx >= recents.size()) return;
        send(RadioActionPayload.Action.ENQUEUE_MEDIA, recents.get(idx).target());
    }

    private void refreshLinkButtons() {
        String value = mediaValue.trim();
        boolean ready = !value.isEmpty() && (looksLikeLocalFile(value) || youtubeEnabled());
        if (playLinkButton != null) playLinkButton.active = ready;
        if (enqueueLinkButton != null) enqueueLinkButton.active = ready;
        if (searchLinkButton != null) {
            searchLinkButton.active = youtubeEnabled() && !value.isEmpty() && !isUrl(value);
        }
    }

    private static boolean looksLikeLocalFile(String value) {
        String lower = value.toLowerCase(Locale.ROOT);
        return lower.endsWith(".mp3") || lower.endsWith(".wav") || lower.endsWith(".ogg")
                || lower.endsWith(".m4a") || lower.endsWith(".flac") || lower.endsWith(".opus")
                || lower.endsWith(".webm") || lower.endsWith(".aac");
    }

    private void playSongSlot(int slot) {
        int idx = songsOffset + slot;
        if (idx < 0 || idx >= filteredFiles.size()) return;
        String file = filteredFiles.get(idx);
        nowPlaying = file;
        paused = false;
        send(RadioActionPayload.Action.PLAY_LOCAL, file);
    }

    private void enqueueSongSlot(int slot) {
        int idx = songsOffset + slot;
        if (idx < 0 || idx >= filteredFiles.size()) return;
        send(RadioActionPayload.Action.ENQUEUE_MEDIA, filteredFiles.get(idx));
    }

    private static boolean isUrl(String value) {
        return value.matches("(?i)^(https?://|www\\.|youtu\\.be/|music\\.youtube\\.com/|youtube\\.com/).*");
    }

    private void playMediaInput() {
        String value = mediaValue.trim();
        if (value.isEmpty()) return;
        boolean url = isUrl(value);
        boolean local = !url && looksLikeLocalFile(value);
        if (!local && !youtubeEnabled()) {
            showFeedback(RadioText.tr(KEY + "youtube.disabled"), true);
            return;
        }
        nowPlaying = local ? value : RadioText.str(KEY + "yt.loading");
        paused = false;
        if (local) {
            send(RadioActionPayload.Action.PLAY_LOCAL, value);
        } else if (url) {
            send(RadioActionPayload.Action.STREAM_YOUTUBE, value);
        } else {
            // Texto libre: buscar en YouTube y reproducir el primer resultado.
            send(RadioActionPayload.Action.SEARCH_YOUTUBE, value);
        }
    }

    private void enqueueMediaInput() {
        String value = mediaValue.trim();
        if (value.isEmpty()) return;
        if (isUrl(value) && !youtubeEnabled()) {
            showFeedback(RadioText.tr(KEY + "youtube.disabled"), true);
            return;
        }
        send(RadioActionPayload.Action.ENQUEUE_MEDIA, value);
    }

    private void searchMediaInput() {
        String value = mediaValue.trim();
        if (value.isEmpty()) return;
        if (!youtubeEnabled()) {
            showFeedback(RadioText.tr(KEY + "youtube.disabled"), true);
            return;
        }
        send(RadioActionPayload.Action.SEARCH_VIDEOS, value);
    }

    public boolean belongsTo(BlockPos otherPos) {
        return pos.equals(otherPos);
    }

    /** Resultados de búsqueda web recibidos del servidor: se listan para elegir. */
    public void showSearchResults(StationSearchPayload payload) {
        if (!belongsTo(payload.pos())) return;
        this.searchQuery = payload.query() == null ? "" : payload.query();
        this.searchResults = List.copyOf(payload.results());
        this.searchOffset = 0;
        for (StationSearchPayload.SearchEntry e : searchResults) {
            String vid = YoutubeThumbCache.videoIdOf(e.url());
            if (vid != null) YoutubeThumbCache.get(vid);
        }
        refreshSearchRows();
        showFeedback(RadioText.str(KEY + "search.results_found", searchResults.size()), false);
    }

    private void refreshSearchRows() {
        int maxOffset = Math.max(0, searchResults.size() - SEARCH_ROWS);
        searchOffset = Math.max(0, Math.min(searchOffset, maxOffset));
        for (int i = 0; i < SEARCH_ROWS; i++) {
            int idx = searchOffset + i;
            boolean vis = activeTab == Tab.LINK && idx < searchResults.size();
            if (searchPlayButtons[i] != null) {
                searchPlayButtons[i].visible = vis;
                if (vis) {
                    var found = searchResults.get(idx);
                    String up = found.uploader() == null ? "" : found.uploader().trim();
                    String tipText = (found.title() == null || found.title().isBlank() ? found.url() : found.title())
                            + (up.isEmpty() ? "" : " \u00b7 " + up);
                    searchPlayButtons[i].tip(Component.literal(tipText));
                }
            }
            if (searchNextButtons[i] != null) searchNextButtons[i].visible = vis;
            if (searchAddButtons[i] != null) searchAddButtons[i].visible = vis;
        }
    }

    private void playSearchSlot(int slot) {
        int idx = searchOffset + slot;
        if (idx < 0 || idx >= searchResults.size()) return;
        nowPlaying = RadioText.str(KEY + "yt.loading");
        paused = false;
        send(RadioActionPayload.Action.STREAM_YOUTUBE, searchResults.get(idx).url());
    }

    private void nextSearchSlot(int slot) {
        int idx = searchOffset + slot;
        if (idx < 0 || idx >= searchResults.size()) return;
        send(RadioActionPayload.Action.PLAY_NEXT_MEDIA, searchResults.get(idx).url());
    }

    private void enqueueSearchSlot(int slot) {
        int idx = searchOffset + slot;
        if (idx < 0 || idx >= searchResults.size()) return;
        send(RadioActionPayload.Action.ENQUEUE_MEDIA, searchResults.get(idx).url());
    }

    private void enqueueNextSongSlot(int slot) {
        int idx = songsOffset + slot;
        if (idx < 0 || idx >= filteredFiles.size()) return;
        send(RadioActionPayload.Action.PLAY_NEXT_MEDIA, filteredFiles.get(idx));
    }

    private void send(RadioActionPayload.Action action, String text) {
        PacketDistributor.sendToServer(new RadioActionPayload(action, pos, frequency, powered, 100, text));
    }

    private void sendIndex(RadioActionPayload.Action action, int index) {
        PacketDistributor.sendToServer(new RadioActionPayload(action, pos, frequency, powered, index, ""));
    }

    private void sendTransmitterUpdate() {
        sentName = stationName;
        send(RadioActionPayload.Action.UPDATE_TRANSMITTER, stationName);
    }

    @Override
    public void onClose() {
        notifyServerScreenClosed();
        super.onClose();
    }

    /** Guarda el nombre aunque se cierre con Esc. */
    @Override
    public void removed() {
        if (!stationName.equals(sentName) && minecraft != null && minecraft.getConnection() != null) {
            sendTransmitterUpdate();
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        boolean enter = keyCode == InputConstants.KEY_RETURN || keyCode == InputConstants.KEY_NUMPADENTER;
        if (enter && activeTab == Tab.SONGS && getFocused() == songSearchInput && !filteredFiles.isEmpty()) {
            playSongSlot(0);
            return true;
        }
        if (enter && activeTab == Tab.LINK && getFocused() == mediaInput) {
            playMediaInput();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY != 0 && mouseY >= top + 172 && mouseY <= top + 276) {
            int delta = -(int) Math.signum(scrollY);
            if (activeTab == Tab.SONGS) {
                songsOffset += delta;
                refreshSongRows();
                return true;
            } else if (activeTab == Tab.QUEUE) {
                queueOffset += delta;
                refreshQueueRows();
                return true;
            } else if (activeTab == Tab.RECENTS) {
                recentOffset += delta;
                refreshRecentRows();
                return true;
            } else if (activeTab == Tab.LINK && !searchResults.isEmpty()) {
                searchOffset += delta;
                refreshSearchRows();
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    /** Clic en la tarjeta de reproduccion actual: copia la pista al portapapeles (paridad con el receptor). */
    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && mouseX >= left + 32 && mouseX <= left + 198
                && mouseY >= top + 28 && mouseY <= top + 76) {
            long nowMs = System.currentTimeMillis();
            if (nowMs - lastDialClickMs < 300) {
                lastDialClickMs = 0;
                String freqText = String.format(java.util.Locale.ROOT, "%.1f MHz", frequency);
                getMinecraft().keyboardHandler.setClipboard(freqText);
                showFeedback(RadioText.tr(KEY + "freq_copied", freqText), false);
                return true;
            }
            lastDialClickMs = nowMs;
        }
        if (button == 0 && nowPlaying != null && !nowPlaying.isBlank()
                && mouseX >= left + 40 && mouseX <= left + 362
                && mouseY >= top + 91 && mouseY <= top + 104) {
            RadioUi.TrackTag tag = RadioUi.parseTrackLabel(nowPlaying);
            getMinecraft().keyboardHandler.setClipboard(tag.title());
            showFeedback(RadioText.tr(KEY + "copied"), false);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    protected void content(GuiGraphics g, int mouseX, int mouseY) {
        // Cabecera
        int statusX = left + 292;
        if (remote) {
            String remoteTag = link == StationStatePayload.Link.DIMENSIONAL
                    ? RadioText.str(KEY + "remote.quantum")
                    : (remoteDistance > 0 ? RadioText.str(KEY + "remote.remote_distance", remoteDistance)
                    : RadioText.str(KEY + "remote.remote"));
            int badgeColor = link == StationStatePayload.Link.DIMENSIONAL ? 0xFF391F54 : 0xFF19364A;
            int fgColor = link == StationStatePayload.Link.DIMENSIONAL ? RadioUi.DIMENSIONAL : RadioUi.CYAN;
            int badgeX = Math.max(left + 10 + font.width(getTitle().getString()) + 6,
                    statusX - font.width(remoteTag) - 72);
            int badgeAvail = statusX - 56 - badgeX - 8;
            if (badgeAvail >= 40) {
                remoteTag = RadioUi.trim(font, remoteTag, badgeAvail);
                RadioUi.badge(g, font, badgeX, top + 6, remoteTag, badgeColor, fgColor);
            }
        }
        RadioUi.textRight(g, font, RadioText.str(KEY + (powered ? "on_air" : "off_air")), statusX, top + 8,
                powered ? RadioUi.GOOD : RadioUi.MUTED);

        // Tarjeta de telemetría superior derecha
        RadioUi.card(g, left + 224, top + 28, 138, 58, RadioUi.LINE);
        String antText = RadioText.str(KEY + "antenna", antennaHeight, hasTip ? "+P" : "");
        RadioUi.text(g, font, antText, left + 229, top + 51, RadioUi.MUTED);
        RadioUi.textRight(g, font, (int) range + " m", left + 357, top + 51, RadioUi.CYAN);
        RadioUi.text(g, font, RadioText.str(KEY + "listeners", listeners), left + 229, top + 63, RadioUi.MUTED);
        int energyColor = energyPercent > 50 ? RadioUi.GOOD : energyPercent > 15 ? RadioUi.ACCENT : RadioUi.DANGER;
        RadioUi.progressBar(g, left + 229, top + 74, 95, 8, energyPercent / 100.0, energyColor);
        RadioUi.textRight(g, font, energyPercent + "%", left + 357, top + 74, energyColor);

        // Tarjeta de reproducción actual
        RadioUi.card(g, left + 10, top + 90, 352, 34,
                nowPlaying.isEmpty() ? RadioUi.LINE : (paused ? RadioUi.ACCENT : RadioUi.GOOD));
        RadioUi.equalizer(g, left + 16, top + 106, !nowPlaying.isEmpty(), paused,
                paused ? RadioUi.ACCENT : RadioUi.GOOD);
        if (nowPlaying.isEmpty()) {
            RadioUi.text(g, font, RadioText.str(KEY + "no_playback"), left + 40, top + 95, RadioUi.MUTED);
        } else {
            RadioUi.TrackTag tag = RadioUi.parseTrackLabel(nowPlaying);
            int badgeW = RadioUi.badge(g, font, left + 40, top + 93, tag.tag(), tag.bgColor(), tag.fgColor());
            int titleX = left + 44 + badgeW;
            int maxTitleW = left + 280 - titleX;
            if (paused) {
                int pauseW = RadioUi.badge(g, font, left + 228, top + 93, RadioText.str(KEY + "pause_badge"), 0xFF473318, RadioUi.ACCENT);
                maxTitleW = Math.min(maxTitleW, left + 224 - titleX);
                if (pauseW < 0) maxTitleW = 0;
            }
            RadioUi.text(g, font, RadioUi.trim(font, tag.title(), maxTitleW), titleX, top + 95, RadioUi.TEXT);
        }

        // Progreso de la pista actual o último error de reproducción (visible en la consola).
        if (!lastError.isEmpty()) {
            RadioUi.text(g, font, RadioUi.trim(font, lastError, 160), left + 40, top + 112, RadioUi.DANGER);
        } else if (!nowPlaying.isEmpty() && durationSeconds >= 0) {
            String progress = CassetteTapeItem.formatDuration(positionSeconds) + " / "
                    + CassetteTapeItem.formatDuration(durationSeconds);
            RadioUi.text(g, font, progress, left + 40, top + 112, RadioUi.MUTED);
        } else if (!nowPlaying.isEmpty() && positionSeconds > 0) {
            RadioUi.text(g, font, CassetteTapeItem.formatDuration(positionSeconds), left + 40, top + 112, RadioUi.MUTED);
        }

        // Contenedor de la pestaña activa
        RadioUi.box(g, left + 10, top + 172, 352, 104);
        if (activeTab == Tab.SONGS) {
            if (filteredFiles.isEmpty()) {
                RadioUi.textCentered(g, font,
                        RadioText.str(localFiles.isEmpty() ? KEY + "empty.no_songs" : KEY + "empty.no_matches"),
                        left + 186, top + 226, RadioUi.TEXT);
                RadioUi.textCentered(g, font,
                        RadioText.str(localFiles.isEmpty() ? KEY + "empty.no_songs_hint" : KEY + "empty.try_search"),
                        left + 186, top + 242, RadioUi.MUTED);
            }
            RadioUi.scrollbar(g, left + 352, top + 216, 42, songsOffset, LIST_ROWS, filteredFiles.size());
        } else if (activeTab == Tab.QUEUE) {
            String summary = queue.isEmpty()
                    ? RadioText.str(KEY + "queue.empty")
                    : RadioText.str(KEY + "queue.summary", queue.size());
            if (!queue.isEmpty()) {
                summary += " \u00b7 " + RadioText.str(KEY + "queue.next",
                        RadioUi.trim(font, RadioUi.parseTrackLabel(queue.get(0)).title(), 60));
            }
            RadioUi.text(g, font, RadioUi.trim(font, summary, 158), left + 15, top + 180, RadioUi.MUTED);
            if (!requests.isEmpty()) {
                String reqText = requests.size() > 1
                        ? RadioText.str(KEY + "queue.request", requests.get(0)) + " (+" + (requests.size() - 1) + ")"
                        : RadioText.str(KEY + "queue.request", requests.get(0));
                RadioUi.text(g, font, RadioUi.trim(font, reqText, 158), left + 15, top + 190, RadioUi.ACCENT);
            }
            if (queue.isEmpty()) {
                RadioUi.textCentered(g, font, RadioText.str(KEY + "queue.empty_title"), left + 186, top + 226, RadioUi.TEXT);
                RadioUi.textCentered(g, font, RadioText.str(KEY + "queue.empty_hint"),
                        left + 186, top + 242, RadioUi.MUTED);
            }
            RadioUi.scrollbar(g, left + 352, top + 216, 42, queueOffset, LIST_ROWS, queue.size());
        } else if (activeTab == Tab.RECENTS) {
            if (recents.isEmpty()) {
                RadioUi.textCentered(g, font, RadioText.str(KEY + "recent.empty_title"), left + 186, top + 226, RadioUi.TEXT);
                RadioUi.textCentered(g, font, RadioText.str(KEY + "recent.empty_hint"), left + 186, top + 242, RadioUi.MUTED);
            }
            RadioUi.scrollbar(g, left + 352, top + 216, 42, recentOffset, LIST_ROWS, recents.size());
        } else {
            if (searchResults.isEmpty()) {
                RadioUi.card(g, left + 16, top + 222, 340, 18, RadioUi.LINE);
                RadioUi.text(g, font, RadioText.str(KEY + (youtubeEnabled() ? "link.info" : "link.youtube_disabled")),
                        left + 22, top + 227, RadioUi.MUTED);
            } else {
                RadioUi.text(g, font, RadioUi.trim(font,
                                RadioText.str(KEY + "search.results", searchQuery), 310),
                        left + 16, top + 220, RadioUi.MUTED);
                RadioUi.scrollbar(g, left + 356, top + 226, SEARCH_ROWS * 16 - 2, searchOffset, SEARCH_ROWS, searchResults.size());
            }
        }

        feedbackLine(g, left + 10, top + 281, 290,
                RadioText.str(KEY + (remote ? "hint.remote" : "hint.local")));
    }

    private final class SongPlayButton extends RadioButton {
        private final int slot;

        SongPlayButton(int slot, int x, int y, int w, int h) {
            super(x, y, w, h, "", Style.GHOST, b -> playSongSlot(slot));
            this.slot = slot;
            tip(RadioText.tr(KEY + "song.tooltip"));
        }

        @Override
        protected void drawContent(GuiGraphics g, Font font, int color) {
            int idx = songsOffset + slot;
            if (idx >= filteredFiles.size()) return;
            String file = filteredFiles.get(idx);
            String ext = file.contains(".")
                    ? file.substring(file.lastIndexOf('.') + 1).toUpperCase(Locale.ROOT)
                    : "AUDIO";
            RadioUi.TrackTag tag = RadioUi.parseTrackLabel(ext + ": " + file);
            boolean activeTrack = nowPlaying.endsWith(": " + file) || nowPlaying.equals(file);

            int badgeW = RadioUi.badge(g, font, getX() + 4, getY() + 2, tag.tag(), tag.bgColor(), tag.fgColor());
            int textColor = activeTrack ? RadioUi.GOOD : color;
            String prefix = activeTrack ? "♪ " : "";
            RadioUi.text(g, font, RadioUi.trim(font, prefix + tag.title(), width - badgeW - 36),
                    getX() + 8 + badgeW, getY() + 4, textColor);
            RadioUi.textRight(g, font, "▶", getX() + width - 6, getY() + 4,
                    isHoveredOrFocused() ? RadioUi.ACCENT : RadioUi.MUTED);
        }
    }

    private final class QueuePlayButton extends RadioButton {
        private final int slot;

        QueuePlayButton(int slot, int x, int y, int w, int h) {
            super(x, y, w, h, "", Style.GHOST,
                    b -> sendIndex(RadioActionPayload.Action.PLAY_QUEUE_INDEX, queueOffset + slot));
            this.slot = slot;
            tip(RadioText.tr(KEY + "queue_play.tooltip"));
        }

        @Override
        protected void drawContent(GuiGraphics g, Font font, int color) {
            int idx = queueOffset + slot;
            if (idx >= queue.size()) return;
            String num = String.format(Locale.ROOT, "%02d", idx + 1);
            RadioUi.text(g, font, num, getX() + 5, getY() + 4, RadioUi.MUTED);

            RadioUi.TrackTag tag = RadioUi.parseTrackLabel(queue.get(idx));
            int badgeW = RadioUi.badge(g, font, getX() + 22, getY() + 2, tag.tag(), tag.bgColor(), tag.fgColor());
            RadioUi.text(g, font, RadioUi.trim(font, tag.title(), width - badgeW - 44),
                    getX() + 26 + badgeW, getY() + 4, color);
            RadioUi.textRight(g, font, "▶", getX() + width - 6, getY() + 4,
                    isHoveredOrFocused() ? RadioUi.GOOD : RadioUi.MUTED);
        }
    }

    private final class RecentPlayButton extends RadioButton {
        private final int slot;

        RecentPlayButton(int slot, int x, int y, int w, int h) {
            super(x, y, w, h, "", Style.GHOST, b -> playRecentSlot(slot));
            this.slot = slot;
            tip(RadioText.tr(KEY + "song.tooltip"));
        }

        @Override
        protected void drawContent(GuiGraphics g, Font font, int color) {
            int idx = recentOffset + slot;
            if (idx >= recents.size()) return;
            RecentEntry entry = recents.get(idx);
            RadioUi.TrackTag tag = RadioUi.parseTrackLabel(entry.label());
            int badgeW = RadioUi.badge(g, font, getX() + 4, getY() + 2, tag.tag(), tag.bgColor(), tag.fgColor());
            RadioUi.text(g, font, RadioUi.trim(font, tag.title(), width - badgeW - 36),
                    getX() + 8 + badgeW, getY() + 4, color);
            RadioUi.textRight(g, font, "▶", getX() + width - 6, getY() + 4,
                    isHoveredOrFocused() ? RadioUi.ACCENT : RadioUi.MUTED);
        }
    }

    private final class SearchPlayButton extends RadioButton {
        private final int slot;

        SearchPlayButton(int slot, int x, int y, int w, int h) {
            super(x, y, w, h, "", Style.GHOST, b -> playSearchSlot(slot));
            this.slot = slot;
            tip(RadioText.tr(KEY + "search_result.tooltip"));
        }

        @Override
        protected void drawContent(GuiGraphics g, Font font, int color) {
            int idx = searchOffset + slot;
            if (idx >= searchResults.size()) return;
            StationSearchPayload.SearchEntry entry = searchResults.get(idx);
            String duration = entry.durationSeconds() >= 0
                    ? CassetteTapeItem.formatDuration(entry.durationSeconds()) : "";
            String videoId = YoutubeThumbCache.videoIdOf(entry.url());
            net.minecraft.resources.ResourceLocation thumb = videoId == null ? null : YoutubeThumbCache.get(videoId);
            if (thumb != null) {
                g.blit(thumb, getX() + 1, getY() + 1, 25, 14, 0.0f, 0.0f, 320, 180, 320, 180);
            } else {
                g.fill(getX() + 1, getY() + 1, getX() + 26, getY() + 15, RadioUi.SURFACE_ALT);
                g.renderOutline(getX() + 1, getY() + 1, 25, 14, RadioUi.LINE);
            }
            int reserved = duration.isEmpty() ? 18 : font.width(duration) + 24;
            String title = entry.title() == null || entry.title().isBlank() ? entry.url() : entry.title();
            String uploader = entry.uploader() == null ? "" : entry.uploader().trim();
            int titleAvail = Math.max(20, width - 29 - reserved);
            int uploaderSpace = uploader.isEmpty() ? 0 : Math.min(90, font.width(uploader) + 12);
            String drawnTitle = RadioUi.trim(font, title, Math.max(20, titleAvail - uploaderSpace));
            RadioUi.text(g, font, drawnTitle, getX() + 29, getY() + 4, color);
            if (!uploader.isEmpty()) {
                int upX = getX() + 29 + font.width(drawnTitle) + 4;
                int upMax = getX() + 29 + titleAvail - upX;
                if (upMax >= 12) {
                    RadioUi.text(g, font, RadioUi.trim(font, "· " + uploader, upMax), upX, getY() + 4, RadioUi.MUTED);
                }
            }
            if (!duration.isEmpty()) {
                RadioUi.textRight(g, font, duration, getX() + width - 4, getY() + 4, RadioUi.MUTED);
            }
        }
    }
}
