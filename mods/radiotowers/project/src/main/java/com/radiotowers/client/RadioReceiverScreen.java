package com.radiotowers.client;

import com.radiotowers.network.OpenRadioScreenPayload;
import com.radiotowers.network.RadioActionPayload;
import com.radiotowers.network.StationStatePayload;
import com.radiotowers.util.RadioText;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;

/**
 * Pantalla unificada para Radio Receptor, Radio Portátil y Sintetizador Multidimensional.
 * Recibe actualizaciones en vivo del servidor para mostrar señal, pista y cola al instante.
 */
public class RadioReceiverScreen extends RadioScreenBase {
    private static final String KEY = "screen.radiotowers.receiver.";
    private final OpenRadioScreenPayload.Mode mode;
    private final BlockPos pos;
    private double frequency;
    private boolean powered;
    private int volume;
    private double signalQuality;
    private int distanceMeters;
    private int listeners;
    private StationStatePayload.Link link;
    private String stationName;
    private String streamLabel;
    private boolean paused;
    private List<String> queue = List.of();

    private FrequencyDial dial;
    private RadioButton powerButton;
    private EditBox aliasInput;
    private RadioButton sleepButton;
    private int sleepMinutes;
    private long lastDialClickMs;

    public RadioReceiverScreen(OpenRadioScreenPayload data) {
        super(titleFor(data.mode()), 292, 240);
        this.mode = data.mode();
        this.pos = data.pos();
        this.frequency = data.frequency();
        this.powered = data.powered();
        this.volume = data.volume();
        this.signalQuality = data.signalQuality();
        this.distanceMeters = data.distanceMeters();
        this.link = resolveInitialLink(data);
        this.stationName = data.stationName();
        this.streamLabel = data.streamLabel();
        this.headerAccent = mode == OpenRadioScreenPayload.Mode.DIMENSIONAL ? RadioUi.DIMENSIONAL : RadioUi.ACCENT;
    }

    private static Component titleFor(OpenRadioScreenPayload.Mode mode) {
        return switch (mode) {
            case DIMENSIONAL -> RadioText.tr(KEY + "title.dimensional");
            case PORTABLE -> RadioText.tr(KEY + "title.portable");
            default -> RadioText.tr(KEY + "title.receiver");
        };
    }

    private static StationStatePayload.Link resolveInitialLink(OpenRadioScreenPayload data) {
        if (data.signalQuality() <= 0.0) return StationStatePayload.Link.NONE;
        if (data.mode() == OpenRadioScreenPayload.Mode.DIMENSIONAL && data.distanceMeters() < 0) {
            return StationStatePayload.Link.DIMENSIONAL;
        }
        return data.viaRepeater() ? StationStatePayload.Link.REPEATER : StationStatePayload.Link.TOWER;
    }

    @Override
    protected void init() {
        super.init();

        addRenderableWidget(new RadioButton(left + panelW - 58, top + 4, 48, 16, RadioText.tr(KEY + "radar"), RadioButton.Style.CYAN,
                b -> send(RadioActionPayload.Action.OPEN_DIRECTORY)))
                .tip(RadioText.tr(KEY + "radar.tooltip"));

        addRenderableWidget(new RadioButton(left + 10, top + 28, 22, 48, "<", RadioButton.Style.NORMAL,
                b -> dial.step(-0.1)).tip("-0.1 MHz"));
        dial = addRenderableWidget(new FrequencyDial(left + 34, top + 28, 224, 48, frequency, value -> {
            frequency = value;
            sendUpdate();
        }));
        addRenderableWidget(new RadioButton(left + 260, top + 28, 22, 48, ">", RadioButton.Style.NORMAL,
                b -> dial.step(0.1)).tip("+0.1 MHz"));

        addRenderableWidget(new VolumeSlider(left + 10, top + 170, 272, 18, volume, value -> {
            volume = value;
            RadioClientKeybinds.noteVolume(value);
            sendUpdate();
        }));

        powerButton = addRenderableWidget(new RadioButton(left + 10, top + 192, 272, 18, "", RadioButton.Style.NORMAL, b -> {
            powered = !powered;
            refreshPower();
            sendUpdate();
        }));
        refreshPower();

        aliasInput = addRenderableWidget(new EditBox(font, left + 10, top + 214, 150, 18,
                RadioText.tr(KEY + "alias_hint")));
        aliasInput.setHint(RadioText.tr(KEY + "alias_hint"));
        String existingAlias = ClientStationAliases.get(frequency);
        aliasInput.setValue(existingAlias == null ? "" : existingAlias);
        aliasInput.setMaxLength(32);
        this.sleepMinutes = RadioClientKeybinds.sleepTimerMinutes();
        sleepButton = addRenderableWidget(new RadioButton(left + 166, top + 214, 116, 18, sleepLabel(), RadioButton.Style.NORMAL, b -> {
            int[] steps = {0, 15, 30, 60};
            int next = steps[0];
            for (int i = 0; i < steps.length; i++) {
                if (steps[i] == sleepMinutes) {
                    next = steps[(i + 1) % steps.length];
                    break;
                }
            }
            sleepMinutes = next;
            RadioClientKeybinds.setSleepTimer(sleepMinutes);
            sleepButton.setMessage(sleepLabel());
        }));
    }

