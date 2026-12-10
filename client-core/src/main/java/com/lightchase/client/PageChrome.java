package com.lightchase.client;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.utils.viewport.Viewport;

import java.util.List;

/**
 * The parts every page shares: the masthead, the two rules, the chip row, the primary slab, the
 * underlined secondary actions and the footer line.
 *
 * <p>This exists because the same chrome was written twice, once for the lobby and once for the
 * field pages, and the second copy always drifts: a nudge to a chip inset or a rule weight has to be
 * repeated, and eventually it is not. Here the geometry lives in one place and a page only supplies
 * its words and its numbers. A page that wants a different accent should change this class, not
 * paint its own copy.
 *
 * <p>Drawing is split into two calls because the page owns the space between them: surfaces first
 * (rules, slabs, underlines), then the page's own content, then the text pass on top.
 */
final class PageChrome {

    /** One white block: a 19 label above a 30 value, the pair the lobby uses for room facts. */
    record Chip(String label, String value) {
    }

    /** Everything a page says through the chrome. */
    record Spec(String title, String kicker, List<Chip> chips, String primary,
                boolean primaryEnabled, String secondaryA, String secondaryB, String footer) {
    }

    static final float CHIP_H = 76f;
    static final float CHIP_W = 296f;
    static final float CHIP_GAP = 44f;

    private PageChrome() {
    }

    /** x of the first chip, so a page can assert the row without drawing it. */
    static float chipRowLeft(float worldWidth, int count) {
        return worldWidth - UiTheme.MARGIN - CHIP_W
                - (count - 1) * (CHIP_W + CHIP_GAP);
    }

    static float chipLeft(float worldWidth, int count, int index) {
        return chipRowLeft(worldWidth, count) + index * (CHIP_W + CHIP_GAP);
    }

    /** Top-based y of a chip. */
    static float chipTop() {
        return UiTheme.COL1_TOP;
    }

    /** x of the first underlined secondary action. */
    static float secondaryLeft() {
        return UiTheme.MARGIN + UiTheme.CTA_W + 96f;
    }

    /** True when the two pages would place the same element in the same place. */
    static boolean insidePrimary(float x, float y) {
        return x >= UiTheme.MARGIN && x <= UiTheme.MARGIN + UiTheme.CTA_W
                && y >= UiTheme.CTA_TOP && y <= UiTheme.CTA_TOP + UiTheme.CTA_H;
    }

    /** Rules, chips, the primary slab and the two underlines. Shapes must be in Filled mode. */
    static void drawSurfaces(ShapeRenderer shapes, Viewport ui, Spec spec) {
        float w = ui.getWorldWidth();
        UiDraw.rule(shapes, UiTheme.MARGIN, UiTheme.RULE_TOP, w - 2 * UiTheme.MARGIN);
        UiDraw.rule(shapes, UiTheme.MARGIN, UiTheme.RULE2_TOP, w - 2 * UiTheme.MARGIN);

        int count = spec.chips() == null ? 0 : spec.chips().size();
        for (int i = 0; i < count; i++) {
            ShapeKit.rounded(shapes, chipLeft(w, count, i), UiTheme.yFromTop(chipTop(), CHIP_H),
                    CHIP_W, CHIP_H, 18f, Color.WHITE);
        }

        if (!spec.primary().isEmpty()) {
            ShapeKit.rounded(shapes, UiTheme.MARGIN, UiTheme.yFromTop(UiTheme.CTA_TOP, UiTheme.CTA_H),
                    UiTheme.CTA_W, UiTheme.CTA_H, 8f,
                    spec.primaryEnabled() ? UiTheme.TEXT : UiTheme.FAINT);
        }
        if (!spec.secondaryA().isEmpty()) UiDraw.underline(shapes, secondaryLeft(), UiTheme.CTA_TOP + 34f, 132f);
        if (!spec.secondaryB().isEmpty()) UiDraw.underline(shapes, secondaryLeft() + 196f, UiTheme.CTA_TOP + 34f, 78f);
    }

    /** Masthead, chip words, button word, secondary words and the footer. Batch must be begun. */
    static void drawText(Batch batch, UiFonts fonts, Viewport ui, Spec spec) {
        float w = ui.getWorldWidth();
        UiDraw.text(batch, fonts.display, spec.title(), UiTheme.MARGIN, UiTheme.TITLE_TOP,
                UiTheme.TEXT, 1.5f);
        UiDraw.text(batch, fonts.cta, spec.kicker(), UiTheme.MARGIN, UiTheme.KICKER_TOP,
                UiTheme.ACCENT);

        int count = spec.chips() == null ? 0 : spec.chips().size();
        float pad = (CHIP_H - UiDraw.capHeight(fonts.mono) - UiDraw.capHeight(fonts.displaySmall)) / 3f;
        for (int i = 0; i < count; i++) {
            Chip chip = spec.chips().get(i);
            float x = chipLeft(w, count, i);
            float labelW = UiDraw.width(fonts.mono, chip.label(), 1f);
            UiDraw.text(batch, fonts.mono, chip.label(), x + (CHIP_W - labelW) / 2f,
                    chipTop() + pad, UiTheme.ON_LIGHT, 1f);
            float valueW = UiDraw.width(fonts.displaySmall, chip.value(), 0.5f);
            UiDraw.text(batch, fonts.displaySmall, chip.value(), x + (CHIP_W - valueW) / 2f,
                    chipTop() + pad * 2f + UiDraw.capHeight(fonts.mono), UiTheme.ON_LIGHT, 0.5f);
        }

        float primaryW = UiDraw.width(fonts.cta, spec.primary(), 1.5f);
        UiDraw.text(batch, fonts.cta, spec.primary(),
                UiTheme.MARGIN + (UiTheme.CTA_W - primaryW) / 2f, UiTheme.CTA_TOP + 16f,
                spec.primaryEnabled() ? UiTheme.ON_LIGHT : UiTheme.MUTED, 1.5f);

        UiDraw.text(batch, fonts.mono, spec.secondaryA(), secondaryLeft(), UiTheme.CTA_TOP + 16f,
                UiTheme.MUTED, 1f);
        UiDraw.text(batch, fonts.mono, spec.secondaryB(), secondaryLeft() + 196f,
                UiTheme.CTA_TOP + 16f, UiTheme.MUTED, 1f);

        if (spec.footer() != null && !spec.footer().isEmpty()) {
            UiDraw.text(batch, fonts.mono, spec.footer(), UiTheme.MARGIN, UiTheme.FOOTER_TOP,
                    UiTheme.ACCENT, 1f);
        }
    }
}
