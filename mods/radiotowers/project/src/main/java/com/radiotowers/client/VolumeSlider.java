package com.radiotowers.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.network.chat.Component;

import java.util.function.IntConsumer;

/** Volumen en pasos de 5 %; envia el valor al soltar. */
final class VolumeSlider extends AbstractSliderButton {
    private final IntConsumer onCommit;
    private int committed;

    VolumeSlider(int x, int y, int w, int h, int volume, IntConsumer onCommit) {
        super(x, y, w, h, Component.empty(), volume / 100.0);
        this.committed = volume;
        this.onCommit = onCommit;
        updateMessage();
    }

    private int percent() {
        return (int) Math.round(value * 20.0) * 5;
    }

    @Override
    protected void updateMessage() {
        int p = percent();
        setMessage(p == 0
                ? Component.translatable("screen.radiotowers.volume.muted")
                : Component.translatable("screen.radiotowers.volume.value", p));
    }

    @Override
    protected void applyValue() {
        // Se confirma al soltar o al usar las flechas.
    }

    private void commit() {
        if (percent() == committed) return;
        committed = percent();
        onCommit.accept(committed);
    }

    private void nudge(int delta) {
        value = Math.max(0, Math.min(100, percent() + delta)) / 100.0;
        updateMessage();
        commit();
    }

    @Override
    public void onRelease(double mouseX, double mouseY) {
        super.onRelease(mouseX, mouseY);
        commit();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        boolean handled = super.keyPressed(keyCode, scanCode, modifiers);
        if (handled) commit();
        return handled;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY == 0) return false;
        nudge(scrollY > 0 ? 5 : -5);
        return true;
    }

    @Override
    public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int p = percent();
        RadioUi.card(g, getX(), getY(), width, height, isHoveredOrFocused() ? RadioUi.ACCENT : RadioUi.LINE);
        int fillW = (int) Math.round(value * (width - 2));
        if (fillW > 0) {
            int barColor = p == 0 ? RadioUi.DANGER : p >= 70 ? 0xFF285842 : 0xFF4D3E25;
            g.fill(getX() + 1, getY() + 1, getX() + 1 + fillW, getY() + height - 1, barColor);
        }
        int knobX = Math.min(getX() + 1 + fillW, getX() + width - 3);
        g.fill(knobX, getY() + 1, knobX + 2, getY() + height - 1, RadioUi.TEXT);
        RadioUi.textCentered(g, Minecraft.getInstance().font, getMessage().getString(),
                getX() + width / 2, getY() + (height - 8) / 2, p == 0 ? RadioUi.MUTED : RadioUi.TEXT);
    }
}
