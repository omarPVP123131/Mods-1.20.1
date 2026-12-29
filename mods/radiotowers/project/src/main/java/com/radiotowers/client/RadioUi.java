package com.radiotowers.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/** Paleta de estudio y primitivas visuales compartidas por todas las pantallas de Radio Towers. */
final class RadioUi {
    static final int PANEL = 0xF511151C;
    static final int HEADER = 0xFF171D27;
    static final int SURFACE = 0xFF1E2532;
    static final int SURFACE_ALT = 0xFF161C26;
    static final int HOVER = 0xFF293346;
    static final int LINE = 0xFF303C50;
    static final int TEXT = 0xFFEEF2F7;
    static final int MUTED = 0xFF8C99AC;
    static final int ACCENT = 0xFFFFB454;
    static final int CYAN = 0xFF4CC9F0;
    static final int DIMENSIONAL = 0xFFC77DFF;
    static final int GOOD = 0xFF5CE08C;
    static final int DANGER = 0xFFFF5E6C;

    static final int HEADER_H = 24;

    record TrackTag(String tag, int bgColor, int fgColor, String title) {}

    private RadioUi() {}

    static void panel(GuiGraphics g, int x, int y, int w, int h) {
        panel(g, x, y, w, h, ACCENT);
    }

    static void panel(GuiGraphics g, int x, int y, int w, int h, int accentColor) {
        g.fill(x, y, x + w, y + h, PANEL);
        g.fill(x, y, x + w, y + HEADER_H, HEADER);
        g.fill(x, y, x + w, y + 2, accentColor);
        g.fill(x, y + HEADER_H, x + w, y + HEADER_H + 1, LINE);
        g.renderOutline(x - 1, y - 1, w + 2, h + 2, LINE);
    }

    static void box(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, SURFACE);
        g.renderOutline(x, y, w, h, LINE);
    }

    static void card(GuiGraphics g, int x, int y, int w, int h, int borderColor) {
        g.fill(x, y, x + w, y + h, SURFACE_ALT);
        g.renderOutline(x, y, w, h, borderColor);
    }

    static int badge(GuiGraphics g, Font font, int x, int y, String text, int bgColor, int textColor) {
        int w = font.width(text) + 8;
        g.fill(x, y, x + w, y + 11, bgColor);
        g.drawString(font, text, x + 4, y + 2, textColor, false);
        return w;
    }

    static void progressBar(GuiGraphics g, int x, int y, int w, int h, double ratio, int fillColor) {
        double clamped = Math.max(0.0, Math.min(1.0, ratio));
        g.fill(x, y, x + w, y + h, SURFACE_ALT);
        int fillW = (int) Math.round((w - 2) * clamped);
        if (fillW > 0) {
            g.fill(x + 1, y + 1, x + 1 + fillW, y + h - 1, fillColor);
        }
        g.renderOutline(x, y, w, h, LINE);
    }

    /** Visualizador animado de 5 barras (19x11) apoyado en bottomY. */
    static void equalizer(GuiGraphics g, int x, int bottomY, boolean active, boolean paused, int color) {
        long t = System.currentTimeMillis() / 110L;
        for (int i = 0; i < 5; i++) {
            int h;
            int barColor;
            if (!active) {
                h = 2;
                barColor = LINE;
            } else if (paused) {
                h = (i % 2 == 0) ? 4 : 3;
                barColor = ACCENT;
            } else {
                double wave = Math.sin(t * 0.75 + i * 1.35) * 0.5 + 0.5;
                h = 3 + (int) Math.round(wave * 8.0);
                barColor = color;
            }
            g.fill(x + i * 4, bottomY - h, x + i * 4 + 3, bottomY, barColor);
        }
    }

    static TrackTag parseTrackLabel(String raw) {
        if (raw == null || raw.isBlank()) {
            return new TrackTag("", SURFACE, MUTED, "");
        }
        int colon = raw.indexOf(": ");
        if (colon > 0 && colon <= 5) {
            String prefix = raw.substring(0, colon).trim().toUpperCase(java.util.Locale.ROOT);
            String title = raw.substring(colon + 2).trim();
            return switch (prefix) {
                case "YT" -> new TrackTag("YT", 0xFF4A1D24, 0xFFFF8590, title);
                case "MP3" -> new TrackTag("MP3", 0xFF1F384A, 0xFF7AD7F0, title);
                case "WAV" -> new TrackTag("WAV", 0xFF1E3F31, 0xFF76E8A6, title);
                case "OGG" -> new TrackTag("OGG", 0xFF3E2D18, 0xFFFFCA7A, title);
                case "M4A" -> new TrackTag("M4A", 0xFF34224A, 0xFFD0A6FF, title);
                default -> new TrackTag(prefix, 0xFF283244, TEXT, title);
            };
        }
        return new TrackTag("AUDIO", 0xFF283244, MUTED, raw);
    }

    static String trim(Font font, String text, int maxWidth) {
        if (text == null || maxWidth <= 0) return "";
        if (font.width(text) <= maxWidth) return text;
        return font.plainSubstrByWidth(text, Math.max(0, maxWidth - font.width("..."))) + "...";
    }

    static void text(GuiGraphics g, Font font, String text, int x, int y, int color) {
        g.drawString(font, text, x, y, color, false);
    }

    static void textCentered(GuiGraphics g, Font font, String text, int centerX, int y, int color) {
        g.drawString(font, text, centerX - font.width(text) / 2, y, color, false);
    }

    static void textRight(GuiGraphics g, Font font, String text, int rightX, int y, int color) {
        g.drawString(font, text, rightX - font.width(text), y, color, false);
    }

    /** Cinco barras de senal; ocupa 23x11 y se apoya en bottomY. */
    static void signalBars(GuiGraphics g, int x, int bottomY, int bars) {
        int color = bars >= 4 ? GOOD : bars >= 2 ? ACCENT : DANGER;
        signalBars(g, x, bottomY, bars, color);
    }

    static void signalBars(GuiGraphics g, int x, int bottomY, int bars, int activeColor) {
        for (int i = 0; i < 5; i++) {
            int h = 3 + i * 2;
            g.fill(x + i * 5, bottomY - h, x + i * 5 + 3, bottomY, i < bars ? activeColor : LINE);
        }
    }

    /** Barra de desplazamiento; no se dibuja si todo cabe. */
    static void scrollbar(GuiGraphics g, int x, int y, int height, int offset, int visible, int total) {
        if (total <= visible || total <= 0) return;
        g.fill(x, y, x + 3, y + height, SURFACE_ALT);
        int thumb = Math.max(12, height * visible / total);
        int maxOffset = Math.max(1, total - visible);
        int thumbY = y + (height - thumb) * Math.min(offset, maxOffset) / maxOffset;
        g.fill(x, thumbY, x + 3, thumbY + thumb, ACCENT);
    }
}
