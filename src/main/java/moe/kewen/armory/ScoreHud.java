package moe.kewen.armory;

import moe.kewen.protocol.Wire;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import java.util.*;
import static moe.kewen.armory.Paint.*;

final class ScoreHud {
    private ScoreHud() {}
    private static final Comparator<Wire.Member> RANK=Comparator.comparingInt(Wire.Member::kills)
            .reversed().thenComparingInt(Wire.Member::deaths).thenComparing(Wire.Member::name);
    static void draw(GuiGraphics g,Font font,Wire.Board b,Wire.Member local,boolean details,String key) {
        int cx=g.guiWidth()/2, y=7;
        rect(g,cx-94,y,188,26,0xE30A111C);
        rect(g,cx-94,y,65,23,0x88381A24);
        rect(g,cx+29,y,65,23,0x88133351);
        rect(g,cx-94,y+23,65,3,0xFF542832); rect(g,cx+29,y+23,65,3,0xFF1F4866);
        rect(g,cx-29-b.red()*65/Wire.GOAL,y+23,b.red()*65/Wire.GOAL,3,RED);
        rect(g,cx+29,y+23,b.blue()*65/Wire.GOAL,3,BLUE);
        center(g,font,"红方",cx-77,y+8,RED);center(g,font,"蓝方",cx+77,y+8,BLUE);
        scale(g,font,Integer.toString(b.red()),cx-47,y+5,1.6f,INK);
        scale(g,font,Integer.toString(b.blue()),cx+47,y+5,1.6f,INK);
        center(g,font,b.phase()==Wire.RESULT?"终局":"目标 50",cx,y+4,INK);
        center(g,font,"你在"+(local.red()?"红方":"蓝方"),cx,y+15,local.red()?RED:BLUE);
        if (!details) {
            String hint=key+"  战绩";
            int w=font.width(hint)+12;
            rect(g,cx-w/2,y+27,w,13,0xB00C141F);
            center(g,font,hint,cx,y+30,INK);
            return;
        }
        List<Wire.Member> reds=b.roster().stream().filter(Wire.Member::red).sorted(RANK).toList();
        List<Wire.Member> blues=b.roster().stream().filter(r->!r.red()).sorted(RANK).toList();
        int count=Math.max(reds.size(),blues.size());
        int rows=Math.min(count,Math.max(1,(g.guiHeight()-112)/15));
        int w=Math.min(484,g.guiWidth()-18), h=60+rows*15, x=cx-w/2;
        int top=Math.max(40,(g.guiHeight()-h)/2+10);
        rect(g,x,top,w,h,BG);
        text(g,font,clip(font,"团队竞技  /  "+b.map(),w-98),x+9,top+7,INK);
        right(g,font,b.phase()==Wire.RESULT?"已结算":"先到 50 分",x+w-9,top+7,MUTE);
        int half=(w-18)/2;
        column(g,font,reds,local,true,x+6,top+23,half,rows);
        column(g,font,blues,local,false,x+w-half-6,top+23,half,rows);
        center(g,font,count>rows?"仅显示前 "+rows+" 名及自己":"击杀 / 死亡 / 击杀死亡比",cx,top+h-13,MUTE);
    }
    private static void column(GuiGraphics g,Font f,List<Wire.Member> list,Wire.Member local,boolean red,int x,int y,int w,int rows) {
        int accent=red?RED:BLUE;
        rect(g,x,y,w,16,red?0xFF41222D:0xFF183956);
        rect(g,x,y,2,16,accent);
        text(g,f,(red?"红方":"蓝方")+"  "+list.size(),x+6,y+4,accent);
        right(g,f,"K",x+w-56,y+4,INK);right(g,f,"D",x+w-35,y+4,INK);right(g,f,"K/D",x+w-5,y+4,INK);
        for (int i=0;i<Math.min(list.size(),rows);i++) {
            var p=list.get(i);
            if (i==rows-1 && list.indexOf(local)>=rows) p=local;
            boolean own=p.id().equals(local.id());
            int yy=y+18+i*15;
            rect(g,x,yy,w,14,own?SEL:(i%2==0?RAISED:INSET));
            if (own) rect(g,x,yy,2,14,MINT);
            text(g,f,clip(f,p.name(),w-79),x+6,yy+3,own?MINT:INK);
            right(g,f,Integer.toString(p.kills()),x+w-56,yy+3,INK);
            right(g,f,Integer.toString(p.deaths()),x+w-35,yy+3,MUTE);
            right(g,f,String.format(Locale.ROOT,"%.1f",p.kills()/(double)Math.max(1,p.deaths())),x+w-5,yy+3,INK);
        }
    }
}
