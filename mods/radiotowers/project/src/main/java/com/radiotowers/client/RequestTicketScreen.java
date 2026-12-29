package com.radiotowers.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.radiotowers.network.OpenRadioScreenPayload;
import com.radiotowers.network.RadioActionPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Locale;

/** Pantalla mínima del ticket de petición: un campo de texto y enviar/cancelar. */
public class RequestTicketScreen extends Screen {
    private static final int PANEL_W = 252;
    private static final int PANEL_H = 136;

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
        input = new EditBox(font, cx - 106, cy - 8, 212, 20, Component.translatable("screen.radiotowers.ticket.field"));
        input.setMaxLength(256);
        addRenderableWidget(input);
        input.setFocused(true);

        addRenderableWidget(Button.builder(Component.translatable("screen.radiotowers.ticket.send"), b -> submit())
                .bounds(cx - 106, cy + 24, 102, 20)
                .build());
        addRenderableWidget(Button.builder(Component.translatable("screen.radiotowers.ticket.cancel"), b -> onClose())
                .bounds(cx + 4, cy + 24, 102, 20)
                .build());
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
            g.drawCenteredString(font, RadioUi.trim(font, info, PANEL_W - 20), width / 2, hintY, 0xFFC7D2DE);
            hintY += 11;
        }
        if (tuned) {
            g.drawCenteredString(font,
                    RadioUi.trim(font, Component.translatable("screen.radiotowers.ticket.hint").getString(), PANEL_W - 20),
                    width / 2, hintY, 0xFFC7D2DE);
        } else {
            g.drawCenteredString(font,
                    RadioUi.trim(font, Component.translatable("screen.radiotowers.ticket.not_tuned").getString(), PANEL_W - 20),
                    width / 2, hintY, 0xFFFF7777);
        }
        super.render(g, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