    private Component sleepLabel() {
        return RadioText.tr(KEY + "sleep", sleepMinutes <= 0
                ? RadioText.str(KEY + "sleep_off")
                : sleepMinutes + " min");
    }

    @Override
    public void removed() {
        if (aliasInput != null) {
            ClientStationAliases.set(frequency, aliasInput.getValue());
        }
        super.removed();
    }

    public void applyState(StationStatePayload state) {
        this.frequency = state.frequency();
        this.powered = state.powered();
        String alias = ClientStationAliases.get(state.frequency());
        this.stationName = alias != null && !alias.isBlank() ? alias : state.stationName();
        this.listeners = state.listeners();
        this.streamLabel = state.current();
        this.paused = state.paused();
        this.queue = List.copyOf(state.queue());
        this.signalQuality = state.signal();
        this.distanceMeters = state.distance();
        this.link = state.link();

        if (dial != null) {
            dial.setValueExternal(state.frequency());
        }
        refreshPower();
    }

    private void refreshPower() {
        boolean quantum = mode == OpenRadioScreenPayload.Mode.DIMENSIONAL
                || link == StationStatePayload.Link.DIMENSIONAL;
        headerAccent = quantum ? RadioUi.DIMENSIONAL : RadioUi.ACCENT;
        if (dial != null) {
            dial.lit = powered;
            dial.accentColor = headerAccent;
        }
        if (powerButton != null) {
            String key = mode == OpenRadioScreenPayload.Mode.DIMENSIONAL
                    ? (powered ? KEY + "power.dim_off" : KEY + "power.dim_on")
                    : (powered ? KEY + "power.radio_off" : KEY + "power.radio_on");
            powerButton.setMessage(RadioText.tr(key));
            powerButton.setStyle(powered
                    ? RadioButton.Style.NORMAL
                    : (quantum ? RadioButton.Style.DIMENSIONAL : RadioButton.Style.PRIMARY));
        }
    }

    private void sendUpdate() {
        send(mode == OpenRadioScreenPayload.Mode.RECEIVER
                ? RadioActionPayload.Action.UPDATE_RECEIVER
                : RadioActionPayload.Action.UPDATE_PORTABLE);
    }

    private void send(RadioActionPayload.Action action) {
        PacketDistributor.sendToServer(new RadioActionPayload(action, pos, frequency, powered, volume, ""));
    }

