package com.radiotowers.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.radiotowers.util.RadioText;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** Manual interactivo in-game de Radio Towers 5.1. */
public class RadioManualScreen extends RadioScreenBase {
    private static final String KEY = "screen.radiotowers.manual.";
    private static final int PAGE_COUNT = 11;

    private final String pageKey;
    private int page = 0;
    private RadioButton previous;
    private RadioButton next;

    public RadioManualScreen() {
        this(KEY);
    }

    private RadioManualScreen(String pageKey) {
        super(RadioText.tr(KEY + "title"), 320, 236);
        this.pageKey = pageKey;
    }

    @Override
    protected void init() {
        super.init();
        addRenderableWidget(new RadioButton(left + panelW - 60, top + 3, 52, 16, RadioText.tr(KEY + "close"),
                RadioButton.Style.NORMAL, b -> onClose()));
        previous = addRenderableWidget(new RadioButton(left + 10, top + 208, 80, 18, RadioText.tr(KEY + "previous"),
                RadioButton.Style.NORMAL, b -> turn(-1)));
        next = addRenderableWidget(new RadioButton(left + panelW - 90, top + 208, 80, 18, RadioText.tr(KEY + "next"),
                RadioButton.Style.NORMAL, b -> turn(1)));
        turn(0);
    }

    private void turn(int delta) {
        page = Math.max(0, Math.min(PAGE_COUNT - 1, page + delta));
        previous.active = page > 0;
        next.active = page < PAGE_COUNT - 1;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == InputConstants.KEY_LEFT || keyCode == InputConstants.KEY_RIGHT) {
            turn(keyCode == InputConstants.KEY_LEFT ? -1 : 1);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY == 0) return false;
        turn(scrollY > 0 ? -1 : 1);
        return true;
    }

    @Override
    protected void content(GuiGraphics g, int mouseX, int mouseY) {
        g.fill(left, top + 22, left + panelW * (page + 1) / PAGE_COUNT, top + 23, RadioUi.ACCENT);
        int number = page + 1;
        RadioUi.text(g, font, RadioText.str(pageKey + "page." + number + ".title"), left + 14, top + 34, RadioUi.ACCENT);

        Component body = RadioText.tr(pageKey + "page." + number + ".body");
        int y = top + 52;
        for (var line : font.split(body, panelW - 28)) {
            if (y + 12 > top + panelH - 28) break;
            g.drawString(font, line, left + 14, y, RadioUi.TEXT, false);
            y += 12;
        }

        RadioUi.textCentered(g, font, (page + 1) + " / " + PAGE_COUNT, left + panelW / 2, top + 214, RadioUi.MUTED);
    }
}
