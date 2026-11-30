package com.astranautics.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.math.Axis;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The "ponder" window, laid out the way Create's ponder is laid out: the item is the subject of
 * a small scene rather than a picture in a card.
 *
 * <ul>
 *     <li><b>Top left</b>: the chapter icon and, under a small "Pondering about...", the name of
 *     the block being explained.</li>
 *     <li><b>Left rail</b>: every block that has a ponder, as icons; click one to jump to it.</li>
 *     <li><b>Stage</b>: a checkered platform on which the entry acts out its own loop - the
 *     propeller turning with sails for blades, the anchor dropping and stopping the shaft, and so
 *     on - with the page's text floating beside it the way Create floats storyboard text over a
 *     scene.</li>
 *     <li><b>Bottom</b>: a progress bar and three buttons - previous page, replay from the first
 *     page, next page.</li>
 * </ul>
 *
 * <p>The text itself is unchanged: it comes from the language files, so a Japanese client reads
 * exactly what the entries say.</p>
 */
public class PonderScreen extends Screen {
    private static final int DIM = 0xB4000000;

    private static final int PANEL = 0xD8101016;
    private static final int PANEL_HOVER = 0xFF23232C;
    private static final int EDGE = 0xFF3C3C48;
    private static final int EDGE_LIGHT = 0xFF55555F;

    private static final int ACCENT = 0xFF5CC8F5;
    private static final int INK = 0xFFF0F0F5;
    private static final int BODY = 0xFFB9B9C4;
    private static final int SUBTLE = 0xFF8A8A96;

    private static final int PLATFORM_LIGHT = 0xFFF1F1F4;
    private static final int PLATFORM_DARK = 0xFFBDBDC8;
    private static final int PLATFORM_SIDE = 0xFF7E7E8A;
    private static final int PLATFORM_RIM = 0xFFFFFFFF;
    private static final int SHADOW = 0x55000000;

    /** Tiles per side on the platform top, the way a ponder stage is tiled. */
    private static final int CHECKER = 4;

    private static final int LINE = 11;
    private static final int HEADER_ICON = 22;
    private static final int RAIL_ICON = 18;
    private static final int RAIL_STEP = 23;
    private static final int BUTTON = 20;

    /** A rectangle the mouse can hit; filled in while rendering, read back on click. */
    private record Hit(int x, int y, int w, int h) {
        boolean contains(double mouseX, double mouseY) {
            return mouseX >= this.x && mouseX < this.x + this.w
                    && mouseY >= this.y && mouseY < this.y + this.h;
        }
    }

    private PonderEntry entry;
    private Component heading;
    private ItemStack stack;
    private int page;
    /** When the current loop started, so replay can send it back to its first frame. */
    private long startedAt = System.currentTimeMillis();

    /** Scratch for the tile boundaries of one scanline, reused every frame. */
    private final int[] cuts = new int[CHECKER * 2];

    private final List<Hit> railHits = new ArrayList<>();
    private final List<Item> railItems = new ArrayList<>();
    private final List<Hit> controlHits = new ArrayList<>();

    public PonderScreen(PonderEntry entry, ItemStack stack) {
        super(entry.title());
        this.entry = entry;
        this.heading = entry.title();
        this.stack = stack.copy();
        this.stack.setCount(1);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        graphics.fill(0, 0, this.width, this.height, DIM);

        // A scene needs a stage: the platform is about four and a half blocks across, so a
        // contraption of a few blocks fits on it, and the controls live under it.
        int halfW = Math.max(60, Math.min(180, this.width / 4));
        int halfH = halfW / 2;
        int slab = Math.max(8, halfH / 4);
        int centerX = this.width / 2;
        int platformY = this.height - 55 - halfH - slab;
        float unit = halfW * 0.44F;

        this.railHits.clear();
        this.railItems.clear();
        this.controlHits.clear();

        this.renderHeader(graphics);
        this.renderRail(graphics, mouseX, mouseY);
        this.renderPlatform(graphics, centerX, platformY, halfW, halfH, slab);
        this.renderScene(graphics, centerX, platformY, unit);
        // The text hangs just above the platform's top point, beside the block, the way a
        // ponder floats its storyboard text next to the contraption.
        this.renderCaption(graphics, centerX + halfW - 18, platformY - halfH - 8);
        this.renderControls(graphics, mouseX, mouseY);

        String hint = Component.translatable("ponder.astranautics.hint", "\u2190 \u2192").getString();
        graphics.drawString(this.font, hint, 10, this.height - 11, SUBTLE, false);
        String counter = (this.page + 1) + " / " + this.entry.pageCount();
        graphics.drawString(this.font, counter, this.width - 10 - this.font.width(counter),
                this.height - 11, SUBTLE, false);

        super.render(graphics, mouseX, mouseY, partialTick);
    }

