package com.radiotowers.client;

import com.radiotowers.network.RadioActionPayload;
import com.radiotowers.network.StationStatePayload;
import com.radiotowers.network.StationDirectoryPayload;
import com.radiotowers.util.RadioText;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Directorio / Radar de estaciones en tiempo real, con soporte para enlace dimensional. */
public class StationDirectoryScreen extends RadioScreenBase {
    private static final String KEY = "screen.radiotowers.directory.";
    private static final int ROWS = 7;
    private static final int ROW_HEIGHT = 22;

    private final boolean dimensionalActive;
    private final List<StationDirectoryPayload.Entry> stations;
    private List<StationDirectoryPayload.Entry> filtered;
    private final StationRow[] rows = new StationRow[ROWS];
    private String query = "";
    private int offset;
    private int sortMode;

    public StationDirectoryScreen(StationDirectoryPayload payload) {
        super(RadioText.tr(KEY + "title"), 340, 236);
        this.dimensionalActive = payload.dimensionalActive();
        this.stations = List.copyOf(payload.stations());
        this.filtered = this.stations;
        this.headerAccent = dimensionalActive ? RadioUi.DIMENSIONAL : RadioUi.ACCENT;
    }

    @Override
    protected void init() {
        super.init();

        EditBox search = addRenderableWidget(new EditBox(font, left + 10, top + 28, panelW - 112, 16,
                RadioText.tr(KEY + "filter.title")));
        search.setMaxLength(48);
        search.setValue(query);
        search.setHint(RadioText.tr(KEY + "filter.hint"));
        addRenderableWidget(new RadioButton(left + panelW - 102, top + 28, 92, 16, sortLabel(),
                RadioButton.Style.NORMAL, b -> {
                    sortMode = (sortMode + 1) % 4;
                    b.setMessage(sortLabel());
                    offset = 0;
                    refreshRows();
                })).tip(RadioText.tr(KEY + "sort.tooltip"));
        search.setResponder(val -> {
            query = val;
            offset = 0;
            refreshRows();
        });

        for (int i = 0; i < ROWS; i++) {
            rows[i] = addRenderableWidget(new StationRow(i, left + 10, top + 49 + i * ROW_HEIGHT, panelW - 26));
        }
        addRenderableWidget(new RadioButton(left + panelW - 70, top + 210, 60, 18, RadioText.tr(KEY + "close"),
                RadioButton.Style.NORMAL, b -> onClose()));
        refreshRows();
    }

    private Component sortLabel() {
        String[] modes = {"distance", "name", "listeners", "frequency"};
        return RadioText.tr(KEY + "sort." + modes[sortMode]);
    }

    private boolean isTuned(StationDirectoryPayload.Entry e) {
        StationStatePayload hud = ClientScreenOpener.lastHudState();
        return hud != null
                && System.currentTimeMillis() - ClientScreenOpener.lastHudStamp() < 10_000
                && Math.abs(hud.frequency() - e.frequency()) < 0.05;
    }

    private void refreshRows() {
        String needle = query.trim().toLowerCase(Locale.ROOT);
        List<StationDirectoryPayload.Entry> result = new ArrayList<>(stations.stream()
                .filter(e -> needle.isEmpty()
                        || e.name().toLowerCase(Locale.ROOT).contains(needle)
                        || String.format(Locale.ROOT, "%.1f", e.frequency()).contains(needle)
                        || e.dimensionLabel().toLowerCase(Locale.ROOT).contains(needle))
                .toList());
        switch (sortMode) {
            case 1 -> result.sort(Comparator.comparing((StationDirectoryPayload.Entry e) -> {
                String shown = ClientStationAliases.get(e.frequency());
                return (shown == null || shown.isBlank() ? e.name() : shown).toLowerCase(Locale.ROOT);
            }).thenComparingDouble(StationDirectoryPayload.Entry::frequency));
            case 2 -> result.sort(Comparator.comparingInt(StationDirectoryPayload.Entry::listeners)
                    .reversed().thenComparingInt(StationDirectoryPayload.Entry::distance));
            case 3 -> result.sort(Comparator.comparingDouble(StationDirectoryPayload.Entry::frequency));
            default -> {
            }
        }
        filtered = result;
        offset = Math.max(0, Math.min(offset, Math.max(0, filtered.size() - ROWS)));
        for (int i = 0; i < ROWS; i++) {
            int index = offset + i;
            rows[i].visible = index < filtered.size();
            if (!rows[i].visible) continue;
            StationDirectoryPayload.Entry e = filtered.get(index);
            rows[i].setMessage(Component.literal(String.format(Locale.ROOT, "%.1f MHz %s", e.frequency(), e.name())));
        }
    }

