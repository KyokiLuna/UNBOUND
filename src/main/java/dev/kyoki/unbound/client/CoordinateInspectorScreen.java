package dev.kyoki.unbound.client;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.network.LogicalHudPacket;
import dev.kyoki.unbound.spatial.CoordinateText;
import dev.kyoki.unbound.spatial.ExactDecimal;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ConfirmScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import net.minecraft.util.Util;

/** Browse exact coordinate bits and export the selected axis on request. */
public final class CoordinateInspectorScreen extends Screen {
    private static final AtomicBoolean EXPORTING = new AtomicBoolean();
    private final GameplayPosition position;
    private final BooleanSupplier current;
    private String exportStatus = "";
    private int axis;
    private boolean preparingPaste;
    private CompletableFuture<Integer> pendingCopy;
    private ExactInteger first=ExactInteger.ZERO;
    private String bits;
    public CoordinateInspectorScreen(GameplayPosition position) {
        super(Text.literal("Logical coordinates"));
        this.position = position;
        var game = MinecraftClient.getInstance();
        var player = game.player;
        var world = game.world;
        var origin = UnboundClient.currentOrigin(game);
        current = () -> origin != null && game.player == player && game.world == world
                && UnboundClient.currentOrigin(game) == origin;
        refresh();
    }