    // ------------------------------------------------------------------ header

    private void renderHeader(GuiGraphics graphics) {
        graphics.fill(10, 8, 10 + HEADER_ICON, 8 + HEADER_ICON, PANEL);
        this.frame(graphics, 10, 8, HEADER_ICON, HEADER_ICON, SUBTLE);
        graphics.renderItem(this.stack, 13, 11);

        graphics.drawString(this.font, Component.translatable("ponder.astranautics.ui.pondering"),
                10 + HEADER_ICON + 8, 11, SUBTLE, false);
        graphics.drawString(this.font,
                this.heading.copy().withStyle(ChatFormatting.BOLD),
                10 + HEADER_ICON + 8, 22, INK, false);
    }

    /**
     * The rail of every ponder in the mod, so the window is also the index - one icon per block,
     * scrolling with the current entry kept in view.
     */
    private void renderRail(GuiGraphics graphics, int mouseX, int mouseY) {
        Map<Item, PonderEntry> entries = PonderRegistry.entries();
        if (entries.isEmpty()) {
            return;
        }
        List<Item> items = new ArrayList<>(entries.keySet());
        int top = 40;
        int room = Math.max(1, (this.height - top - 70) / RAIL_STEP);
        int visible = Math.min(items.size(), room);
        int current = items.indexOf(this.stack.getItem());
        int start = current < 0 ? 0 : Math.max(0, Math.min(current - visible / 2, items.size() - visible));

        for (int i = 0; i < visible; i++) {
            int index = start + i;
            Item item = items.get(index);
            int x = 10;
            int y = top + i * RAIL_STEP;
            boolean here = index == current;
            boolean hover = mouseX >= x && mouseX < x + RAIL_ICON && mouseY >= y && mouseY < y + RAIL_ICON;
            graphics.fill(x, y, x + RAIL_ICON, y + RAIL_ICON, here ? 0xFF1E2A33 : (hover ? PANEL_HOVER : PANEL));
            if (here) {
                this.frame(graphics, x, y, RAIL_ICON, RAIL_ICON, ACCENT);
            } else {
                this.frame(graphics, x, y, RAIL_ICON, RAIL_ICON, EDGE);
            }
            graphics.renderItem(new ItemStack(item), x + 1, y + 1);
            this.railHits.add(new Hit(x, y, RAIL_ICON, RAIL_ICON));
            this.railItems.add(item);
        }
    }

    // ------------------------------------------------------------------- scene

