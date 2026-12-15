package net.ledok.mobs_ld.client;

import net.ledok.mobs_ld.network.RaidHudAlertPayload;
import net.ledok.mobs_ld.network.RaidHudStatePayload;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Client side of the raid HUD ({@link RaidHudStatePayload}, {@link RaidHudAlertPayload}), kept small and out of the
 * middle of the screen so the ground telegraphs stay readable:
 * <ul>
 *   <li><b>Raid panel</b> at the left edge: phase and stage, the current goal (two lines at most) with a progress bar,
 *       and up to {@link #MAX_TIMER_ROWS} countdown bars, counted down smoothly between server updates.</li>
 *   <li><b>Personal alert</b> just above the crosshair, one short headline and at most {@link #MAX_ALERT_LINES}
 *       lines, for the player a mechanic targets.</li>
 *   <li><b>Hints</b> above the hotbar, one line.</li>
 * </ul>
 * There is no banner and no callout feed: phase changes are a bell and a new panel header.
 * The panel fades out by itself when the server stops sending (the fight ended, or the player left range).
 */
public final class RaidHudOverlay {
    private static final int STATE_TIMEOUT_TICKS = 40;
    private static final int PERSONAL_TICKS = 60;
    private static final int HINT_TICKS = 60;
    /** Goal lines and timer rows the panel shows at most; the most urgent timers come first. */
    static final int MAX_GOAL_LINES = 3;
    static final int MAX_TIMER_ROWS = 3;
    /** Widest the personal alert and the hint may get, in GUI pixels. */
    static final int MAX_ALERT_WIDTH = 240;
    /** Lines under the personal alert's headline, at most. */
    static final int MAX_ALERT_LINES = 2;
    /** Marks text the panel had to cut. */
    private static final String ELLIPSIS = "...";
    /** Timer labels at most this long fit beside the seconds in the narrowest panel without a cut. */
    public static final int MAX_TIMER_LABEL_CHARS = 18;

    private static final int PANEL_BG = 0x100806;
    private static final int GOLD = 0xFFE8B04A;

    private static RaidHudStatePayload state;
    private static int stateAge = Integer.MAX_VALUE;
    private static float panelAlpha;
    private static float shownProgress;
    private static final Map<String, LiveTimer> timers = new LinkedHashMap<>();

    private static Alert personal;
    private static Alert hint;

    private RaidHudOverlay() {
    }

    private static final class LiveTimer {
        Component label;
        float remaining;
        float shownFill;
        int total;
        int color;
        boolean counting;
        boolean urgent;
    }

    private static final class Alert {
        final Component title;
        final Component subtitle;
        final int color;
        final int duration;
        int age;

        Alert(Component title, Component subtitle, int color, int duration) {
            this.title = title;
            this.subtitle = subtitle;
            this.color = color;
            this.duration = duration;
        }

        /** 0..1 opacity: quick fade in, hold, fade out over the last 15 ticks. */
        float alpha(float partial) {
            float t = age + partial;
            float in = Mth.clamp(t / 5.0F, 0.0F, 1.0F);
            float out = Mth.clamp((duration - t) / 15.0F, 0.0F, 1.0F);
            return Math.min(in, out);
        }

        boolean expired() {
            return age >= duration;
        }
    }

    public static void onState(RaidHudStatePayload payload) {
        if (state == null || stateAge > STATE_TIMEOUT_TICKS) {
            shownProgress = payload.progress();
        }
        state = payload;
        stateAge = 0;
        List<String> live = new ArrayList<>();
        for (RaidHudStatePayload.Timer t : payload.timers()) {
            live.add(t.id());
            LiveTimer timer = timers.get(t.id());
            if (timer == null) {
                timer = new LiveTimer();
                timer.remaining = t.remaining();
                timer.shownFill = t.remaining() / (float) Math.max(1, t.total());
                timers.put(t.id(), timer);
            } else if (!t.counting() || Math.abs(timer.remaining - t.remaining()) > 4.0F) {
                timer.remaining = t.remaining();
            }
            timer.label = t.label();
            timer.total = Math.max(1, t.total());
            timer.color = t.color();
            timer.counting = t.counting();
            timer.urgent = t.urgent();
        }
        timers.keySet().removeIf(id -> !live.contains(id));
    }

    public static void onAlert(RaidHudAlertPayload payload) {
        switch (payload.kind()) {
            case PERSONAL -> personal = new Alert(payload.title(), payload.subtitle(), payload.color(), PERSONAL_TICKS);
            case HINT -> hint = new Alert(payload.title(), payload.subtitle(), payload.color(), HINT_TICKS);
            case CLEAR -> reset();
        }
    }

    public static void tick(Minecraft client) {
        if (stateAge < Integer.MAX_VALUE) {
            stateAge++;
        }
        boolean showPanel = state != null && stateAge <= STATE_TIMEOUT_TICKS;
        panelAlpha = Mth.clamp(panelAlpha + (showPanel ? 0.2F : -0.08F), 0.0F, 1.0F);
        if (panelAlpha <= 0.0F && !showPanel) {
            state = null;
            timers.clear();
        }
        if (state != null) {
            shownProgress += (state.progress() - shownProgress) * 0.25F;
        }
        for (LiveTimer timer : timers.values()) {
            if (timer.counting && timer.remaining > 0.0F) {
                timer.remaining = Math.max(0.0F, timer.remaining - 1.0F);
            }
            float fill = timer.remaining / timer.total;
            timer.shownFill += (fill - timer.shownFill) * 0.35F;
        }
        personal = age(personal);
        hint = age(hint);
    }

    private static Alert age(Alert alert) {
        if (alert == null) {
            return null;
        }
        alert.age++;
        return alert.expired() ? null : alert;
    }

    public static void reset() {
        state = null;
        stateAge = Integer.MAX_VALUE;
        panelAlpha = 0.0F;
        timers.clear();
        personal = null;
        hint = null;
    }

    public static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null) {
            return;
        }
        float partial = delta.getGameTimeDeltaPartialTick(false);
        Font font = mc.font;
        int width = g.guiWidth();
        int height = g.guiHeight();
        // The centred texts keep clear of the side panel on both sides, so they stay centred on the crosshair and never
        // run under the panel on narrow windows.
        int side = 8;
        if (state != null && panelAlpha > 0.02F) {
            side = renderPanel(g, font, width, height, partial) + 8;
        }
        int column = Math.max(120, width - 2 * side);
        if (personal != null) {
            renderPersonal(g, font, width, height, column, partial);
        }
        if (hint != null) {
            renderCentredLines(g, font, hint.title, width / 2, height - 98, Math.min(column - 8, MAX_ALERT_WIDTH),
                    0xFFFFE2A8, hint.alpha(partial), 1);
        }
    }

    /**
     * How far the burning overlay is pushed down (screen units, vanilla sits at -0.3): only while the raid panel is up,
     * fading with it, so the flames never cover the ground telegraphs during the fight.
     */
    public static float fireOverlayDrop() {
        return state == null ? 0.0F : 0.22F * panelAlpha;
    }

    /** Panel width for a GUI {@code width}: about a quarter of the screen, 140..180 px. */
    static int panelWidth(int width) {
        return Mth.clamp(width / 4, 140, 180);
    }

    // ---- raid panel --------------------------------------------------------------------------------------------

    /** Draws the raid panel at the left edge and returns its right edge. */
    private static int renderPanel(GuiGraphics g, Font font, int width, int height, float partial) {
        float a = panelAlpha;
        int panelW = panelWidth(width);
        int x = 6;
        int y = Math.max(24, height / 5);
        int accent = state.color();
        List<FormattedCharSequence> goal = font.split(state.goal(), panelW - 14);
        if (goal.size() > MAX_GOAL_LINES) {
            goal = goal.subList(0, MAX_GOAL_LINES);
        }
        List<LiveTimer> rows = new ArrayList<>(timers.values());
        rows.sort(Comparator.<LiveTimer, Boolean>comparing(t -> !t.urgent).thenComparing(t -> t.remaining));
        if (rows.size() > MAX_TIMER_ROWS) {
            rows = rows.subList(0, MAX_TIMER_ROWS);
        }

        int headerH = 14;
        int goalH = goal.size() * 10 + 4;
        int barH = 9;
        int timersH = rows.isEmpty() ? 0 : 4 + rows.size() * 13;
        int panelH = headerH + goalH + barH + timersH + 4;

        // Frame: dark molten-glass panel with an accent rim and a brighter header strip.
        g.fill(x, y, x + panelW, y + panelH, argb(0xB8 * a, PANEL_BG));
        g.fillGradient(x, y, x + panelW, y + headerH, argb(0xD0 * a, darken(accent, 0.45F)),
                argb(0x60 * a, darken(accent, 0.25F)));
        outline(g, x, y, panelW, panelH, argb(0xC0 * a, accent));
        g.fill(x + 1, y + headerH, x + panelW - 1, y + headerH + 1, argb(0x90 * a, accent));
        diamond(g, x + 8, y + headerH / 2, 3, argb(0xFF * a, GOLD));
        diamond(g, x + 8, y + headerH / 2, 1, argb(0xFF * a, 0xFFFFF4D0));
        // The header never runs past the frame: a long stage name is cut, the goal under it says the rest.
        g.drawString(font, trim(font, state.header(), panelW - 20), x + 15, y + 3, argb(0xFF * a, GOLD), true);

        int cy = y + headerH + 4;
        for (FormattedCharSequence line : goal) {
            g.drawString(font, line, x + 7, cy, argb(0xFF * a, 0xFFF2E6D8), true);
            cy += 10;
        }
        cy += 1;
        // Goal progress with notches every 10 %.
        int bx = x + 7;
        int bw = panelW - 14;
        g.fill(bx - 1, cy - 1, bx + bw + 1, cy + 6, argb(0xE0 * a, 0xFF000000));
        g.fill(bx, cy, bx + bw, cy + 5, argb(0xFF * a, darken(accent, 0.22F)));
        int filled = Math.round(bw * Mth.clamp(shownProgress, 0.0F, 1.0F));
        if (filled > 0) {
            g.fillGradient(bx, cy, bx + filled, cy + 5, argb(0xFF * a, brighten(accent, 0.35F)), argb(0xFF * a, accent));
        }
        for (int i = 1; i < 10; i++) {
            int nx = bx + bw * i / 10;
            g.fill(nx, cy, nx + 1, cy + 5, argb(0x70 * a, 0xFF000000));
        }
        cy += barH;

        if (!rows.isEmpty()) {
            g.fill(x + 6, cy, x + panelW - 6, cy + 1, argb(0x50 * a, accent));
            cy += 4;
            long now = Minecraft.getInstance().level != null ? Minecraft.getInstance().level.getGameTime() : 0L;
            for (LiveTimer timer : rows) {
                renderTimer(g, font, timer, x + 6, cy, panelW - 12, a, now, partial);
                cy += 13;
            }
        }
        return x + panelW;
    }

    private static void renderTimer(GuiGraphics g, Font font, LiveTimer timer, int x, int y, int w, float a, long now,
                                    float partial) {
        float secs = Math.max(0.0F, (timer.remaining - (timer.counting ? partial : 0.0F)) / 20.0F);
        boolean soon = timer.urgent || secs <= 5.0F;
        float pulse = soon ? 0.65F + 0.35F * Mth.sin((now + partial) * 0.55F) : 1.0F;
        int h = 11;
        g.fill(x, y, x + w, y + h, argb(0xC8 * a, 0xFF0A0604));
        int fill = Math.round(w * Mth.clamp(timer.shownFill, 0.0F, 1.0F));
        if (fill > 0) {
            g.fillGradient(x, y, x + fill, y + h, argb(0xE0 * a * pulse, brighten(timer.color, 0.2F)),
                    argb(0xE0 * a * pulse, darken(timer.color, 0.55F)));
        }
        if (soon) {
            outline(g, x, y, w, h, argb(0xD0 * a * pulse, timer.urgent ? 0xFFFF5A3C : timer.color));
        }
        String time = secs >= 10.0F ? String.format(Locale.ROOT, "%d", Mth.ceil(secs))
                : String.format(Locale.ROOT, "%.1f", secs);
        int timeW = font.width(time);
        FormattedCharSequence label = trim(font, timer.label, w - timeW - 10);
        g.drawString(font, label, x + 3, y + 2, argb(0xFF * a, 0xFFFFFFFF), true);
        g.drawString(font, time, x + w - timeW - 3, y + 2, argb(0xFF * a, soon ? 0xFFFFD27A : 0xFFE0E0E0), true);
    }

    // ---- personal alert, hint ---------------------------------------------------------------------------------------

    private static void renderPersonal(GuiGraphics g, Font font, int width, int height, int column, float partial) {
        float a = personal.alpha(partial);
        if (a <= 0.02F) {
            return;
        }
        float t = personal.age + partial;
        float pulse = 0.6F + 0.4F * Mth.sin(t * 0.6F);
        int cx = width / 2;
        int maxW = Math.max(80, Math.min(column - 24, MAX_ALERT_WIDTH));
        FormattedCharSequence title = trim(font, personal.title, maxW);
        List<FormattedCharSequence> sub = personal.subtitle.getString().isEmpty() ? List.of()
                : font.split(personal.subtitle, maxW);
        if (sub.size() > MAX_ALERT_LINES) {
            sub = sub.subList(0, MAX_ALERT_LINES);
        }
        int boxW = font.width(title);
        for (FormattedCharSequence line : sub) {
            boxW = Math.max(boxW, font.width(line));
        }
        boxW += 12;
        int boxH = 14 + sub.size() * 10;
        int top = height / 2 - 22 - boxH;
        int left = cx - boxW / 2;
        g.fill(left, top, left + boxW, top + boxH, argb(0x90 * a, darken(personal.color, 0.18F)));
        outline(g, left, top, boxW, boxH, argb(0xFF * a * pulse, personal.color));
        g.drawString(font, title, cx - font.width(title) / 2, top + 3, argb(0xFF * a, 0xFFFFFFFF), true);
        int ly = top + 13;
        for (FormattedCharSequence line : sub) {
            g.drawString(font, line, cx - font.width(line) / 2, ly, argb(0xFF * a, 0xFFFFE8D0), true);
            ly += 10;
        }
    }

    /** Wrapped, centred text; returns the y under the last line. */
    private static int renderCentredLines(GuiGraphics g, Font font, Component text, int cx, int y, int maxW, int color,
                                          float alpha, int maxLines) {
        if (alpha <= 0.02F) {
            return y;
        }
        List<FormattedCharSequence> lines = font.split(text, maxW);
        int count = Math.min(maxLines, lines.size());
        for (int i = 0; i < count; i++) {
            FormattedCharSequence line = lines.get(i);
            int w = font.width(line);
            g.fill(cx - w / 2 - 3, y - 2, cx + w / 2 + 3, y + 9, argb(0x70 * alpha, 0xFF000000));
            g.drawString(font, line, cx - w / 2, y, argb(0xFF * alpha, color), true);
            y += 11;
        }
        return y;
    }

    // ---- drawing helpers -------------------------------------------------------------------------------------------

    private static void outline(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y + 1, x + 1, y + h - 1, color);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
    }

    private static void diamond(GuiGraphics g, int cx, int cy, int r, int color) {
        for (int dy = -r; dy <= r; dy++) {
            int half = r - Math.abs(dy);
            g.fill(cx - half, cy + dy, cx + half + 1, cy + dy + 1, color);
        }
    }

    private static FormattedCharSequence trim(Font font, Component text, int maxW) {
        if (font.width(text) <= maxW) {
            return text.getVisualOrderText();
        }
        // Cut at a word and mark the cut, so a label never ends on half a phrase that reads like a different order.
        List<FormattedCharSequence> lines = font.split(text, Math.max(1, maxW - font.width(ELLIPSIS)));
        return lines.isEmpty() ? FormattedCharSequence.EMPTY
                : FormattedCharSequence.composite(lines.get(0), FormattedCharSequence.forward(ELLIPSIS, Style.EMPTY));
    }

    /** Colour with its alpha replaced: {@code alpha} is 0..255 as a float, never below what the font still draws. */
    private static int argb(float alpha, int rgb) {
        int al = Mth.clamp(Math.round(alpha), 0, 255);
        if (al < 4) {
            // The font treats alpha below 4 as opaque; callers skip text that faint, fills just vanish.
            al = 0;
        }
        return (al << 24) | (rgb & 0xFFFFFF);
    }

    private static int darken(int rgb, float k) {
        int r = (int) (((rgb >> 16) & 0xFF) * k);
        int gr = (int) (((rgb >> 8) & 0xFF) * k);
        int b = (int) ((rgb & 0xFF) * k);
        return 0xFF000000 | (r << 16) | (gr << 8) | b;
    }

    private static int brighten(int rgb, float k) {
        int r = ((rgb >> 16) & 0xFF);
        int gr = ((rgb >> 8) & 0xFF);
        int b = (rgb & 0xFF);
        r = r + (int) ((255 - r) * k);
        gr = gr + (int) ((255 - gr) * k);
        b = b + (int) ((255 - b) * k);
        return 0xFF000000 | (r << 16) | (gr << 8) | b;
    }
}
