package com.radiotowers.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

/** Boton plano moderno con variantes de estado y pestañas. */
class RadioButton extends Button {
    enum Style { NORMAL, PRIMARY, DANGER, SUCCESS, CYAN, DIMENSIONAL, TAB_ACTIVE, TAB_IDLE, GHOST }

    private Style style;

    RadioButton(int x, int y, int w, int h, String label, Style style, OnPress onPress) {
        this(x, y, w, h, Component.literal(label), style, onPress);
    }

    RadioButton(int x, int y, int w, int h, Component label, Style style, OnPress onPress) {
        super(x, y, w, h, label, onPress, DEFAULT_NARRATION);
        this.style = style;
    }

    RadioButton tip(String text) {
        return tip(Component.literal(text));
    }

    RadioButton tip(Component text) {
        setTooltip(Tooltip.create(text));
        return this;
    }

    void setStyle(Style style) {
        this.style = style;
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        boolean lit = active && isHoveredOrFocused();
        int fill = switch (style) {
            case PRIMARY -> lit ? 0xFFFFC773 : RadioUi.ACCENT;
            case DANGER -> lit ? 0xFF692B36 : 0xFF422028;
            case SUCCESS -> lit ? 0xFF285940 : 0xFF1D402E;
            case CYAN -> lit ? 0xFF234B61 : 0xFF1B394B;
            case DIMENSIONAL -> lit ? 0xFF4B286B : 0xFF361D4F;
            case TAB_ACTIVE -> RadioUi.SURFACE;
            case TAB_IDLE -> lit ? RadioUi.HOVER : RadioUi.SURFACE_ALT;
            case GHOST -> lit ? RadioUi.HOVER : RadioUi.SURFACE_ALT;
            case NORMAL -> lit ? RadioUi.HOVER : RadioUi.SURFACE;
        };
        int color = switch (style) {
            case PRIMARY -> 0xFF191105;
            case DANGER -> 0xFFFFA6AF;
            case SUCCESS -> 0xFF93F5B6;
            case CYAN -> 0xFF8BE2FF;
            case DIMENSIONAL -> 0xFFE6BDFF;
            case TAB_ACTIVE -> RadioUi.ACCENT;
            case TAB_IDLE -> lit ? RadioUi.TEXT : RadioUi.MUTED;
            default -> RadioUi.TEXT;
        };
        int outline = switch (style) {
            case TAB_ACTIVE -> RadioUi.ACCENT;
            case DIMENSIONAL -> lit ? RadioUi.DIMENSIONAL : 0xFF65398E;
            case CYAN -> lit ? RadioUi.CYAN : 0xFF2B5D7A;
            default -> isFocused() ? RadioUi.TEXT : lit ? RadioUi.ACCENT : RadioUi.LINE;
        };
        if (!active) {
            fill = 0xFF161B23;
            color = 0xFF535E6E;
            outline = 0xFF252E3D;
        }
        g.fill(getX(), getY(), getX() + width, getY() + height, fill);
        if (style == Style.TAB_ACTIVE && active) {
            g.fill(getX(), getY(), getX() + width, getY() + 2, RadioUi.ACCENT);
        }
        g.renderOutline(getX(), getY(), width, height, outline);
        drawContent(g, net.minecraft.client.Minecraft.getInstance().font, color);
    }

    protected void drawContent(GuiGraphics g, Font font, int color) {
        String label = RadioUi.trim(font, getMessage().getString(), width - 6);
        RadioUi.textCentered(g, font, label, getX() + width / 2, getY() + (height - 8) / 2, color);
    }
}
