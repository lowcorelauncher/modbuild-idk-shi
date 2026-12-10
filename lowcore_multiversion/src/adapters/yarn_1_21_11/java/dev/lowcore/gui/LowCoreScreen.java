package dev.lowcore.gui;

import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.input.CharInput;
import net.minecraft.client.input.KeyInput;
import net.minecraft.text.Text;

import java.nio.file.Path;
import java.util.List;

/** Bridges the 1.21.11 input records to LowCore's virtual handlers. */
public abstract class LowCoreScreen extends Screen {
    protected LowCoreScreen(Text title) {
        super(title);
    }

    protected void renderWorldPanorama(DrawContext ctx, float delta) {
        this.renderPanoramaBackground(ctx, delta);
    }

    protected boolean onMouseClicked(double mouseX, double mouseY, int button) {
        return false;
    }

    protected boolean onMouseReleased(double mouseX, double mouseY, int button) {
        return false;
    }

    protected boolean onMouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        return false;
    }

    protected boolean onMouseScrolled(double mouseX, double mouseY, double verticalAmount) {
        return false;
    }

    protected boolean onMouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        return onMouseScrolled(mouseX, mouseY, verticalAmount);
    }

    protected boolean onKeyPressed(int keyCode, int scanCode, int modifiers) {
        return false;
    }

    protected boolean onCharTyped(char chr, int modifiers) {
        return false;
    }

    protected boolean onFileDrop(List<Path> paths) {
        return false;
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        return onMouseClicked(click.x(), click.y(), click.button());
    }

    @Override
    public boolean mouseReleased(Click click) {
        return onMouseReleased(click.x(), click.y(), click.button());
    }

    @Override
    public boolean mouseDragged(Click click, double deltaX, double deltaY) {
        return onMouseDragged(click.x(), click.y(), click.button(), deltaX, deltaY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        return onMouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        return onKeyPressed(input.key(), input.scancode(), input.modifiers());
    }

    @Override
    public boolean charTyped(CharInput input) {
        return onCharTyped((char) input.codepoint(), input.modifiers());
    }

    @Override
    public void onFilesDropped(List<Path> paths) {
        if (!onFileDrop(paths)) super.onFilesDropped(paths);
    }
}
