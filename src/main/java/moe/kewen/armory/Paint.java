package moe.kewen.armory;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

final class Paint {
    private Paint() {}
    static final int BG=0xFA0B111A, RAISED=0xFF141E2B, INSET=0xFF0C141F, MUTE=0xFF95A7BC,
            LINE=0xFF29394A, INK=0xFFF3F8FF, MINT=0xFF57EAC2, SEL=0xFF163B3C, HOVER=0xFF243649,
            RED=0xFFFF6875, BLUE=0xFF5ABEFF, AMBER=0xFFFFC775;
    static void rect(GuiGraphics g,int x,int y,int w,int h,int color) {
        if (w>0 && h>0) g.fill(x,y,x+w,y+h,color);
    }
    static String clip(Font f,String s,int w) {
        if (f.width(s)<=w) return s;
        return f.plainSubstrByWidth(s,Math.max(0,w-7))+"..";
    }
    static void text(GuiGraphics g,Font f,String s,int x,int y,int color) { g.drawString(f,s,x,y,color,false); }
    static void right(GuiGraphics g,Font f,String s,int x,int y,int color) { text(g,f,s,x-f.width(s),y,color); }
    static void center(GuiGraphics g,Font f,String s,int x,int y,int color) { text(g,f,s,x-f.width(s)/2,y,color); }
    static void scale(GuiGraphics g,Font f,String s,int cx,int y,float scale,int color) {
        g.pose().pushPose();
        g.pose().translate(cx,y,0);g.pose().scale(scale,scale,1);
        center(g,f,s,0,0,color);
        g.pose().popPose();
    }
    static boolean hit(double mx,double my,int x,int y,int w,int h) {
        return mx>=x && my>=y && mx<x+w && my<y+h;
    }
}
