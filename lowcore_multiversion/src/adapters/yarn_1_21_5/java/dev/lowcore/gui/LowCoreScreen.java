package dev.lowcore.gui;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

import java.nio.file.Path;
import java.util.List;

public abstract class LowCoreScreen extends Screen {
    protected LowCoreScreen(Text title) {
        super(title);
    }

    protected void renderWorldPanorama(DrawContext ctx, float delta) {
        this.renderPanoramaBackground(ctx, delta);
    }

    protected boolean onMouseClicked(double mouseX, double mouseY, int button) { return false; }
    protected boolean onMouseReleased(double mouseX, double mouseY, int button) { return false; }
    protected boolean onMouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) { return false; }
    protected boolean onMouseScrolled(double mouseX, double mouseY, double verticalAmount) { return false; }
    protected boolean onMouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        return onMouseScrolled(mouseX, mouseY, verticalAmount);
    }
    protected boolean onKeyPressed(int keyCode, int scanCode, int modifiers) { return false; }
    protected boolean onCharTyped(char chr, int modifiers) { return false; }
    protected boolean onFileDrop(List<Path> paths) { return false; }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        return onMouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        return onMouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        return onMouseDragged(mouseX, mouseY, button, deltaX, deltaY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        return onMouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        return onKeyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        return onCharTyped(chr, modifiers);
    }

    @Override
    public void onFilesDropped(List<Path> paths) {
        if (!onFileDrop(paths)) super.onFilesDropped(paths);
    }
}
