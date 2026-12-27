package com.radiotowers.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.radiotowers.network.RadioActionPayload;
import com.radiotowers.util.RadioText;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;
import java.util.Locale;

public final class LocalAudioBrowserScreen extends RadioScreenBase {
    private static final String KEY = "screen.radiotowers.browser.";
    private static final int ROWS = 7;
    private static final int ROW_HEIGHT = 20;

    private final RadioTransmitterScreen parent;
    private final BlockPos pos;
    private List<String> files;
    private List<String> filtered;
    private final FileRow[] rows = new FileRow[ROWS];
    private String query = "";
    private int offset;

    public LocalAudioBrowserScreen(RadioTransmitterScreen parent, BlockPos pos, List<String> files) {
        super(RadioText.tr(KEY + "title"), 320, 232);
        this.parent = parent;
        this.pos = pos;
        this.files = List.copyOf(files);
        this.filtered = this.files;
    }

    @Override
    protected void init() {
        super.init();
        addRenderableWidget(new RadioButton(left + panelW - 76, top + 3, 68, 16, RadioText.tr(KEY + "refresh"), RadioButton.Style.NORMAL,
                b -> PacketDistributor.sendToServer(new RadioActionPayload(
                        RadioActionPayload.Action.REFRESH_LOCAL_AUDIO, pos, 0.0, false, 0, ""))))
                .tip(RadioText.tr(KEY + "refresh.tooltip"));

        EditBox search = new EditBox(font, left + 10, top + 28, panelW - 20, 18, RadioText.tr(KEY + "search.title"));
        search.setMaxLength(48);
        search.setValue(query);
        search.setHint(RadioText.tr(KEY + "search.hint"));
        search.setResponder(value -> {
            query = value;
            offset = 0;
            refreshRows();
        });
        addRenderableWidget(search);

        for (int i = 0; i < ROWS; i++) {
            rows[i] = addRenderableWidget(new FileRow(i, left + 10, top + 52 + i * ROW_HEIGHT, panelW - 26));
        }
        addRenderableWidget(new RadioButton(left + panelW - 70, top + 208, 60, 18, RadioText.tr(KEY + "back"),
                RadioButton.Style.NORMAL, b -> onClose()));
        setInitialFocus(search);
        refreshRows();
    }

    private void refreshRows() {
        String needle = query.trim().toLowerCase(Locale.ROOT);
        filtered = files.stream().filter(name -> name.toLowerCase(Locale.ROOT).contains(needle)).toList();
        offset = Math.max(0, Math.min(offset, Math.max(0, filtered.size() - ROWS)));
        for (int i = 0; i < ROWS; i++) {
            rows[i].visible = offset + i < filtered.size();
            if (rows[i].visible) rows[i].setMessage(Component.literal(filtered.get(offset + i)));
        }
    }

    public void updateFiles(BlockPos updatedPos, List<String> updatedFiles) {
        if (!pos.equals(updatedPos)) return;
        files = List.copyOf(updatedFiles);
        parent.setLocalFiles(files);
        refreshRows();
        showFeedback(RadioText.tr(KEY + "updated"), false);
    }

    private void choose(int index) {
        parent.chooseFile(filtered.get(index));
        onClose();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        boolean enter = keyCode == InputConstants.KEY_RETURN || keyCode == InputConstants.KEY_NUMPADENTER;
        if (enter && getFocused() instanceof EditBox && !filtered.isEmpty()) {
            choose(0);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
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
        if (filtered.isEmpty()) {
            RadioUi.textCentered(g, font, RadioText.str(files.isEmpty() ? KEY + "empty.no_audio" : KEY + "empty.no_match"),
                    left + panelW / 2, top + 100, RadioUi.TEXT);
            RadioUi.textCentered(g, font, RadioText.str(files.isEmpty() ? KEY + "empty.hint_empty" : KEY + "empty.hint_search"),
                    left + panelW / 2, top + 116, RadioUi.MUTED);
        }
        RadioUi.scrollbar(g, left + panelW - 12, top + 52, ROWS * ROW_HEIGHT - 2, offset, ROWS, filtered.size());
        RadioUi.text(g, font, "config/radiotowers/audio", left + 10, top + 199, RadioUi.MUTED);
        feedbackLine(g, left + 10, top + 214, 230, RadioText.str(KEY + "count", filtered.size(), files.size()));
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    private final class FileRow extends RadioButton {
        FileRow(int slot, int x, int y, int w) {
            super(x, y, w, 18, "", Style.GHOST, b -> choose(offset + slot));
        }

        @Override
        protected void drawContent(GuiGraphics g, Font font, int color) {
            String raw = getMessage().getString();
            String ext = raw.contains(".")
                    ? raw.substring(raw.lastIndexOf('.') + 1).toUpperCase(Locale.ROOT)
                    : "AUDIO";
            RadioUi.TrackTag tag = RadioUi.parseTrackLabel(ext + ": " + raw);
            int bw = RadioUi.badge(g, font, getX() + 5, getY() + 3, tag.tag(), tag.bgColor(), tag.fgColor());
            RadioUi.text(g, font, RadioUi.trim(font, tag.title(), width - bw - 16),
                    getX() + 10 + bw, getY() + 5, color);
        }
    }
}