    /**
     * The stage: an isometric square with a two-tone checker top and a visible edge, drawn as
     * horizontal spans so it needs no texture of its own.
     */
    private void renderPlatform(GuiGraphics graphics, int cx, int cy, int halfW, int halfH, int slab) {
        // A soft shadow on the air under the platform, so it reads as a floating island.
        this.diamond(graphics, cx, cy + slab + 6, (int) (halfW * 0.92F), (int) (halfH * 0.92F), SHADOW);
        // The slab first, one step lower, so its edge shows around the bottom of the top face.
        this.diamond(graphics, cx, cy + slab, halfW, halfH, PLATFORM_SIDE);
        this.diamond(graphics, cx, cy, halfW, halfH, PLATFORM_LIGHT);

        // The tile grid, in platform space: the boundaries are the two families of diagonals
        // u + v = const and u - v = const, so on a scanline they sit at halfW * (offset -+ v).
        // Walking left to right, every boundary crossed flips the tile colour.
        for (int dy = -halfH; dy < halfH; dy++) {
            int span = Math.round(halfW * (1.0F - Math.abs(dy) / (float) halfH));
            if (span <= 0) {
                continue;
            }
            float v = dy / (float) halfH;
            int left = cx - span;
            int right = cx + span;
            int y = cy + dy;

            int count = 0;
            for (int k = 1; k < CHECKER; k++) {
                float offset = (2 * k - CHECKER) / (float) CHECKER;
                int first = cx + Math.round(halfW * (offset - v));
                int second = cx + Math.round(halfW * (offset + v));
                if (first > left && first < right) {
                    this.cuts[count++] = first;
                }
                if (second > left && second < right) {
                    this.cuts[count++] = second;
                }
            }
            for (int i = 1; i < count; i++) {
                int value = this.cuts[i];
                int j = i - 1;
                while (j >= 0 && this.cuts[j] > value) {
                    this.cuts[j + 1] = this.cuts[j];
                    j--;
                }
                this.cuts[j + 1] = value;
            }

            float u0 = -(1.0F - Math.abs(v));
            int parity = (int) (Math.floor(u0 + v + 1.0F) + Math.floor(u0 - v + 1.0F)) & 1;
            int from = left;
            for (int i = 0; i < count; i++) {
                int to = this.cuts[i];
                if (to > from) {
                    graphics.fill(from, y, to, y + 1, parity == 0 ? PLATFORM_LIGHT : PLATFORM_DARK);
                }
                from = to;
                parity ^= 1;
            }
            if (right > from) {
                graphics.fill(from, y, right, y + 1, parity == 0 ? PLATFORM_LIGHT : PLATFORM_DARK);
            }
        }
        // Light catching the two upper edges, which is what makes the block look planted.
        for (int dy = -halfH; dy <= 0; dy++) {
            int span = Math.round(halfW * (1.0F - Math.abs(dy) / (float) halfH));
            if (span > 1) {
                graphics.fill(cx - span, cy + dy, cx - span + 2, cy + dy + 1, PLATFORM_RIM);
                graphics.fill(cx + span - 2, cy + dy, cx + span, cy + dy + 1, PLATFORM_RIM);
            }
        }
    }

    private void diamond(GuiGraphics graphics, int cx, int cy, int halfW, int halfH, int color) {
        for (int dy = -halfH; dy < halfH; dy++) {
            int span = Math.round(halfW * (1.0F - Math.abs(dy) / (float) halfH));
            if (span > 0) {
                graphics.fill(cx - span, cy + dy, cx + span, cy + dy + 1, color);
            }
        }
    }

    /**
     * Plays one frame of the entry's loop on the platform.
     *
     * <p>The camera is fixed at a three quarter view and every block of the scene is drawn with
     * the block renderer, so what the player sees is the real model, animated the way the block
     * is meant to be used.</p>
     */
    private void renderScene(GuiGraphics graphics, int cx, int cy, float size) {
        // A soft shadow under the contraption keeps it from looking pasted on.
        this.diamond(graphics, cx, cy - 1, (int) (size * 1.45F), Math.max(3, (int) (size * 0.72F)), SHADOW);

        long elapsed = Math.max(0L, System.currentTimeMillis() - this.startedAt);
        float phase = (elapsed % PonderScenes.CYCLE_MS) / (float) PonderScenes.CYCLE_MS;
        List<PonderScenes.Actor> actors = PonderScenes.actors(this.entry.itemId(), phase);
        if (actors.isEmpty()) {
            graphics.pose().pushPose();
            graphics.pose().translate(cx - size / 2.0F, cy - size - size / 4.0F, 150.0F);
            graphics.pose().scale(size / 16.0F, size / 16.0F, 1.0F);
            graphics.renderItem(this.stack, 0, 0);
            graphics.pose().popPose();
            return;
        }

        RenderSystem.enableDepthTest();
        RenderSystem.disableCull();
        graphics.pose().pushPose();
        graphics.pose().translate(cx, cy, 200.0F);
        graphics.pose().scale(size, -size, size);
        graphics.pose().mulPose(Axis.XP.rotationDegrees(26.0F));
        graphics.pose().mulPose(Axis.YP.rotationDegrees(-45.0F));
        for (PonderScenes.Actor actor : actors) {
            graphics.pose().pushPose();
            graphics.pose().translate((float) actor.x(), (float) actor.y(), (float) actor.z());
            if (actor.yaw() != 0.0D) {
                graphics.pose().mulPose(Axis.YP.rotationDegrees((float) actor.yaw()));
            }
            if (actor.pitch() != 0.0D) {
                graphics.pose().mulPose(Axis.XP.rotationDegrees((float) actor.pitch()));
            }
            if (actor.roll() != 0.0D) {
                graphics.pose().mulPose(Axis.ZP.rotationDegrees((float) actor.roll()));
            }
            graphics.pose().translate(-0.5F, -0.5F, -0.5F);
            Minecraft.getInstance().getBlockRenderer().renderSingleBlock(actor.state(), graphics.pose(),
                    graphics.bufferSource(), 0xF000F0, OverlayTexture.NO_OVERLAY);
            graphics.pose().popPose();
        }
        graphics.flush();
        graphics.pose().popPose();
        RenderSystem.enableCull();
    }

