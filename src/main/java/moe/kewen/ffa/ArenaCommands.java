package moe.kewen.ffa;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.logging.LogUtils;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import java.io.IOException;
import java.util.*;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;
import static moe.kewen.ffa.ArenaBook.*;

final class ArenaCommands {
    private static final Logger LOG=LogUtils.getLogger();
    private final FfaServer game;
    ArenaCommands(FfaServer game) { this.game=game; }

    @FunctionalInterface interface Task { void run(CommandSourceStack s) throws Exception; }
    private int run(CommandContext<CommandSourceStack> c, Task task) throws CommandSyntaxException {
        try { task.run(c.getSource()); return 1; }
        catch (CommandSyntaxException bad) { throw bad; }
        catch (IllegalArgumentException | IllegalStateException | IOException bad) {
            c.getSource().sendFailure(Component.literal(Objects.toString(bad.getMessage(),"操作失败，请查看服务端日志")));
            if (bad instanceof IOException) LOG.warn("Arena persistence failed",bad);
        } catch (Exception bad) {
            LOG.error("Arena command failed",bad);
            c.getSource().sendFailure(Component.literal("操作失败，原有配置未被替换。请检查服务端日志。"));
        }
        return 0;
    }
    static void say(CommandSourceStack s,String message) { s.sendSuccess(()->Component.literal(message),false); }

    void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var ffa=literal("ffa").executes(c->run(c,s->game.openMenu(s.getPlayerOrException(),0)))
            .then(literal("join").executes(c->run(c,s->game.join(s.getPlayerOrException()))))
            .then(literal("leave").executes(c->run(c,s->game.leave(s.getPlayerOrException(),true))))
            .then(literal("status").executes(c->run(c,s->say(s,game.status()))))
            .then(literal("loadout").executes(c->run(c,s->game.openArmory(s.getPlayerOrException()))))
            .then(literal("map").executes(c->run(c,s->game.openMenu(s.getPlayerOrException(),0)))
                .then(argument("map",StringArgumentType.greedyString()).suggests((c,b)->{
                    if (game.store!=null) for (Key key:game.maps().playable()) {
                        suggest(b,key.mode().id+" "+key.name());
                        if (key.mode()==Mode.FFA) suggest(b,key.name());
                    }
                    return b.buildFuture();
                }).executes(c->run(c,s->game.vote(s.getPlayerOrException(),resolve(text(c,"map")))))))
            .then(literal("admin").requires(s->s.hasPermission(2))
                .then(literal("stop").executes(c->run(c,s->{
                    if (!game.round.running()) throw new IllegalArgumentException("没有进行中的对局");
                    game.endRound("管理员结束本局",false);
                })))
                .then(literal("reload").executes(c->run(c,s->{
                    if (game.round.running()) throw new IllegalArgumentException("请先结束本局再重载配置");
                    game.loadConfig(); say(s,"FFA 配置已重载，地图及枪包规则已更新");
                })))
                .then(literal("checkloadouts").executes(c->diagnose(c,false)))
                .then(literal("selftest").executes(c->diagnose(c,true))));
        var start=literal("start").executes(c->run(c,s->start(s,null,null)));
        for (String word : List.of("ffa","tdm")) {
            Mode mode=Mode.parse(word);
            start.then(literal(word).executes(c->run(c,s->start(s,mode,null)))
                    .then(argument("map",StringArgumentType.greedyString()).suggests((c,b)->{
                        if (game.store!=null) for (Key key:game.maps().playable()) if (key.mode()==mode) suggest(b,key.name());
                        return b.buildFuture();
                    }).executes(c->run(c,s->start(s,mode,text(c,"map"))))));
        }
        dispatcher.register(ffa.then(start));

