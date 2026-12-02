package dev.kyoki.unbound.client;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.spatial.ExactDecimal;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import net.minecraft.util.Util;

/** Browse exact coordinate bits and export the selected axis on request. */
public final class CoordinateInspectorScreen extends Screen {
    private static final ExactInteger CLIPBOARD_CHARACTERS = ExactInteger.of(65_536);
    private static final AtomicBoolean EXPORTING = new AtomicBoolean();
    private final GameplayPosition position;
    private String exportStatus = "";
    private int axis;
    private ExactInteger first=ExactInteger.ZERO;
    private String bits;
    public CoordinateInspectorScreen(GameplayPosition position){super(Text.literal("Logical coordinates"));this.position=position;refresh();}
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
        addDrawableChild(ButtonWidget.builder(Text.literal("Copy exact coordinate"), button -> copyExact())
                .dimensions(x, height-24, 146, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Return"),button->close()).dimensions(x+155,height-24,146,20).build());
    }
    private void copyExact() {
        if (!EXPORTING.compareAndSet(false, true)) {
            exportStatus = "A coordinate export is already running.";
            return;
        }
        var value = ExactDecimal.of(value()).add(fraction());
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
                    game.keyboard.setClipboard(result.clipboard());
                    exportStatus = result.file() ? "Exact text saved. File path copied." : "Exact coordinate copied.";
                }));
    }

    private record Export(String clipboard, boolean file) { }

    private static Export export(ExactDecimal value, Path game) {
        Path file = null;
        try {
            if (value.textSizeBound().compareTo(CLIPBOARD_CHARACTERS) <= 0) {
                var text = new StringWriter();
                value.writeExactText(text);
                return new Export(text.toString(), false);
            }
            Path directory = Files.createDirectories(game.resolve("unbound-coordinates"));
            if (value.minimumTextSize().compareTo(ExactInteger.of(Files.getFileStore(directory).getUsableSpace())) > 0)
                throw new IOException("The exact decimal output exceeds available disk space");
            file = Files.createTempFile(directory, "coordinate-", ".txt");
            try (var out = Files.newBufferedWriter(file)) {
                value.writeExactText(out);
            }
            return new Export(file.toAbsolutePath().toString(), true);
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