    /**
     * The page's text, floating beside the block like storyboard text over a ponder scene.
     *
     * @param bottom the lowest pixel the box may reach - the top of the platform
     */
    private void renderCaption(GuiGraphics graphics, int x, int bottom) {
        PonderEntry.Page current = this.currentPage();
        int pad = 7;
        int boxW = Math.min(214, Math.max(120, this.width - x - 10));
        if (x + boxW > this.width - 10) {
            x = Math.max(34, this.width - 10 - boxW);
        }
        if (x < 10) {
            x = 10;
        }
        List<FormattedCharSequence> heading = this.font.split(
                current.title().copy().withStyle(ChatFormatting.BOLD), boxW - pad * 2);
        List<FormattedCharSequence> body = this.font.split(rich(current.body()), boxW - pad * 2);

        int headHeight = pad * 2 + heading.size() * LINE;
        int lines = Math.min(body.size(), Math.max(0, (bottom - 38 - headHeight - 3) / LINE));
        int boxH = headHeight + (lines > 0 ? 3 + lines * LINE : 0);
        int y = Math.max(38, bottom - boxH);

        graphics.fill(x, y, x + boxW, y + boxH, PANEL);
        this.frame(graphics, x, y, boxW, boxH, EDGE_LIGHT);
        graphics.fill(x, y, x + 2, y + boxH, ACCENT);

        int lineY = y + pad;
        for (FormattedCharSequence line : heading) {
            graphics.drawString(this.font, line, x + pad, lineY, INK, false);
            lineY += LINE;
        }
        lineY += 3;
        for (int i = 0; i < lines; i++) {
            graphics.drawString(this.font, body.get(i), x + pad, lineY, BODY, false);
            lineY += LINE;
        }
    }

    // ---------------------------------------------------------------- controls

    private void renderControls(GuiGraphics graphics, int mouseX, int mouseY) {
        int total = BUTTON * 3 + 12;
        int x = (this.width - total) / 2;
        int y = this.height - 25;

        graphics.fill(x, y - 9, x + total, y - 7, 0xFF26262E);
        float progress = (this.page + 1) / (float) Math.max(1, this.entry.pageCount());
        int filled = Math.max(1, Math.round(total * progress));
        graphics.fill(x, y - 9, x + filled, y - 7, ACCENT);

        for (int i = 0; i < 3; i++) {
            int bx = x + i * (BUTTON + 6);
            boolean hover = mouseX >= bx && mouseX < bx + BUTTON && mouseY >= y && mouseY < y + BUTTON;
            graphics.fill(bx, y, bx + BUTTON, y + BUTTON, hover ? PANEL_HOVER : PANEL);
            graphics.fill(bx, y, bx + BUTTON, y + 1, hover ? ACCENT : EDGE_LIGHT);
            graphics.fill(bx, y + BUTTON - 1, bx + BUTTON, y + BUTTON, EDGE);
            this.controlHits.add(new Hit(bx, y, BUTTON, BUTTON));

            int icon = hover ? INK : BODY;
            if (i == 0) {
                arrow(graphics, bx + 6, y + BUTTON / 2, 9, false, icon);
            } else if (i == 1) {
                ring(graphics, bx + BUTTON / 2, y + BUTTON / 2, 5, icon);
            } else {
                arrow(graphics, bx + BUTTON - 6, y + BUTTON / 2, 9, true, icon);
            }
        }

        // Say what the hovered button does rather than leaving icons to be guessed.
        for (int i = 0; i < this.controlHits.size(); i++) {
            Hit hit = this.controlHits.get(i);
            if (hit.contains(mouseX, mouseY)) {
                String key = i == 0 ? "ponder.astranautics.ui.prev"
                        : i == 1 ? "ponder.astranautics.ui.replay" : "ponder.astranautics.ui.next";
                graphics.renderTooltip(this.font, Component.translatable(key), mouseX, mouseY);
                break;
            }
        }
    }