        var add=literal("addmap").requires(s->s.hasPermission(2)).executes(c->run(c,s->{
            say(s,"/addmap tdm <red|blue> <point> <x> <y> <z> [map]");
            say(s,"/addmap ffa spawn <point> <x> <y> <z> [map]");
        }));
        var del=literal("delspawn").requires(s->s.hasPermission(2));
        for (Mode mode:Mode.values()) {
            var a=literal(mode.id); var d=literal(mode.id);
            for (Side side:Side.values()) if (side.mode()==mode) {
                // The native vec3 argument consumes exactly X Y Z (absolute, ~ relative, or ^ local).
                // false: explicit integers are kept exact rather than shifted by half a block.
                a.then(literal(side.id).then(argument("point",StringArgumentType.word())
                    .then(argument("pos",Vec3Argument.vec3(false))
                        .executes(c->run(c,s->addPoint(c,side,DEFAULT)))
                        .then(mapArg(mode).executes(c->run(c,s->addPoint(c,side,text(c,"map"))))))));
                d.then(literal(side.id).then(argument("point",StringArgumentType.word())
                    .suggests((c,b)->{
                        if (game.store!=null) for (var site:game.maps().sites()) if (site.spawn().side()==side)
                            suggest(b,site.spawn().name());
                        return b.buildFuture();
                    })
                    .executes(c->run(c,s->deletePoint(s,side,text(c,"point"),DEFAULT)))
                    .then(mapArg(mode).executes(c->run(c,s->deletePoint(s,side,text(c,"point"),text(c,"map")))))));
            }
            add.then(a); del.then(d);
        }
        dispatcher.register(add);dispatcher.register(del);
        var manage=literal("mapadmin").requires(s->s.hasPermission(2)).executes(c->run(c,this::listMaps))
                .then(literal("list").executes(c->run(c,this::listMaps)));
        for (String action:List.of("show","delete","next")) {
            var actionNode=literal(action);
            for (Mode m:Mode.values()) {
                var arg=mapArg(m);
                if (action.equals("delete")) arg.then(literal("confirm").executes(c->run(c,s->manage(s,action,m,text(c,"map")))));
                else arg.executes(c->run(c,s->manage(s,action,m,text(c,"map"))));
                actionNode.then(literal(m.id).then(arg));
            }
            manage.then(actionNode);
        }
        dispatcher.register(manage);
        var packs=literal("gunpack").requires(s->s.hasPermission(2)).executes(c->run(c,this::listPacks))
                .then(literal("list").executes(c->run(c,this::listPacks)))
                .then(literal("reset").then(literal("confirm").executes(c->run(c,s->setPacks(s,PackRules.open())))));
        for (String action:List.of("enable","disable","allowonly")) packs.then(literal(action)
                .then(argument("packs",StringArgumentType.greedyString()).suggests((c,b)->{
                    if (game.armory!=null) {
                        String raw=b.getRemaining(); int index=raw.lastIndexOf(' ')+1;
                        var sub=b.createOffset(b.getStart()+index);
                        for (String id:game.armory.packs()) suggest(sub,id);
                        return sub.buildFuture();
                    }
                    return b.buildFuture();
                }).executes(c->run(c,s->changePacks(s,action,text(c,"packs"))))));
        dispatcher.register(packs);
    }
    private int diagnose(CommandContext<CommandSourceStack> c,boolean self) {
        String prefix=self?"FFA_SELFTEST_":"FFA_LOADOUT_CHECK_";
        try {
            String result=self?game.selfTest():game.checkLoadouts();
            say(c.getSource(),prefix+"PASS "+result); return 1;
        } catch (Exception e) {
            LOG.error(prefix+"FAIL",e);
            c.getSource().sendFailure(Component.literal(prefix+"FAIL: "+e.getMessage())); return 0;
        }
    }
    private static String text(CommandContext<CommandSourceStack> c,String key) {
        return StringArgumentType.getString(c,key).trim();
    }
    private static void suggest(com.mojang.brigadier.suggestion.SuggestionsBuilder b,String value) {
        if (value.startsWith(b.getRemaining())) b.suggest(value);
    }
    private void start(CommandSourceStack s,Mode mode,String name) throws CommandSyntaxException {
        if (game.round.running()) throw new IllegalArgumentException("本局尚未结束，可使用 /ffa join");
        Key choice=name==null?null:new Key(mode,name);
        if (choice!=null && !game.maps().get(choice).ready()) throw new IllegalArgumentException("地图出生点尚未配齐");
        if (s.getEntity() instanceof ServerPlayer p) game.join(p);
        else if (!s.hasPermission(2)) throw new IllegalArgumentException("需要管理员权限");
        game.startRound(mode,choice,s.hasPermission(2));
    }
    private Key resolve(String raw) {
        String[] args=raw.split("\\s+");
        if (args.length==2) return new Key(Mode.parse(args[0]),args[1]);
        if (args.length!=1) throw new IllegalArgumentException("/ffa map [ffa|tdm] <map>");
        Key ffa=new Key(Mode.FFA,args[0]);
        return game.maps().has(ffa)?ffa:new Key(Mode.TEAM,args[0]);
    }
    private RequiredArgumentBuilder<CommandSourceStack,String> mapArg(Mode mode) {
        return argument("map",StringArgumentType.word()).suggests((c,b)->{
            if (game.store!=null) for (Arena map:game.maps().all()) if (map.key().mode()==mode)
                suggest(b,map.key().name());
            return b.buildFuture();
        });
    }
    private void addPoint(CommandContext<CommandSourceStack> c,Side side,String name) throws IOException {
        var s=c.getSource();
        var v=Vec3Argument.getVec3(c,"pos");
        var rot=s.getRotation();
        Point point=new Point(side,text(c,"point"),s.getLevel().dimension().location().toString(),
                v.x,v.y,v.z,rot.y,rot.x);
        Key key=new Key(side.mode(),name);
        game.checkPoint(point);
        ArenaBook next=game.maps().put(new Site(key,point));
        game.replaceMaps(next,key);
        say(s,"已保存 "+key.label()+" | "+point.display()+" | "+next.get(key).status());
    }
    private void deletePoint(CommandSourceStack s,Side side,String point,String map) throws IOException {
        Key key=new Key(side.mode(),map);
        game.replaceMaps(game.maps().remove(key,side,point),key);
        say(s,"已删除 "+key.label()+" 的 "+side.label+" "+point+"，未修改地形");
    }
    private void listMaps(CommandSourceStack s) {
        for (Arena a:game.maps().all()) say(s,a.key().label()+" | "+a.status()+(a.key().builtin()?" | 内置":""));
    }
    private void manage(CommandSourceStack s,String action,Mode m,String raw) throws IOException {
        if (action.equals("delete")) {
            Key key=new Key(m,raw);
            game.replaceMaps(game.maps().removeMap(key),key);
            say(s,"已删除登记："+key.label()+"，未修改地形");return;
        }
        Key key=new Key(m,raw);
        var arena=game.maps().get(key);
        if (action.equals("show")) {
            say(s,key.label()+" | "+arena.status());
            arena.points().forEach(p->say(s,p.display()));return;
        }
        if (!arena.ready()) throw new IllegalArgumentException(arena.status());
        game.forced=key;
        say(s,"已指定下局 "+key.label()+"，/ffa start 开始。");
    }
    private void listPacks(CommandSourceStack s) {
        PackRules rules=game.store.rules();
        say(s,"仅影响团队竞技 | "+rules.summary()+" | 武器 "+game.armory.gunCount()+" / 配件 "+game.armory.partCount());
        for (String key:game.armory.packs()) say(s,(rules.permits(key)?"[启用] ":"[禁用] ")+key+" · "+game.armory.display(key));
    }
    private void changePacks(CommandSourceStack s,String action,String raw) throws IOException {
        String[] ids=raw.split("[,\\s]+");
        if (ids.length==0) throw new IllegalArgumentException("请提供枪包 ID");
        for (String id:ids) if (!game.armory.packs().contains(id))
            throw new IllegalArgumentException("未知枪包 "+id+"，请先 /gunpack list");
        PackRules rules=game.store.rules();
        if (action.equals("allowonly")) rules=new PackRules(true,List.of(ids));
        else for (String id:ids) rules=rules.toggle(id,action.equals("enable"));
        setPacks(s,rules);
    }
    private void setPacks(CommandSourceStack s,PackRules rules) throws IOException {
        game.replaceRules(rules);
        say(s,"团队竞技枪包已更新 | "+rules.summary()+" | 武器 "+game.armory.gunCount()+" / 配件 "+game.armory.partCount());
    }
}
