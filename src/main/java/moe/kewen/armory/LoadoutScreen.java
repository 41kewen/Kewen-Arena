package moe.kewen.armory;

import com.mojang.blaze3d.systems.RenderSystem;
import com.tacz.guns.api.TimelessAPI;
import moe.kewen.protocol.ArenaNet;
import moe.kewen.protocol.Wire;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.glfw.GLFW;

import java.util.*;
import static moe.kewen.armory.Paint.*;
import static moe.kewen.armory.PanelLayout.partName;
import static moe.kewen.protocol.Wire.*;

/** Draft only. The server validates and persists a complete kit before a success notification closes this screen. */
final class LoadoutScreen extends Screen {
    private static final String[] GUN_NAMES={"主武器 1","主武器 2","手枪"};
    private static final String[] CATEGORIES={"","rifle","smg","sniper","shotgun","mg"};
    private final Catalog catalog;
    private Kit kit;
    private PanelLayout layout;
    private EditBox search;
    private final Map<String,Entry> guns=new HashMap<>(), parts=new HashMap<>();
    private final Map<String,List<Entry>> options=new HashMap<>();
    private final Map<String,Optional<ResourceLocation>> icons=new HashMap<>();
    private final Map<Entry,String> labels=new HashMap<>();
    private final List<Entry> filtered=new ArrayList<>();
    private int weapon,slot=-1,offset,category,waitTicks;
    private String tip="",warning="";
    private int saving;

