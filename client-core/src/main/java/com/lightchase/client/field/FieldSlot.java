package com.lightchase.client.field;

/**
 * One of the three action slots at the bottom of the drawing screen.
 *
 * <p>A slot's word must never jump: it fades out, changes, and fades back in. The whole of that is
 * two numbers and a string, kept here so the page cannot get it wrong in six different places.
 */
public final class FieldSlot {

    private static final float FADE_OUT = 0.14f;
    private static final float FADE_IN = 0.22f;

    private String shown;
    private String pending;
    private float alpha = 1f;
    private boolean fadingOut;

    public FieldSlot(String initial) {
        this.shown = initial;
        this.pending = initial;
    }

    /** What to draw, which is the old word until the fade has finished. */
    public String label() {
        return shown;
    }

    public float alpha() {
        return alpha;
    }

    public boolean enabled = true;

    /** Asks for a new word; it only appears once the old one has faded away. */
    public void want(String next) {
        if (next == null || next.equals(pending)) {
            return;
        }
        pending = next;
        fadingOut = true;
    }

    /**
     * Advances the fade.
     *
     * @param deltaSeconds frame time
     */
    public void tick(float deltaSeconds) {
        if (fadingOut) {
            alpha = Math.max(0f, alpha - deltaSeconds / FADE_OUT);
            if (alpha <= 0f) {
                shown = pending;                 // swap while nothing is visible
                fadingOut = false;
            }
        } else if (!shown.equals(pending)) {
            fadingOut = true;
        } else if (alpha < 1f) {
            alpha = Math.min(1f, alpha + deltaSeconds / FADE_IN);
        }
    }
}