    private void tune(int index) {
        if (index < 0 || index >= filtered.size()) return;
        StationDirectoryPayload.Entry e = filtered.get(index);
        PacketDistributor.sendToServer(new RadioActionPayload(
                RadioActionPayload.Action.UPDATE_PORTABLE, BlockPos.ZERO, e.frequency(), true, -1, ""
        ));
        onClose();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY == 0) return false;
        offset -= (int) Math.signum(scrollY);
        refreshRows();
        return true;
    }

    @Override
    protected void content(GuiGraphics g, int mouseX, int mouseY) {
        if (dimensionalActive) {
            RadioUi.badge(g, font, left + panelW - 146, top + 6,
                    RadioText.str(KEY + "badge.synthesizer"), 0xFF391F54, RadioUi.DIMENSIONAL);
        }
        int countRight = dimensionalActive ? left + panelW - 154 : left + panelW - 10;
        RadioUi.textRight(g, font, RadioText.str(KEY + "active_count", stations.size()),
                countRight, top + 8, RadioUi.MUTED);

        if (filtered.isEmpty()) {
            RadioUi.textCentered(g, font,
                    RadioText.str(stations.isEmpty() ? KEY + "empty.no_stations" : KEY + "empty.no_match"),
                    left + panelW / 2, top + 116, RadioUi.TEXT);
            RadioUi.textCentered(g, font,
                    stations.isEmpty()
                            ? RadioText.str(dimensionalActive ? KEY + "empty.no_towers_world" : KEY + "empty.get_closer")
                            : RadioText.str(KEY + "empty.try_search"),
                    left + panelW / 2, top + 132, RadioUi.MUTED);
        } else {
            RadioUi.text(g, font, RadioUi.trim(font, RadioText.str(KEY + "hint"), panelW - 92),
                    left + 10, top + 215, RadioUi.MUTED);
        }
        RadioUi.scrollbar(g, left + panelW - 12, top + 49, ROWS * ROW_HEIGHT - 3, offset, ROWS, filtered.size());
    }

    private final class StationRow extends RadioButton {
        private final int slot;

        StationRow(int slot, int x, int y, int w) {
            super(x, y, w, 20, "", Style.GHOST, b -> tune(offset + slot));
            this.slot = slot;
        }

        @Override
        protected void drawContent(GuiGraphics g, Font font, int color) {
            int idx = offset + slot;
            if (idx >= filtered.size()) return;
            StationDirectoryPayload.Entry e = filtered.get(idx);
            int y = getY() + 6;
            boolean tuned = isTuned(e);
            int freqColor = tuned ? RadioUi.GOOD
                    : e.emergency() ? RadioUi.DANGER
                    : (e.dimensional() ? RadioUi.DIMENSIONAL : RadioUi.ACCENT);
            RadioUi.text(g, font, String.format(Locale.ROOT, "%.1f", e.frequency()), getX() + 7, y, freqColor);

            int textX = getX() + 42;
            if (tuned) {
                textX += RadioUi.badge(g, font, textX, getY() + 4, RadioText.str(KEY + "tuned"), 0xFF1D402E, RadioUi.GOOD) + 4;
            }
            if (e.emergency()) {
                textX += RadioUi.badge(g, font, textX, getY() + 4, "SOS", 0xFF4A1D24, RadioUi.DANGER) + 4;
            } else if (e.dimensional()) {
                String dimTag = e.dimensionLabel().isEmpty() ? RadioText.str(KEY + "badge.quantum") : e.dimensionLabel();
                textX += RadioUi.badge(g, font, textX, getY() + 4, dimTag, 0xFF391F54, RadioUi.DIMENSIONAL) + 4;
            } else if (e.viaRepeater()) {
                textX += RadioUi.badge(g, font, textX, getY() + 4, RadioText.str(KEY + "badge.repeater"), 0xFF19364A, RadioUi.CYAN) + 4;
            }

            String distance = e.distance() < 0 ? "∞" : e.distance() + " m";
            String lis = e.listeners() > 0 ? RadioText.str(KEY + "listeners", e.listeners()) : "";
            int lisW = lis.isEmpty() ? 0 : font.width(lis) + 8;
            int rightLimit = getX() + width - 34 - font.width(distance) - lisW;
            String shownName = ClientStationAliases.get(e.frequency());
            if (shownName == null || shownName.isBlank()) shownName = e.name();
            RadioUi.text(g, font, RadioUi.trim(font, shownName, Math.max(20, rightLimit - textX)), textX, y, color);
            RadioUi.textRight(g, font, distance, getX() + width - 34, y,
                    e.dimensional() ? RadioUi.DIMENSIONAL : RadioUi.MUTED);
            if (!lis.isEmpty()) {
                RadioUi.textRight(g, font, lis, getX() + width - 34 - font.width(distance) - 8, y, RadioUi.MUTED);
            }
            if (e.dimensional()) {
                RadioUi.signalBars(g, getX() + width - 28, getY() + 15, e.bars(), RadioUi.DIMENSIONAL);
            } else {
                RadioUi.signalBars(g, getX() + width - 28, getY() + 15, e.bars());
            }
        }
    }
}
