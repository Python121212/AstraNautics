package com.astranautics.client;

import com.astranautics.item.GlueItem;
import com.astranautics.network.PhysicsNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;

/**
 * The glue's two ways of painting, picked with sneak + right-click.
 *
 * <p>Both are in the mod because they answer different questions. <b>Range</b> is the original's
 * Super Glue: two clicks define a box, and only what reaches an end of that box is glued - exact,
 * and what a player coming from Create expects. <b>Brush</b> is one click on a corner and it paints
 * the blocks that follow the shape - faster when a build is going up stroke by stroke.</p>
 *
 * <p>The current mode lives in the item's NBT, so this screen only reads it and sends the choice
 * back; the server is what writes it.</p>
 */
public class GlueModeScreen extends Screen {
    private static final int COLOR_PANEL = 0xE8141419;
    private static final int COLOR_BORDER = 0xFF2C2C38;
    private static final int COLOR_ACTIVE = 0xFF5CC8F5;
    private static final int COLOR_TEXT = 0xFFC6C6CE;
    private static final int COLOR_DIM = 0xFF87878F;
    private static final int COLOR_HOVER = 0xFF1F1F27;

    private static final int ROW_W = 240;
    private static final int ROW_H = 44;

    private final int current;
    private int rowTop;

    private GlueModeScreen(int current) {
        super(Component.translatable("screen.astranautics.glue_mode"));
        this.current = current;
    }

    /** Opens the picker on the client, showing the mode the stack is on. */
    public static void open(int current) {
        Minecraft.getInstance().setScreen(new GlueModeScreen(current));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        this.rowTop = this.height / 2 - ROW_H;
    }

    private int rowLeft() {
        return this.width / 2 - ROW_W / 2;
    }

    private boolean inside(double mouseX, double mouseY, int row) {
        int left = rowLeft();
        int top = this.rowTop + row * (ROW_H + 8);
        return mouseX >= left && mouseX <= left + ROW_W && mouseY >= top && mouseY <= top + ROW_H;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            for (int row = 0; row < 2; row++) {
                if (inside(mouseX, mouseY, row)) {
                    int mode = row == 0 ? GlueItem.MODE_RANGE : GlueItem.MODE_BRUSH;
                    PhysicsNetwork.CHANNEL.sendToServer(new PhysicsNetwork.SetGlueMode(mode));
                    Minecraft.getInstance().getSoundManager()
                            .play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
                    this.onClose();
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        int left = rowLeft();
        graphics.fill(left - 8, this.rowTop - 40, left + ROW_W + 8,
                this.rowTop + 2 * (ROW_H + 8) + 24, COLOR_PANEL);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, this.rowTop - 32,
                COLOR_TEXT);

        for (int row = 0; row < 2; row++) {
            int mode = row == 0 ? GlueItem.MODE_RANGE : GlueItem.MODE_BRUSH;
            int top = this.rowTop + row * (ROW_H + 8);
            boolean active = mode == this.current;
            boolean hovered = inside(mouseX, mouseY, row);
            graphics.fill(left, top, left + ROW_W, top + ROW_H, hovered ? COLOR_HOVER : 0x00000000);
            graphics.renderOutline(left, top, ROW_W, ROW_H, active ? COLOR_ACTIVE : COLOR_BORDER);
            graphics.drawString(this.font, Component.translatable(GlueItem.modeName(mode)),
                    left + 10, top + 8, active ? COLOR_ACTIVE : COLOR_TEXT, false);
            graphics.drawString(this.font,
                    Component.translatable(GlueItem.modeName(mode) + ".desc"),
                    left + 10, top + 22, COLOR_DIM, false);
        }

        graphics.drawCenteredString(this.font,
                Component.translatable("screen.astranautics.glue_mode.hint"),
                this.width / 2, this.rowTop + 2 * (ROW_H + 8) + 4, COLOR_DIM);
        super.render(graphics, mouseX, mouseY, partialTick);
    }
}
