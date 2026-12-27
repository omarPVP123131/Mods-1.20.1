package com.radiotowers.client;

import com.radiotowers.network.RadioActionPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Base de las pantallas del mod. El panel se dibuja dentro de renderBackground para
 * quedar por encima del desenfoque: Screen.render() lo aplica antes de los widgets.
 */
abstract class RadioScreenBase extends Screen {
    protected final int panelW;
    protected final int panelH;
    protected int left;
    protected int top;
    protected int headerAccent = RadioUi.ACCENT;

    private String feedback = "";
    private boolean feedbackError;
    private long feedbackUntil;

    protected RadioScreenBase(Component title, int panelW, int panelH) {
        super(title);
        this.panelW = panelW;
        this.panelH = panelH;
    }

    @Override
    protected void init() {
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        RadioUi.panel(g, left, top, panelW, panelH, headerAccent);
        RadioUi.text(g, font, getTitle().getString(), left + 10, top + 8, RadioUi.TEXT);
        content(g, mouseX, mouseY);
    }

    protected abstract void content(GuiGraphics g, int mouseX, int mouseY);

    /** Respuesta del servidor, visible dentro del panel durante unos segundos. */
    void showFeedback(String message, boolean error) {
        feedback = message;
        feedbackError = error;
        feedbackUntil = System.currentTimeMillis() + 5000;
    }

    void showFeedback(Component message, boolean error) {
        showFeedback(message.getString(), error);
    }

    protected void feedbackLine(GuiGraphics g, int x, int y, int maxWidth, String idle) {
        boolean fresh = System.currentTimeMillis() < feedbackUntil;
        int color = !fresh ? RadioUi.MUTED : feedbackError ? RadioUi.DANGER : RadioUi.GOOD;
        RadioUi.text(g, font, RadioUi.trim(font, fresh ? feedback : idle, maxWidth), x, y, color);
    }

    protected void notifyServerScreenClosed() {
        if (minecraft != null && minecraft.getConnection() != null) {
            PacketDistributor.sendToServer(new RadioActionPayload(
                    RadioActionPayload.Action.SCREEN_CLOSED, BlockPos.ZERO, 98.5, false, 0, ""
            ));
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
