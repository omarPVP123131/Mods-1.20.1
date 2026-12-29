package com.radiotowers.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.radiotowers.network.OpenRadioScreenPayload;
import com.radiotowers.network.RadioActionPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Locale;

/** Pantalla mínima del ticket de petición: un campo de texto y enviar/cancelar. */
public class RequestTicketScreen extends Screen {
    private static final int PANEL_W = 300;
    private static final int PANEL_H = 132;

    private final double frequency;
    private final boolean tuned;
    private final String stationName;
    private final String streamLabel;
    private EditBox input;

    public RequestTicketScreen(OpenRadioScreenPayload payload) {
        super(Component.translatable("screen.radiotowers.ticket.title"));
        this.frequency = payload.frequency();
        this.tuned = payload.powered();
        this.stationName = payload.stationName();
        this.streamLabel = payload.streamLabel();
    }

    @Override
    protected void init() {
        int cx = width / 2;
        int cy = height / 2;
        input = new EditBox(font, cx - 134, cy + 8, 268, 20, Component.translatable("screen.radiotowers.ticket.field"));
        input.setMaxLength(256);
        addRenderableWidget(input);
        input.setFocused(true);

        addRenderableWidget(new RadioButton(cx - 134, cy + 34, 130, 20,
                Component.translatable("screen.radiotowers.ticket.send"), RadioButton.Style.CYAN, b -> submit()));
        addRenderableWidget(new RadioButton(cx + 4, cy + 34, 130, 20,
                Component.translatable("screen.radiotowers.ticket.cancel"), RadioButton.Style.NORMAL, b -> onClose()));
    }

    private void submit() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || input == null) return;
        String text = input.getValue().trim();
        if (text.isEmpty()) return;
        PacketDistributor.sendToServer(new RadioActionPayload(
                RadioActionPayload.Action.SUBMIT_REQUEST,
                mc.player.blockPosition(),
                frequency,
                tuned,
                100,
                text
        ));
        onClose();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == InputConstants.KEY_RETURN || keyCode == InputConstants.KEY_NUMPADENTER) {
            submit();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g, mouseX, mouseY, partialTick);
        int x = (width - PANEL_W) / 2;
        int y = (height - PANEL_H) / 2;
        g.fill(x, y, x + PANEL_W, y + PANEL_H, 0xF010141C);
        g.fill(x, y, x + PANEL_W, y + 1, 0xFFFFB454);
        g.fill(x, y + PANEL_H - 1, x + PANEL_W, y + PANEL_H, 0xFF2A3444);
        g.fill(x, y, x + 1, y + PANEL_H, 0xFF2A3444);
        g.fill(x + PANEL_W - 1, y, x + PANEL_W, y + PANEL_H, 0xFF2A3444);

        g.drawCenteredString(font, title, width / 2, y + 12, 0xFFFFB454);
        String freqLine = String.format(Locale.ROOT, "%.1f MHz", frequency);
        g.drawCenteredString(font, freqLine, width / 2, y + 26, 0xFF8FA3B8);
        String alias = ClientStationAliases.get(frequency);
        String station = alias != null && !alias.isBlank() ? alias : stationName;
        String info = station != null ? station : "";
        if (streamLabel != null && !streamLabel.isBlank()) {
            String nowTitle = RadioUi.parseTrackLabel(streamLabel).title();
            info = info.isBlank() ? nowTitle : info + " \u00b7 " + nowTitle;
        }
        int hintY = y + 38;
        if (!info.isBlank()) {
            g.drawCenteredString(font, RadioUi.trim(font, info, PANEL_W - 32), width / 2, hintY, 0xFFC7D2DE);
            hintY += 11;
        }
        if (tuned) {
            drawWrappedCentered(g, Component.translatable("screen.radiotowers.ticket.hint").getString(),
                    width / 2, hintY, PANEL_W - 32, 0xFFC7D2DE);
        } else {
            drawWrappedCentered(g, Component.translatable("screen.radiotowers.ticket.not_tuned").getString(),
                    width / 2, hintY, PANEL_W - 32, 0xFFFF7777);
        }
        super.render(g, mouseX, mouseY, partialTick);
    }

    /** Hasta dos lineas centradas partiendo por palabras; si hay mas texto, la segunda lleva ellipsis. */
    private void drawWrappedCentered(GuiGraphics g, String text, int centerX, int y, int maxW, int color) {
        java.util.List<String> lines = new java.util.ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String word : text.split(" ")) {
            String cand = cur.length() == 0 ? word : cur + " " + word;
            if (font.width(cand) > maxW && cur.length() > 0) {
                lines.add(RadioUi.trim(font, cur.toString(), maxW));
                cur = new StringBuilder(word);
            } else {
                cur = new StringBuilder(cand);
            }
        }
        if (cur.length() > 0) lines.add(RadioUi.trim(font, cur.toString(), maxW));
        if (lines.isEmpty()) return;
        g.drawCenteredString(font, lines.get(0), centerX, y, color);
        if (lines.size() > 1) {
            String second = lines.get(1);
            if (lines.size() > 2) {
                StringBuilder rest = new StringBuilder(second);
                for (int i = 2; i < lines.size(); i++) rest.append(" ").append(lines.get(i));
                second = RadioUi.trim(font, rest.toString(), maxW);
            }
            g.drawCenteredString(font, second, centerX, y + 11, color);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
