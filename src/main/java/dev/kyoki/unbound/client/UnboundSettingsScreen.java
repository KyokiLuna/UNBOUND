package dev.kyoki.unbound.client;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.option.OptionsScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.CyclingButtonWidget;
import net.minecraft.screen.ScreenTexts;
import net.minecraft.text.Text;

final class UnboundSettingsScreen extends Screen {
    private static final Text TITLE = Text.translatable("unbound.options.title");
    private final Screen parent;
    private final UnboundClientSettings settings;

    private UnboundSettingsScreen(Screen parent, UnboundClientSettings settings) {
        super(TITLE);
        this.parent = parent;
        this.settings = settings;
    }

    static void register(UnboundClientSettings settings) {
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (!(screen instanceof OptionsScreen)) return;
            var buttons = Screens.getButtons(screen);
            for (var widget : buttons) {
                if (!(widget instanceof ButtonWidget done) || !ScreenTexts.DONE.equals(done.getMessage())) continue;
                int y = done.getY();
                done.setWidth(150);
                done.setX(width / 2 + 5);
                buttons.add(ButtonWidget.builder(TITLE, button -> client.setScreen(new UnboundSettingsScreen(screen, settings)))
                        .dimensions(width / 2 - 155, y, 150, 20).build());
                return;
            }
        });
    }

    @Override protected void init() {
        int x = width / 2 - 100;
        int y = Math.max(42, height / 2 - 36);
        addDrawableChild(CyclingButtonWidget.onOffBuilder(settings.logicalF3())
                .build(x, y, 200, 20, Text.translatable("unbound.options.logical_f3"),
                        (button, enabled) -> settings.setLogicalF3(enabled)));
        addDrawableChild(CyclingButtonWidget.onOffBuilder(settings.coordinateOverlay())
                .build(x, y + 24, 200, 20, Text.translatable("unbound.options.coordinate_overlay"),
                        (button, enabled) -> settings.setCoordinateOverlay(enabled)));
        addDrawableChild(ButtonWidget.builder(ScreenTexts.DONE, button -> close()).dimensions(x, y + 54, 200, 20).build());
    }

    @Override public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        renderBackground(context);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 22, 0xFFFFFF);
        super.render(context, mouseX, mouseY, delta);
    }

    @Override public void close() {
        if (client != null) client.setScreen(parent);
    }
}
