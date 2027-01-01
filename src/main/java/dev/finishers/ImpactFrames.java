package dev.finishers;

import dev.finishers.mixin.GameRendererInvoker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.Identifier;

/** Black and white impact frames on the biggest hit, plus cinematic bars. */
final class ImpactFrames {
    static boolean flashes = true;
    private static final Identifier NORMAL = Identifier.fromNamespaceAndPath("finishers", "impact_a");
    private static final Identifier INVERTED = Identifier.fromNamespaceAndPath("finishers", "impact_b");
    private static final int LENGTH = 6;
    private static int left, bars;

    static void hit() {
        bars = 30;
        if (flashes) {
            left = LENGTH;
            show(NORMAL);
        }
    }

    /** Swaps between the two looks every two ticks, then restores the normal view. */
    static void tick() {
        if (bars > 0) bars--;
        if (left == 0) return;
        left--;
        if (left == 4) show(INVERTED);
        else if (left == 2) show(NORMAL);
        else if (left == 0) Minecraft.getInstance().gameRenderer.clearPostEffect();
    }

    static void clear() {
        if (left > 0) Minecraft.getInstance().gameRenderer.clearPostEffect();
        left = 0;
        bars = 0;
    }

    private static void show(Identifier id) {
        ((GameRendererInvoker) Minecraft.getInstance().gameRenderer).finishers$setPostEffect(id);
    }

    static void render(GuiGraphics g) {
        if (bars == 0) return;
        int w = g.guiWidth(), h = g.guiHeight();
        int size = h / 9 * Math.min(bars, 5) / 5;
        g.fill(0, 0, w, size, 0xFF000000);
        g.fill(0, h - size, w, h, 0xFF000000);
    }
}