    private static void arrow(GuiGraphics graphics, int tip, int centerY, int size, boolean right, int color) {
        for (int i = 0; i < size; i++) {
            int half = i * (size / 2) / Math.max(1, size - 1);
            int x = right ? tip + i : tip - i - 1;
            graphics.fill(x, centerY - half, x + 1, centerY + half + 1, color);
        }
    }

    /** A ring with a gap on the right, read as "back to the start". */
    private static void ring(GuiGraphics graphics, int cx, int cy, int radius, int color) {
        for (int angle = 30; angle <= 330; angle += 12) {
            double radians = Math.toRadians(angle);
            int px = cx + (int) Math.round(Math.cos(radians) * radius);
            int py = cy + (int) Math.round(Math.sin(radians) * radius);
            graphics.fill(px, py, px + 2, py + 2, color);
        }
    }

    private void frame(GuiGraphics graphics, int x, int y, int w, int h, int color) {
        graphics.fill(x, y, x + w, y + 1, color);
        graphics.fill(x, y + h - 1, x + w, y + h, color);
        graphics.fill(x, y, x + 1, y + h, color);
        graphics.fill(x + w - 1, y, x + w, y + h, color);
    }

    // ------------------------------------------------------------------- input

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            for (int i = 0; i < this.railHits.size(); i++) {
                if (this.railHits.get(i).contains(mouseX, mouseY)) {
                    this.open(this.railItems.get(i));
                    return true;
                }
            }
            if (this.controlHits.size() == 3) {
                if (this.controlHits.get(0).contains(mouseX, mouseY)) {
                    this.turnPage(-1);
                    return true;
                }
                if (this.controlHits.get(1).contains(mouseX, mouseY)) {
                    this.restart();
                    return true;
                }
                if (this.controlHits.get(2).contains(mouseX, mouseY)) {
                    this.turnPage(1);
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /** Switches the window to another block's ponder. */
    private void open(Item item) {
        PonderEntry other = PonderRegistry.entries().get(item);
        if (other == null || other == this.entry) {
            return;
        }
        this.entry = other;
        this.stack = new ItemStack(item);
        this.page = 0;
        this.startedAt = System.currentTimeMillis();
        this.heading = other.title();
        if (this.minecraft != null) {
            this.minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        }
    }

    private void restart() {
        this.page = 0;
        this.startedAt = System.currentTimeMillis();
        if (this.minecraft != null) {
            this.minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_RIGHT || keyCode == GLFW.GLFW_KEY_DOWN) {
            this.turnPage(1);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_LEFT || keyCode == GLFW.GLFW_KEY_UP) {
            this.turnPage(-1);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_R) {
            this.restart();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (delta != 0.0D) {
            this.turnPage(delta > 0.0D ? 1 : -1);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    /** Wraps around, so a two page entry is one key press each way. */
    private boolean turnPage(int step) {
        int count = this.entry.pageCount();
        if (count <= 1) {
            return false;
        }
        this.page = Math.floorMod(this.page + step, count);
        if (this.minecraft != null) {
            this.minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 1.0F));
        }
        return true;
    }

    // ------------------------------------------------------------------ helpers

    private PonderEntry.Page currentPage() {
        return this.entry.pages().get(Math.min(this.page, this.entry.pageCount() - 1));
    }

    /**
     * Turns the language text into styled text: {@code **like this**} is drawn bold and bright,
     * which is how the entries mark the word that matters.
     */
    private static Component rich(Component source) {
        String text = source.getString();
        MutableComponent result = Component.empty();
        int index = 0;
        boolean bold = false;
        while (index <= text.length()) {
            int next = text.indexOf("**", index);
            String part = next < 0 ? text.substring(index) : text.substring(index, next);
            if (!part.isEmpty()) {
                result.append(bold
                        ? Component.literal(part).withStyle(ChatFormatting.BOLD)
                        : Component.literal(part));
            }
            if (next < 0) {
                break;
            }
            bold = !bold;
            index = next + 2;
        }
        return result;
    }
}
