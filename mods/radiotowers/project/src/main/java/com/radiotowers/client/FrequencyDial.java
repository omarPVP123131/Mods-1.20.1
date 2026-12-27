package com.radiotowers.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.Locale;
import java.util.function.DoubleConsumer;

/**
 * Dial 88-108 MHz. Arrastrar o hacer clic sintoniza; la rueda y las flechas
 * mueven 0.1 MHz (1.0 con Shift). Solo avisa al soltar, para no saturar la red.
 */
final class FrequencyDial extends AbstractWidget {
    private static final double MIN = 88.0;
    private static final double MAX = 108.0;

    private double value;
    private double committed;
    private final DoubleConsumer onCommit;
    private boolean dragging;
    boolean lit = true;
    int accentColor = RadioUi.ACCENT;

    FrequencyDial(int x, int y, int w, int h, double value, DoubleConsumer onCommit) {
        super(x, y, w, h, Component.translatable("screen.radiotowers.dial.narration"));
        this.value = round(Math.max(MIN, Math.min(MAX, value)));
        this.committed = this.value;
        this.onCommit = onCommit;
        setTooltip(Tooltip.create(Component.translatable("screen.radiotowers.dial.tooltip")));
        setTooltipDelay(java.time.Duration.ofMillis(700));
    }

    private static double round(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    void setValueExternal(double v) {
        if (dragging) return;
        double clamped = round(Math.max(MIN, Math.min(MAX, v)));
        this.value = clamped;
        this.committed = clamped;
    }

    /** Avanza y da la vuelta al llegar a un extremo. */
    void step(double delta) {
        double next = value + delta;
        if (next > MAX + 0.001) next = MIN;
        if (next < MIN - 0.001) next = MAX;
        value = round(next);
        commit();
    }

    void tuneTo(double freq) {
        value = round(Math.max(MIN, Math.min(MAX, freq)));
        commit();
    }

    private void setFromMouse(double mouseX) {
        double t = (mouseX - barX()) / barWidth();
        value = round(MIN + Math.max(0.0, Math.min(1.0, t)) * (MAX - MIN));
    }

    private void commit() {
        if (value == committed) return;
        committed = value;
        onCommit.accept(value);
    }

    private int barX() { return getX() + 16; }
    private int barWidth() { return width - 32; }

    @Override
    public void onClick(double mouseX, double mouseY) {
        dragging = true;
        setFromMouse(mouseX);
    }

    @Override
    protected void onDrag(double mouseX, double mouseY, double dragX, double dragY) {
        dragging = true;
        setFromMouse(mouseX);
    }

    @Override
    public void onRelease(double mouseX, double mouseY) {
        dragging = false;
        commit();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        double amount = scrollY != 0 ? scrollY : scrollX;
        if (amount == 0) return false;
        step(Math.signum(amount) * (Screen.hasShiftDown() ? 1.0 : 0.1));
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode != InputConstants.KEY_LEFT && keyCode != InputConstants.KEY_RIGHT) return false;
        double size = Screen.hasShiftDown() ? 1.0 : 0.1;
        step(keyCode == InputConstants.KEY_LEFT ? -size : size);
        return true;
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Font font = Minecraft.getInstance().font;
        RadioUi.card(g, getX(), getY(), width, height, isHoveredOrFocused() ? accentColor : RadioUi.LINE);

        String label = String.format(Locale.ROOT, "%.1f", value);
        int color = lit ? accentColor : RadioUi.MUTED;
        int centerX = getX() + width / 2;
        int bigW = font.width(label) * 2;
        g.pose().pushPose();
        g.pose().translate(centerX - (bigW + 22) / 2.0f, getY() + 5, 0);
        g.pose().scale(2.0f, 2.0f, 1.0f);
        g.drawString(font, label, 0, 0, color, false);
        g.pose().popPose();
        RadioUi.text(g, font, "MHz", centerX - (bigW + 22) / 2 + bigW + 4, getY() + 12, RadioUi.MUTED);

        int y = getY() + 28;
        g.fill(barX(), y + 1, barX() + barWidth(), y + 3, RadioUi.SURFACE);

        // Marca discreta para canal de emergencia 91.1 MHz
        int sosX = barX() + (int) Math.round((91.1 - MIN) / (MAX - MIN) * barWidth());
        g.fill(sosX, y - 3, sosX + 1, y + 5, 0x99FF5E6C);

        for (int mhz = 0; mhz <= 20; mhz++) {
            int tx = barX() + barWidth() * mhz / 20;
            boolean major = mhz % 5 == 0;
            g.fill(tx, major ? y - 2 : y, tx + 1, y + 4, major ? RadioUi.MUTED : RadioUi.LINE);
            if (major) RadioUi.textCentered(g, font, String.valueOf(88 + mhz), tx, y + 8, RadioUi.MUTED);
        }
        int needle = barX() + (int) Math.round((value - MIN) / (MAX - MIN) * barWidth());
        if (lit) {
            g.fill(needle - 3, y - 3, needle + 4, y + 5, (accentColor & 0x00FFFFFF) | 0x33000000);
        }
        g.fill(needle - 1, y - 5, needle + 2, y + 6, RadioUi.TEXT);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput out) {
        out.add(net.minecraft.client.gui.narration.NarratedElementType.TITLE,
                Component.translatable("screen.radiotowers.dial.frequency", String.format(Locale.ROOT, "%.1f", value)));
    }
}