    private boolean currentView() {
        if (current.getAsBoolean()) return true;
        exportStatus = "World changed. Open the inspector again.";
        return false;
    }
    private ExactInteger value(){return switch(axis){case 0->position.x().absoluteBlock();case 1->position.y().absoluteBlock();default->position.z().absoluteBlock();};}
    private ExactDecimal fraction(){return switch(axis){case 0->position.x().fraction();case 1->position.y().fraction();default->position.z().fraction();};}
    private void refresh(){bits=CoordinateViewport.bits(value().chartOffset(),first);}
    @Override protected void init(){
        int x=width/2-150;
        for(int i=0;i<3;i++){int selected=i;addDrawableChild(ButtonWidget.builder(Text.literal(new String[]{"X","Y","Z"}[i]),button->{axis=selected;first=ExactInteger.ZERO;refresh();}).dimensions(x+i*102,32,96,20).build());}
        addDrawableChild(ButtonWidget.builder(Text.literal("Low bits"),button->{first=ExactInteger.ZERO;refresh();}).dimensions(x,57,70,20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Previous"),button->{first=first.subtract(ExactInteger.of(CoordinateViewport.VISIBLE_BITS)).max(ExactInteger.ZERO);refresh();}).dimensions(x+77,57,70,20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Next"),button->{first=first.add(ExactInteger.of(CoordinateViewport.VISIBLE_BITS));refresh();}).dimensions(x+154,57,70,20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Top bits"),button->{first=value().chartOffset().abs().bitLength().subtract(ExactInteger.of(CoordinateViewport.VISIBLE_BITS)).max(ExactInteger.ZERO);refresh();}).dimensions(x+231,57,70,20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Copy axis"), button -> copyExact(axis))
                .dimensions(x, height-24, 58, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Copy XYZ"), button -> copyExact(CoordinateClipboard.XYZ))
                .dimensions(x+61, height-24, 58, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Paste"), button -> paste())
                .dimensions(x+122, height-24, 56, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Save axis"), button -> saveExact())
                .dimensions(x+181, height-24, 58, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Return"),button->close()).dimensions(x+242,height-24,58,20).build());
    }

    private void paste() {
        if (preparingPaste || !currentView()) return;
        var game = client;
        int selected = axis;
        var view = UnboundClient.currentView(game);
        String text;
        try { text = game.keyboard.getClipboard(); }
        catch (RuntimeException unavailable) {
            exportStatus = "Could not read the clipboard.";
            return;
        }
        preparingPaste = true;
        exportStatus = "Reading exact destination…";
        CompletableFuture.supplyAsync(() -> CoordinateText.paste(text, position, selected), Util.getIoWorkerExecutor())
                .whenCompleteAsync((point, failure) -> {
                    preparingPaste = false;
                    if (game.currentScreen != this) return;
                    if (failure != null) {
                        exportStatus = "Paste a copied axis, position or inspection.";
                        return;
                    }
                    if (!currentView()) return;
                    exportStatus = "";
                    String label = text.contains(" run unbound inspect ") ? "Teleport to inspected position only?"
                            : text.startsWith("/") ? "Teleport to copied XYZ?"
                            : "Replace " + "XYZ".charAt(selected) + " and teleport?";
                    var preview = String.join("\n", new LogicalHudPacket(point).displayLines(36));
                    game.setScreen(new ConfirmScreen(confirmed -> {
                        if (!current.getAsBoolean()) {
                            game.setScreen(null);
                        } else if (confirmed) {
                            game.setScreen(null);
                            CoordinatePasteClient.start(game, point, view);
                        } else {
                            game.setScreen(this);
                        }
                    }, Text.literal(label), Text.literal(preview), Text.literal("Teleport"), Text.literal("Cancel")));
                }, game);
    }
    @Override public void removed() {
        // Cancelling a paste confirmation can reopen this very same screen instance.
        var copy = pendingCopy;
        pendingCopy = null;
        if (copy != null) {
            copy.cancel(false);
            exportStatus = "";
        }
        super.removed();
    }

    private void copyExact(int selection) {
        if (pendingCopy != null || !currentView()) return;
        var game = client;
        String name = selection == CoordinateClipboard.XYZ ? "teleport command" : "XYZ".charAt(selection) + " coordinate";
        exportStatus = "Preparing exact " + name + "…";
        var copy = CoordinateClipboard.SHARED.copy(position, selection, Util.getIoWorkerExecutor(), game,
                () -> game.currentScreen == this && current.getAsBoolean(), game.keyboard::setClipboard, game.keyboard::getClipboard);
        pendingCopy = copy;
        copy.whenCompleteAsync((length, failure) -> {
            if (pendingCopy != copy) return;
            pendingCopy = null;
            exportStatus = failure != null ? "Could not verify coordinate copy. Do not paste."
                    : length > 256 ? "Exact text copied. Use Paste for long coordinates."
                    : "Exact " + name + " copied.";
        }, game);
    }

    private void saveExact() {
        var value = ExactDecimal.of(value()).add(fraction());
        if (!EXPORTING.compareAndSet(false, true)) {
            exportStatus = "A coordinate export is already running.";
            return;
        }
        var game = client;
        exportStatus = "Preparing exact coordinate…";
        CompletableFuture.supplyAsync(() -> export(value, game.runDirectory.toPath()), Util.getIoWorkerExecutor())
                .whenComplete((result, failure) -> game.execute(() -> {
                    EXPORTING.set(false);
                    if (failure != null) {
                        exportStatus = "Coordinate export failed. See the game log.";
                        Unbound.LOGGER.warn("Coordinate export failed", failure);
                        return;
                    }
                    exportStatus = "Saved in unbound-coordinates/" + result.getFileName();
                }));
    }

    private static Path export(ExactDecimal value, Path game) {
        Path file = null;
        try {
            Path directory = Files.createDirectories(game.resolve("unbound-coordinates"));
            if (value.minimumTextSize().compareTo(ExactInteger.of(Files.getFileStore(directory).getUsableSpace())) > 0)
                throw new IOException("The exact decimal output exceeds available disk space");
            file = Files.createTempFile(directory, "coordinate-", ".txt");
            try (var out = Files.newBufferedWriter(file)) {
                value.writeExactText(out);
            }
            return file;
        } catch (IOException | RuntimeException failure) {
            if (file != null) try { Files.deleteIfExists(file); }
            catch (IOException cleanup) { failure.addSuppressed(cleanup); }
            throw new java.util.concurrent.CompletionException(failure);
        }
    }

    @Override public void render(DrawContext context,int mouseX,int mouseY,float delta){
        renderBackground(context);context.drawCenteredTextWithShadow(textRenderer,title,width/2,18,0xFFFFFF);
        int left=Math.max(8,width/2-200),characters=Math.max(12,(width-2*left)/Math.max(1,textRenderer.getWidth("0")));
        draw(context,"Axis "+new String[]{"X","Y","Z"}[axis]+": "+value().summary(Math.max(12,characters-10)),left,90);
        draw(context,(value().isNamed()?"Offset floor sign: ":"Floor sign: ")+value().chartOffset().signum()
                +", fraction: "+fraction().summary(Math.max(12,characters-26)),left,102);
        draw(context,"First magnitude bit: "+first.summary(Math.max(12,characters-22)),left,114);
        draw(context,value().isNamed()?"Exact chart offset bits. TREE(3) digits unavailable."
                :"192 exact bits. Rows show the lowest bit index.",left,130);
        for(int row=0;row<6;row++){
            int begin=(5-row)*32;
            draw(context,first.add(ExactInteger.of(begin)).summary(12)+": "+bits.substring(row*32,row*32+32),left,145+row*11);
        }
        draw(context,exportStatus,left,height-37);
        super.render(context,mouseX,mouseY,delta);
    }
    private void draw(DrawContext context,String line,int x,int y){context.drawTextWithShadow(textRenderer,textRenderer.trimToWidth(line,Math.max(1,width-x-8)),x,y,0xE9E2FF);}
}