    /** Clic en la zona de la pista actual: copia el titulo al portapapeles. */
    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && mouseX >= left + 34 && mouseX <= left + 258
                && mouseY >= top + 28 && mouseY <= top + 76) {
            long nowMs = System.currentTimeMillis();
            if (nowMs - lastDialClickMs < 300) {
                lastDialClickMs = 0;
                String freqText = String.format(java.util.Locale.ROOT, "%.1f MHz", frequency);
                Minecraft.getInstance().keyboardHandler.setClipboard(freqText);
                showFeedback(RadioText.tr(KEY + "freq_copied", freqText), false);
                return true;
            }
            lastDialClickMs = nowMs;
        }
        if (button == 0 && powered && streamLabel != null && !streamLabel.isBlank()
                && mouseX >= left + 40 && mouseX <= left + 276
                && mouseY >= top + 121 && mouseY <= top + 137) {
            RadioUi.TrackTag tag = RadioUi.parseTrackLabel(streamLabel);
            Minecraft.getInstance().keyboardHandler.setClipboard(tag.title());
            showFeedback(RadioText.tr(KEY + "copied"), false);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public void onClose() {
        notifyServerScreenClosed();
        super.onClose();
    }

    @Override
    protected void content(GuiGraphics g, int mouseX, int mouseY) {
        boolean quantum = mode == OpenRadioScreenPayload.Mode.DIMENSIONAL
                || link == StationStatePayload.Link.DIMENSIONAL;
        int bars = powered && link != StationStatePayload.Link.NONE
                ? Math.max(1, (int) Math.round(signalQuality * 5.0))
                : 0;

        int cardBorder = !powered || bars == 0
                ? RadioUi.LINE
                : (quantum ? RadioUi.DIMENSIONAL : RadioUi.GOOD);
        RadioUi.card(g, left + 10, top + 82, 272, 74, cardBorder);

        String name;
        String detail;
        String badgeText = "";
        int badgeBg = RadioUi.SURFACE;
        int badgeFg = RadioUi.MUTED;

        if (!powered) {
            name = RadioText.str(mode == OpenRadioScreenPayload.Mode.DIMENSIONAL ? KEY + "standby.dim" : KEY + "standby.radio");
            detail = RadioText.str(KEY + "detail.press_button");
        } else if (bars == 0) {
            name = RadioText.str(KEY + "no_signal");
            detail = RadioText.str(mode == OpenRadioScreenPayload.Mode.DIMENSIONAL
                    ? KEY + "detail.no_towers_dim"
                    : KEY + "detail.no_towers_radio");
        } else {
            name = stationName;
            if (link == StationStatePayload.Link.DIMENSIONAL) {
                badgeText = RadioText.str(KEY + "badge.quantum");
                badgeBg = 0xFF391F54;
                badgeFg = RadioUi.DIMENSIONAL;
                detail = distanceMeters < 0
                        ? RadioText.str(KEY + "detail.dim_link")
                        : RadioText.str(KEY + "detail.quantum_distance", distanceMeters);
            } else if (link == StationStatePayload.Link.REPEATER) {
                badgeText = RadioText.str(KEY + "badge.repeater");
                badgeBg = 0xFF19364A;
                badgeFg = RadioUi.CYAN;
                detail = RadioText.str(KEY + "detail.repeater_distance", distanceMeters);
            } else {
                badgeText = RadioText.str(KEY + "badge.tower");
                badgeBg = 0xFF1D402E;
                badgeFg = RadioUi.GOOD;
                detail = RadioText.str(KEY + "detail.tower_distance", distanceMeters);
            }
        }
        if (powered && bars > 0 && listeners > 0) {
            detail += " \u00b7 " + RadioText.str(KEY + "listeners", listeners);
        }

        int nameMaxW = 228;
        if (!badgeText.isEmpty()) {
            int bw = RadioUi.badge(g, font, left + 16, top + 88, badgeText, badgeBg, badgeFg);
            RadioUi.text(g, font, RadioUi.trim(font, name, nameMaxW - bw - 4), left + 20 + bw, top + 90, RadioUi.TEXT);
        } else {
            RadioUi.text(g, font, RadioUi.trim(font, name, nameMaxW), left + 16, top + 90, RadioUi.TEXT);
        }
        RadioUi.text(g, font, RadioUi.trim(font, detail, 224), left + 16, top + 104, RadioUi.MUTED);

        if (quantum && bars > 0) {
            RadioUi.signalBars(g, left + 252, top + 99, bars, RadioUi.DIMENSIONAL);
        } else {
            RadioUi.signalBars(g, left + 252, top + 99, bars);
        }

        // Divisor de reproducción
        g.fill(left + 16, top + 117, left + 276, top + 118, RadioUi.LINE);
        boolean hasAudio = powered && bars > 0 && !streamLabel.isEmpty();
        RadioUi.equalizer(g, left + 16, top + 134, hasAudio, paused,
                paused ? RadioUi.ACCENT : (quantum ? RadioUi.DIMENSIONAL : RadioUi.GOOD));

        if (!powered || bars == 0) {
            RadioUi.text(g, font, RadioText.str(KEY + "audio.muted"), left + 40, top + 125, RadioUi.MUTED);
        } else if (streamLabel.isEmpty()) {
            RadioUi.text(g, font, RadioText.str(KEY + "audio.no_music"), left + 40, top + 125, RadioUi.MUTED);
        } else {
            RadioUi.TrackTag tag = RadioUi.parseTrackLabel(streamLabel);
            int bw = RadioUi.badge(g, font, left + 40, top + 123, tag.tag(), tag.bgColor(), tag.fgColor());
            int titleX = left + 44 + bw;
            int maxTitleW = left + 276 - titleX;
            if (paused) {
                int pauseBadgeW = font.width(RadioText.str(KEY + "pause_badge")) + 8;
                RadioUi.badge(g, font, left + 278 - pauseBadgeW, top + 123, RadioText.str(KEY + "pause_badge"), 0xFF473318, RadioUi.ACCENT);
                maxTitleW = Math.min(maxTitleW, left + 232 - titleX);
            }
            RadioUi.text(g, font, RadioUi.trim(font, tag.title(), maxTitleW), titleX, top + 125, RadioUi.TEXT);
        }

        if (powered && bars > 0 && !queue.isEmpty()) {
            RadioUi.TrackTag nextTag = RadioUi.parseTrackLabel(queue.get(0));
            String nextLine = queue.size() > 1
                    ? RadioText.str(KEY + "next_more", nextTag.title(), queue.size() - 1)
                    : RadioText.str(KEY + "next", nextTag.title());
            RadioUi.text(g, font, RadioUi.trim(font, nextLine, 260), left + 16, top + 141, RadioUi.MUTED);
        } else if (mode == OpenRadioScreenPayload.Mode.DIMENSIONAL) {
            RadioUi.text(g, font, RadioText.str(KEY + "coverage"), left + 16, top + 141,
                    RadioUi.DIMENSIONAL);
        }

        feedbackLine(g, left + 10, top + 159, 272, RadioText.str(KEY + "hint"));
    }
}