    LoadoutScreen(Catalog catalog) {
        super(Component.literal("团队竞技 · 战备室"));
        this.catalog=catalog; kit=catalog.kit();
        catalog.guns().forEach(e->guns.put(e.id(),e));
    }
    @Override protected void init() {
        String before=search==null?"":search.getValue();
        layout=PanelLayout.of(width,height);
        var a=layout;
        search=new EditBox(font,a.browserX()+6,a.body()+6,a.searchW()-13,11,Component.literal("搜索装备"));
        search.setBordered(false); search.setTextColor(INK);
        search.setHint(Component.literal("搜索名称 / 枪包 / ID"));
        search.setMaxLength(72);
        search.setValue(before);search.setResponder(s->refresh());
        addRenderableWidget(search);
        refresh(); requestParts();
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void tick() {
        search.tick();
        if (saving>0 && --saving==0) warning="保存超时，请重试";
        if (waitTicks>0 && --waitTicks==0) warning="尚未收到配件列表，请重选枪械";
    }
    private Weapon current() { return kit.weapons().get(weapon); }
    private String gunId() { return current().gun(); }
    private String selected() { return slot<0?gunId():current().parts().get(slot); }
    private boolean canRemove() { return slot>=0 || weapon!=0; }
    private boolean removeRow() { return canRemove() && search.getValue().isBlank(); }
    private int size() { return filtered.size()+(removeRow()?1:0); }
    private int count(int part) {
        var list=options.get(gunId());
        if (list==null) return 0;
        int n=0;
        for (Entry e:list) if (e.type().equals(SLOTS.get(part))) n++;
        return n;
    }
    private void requestParts() {
        waitTicks=0;
        if (gunId().isEmpty() || options.containsKey(gunId())) return;
        waitTicks=80;
        ArenaNet.request(Call.options(gunId()));
    }
    void options(Options packet) {
        if (!guns.containsKey(packet.gun())) return;
        options.put(packet.gun(),packet.entries());
        packet.entries().forEach(e->parts.put(e.id(),e));
        if (packet.gun().equals(gunId())) {
            waitTicks=0;
            if (slot>=0) refresh();
        }
    }
    void response(Reply reply) {
        saving=0;
        if (reply.saved()) onClose(); else warning=reply.info();
    }
    private String label(Entry e) {
        if (e==null) return "未装备";
        return labels.computeIfAbsent(e,key->{
            if (I18n.exists(key.label())) return I18n.get(key.label()).replaceAll("§.","");
            if (!key.label().endsWith(".name") && !key.label().equals(key.id())) return key.label().replaceAll("§.","");
            return key.id().substring(key.id().indexOf(':')+1).replace('_',' ').toUpperCase(Locale.ROOT);
        });
    }
    private static String categoryName(String name) {
        return switch (name) {
            case "rifle"->"步枪"; case "smg"->"冲锋枪"; case "sniper"->"狙击枪";
            case "shotgun"->"霰弹枪"; case "mg"->"机枪"; case "pistol"->"手枪";
            default->SLOTS.contains(name)?partName(SLOTS.indexOf(name)):"全部";
        };
    }
    private void refresh() {
        offset=0;
        filtered.clear();
        String query=search.getValue().trim().toLowerCase(Locale.ROOT);
        List<Entry> source=slot<0?catalog.guns():options.getOrDefault(gunId(),List.of());
        for (var e:source) {
            if (slot>=0) {
                if (!e.type().equals(SLOTS.get(slot))) continue;
            } else {
                if ((weapon==2)!=e.type().equals("pistol")) continue;
                if (category>0 && !CATEGORIES[category].equals(e.type())) continue;
            }
            if (!query.isEmpty() && !(e.id()+" "+e.pack()+" "+label(e)+" "+categoryName(e.type()))
                    .toLowerCase(Locale.ROOT).contains(query)) continue;
            filtered.add(e);
        }
        String chosen=selected();
        filtered.sort(Comparator.<Entry,Boolean>comparing(e->!e.id().equals(chosen))
                .thenComparing(e->!e.pack().equals("tacz")).thenComparing(Entry::pack).thenComparing(Entry::id));
    }
    private void switchTab(int gun,int part) {
        weapon=gun;slot=part;category=0;warning="";
        search.setValue("");refresh();requestParts();
    }
    private void pick(String value) {
        warning="";
        if (slot<0) {
            if (value.equals(gunId())) { requestParts();return; }
            if (value.isEmpty() && weapon==0) return;
            if (weapon!=2 && !value.isEmpty() && kit.weapons().get(1-weapon).gun().equals(value)) {
                warning="另一主武器已使用这把枪";return;
            }
            kit=kit.with(weapon,Weapon.bare(value));
            requestParts();
        } else {
            if (gunId().isEmpty()) return;
            kit=kit.with(weapon,current().with(slot,value));
        }
    }
    private void save() {
        if (saving>0) return;
        saving=100;warning="";
        ArenaNet.request(Call.save(kit));
    }
    private void scroll(int amount) { offset=Math.max(0,Math.min(size()-layout.rows(),offset+amount)); }
    @Override public boolean mouseScrolled(double x,double y,double delta) {
        if (delta==0) return false;
        scroll(delta<0?1:-1);return true;
    }
    @Override public boolean keyPressed(int key,int scan,int modifiers) {
        if (key==GLFW.GLFW_KEY_PAGE_UP || key==GLFW.GLFW_KEY_PAGE_DOWN) {
            scroll((key==GLFW.GLFW_KEY_PAGE_UP?-1:1)*layout.rows());return true;
        }
        if ((key==GLFW.GLFW_KEY_ENTER || key==GLFW.GLFW_KEY_KP_ENTER) && hasControlDown()) { save();return true; }
        return super.keyPressed(key,scan,modifiers);
    }
    @Override public boolean mouseClicked(double mx,double my,int button) {
        PanelLayout a=layout;
        if (hit(mx,my,a.browserX(),a.body(),a.searchW(),19)) {
            if (button==1) search.setValue("");
            setFocused(search);search.setFocused(true);
            if (search.isMouseOver(mx,my)) search.mouseClicked(mx,my,button);
            return true;
        }
        setFocused(null);search.setFocused(false);
        if (button!=0 && button!=1) return false;
        if (hit(mx,my,a.cancelX(),a.foot()+4,44,18) || hit(mx,my,a.x()+a.w()-24,a.y()+4,17,17)) {
            onClose();return true;
        }
        if (saving>0) return true;
        if (hit(mx,my,a.saveX(),a.foot()+4,72,18)) { save();return true; }
        for (int i=0;i<3;i++) if (hit(mx,my,a.x()+7,a.gunY(i),a.left()-4,a.gunH()-2)) {
            switchTab(i,-1);return true;
        }
        for (int i=0;i<5;i++) if (hit(mx,my,a.x()+7,a.partY(i),a.left()-4,a.partH()-1)) {
            if (gunId().isEmpty()) warning="请先选择枪械";
            else if (button==1 && !current().parts().get(i).isEmpty()) {
                kit=kit.with(weapon,current().with(i,""));warning="";
            } else if (!options.containsKey(gunId())) { requestParts();warning="正在读取兼容配件"; }
            else if (count(i)==0) warning="这把枪没有可选的"+partName(i);
            else switchTab(weapon,i);
            return true;
        }
        int bx=a.browserX(),bw=a.browserW();
        if (hit(mx,my,bx+bw-55,a.body(),55,19)) {
            if (slot>=0) switchTab(weapon,-1);
            else if (weapon<2) {
                category=Math.floorMod(category+(button==1?-1:1),CATEGORIES.length);refresh();
            }
            return true;
        }
        if (hit(mx,my,bx+bw-57,a.nav(),26,15)) { scroll(-a.rows());return true; }
        if (hit(mx,my,bx+bw-27,a.nav(),26,15)) { scroll(a.rows());return true; }
        for (int i=0;i<a.rows() && i+offset<size();i++) {
            if (!hit(mx,my,bx,a.rowY(i),bw-4,a.rowH()-1)) continue;
            int index=offset+i-(removeRow()?1:0);
            pick(index<0?"":filtered.get(index).id());
            return true;
        }
        return false;
    }
    private void button(GuiGraphics g,int mx,int my,int x,int y,int w,int h,String name,boolean hot) {
        boolean over=hit(mx,my,x,y,w,h);
        rect(g,x,y,w,h,hot?(over?0xFF97FFDE:MINT):(over?HOVER:LINE));
        center(g,font,name,x+w/2,y+(h-8)/2,hot?INSET:INK);
    }
    private Optional<ResourceLocation> texture(Entry e) {
        boolean isGun=!SLOTS.contains(e.type());
        return icons.computeIfAbsent((isGun?"g/":"a/")+e.id(),ignored->{
            try {
                ResourceLocation id=ResourceLocation.parse(e.id());
                Optional<ResourceLocation> tex=isGun
                        ?TimelessAPI.getClientGunIndex(id).map(i->i.getDefaultDisplay().getSlotTexture())
                        :TimelessAPI.getClientAttachmentIndex(id).map(i->i.getSlotTexture());
                return tex.filter(t->minecraft.getResourceManager().getResource(t).isPresent());
            } catch (RuntimeException missing) { return Optional.empty(); }
        });
    }
    private void icon(GuiGraphics g,Entry e,int x,int y,int size) {
        if (e==null) { center(g,font,"-",x+size/2,y+size/2-4,MUTE);return; }
        var texture=texture(e);
        if (texture.isEmpty()) { center(g,font,"+",x+size/2,y+size/2-4,MUTE);return; }
        RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();
        g.blit(texture.get(),x,y,0f,0f,size,size,size,size);
        RenderSystem.disableBlend();
    }
    @Override public void render(GuiGraphics g,int mx,int my,float delta) {
        tip="";
        PanelLayout a=layout;int x=a.x(),y=a.y(),w=a.w(),h=a.h();
        rect(g,0,0,width,height,0x9605070B);
        rect(g,x+3,y+4,w,h,0x67000000);
        rect(g,x,y,w,h,BG);rect(g,x,y,w,2,MINT);
        rect(g,x+8,y+9,3,10,MINT);
        text(g,font,"战备室",x+16,y+10,INK); text(g,font,"/  团队竞技",x+54,y+10,MUTE);
        String title=slot<0?GUN_NAMES[weapon]:GUN_NAMES[weapon]+" · "+partName(slot);
        right(g,font,title,x+w-32,y+10,MINT);
        button(g,mx,my,x+w-24,y+4,17,17,"x",false);
        rect(g,x+7,y+24,w-14,1,LINE);
        drawKit(g,mx,my);drawBrowser(g,mx,my);
        rect(g,x+7,a.foot(),w-14,1,LINE);
        String message=warning.isEmpty()?(catalog.playing()?"下次重生生效":"下次团队开局生效"):warning;
        if (warning.isEmpty() && !kit.equals(catalog.kit())) message="* "+message;
        text(g,font,clip(font,message,a.cancelX()-x-15),x+8,a.foot()+9,warning.isEmpty()?MUTE:AMBER);
        button(g,mx,my,a.cancelX(),a.foot()+4,44,18,"取消",false);
        button(g,mx,my,a.saveX(),a.foot()+4,72,18,saving>0?"保存中":"保存配装",true);
        super.render(g,mx,my,delta);
        if (!tip.isEmpty()) g.renderTooltip(font,Component.literal(clip(font,tip,width-30)),mx,my);
    }
    private void drawKit(GuiGraphics g,int mx,int my) {
        PanelLayout a=layout;
        int x=a.x()+7,w=a.left()-4;
        for (int i=0;i<3;i++) {
            int y=a.gunY(i),h=a.gunH()-2;
            Weapon weaponSlot=kit.weapons().get(i); Entry item=guns.get(weaponSlot.gun());
            boolean over=hit(mx,my,x,y,w,h);
            rect(g,x,y,w,h,i==weapon?SEL:over?HOVER:RAISED);
            if (i==weapon) rect(g,x,y,2,h,MINT);
            int size=Math.min(36,h-2);icon(g,item,x+3,y+(h-size)/2,size);
            int tx=x+size+6;
            text(g,font,GUN_NAMES[i],tx,y+h/2-9,i==weapon?MINT:MUTE);
            text(g,font,clip(font,label(item),w-size-10),tx,y+h/2+1,item==null?MUTE:INK);
            if (over && item!=null) tip=label(item)+"  /  "+item.id();
        }
        text(g,font,"兼容配件",x+2,a.gunY(3)+2,MUTE);
        if (waitTicks>0) right(g,font,"读取中",x+w-3,a.gunY(3)+2,MUTE);
        for (int i=0;i<5;i++) {
            int y=a.partY(i),h=a.partH()-1;
            String equipped=current().parts().get(i);
            int n=count(i);
            boolean over=hit(mx,my,x,y,w,h);
            rect(g,x,y,w,h,i==slot?SEL:(over && n>0)?HOVER:RAISED);
            if (slot==i) rect(g,x,y,2,h,MINT);
            text(g,font,partName(i),x+5,y+(h-8)/2,n==0?MUTE:INK);
            String content=!equipped.isEmpty()?label(parts.get(equipped)):waitTicks>0?"...":n==0?"不可用":n+" 个可选";
            text(g,font,clip(font,content,w-41),x+31,y+(h-8)/2,equipped.isEmpty()?MUTE:MINT);
            if (n>0) right(g,font,">",x+w-4,y+(h-8)/2,MINT);
            if (over && !equipped.isEmpty()) tip=label(parts.get(equipped))+"  /  右键卸下";
        }
    }
    private void drawBrowser(GuiGraphics g,int mx,int my) {
        PanelLayout a=layout;int x=a.browserX(),w=a.browserW();
        rect(g,x,a.body(),a.searchW(),19,RAISED);
        rect(g,x,a.body()+18,a.searchW(),1,search.isFocused()?MINT:LINE);
        String filter=slot>=0?"返回枪械":weapon==2?"手枪":categoryName(CATEGORIES[category])+" >";
        button(g,mx,my,x+w-55,a.body(),55,19,filter,false);
        if (slot<0 && weapon<2 && hit(mx,my,x+w-55,a.body(),55,19)) tip="切换武器类型，右键反向切换";
        if (size()==0) center(g,font,"没有匹配的装备",x+w/2,a.rowY(1),MUTE);
        for (int i=0;i<a.rows() && offset+i<size();i++) {
            int index=offset+i-(removeRow()?1:0);
            Entry item=index<0?null:filtered.get(index);
            int y=a.rowY(i),h=a.rowH()-1;
            boolean chosen=(item==null?"":item.id()).equals(selected());
            boolean over=hit(mx,my,x,y,w-4,h);
            rect(g,x,y,w-4,h,chosen?SEL:over?HOVER:i%2==0?RAISED:INSET);
            if (chosen) rect(g,x,y,2,h,MINT);
            icon(g,item,x+4,y+1,h-2);
            int tx=x+h+6;
            String name=item==null?(slot<0?"清空这个武器栏":"不安装"+partName(slot)):label(item);
            if (item==null) text(g,font,clip(font,name,w-h-40),tx,y+h/2-4,INK);
            else {
                text(g,font,clip(font,name,w-h-(chosen?49:15)),tx,y+h/2-9,chosen?MINT:INK);
                String desc=categoryName(item.type())+"  /  "+item.pack();
                text(g,font,clip(font,desc,w-h-24),tx,y+h/2+1,MUTE);
                if (over) tip=label(item)+"  /  "+item.id();
            }
            if (chosen) right(g,font,"已选",x+w-11,y+h/2-4,MINT);
        }
        if (size()>a.rows()) {
            int span=a.rowH()*a.rows()-1,thumb=Math.max(9,span*a.rows()/size());
            rect(g,x+w-2,a.rowY(0),2,span,LINE);
            rect(g,x+w-2,a.rowY(0)+(span-thumb)*offset/(size()-a.rows()),2,thumb,MINT);
        }
        String range=(size()==0?"0":(offset+1)+"-"+Math.min(size(),offset+a.rows()))+" / "+size();
        text(g,font,range,x+2,a.nav()+4,MUTE);
        button(g,mx,my,x+w-57,a.nav(),26,15,"<",false);
        button(g,mx,my,x+w-27,a.nav(),26,15,">",false);
    }
}
