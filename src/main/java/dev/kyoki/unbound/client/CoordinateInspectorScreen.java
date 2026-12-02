package dev.kyoki.unbound.client;

import dev.kyoki.unbound.spatial.ExactDecimal;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GameplayPosition;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

/** Exact integer bits at an unbounded cursor; no coordinate is expanded into a whole decimal string. */
public final class CoordinateInspectorScreen extends Screen {
    private final GameplayPosition position;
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
        addDrawableChild(ButtonWidget.builder(Text.literal("Return"),button->close()).dimensions(width/2-50,height-24,100,20).build());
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
        super.render(context,mouseX,mouseY,delta);
    }
    private void draw(DrawContext context,String line,int x,int y){context.drawTextWithShadow(textRenderer,textRenderer.trimToWidth(line,Math.max(1,width-x-8)),x,y,0xE9E2FF);}
}
