package moe.kewen.ffa;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.tacz.guns.api.event.common.EntityHurtByGunEvent;
import com.tacz.guns.api.event.common.GunShootEvent;
import com.tacz.guns.api.item.IGun;
import moe.kewen.protocol.ArenaNet;
import moe.kewen.protocol.Wire;
import net.minecraft.ChatFormatting;
import net.minecraft.resources.ResourceKey;
import net.minecraft.network.protocol.game.*;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import java.util.*;
import static moe.kewen.ffa.ArenaBook.*;
import com.mojang.logging.LogUtils;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.FriendlyByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.registries.ForgeRegistries;
import org.qongwa.ffacommon.sync.FfaNetwork;
import org.qongwa.ffacommon.sync.KillEffectResetS2CPacket;
import org.qongwa.ffacommon.sync.KillSyncS2CPacket;
import org.qongwa.ffacommon.sync.MatchParticipationS2CPacket;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Optional;

@Mod("ffaserver")
public final class FfaServer {
    private static final Logger LOG = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String INVENTORY_KEY = "KewenFfaInventory";
    private static final String MENU_KEY = "KewenFfaMenu";
    private static final List<Ground> ARENAS = List.of(
            new Ground("flat", "超平坦 · 开阔场", 256, 0, Items.GRASS_BLOCK),
            new Ground("cover", "超平坦 · 掩体场", 512, 0, Items.BLUE_CONCRETE),
            new Ground("cross", "超平坦 · 十字场", 768, 0, Items.QUARTZ_BLOCK));
    RoundState round = new RoundState();
    ArenaStore store;
    TeamArmory armory;
    Key forced;
    private PackSources sources;
    private final Map<UUID, Long> shields = new HashMap<>();
    private final Map<UUID,Long> pendingSpawns = new HashMap<>();
    private final Map<UUID, Long> lastOpen = new HashMap<>(), lastSave = new HashMap<>();
    private final Map<UUID, Integer> optionRates = new HashMap<>();
    private final Map<UUID,ServerPlayer> testPlayers = new LinkedHashMap<>();
    private MinecraftServer server;
    private FfaConfig config;
    private LoadedGunPool gunPool;
    private long clock;
    private int countdown = -1;
    private Arena active;

    private record Ground(String id,String name,int x,int z,Item icon) {}

    public FfaServer() {
        ArenaNet.register(this::request,null);
        MinecraftForge.EVENT_BUS.register(this);
    }
    @SubscribeEvent public void commands(RegisterCommandsEvent e) {
        new ArenaCommands(this).register(e.getDispatcher());
    }
    ArenaBook maps() { return store.maps(); }

    void loadConfig() throws IOException {
        Path dir=FMLPaths.CONFIGDIR.get(), path=dir.resolve("kewen-ffa.json");
        if (!Files.isRegularFile(path)) throw new IOException("缺少 "+path);
        FfaConfig loaded=GSON.fromJson(Files.readString(path,StandardCharsets.UTF_8),FfaConfig.class);
        if (loaded==null) throw new IllegalArgumentException("FFA 配置为空");
        loaded.validate();
        LoadedGunPool loadedPool=LoadedGunPool.load(loaded,LOG);
        ArenaStore loadedStore=new ArenaStore(dir.resolve("kewen-arenas.json"));
        var index=PackSources.scan(FMLPaths.GAMEDIR.get().resolve("tacz"),msg->LOG.warn("TDM: {}",msg));
        TeamArmory loadedArmory=new TeamArmory(loaded,loadedPool,index,loadedStore.rules(),LOG);
        config=loaded; gunPool=loadedPool; store=loadedStore;
        sources=index; armory=loadedArmory;
        onMapsChanged();
    }
    private void onMapsChanged() {
        countdown=-1;
        var available=maps().playable();
        round.prune(available);
        if (forced!=null && !available.contains(forced)) forced=null;
    }
    void replaceMaps(ArenaBook next,Key key) throws IOException {
        if (key.equals(round.arena())) throw new IllegalArgumentException("本图正在对战，请结束本局后再编辑");
        store.save(next,store.rules());
        onMapsChanged();
    }
    void replaceRules(PackRules policy) throws IOException {
        if (round.team()) throw new IllegalArgumentException("请在团队竞技结束后调整枪包");
        TeamArmory next=new TeamArmory(config,gunPool,sources,policy,LOG);
        next.requireReady();
        store.save(maps(),policy);
        armory=next;
    }
    String status() {
        return "Kewen FFA: running="+round.running()+", players="+round.players().size()
                +", arena="+(round.running()?round.arena().label():"大厅")
                +", guns="+gunPool.guns().size()+", autoStart="+config.autoStartEnabled
                +", maps="+maps().playable().size()+", TDMguns="+armory.gunCount()
                +(round.team()?", 红方 "+round.red()+" : "+round.blue()+" 蓝方 / "+RoundState.TARGET:
                  round.running()?", alive="+round.aliveCount()+", remaining="+round.remaining()/20+"s":"")
                +(forced!=null?", next="+forced.label():"");
    }

    @SubscribeEvent
    public void started(ServerStartedEvent event) {
        server = event.getServer();
        try { loadConfig(); } catch (IOException ex) { throw new IllegalStateException("无法读取配置",ex); }
        Item gunItem = ForgeRegistries.ITEMS.getValue(ResourceLocation.parse("tacz:modern_kinetic_gun"));
        if (gunItem == null || gunItem == Items.AIR) throw new IllegalStateException("TaCZ 枪械注册表项不存在");
        ServerLevel level = server.overworld();
        level.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(true, server);
        level.getGameRules().getRule(GameRules.RULE_DO_IMMEDIATE_RESPAWN).set(true, server);
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
        level.getGameRules().getRule(GameRules.RULE_DOFIRETICK).set(false, server);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        level.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(false, server);
        level.getGameRules().getRule(GameRules.RULE_MOBGRIEFING).set(false, server);
        level.getGameRules().getRule(GameRules.RULE_NATURAL_REGENERATION).set(false, server);
        level.setDayTime(6000);
        level.setDefaultSpawnPos(new BlockPos(0, 64, 0), 0);
        prepareArenas(level);
        var board = server.getScoreboard();
        // 升级时仅隐藏 1.x 自己的旧侧栏；不删除历史数据、也不改服主的其他计分板。
        var legacy=board.getObjective("kffa_kills");
        if (legacy!=null && board.getDisplayObjective(1)==legacy) board.setDisplayObjective(1,null);
        LOG.info("Kewen Arena 2.0.0 ready: {}",status());
    }

    private void prepareArenas(ServerLevel level) {
        Path flag = server.getWorldPath(LevelResource.ROOT).resolve("kewen-ffa-built-v1.flag");
        if (Files.exists(flag)) return;
        if (Files.isRegularFile(server.getWorldPath(LevelResource.ROOT).resolve("level.dat"))) {
            LOG.warn("Existing world without FFA build marker; not generating any floors. Check lobby and use custom maps.");
            return;
        }
        // 只在全新世界首次生成固定场地；后续重启不覆盖管理员搭建的内容。
        for (Ground arena : ARENAS) {
            for (int x = -32; x <= 32; x++) {
                for (int z = -32; z <= 32; z++) {
                    level.setBlock(new BlockPos(arena.x + x, 63, arena.z + z), Blocks.SMOOTH_STONE.defaultBlockState(), 2);
                    if (Math.abs(x) == 32 || Math.abs(z) == 32) {
                        for (int y = 64; y <= 70; y++) level.setBlock(
                                new BlockPos(arena.x + x, y, arena.z + z), Blocks.BARRIER.defaultBlockState(), 2);
                    }
                }
            }
        }
        Ground cover = ARENAS.get(1);
        for (int x : new int[] {-12, 12}) for (int z : new int[] {-12, 12})
            box(level, cover.x + x, 64, cover.z + z, 5, 3, 5, Blocks.BLUE_CONCRETE.defaultBlockState());
        Ground cross = ARENAS.get(2);
        box(level, cross.x - 12, 64, cross.z - 1, 25, 3, 3, Blocks.QUARTZ_BLOCK.defaultBlockState());
        box(level, cross.x - 1, 64, cross.z - 12, 3, 3, 25, Blocks.QUARTZ_BLOCK.defaultBlockState());
        box(level, -8, 63, -8, 17, 1, 17, Blocks.WHITE_CONCRETE.defaultBlockState());
        try {
            Files.writeString(flag, "Built three superflat test arenas for Kewen FFA 1.0.0\n", StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("场地已生成，但无法写入初始化标记；请停止并检查磁盘", error);
        }
    }

    private static void box(ServerLevel level, int x, int y, int z, int sx, int sy, int sz, BlockState block) {
        for (int dx = 0; dx < sx; dx++) for (int dy = 0; dy < sy; dy++) for (int dz = 0; dz < sz; dz++)
            level.setBlock(new BlockPos(x + dx, y + dy, z + dz), block, 2);
    }

    private void preserveInventory(ServerPlayer player) {
        CompoundTag data = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        if (data.contains(INVENTORY_KEY)) return;
        CompoundTag saved = new CompoundTag();
        saved.putInt("GameMode", player.gameMode.getGameModeForPlayer().getId());
        ListTag items = new ListTag();
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack item = player.getInventory().getItem(slot);
            if (item.isEmpty()) continue;
            CompoundTag entry = item.save(new CompoundTag());
            entry.putInt("InventorySlot", slot);
            items.add(entry);
        }
        saved.put("Items", items);
        data.put(INVENTORY_KEY, saved);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, data);
    }

    private void restoreInventory(ServerPlayer player) {
        CompoundTag data = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        if (!data.contains(INVENTORY_KEY)) return;
        CompoundTag saved = data.getCompound(INVENTORY_KEY);
        player.getInventory().clearContent();
        ListTag items = saved.getList("Items", 10);
        for (int i = 0; i < items.size(); i++) {
            CompoundTag entry = items.getCompound(i);
            int slot = entry.getInt("InventorySlot");
            if (slot >= 0 && slot < player.getInventory().getContainerSize())
                player.getInventory().setItem(slot, ItemStack.of(entry));
        }
        player.setGameMode(GameType.byId(saved.getInt("GameMode")));
        data.remove(INVENTORY_KEY);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, data);
    }

    private ServerPlayer find(UUID id) {
        var fake=testPlayers.get(id);
        return fake!=null?fake:server.getPlayerList().getPlayer(id);
    }
    private static String teamName(Side side) {
        return (side==Side.RED?"§c":"§b")+side.team()+"§r";
    }

    void join(ServerPlayer player) {
        UUID id=player.getUUID();
        if (round.contains(id)) return;
        if (round.players().size()>=Wire.MAX_ROSTER) throw new IllegalArgumentException("本局已满");
        preserveInventory(player);
        round.join(id);
        player.setGameMode(GameType.ADVENTURE);
        if (round.active(id)) {
            try { spawn(player); syncBoard(Wire.LIVE); }
            catch (RuntimeException failure) { leave(player,true); throw failure; }
        } else {
            lobby(player,false);
            player.sendSystemMessage(Component.literal(round.running()?"本局已开打，已加入下局队列。":
                    "已加入对局。/ffa 投票，/ffa start 开始，/ffa leave 退出。"));
        }
    }
    void vote(ServerPlayer player,Key key) {
        var map=maps().get(key);
        if (!map.ready()) throw new IllegalArgumentException(map.status());
        join(player);
        if (round.vote(player.getUUID(),key,maps().playable())) {
            player.sendSystemMessage(Component.literal("已投票："+key.label()+"（"+round.votes(key)+" 票）"
                    +(round.running()?"，下局生效。":"。")));
        }
    }
    void leave(ServerPlayer player,boolean online) {
        UUID id=player.getUUID();
        if (!round.contains(id)) return;
        round.leave(id);
        shields.remove(id);
        pendingSpawns.remove(id);
        if (online) {
            resetClient(player,true);
            restoreInventory(player);
            lobby(player,true);
            player.sendSystemMessage(Component.literal("已退出对局，原背包和游戏模式已恢复。"));
        } else restoreInventory(player);
        if (round.running() && round.ended()) settle();
        else if (round.team()) syncBoard(Wire.LIVE);
    }
    private void resetClient(ServerPlayer p,boolean clearBoard) {
        send(p,new MatchParticipationS2CPacket(false));
        send(p,new KillEffectResetS2CPacket());
        if (clearBoard) ArenaNet.send(p,Wire.Board.clear());
    }

    // 结算时多人一起回大厅。只借用原大厅白色地板上未占用的空格，不改地形或战区出生点。
    private static final int[] LOBBY_GRID={0,2,-2,4,-4,6,-6};
    private BlockPos lobbySlot(ServerPlayer player) {
        var level=server.overworld();
        for (int z:LOBBY_GRID) for (int x:LOBBY_GRID) {
            BlockPos feet=new BlockPos(x,64,z);
            if (!level.getBlockState(feet.below()).is(Blocks.WHITE_CONCRETE)
                    || !level.isEmptyBlock(feet) || !level.isEmptyBlock(feet.above())) continue;
            boolean occupied=false;
            for (var other:level.players()) {
                if (other!=player && other.isAlive() && other.distanceToSqr(x+.5,64,z+.5)<2.25) {
                    occupied=true;break;
                }
            }
            if (!occupied) return feet;
        }
        return new BlockPos(0,64,0);
    }

    private void lobby(ServerPlayer player, boolean keepInventory) {
        player.stopRiding(); player.clearFire(); player.fallDistance=0;
        BlockPos landing=lobbySlot(player);
        player.teleportTo(server.overworld(),landing.getX()+.5,landing.getY(),landing.getZ()+.5,0,0);
        if (!(player instanceof FakePlayer)) player.connection.resetPosition();
        player.setHealth(player.getMaxHealth());
        player.getFoodData().setFoodLevel(20);
        if (!keepInventory) {
            player.getInventory().clearContent();
            player.getInventory().selected=0;
            if (!(player instanceof FakePlayer)) player.connection.send(new ClientboundSetCarriedItemPacket(0));
        }
        boolean hasCompass = false;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack item = player.getInventory().getItem(i);
            if (item.hasTag() && item.getTag().getBoolean(MENU_KEY)) hasCompass = true;
        }
        if (!hasCompass) {
            ItemStack compass = new ItemStack(Items.COMPASS);
            compass.getOrCreateTag().putBoolean(MENU_KEY, true);
            compass.setHoverName(Component.literal("右键 · 竞技场 / 战备室"));
            player.getInventory().add(compass);
        }
        player.inventoryMenu.broadcastChanges();
    }

    void startRound(Mode mode,Key explicit,boolean admin) {
        if (round.running()) throw new IllegalArgumentException("已有对局正在进行");
        if (round.players().isEmpty()) throw new IllegalArgumentException("暂无玩家，请先 /ffa join");
        Key selected=explicit;
        if (forced!=null) {
            if (!admin && ((selected!=null && !forced.equals(selected)) || (mode!=null && mode!=forced.mode())))
                throw new IllegalArgumentException("管理员已指定下局："+forced.label());
            if (selected==null) selected=forced;
        }
        if (selected==null) {
            List<Key> options=maps().playable().stream().filter(k->mode==null || k.mode()==mode).toList();
            // 指定模式但不写图名时，平票优先自定义地图；原来的 /ffa start 平票仍从 flat 开始。
            if (mode!=null) options=options.stream().sorted(Comparator.comparing(Key::builtin)).toList();
            selected=round.selection(options);
        }
        Arena chosen=maps().get(selected);
        if (!chosen.ready()) throw new IllegalArgumentException(chosen.status());
        if (selected.mode()==Mode.TEAM) {
            if (round.players().size()<2) throw new IllegalArgumentException("团队竞技至少需要 2 名玩家，请让另一位 /ffa join");
            armory.requireReady();
        }
        for (UUID id:round.players()) {
            ServerPlayer p=find(id);
            if (p==null || !p.isAlive()) throw new IllegalArgumentException("请等所有玩家回到大厅后再开始");
        }
        for (Point p:chosen.points()) checkPoint(p);
        if (!round.start(selected,config.roundSeconds*20,new java.util.Random()))
            throw new IllegalStateException("回合未能开始");
        active=chosen; forced=null; countdown=-1;
        try {
            for (UUID id:round.players()) {
                ServerPlayer player=find(id);
                if (player!=null && player.isAlive()) {
                    player.closeContainer();
                    spawn(player);
                }
            }
            if (round.team()) {
                syncBoard(Wire.LIVE);
                announce("团队竞技 · "+selected.name()+" | 击杀敌方得 1 分，先到 50 分获胜。友伤关闭。");
            } else announce("乱斗 · "+selected.name()+" | 每人一条命，最后存活者获胜。限时 "+config.roundSeconds+" 秒。");
            LOG.info("Arena round started: {} players={}",selected.label(),round.players().size());
        } catch (RuntimeException error) {
            endRound("开场遇到错误，已返回大厅",false);
            throw error;
        }
    }
    private ServerLevel location(Point pos) {
        var level=server.getLevel(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(pos.dimension())));
        if (level==null) throw new IllegalArgumentException("找不到维度："+pos.dimension());
        return level;
    }
    void checkPoint(Point point) {
        ServerLevel level=location(point);
        if (!canStand(level,point))
            throw new IllegalArgumentException("出生点 "+point.name()+" 超界、无落脚处、被阻挡或有危险，请站在安全地面重设");
    }
    private static boolean canStand(ServerLevel level,Point point) {
        double x=point.x(),y=point.y(),z=point.z();
        BlockPos feet=BlockPos.containing(x,y,z);
        if (!level.getWorldBorder().isWithinBounds(feet) || y<=level.getMinBuildHeight() || y+1.8>=level.getMaxBuildHeight())
            return false;
        level.getChunk(feet);
        var body=new AABB(x-.30,y+.00001,z-.30,x+.30,y+1.8,z+.30);
        var base=new AABB(x-.29,y-.56,z-.29,x+.29,y,z+.29);
        return !level.getBlockCollisions(null,body).iterator().hasNext()
                && level.getBlockCollisions(null,base).iterator().hasNext()
                && !level.containsAnyLiquid(body)
                && level.getBlockStates(body.minmax(base).deflate(.00001)).noneMatch(FfaServer::dangerous);
    }
    private static boolean dangerous(BlockState block) {
        return block.is(Blocks.FIRE) || block.is(Blocks.SOUL_FIRE) || block.is(Blocks.MAGMA_BLOCK)
                || block.is(Blocks.CAMPFIRE) || block.is(Blocks.SOUL_CAMPFIRE) || block.is(Blocks.CACTUS)
                || block.is(Blocks.WITHER_ROSE) || block.is(Blocks.SWEET_BERRY_BUSH) || block.is(Blocks.POWDER_SNOW)
                || block.is(Blocks.NETHER_PORTAL) || block.is(Blocks.END_PORTAL) || block.is(Blocks.END_GATEWAY);
    }
    private Point teamPoint(UUID self) {
        Side side=round.side(self);
        Point anchor=active.forSide(side);
        ServerLevel level=location(anchor);
        var enemy=active.forSide(side==Side.RED?Side.BLUE:Side.RED);
        return anchor.landing(p->{
            if (p!=anchor && (p.sameBlock(enemy) || !canStand(level,p))) return false;
            for (var other:level.players()) {
                if (other.getUUID().equals(self) || !other.isAlive()) continue;
                if (Math.abs(other.getY()-p.y())<1.8 && Math.abs(other.getX()-p.x())<.85
                        && Math.abs(other.getZ()-p.z())<.85) return false;
            }
            return true;
        });
    }
    private Point choosePoint(UUID self) {
        if (round.team()) return teamPoint(self);
        List<Point> points=active.points();
        int start=server.overworld().random.nextInt(points.size());
        double bestDistance=-1;
        Point best=points.get(start);
        for (int n=0;n<points.size();n++) {
            Point p=points.get((start+n)%points.size());
            double distance=Double.MAX_VALUE;
            for (UUID other:round.players()) {
                if (other.equals(self) || !round.active(other) || !shields.containsKey(other)) continue;
                ServerPlayer q=find(other);
                if (q==null || !q.isAlive()) continue;
                double dx=q.getX()-p.x(),dz=q.getZ()-p.z(),dy=q.getY()-p.y();
                distance=Math.min(distance,dx*dx+dy*dy+dz*dz);
            }
            if (distance>bestDistance) { bestDistance=distance; best=p; }
        }
        return best;
    }
    private void relocate(ServerPlayer player) {
        Point p=choosePoint(player.getUUID());
        ServerLevel level=location(p);
        player.stopRiding();
        player.fallDistance=0;
        float yaw=active.key().builtin() && p.name().startsWith("base_") ? level.random.nextFloat()*360 : p.yaw();
        player.teleportTo(level,p.x(),p.y(),p.z(),yaw,p.pitch());
        if (!(player instanceof FakePlayer)) player.connection.resetPosition();
    }
    private void spawn(ServerPlayer player) {
        UUID id=player.getUUID();
        if (!round.active(id)) throw new IllegalStateException("不在本局存活名单内");
        List<ItemStack> kit;
        String intro;
        if (round.team()) {
            kit=armory.issue(player);
            intro="你是 "+teamName(round.side(id))+(ArenaNet.has(player)?
                    " | /ffa loadout 修改下次出生配装。":" | 安装战备室扩展可自选枪械和配件。");
        } else {
            var random=server.overworld().random;
            List<FfaConfig.Gun> primary=gunPool.primaryPair(random);
            ItemStack first=TeamArmory.fresh(primary.get(0)),second=TeamArmory.fresh(primary.get(1));
            int attachments=gunPool.installAttachments(first,random)+gunPool.installAttachments(second,random);
            ItemStack secondary;
            if (gunPool.chooseKnife(random)) secondary=gunPool.randomKnife(random);
            else {
                secondary=TeamArmory.fresh(gunPool.randomPistol(random));
                attachments+=gunPool.installAttachments(secondary,random);
            }
            kit=List.of(first,second,secondary);
            var gun=IGun.getIGunOrNull(secondary);
            String secondaryName=gun!=null?gun.getGunId(secondary).toString():secondary.getHoverName().getString();
            intro="双主武器："+primary.get(0).id+" / "+primary.get(1).id+"；副武器："
                    +secondaryName+"；配件 "+attachments+" 个。";
        }
        player.setGameMode(GameType.ADVENTURE);
        relocate(player);
        player.setHealth(player.getMaxHealth()); player.clearFire();
        player.getFoodData().setFoodLevel(20); player.getFoodData().setSaturation(10);
        player.getInventory().clearContent();
        for (int i=0;i<kit.size();i++) player.getInventory().setItem(i,kit.get(i));
        player.getInventory().selected=0;
        player.getInventory().setItem(3,new ItemStack(Items.COOKED_BEEF,16));
        shields.put(id,clock+config.spawnProtectionSeconds*20L);
        player.inventoryMenu.broadcastChanges();
        send(player,new KillEffectResetS2CPacket()); send(player,new MatchParticipationS2CPacket(true));
        if (!round.team()) ArenaNet.send(player,Wire.Board.clear());
        if (!(player instanceof FakePlayer)) player.connection.send(new ClientboundSetCarriedItemPacket(0));
        if (!round.team() || round.deaths(id)==0)
            player.sendSystemMessage(Component.literal(intro+" 出生保护 "+config.spawnProtectionSeconds+" 秒（期间不能攻击）。"));
        if (round.team()) player.displayClientMessage(Component.literal(teamName(round.side(id))+" · 出生保护 "+config.spawnProtectionSeconds+" 秒"),true);
    }
    private void settle() {
        if (!round.running()) return;
        if (round.team()) {
            Side winner=round.winner();
            endRound(winner!=Side.FREE?teamName(winner)+" 率先达到 50 分！ "+round.red()+" : "+round.blue():
                    "一方已无人在线，本局中止。",winner!=Side.FREE);
        } else {
            UUID last=round.survivor();
            ServerPlayer p=last==null?null:find(last);
            endRound(p!=null?"最后存活："+p.getScoreboardName()+"，乱斗胜利！":
                    round.aliveCount()>1?"乱斗时间已到，多人存活，平局。":"乱斗结束，无人生还。",p!=null);
        }
    }
    void endRound(String reason,boolean victory) {
        if (!round.running()) return;
        boolean result=round.team() && victory;
        if (result) syncBoard(Wire.RESULT);
        announce(reason);
        for (UUID id:round.players()) {
            ServerPlayer player=find(id);
            if (player==null) continue;
            resetClient(player,!result);
            if (victory && !(player instanceof FakePlayer)) {
                boolean won=round.team()?round.side(id)==round.winner():id.equals(round.survivor());
                player.connection.send(new ClientboundSetTitlesAnimationPacket(5,45,10));
                player.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(reason)));
                player.connection.send(new ClientboundSetTitleTextPacket(Component.literal(won?"胜利":"本局结束")
                        .withStyle(won?ChatFormatting.GOLD:ChatFormatting.GRAY)));
            }
            if (player.isAlive()) {
                player.closeContainer();
                lobby(player,false);
            }
        }
        LOG.info("Arena round ended: {} {}",round.arena().label(),reason);
        round.finish(); active=null; shields.clear(); pendingSpawns.clear(); countdown=-1;
    }

    private void announce(String message) {
        server.getPlayerList().broadcastSystemMessage(Component.literal("[FFA] " + message), false);
    }

    private static void send(ServerPlayer player, Object packet) {
        // Forge FakePlayer 没有 Netty Channel；不能对它进行客户端协议检测或发包。
        if (player instanceof FakePlayer) return;
        if (FfaNetwork.CHANNEL.isRemotePresent(player.connection.connection))
            FfaNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
    }

    private Wire.Board makeBoard(int phase) {
        List<Wire.Member> members=new ArrayList<>();
        for (UUID id:round.players()) {
            ServerPlayer player=find(id);
            if (player!=null && round.side(id)!=Side.FREE) members.add(new Wire.Member(
                    id,player.getScoreboardName(),round.side(id)==Side.RED,round.kills(id),round.deaths(id)));
        }
        return new Wire.Board(phase,round.arena().name(),round.red(),round.blue(),members);
    }
    private void syncBoard(int phase) {
        if (!round.team()) return;
        Wire.Board board=makeBoard(phase);
        for (UUID id:round.players()) {
            ServerPlayer player=find(id);
            if (player==null) continue;
            if (ArenaNet.has(player)) ArenaNet.send(player,board);
            else legacyScore(player);
        }
    }
    private void legacyScore(ServerPlayer p) {
        p.displayClientMessage(Component.literal("§c红 "+round.red()+"  §f/ 50 /  §b"+round.blue()+" 蓝§r  |  你是 "
                +teamName(round.side(p.getUUID()))),true);
    }
    void openArmory(ServerPlayer p) {
        if (!ArenaNet.has(p)) throw new IllegalArgumentException("请在客户端另装 kewen-armory-client-2.0.0.jar，保留原有 FFA Client");
        if (round.running() && !round.team() && round.contains(p.getUUID()))
            throw new IllegalArgumentException("乱斗使用随机配装；回大厅后可设置团队竞技配装");
        armory.requireReady();
        if (lastOpen.getOrDefault(p.getUUID(),-20L)+10>clock) throw new IllegalArgumentException("请稍后再打开");
        lastOpen.put(p.getUUID(),clock);
        ArenaNet.send(p,armory.catalog(p,round.team() && round.contains(p.getUUID())));
    }
    private void request(ServerPlayer p,Wire.Call message) {
        if (server==null || armory==null || p.getServer()!=server || !ArenaNet.has(p)) return;
        UUID id=p.getUUID();
        try {
            if (message.action()==Wire.OPEN) { openArmory(p); return; }
            if (round.running() && !round.team() && round.contains(id))
                throw new IllegalArgumentException("当前是乱斗，不能更换本局武器");
            if (message.action()==Wire.OPTIONS) {
                if (optionRates.merge(id,1,Integer::sum)>12) {
                    if (optionRates.get(id)==13) ArenaNet.send(p,new Wire.Reply(false,"选择过快，请稍后重新选择"));
                    return;
                }
                ArenaNet.send(p,new Wire.Options(message.gun(),armory.options(message.gun())));
                return;
            }
            if (lastSave.getOrDefault(id,-20L)+5>clock) throw new IllegalArgumentException("保存过快，请稍后再试");
            lastSave.put(id,clock);
            armory.save(p,message.kit());
            ArenaNet.send(p,new Wire.Reply(true,round.team() && round.contains(id)?
                    "配装已保存，下次重生生效。":"配装已保存，团队竞技开局生效。"));
        } catch (IllegalArgumentException rejected) {
            ArenaNet.send(p,new Wire.Reply(false,rejected.getMessage()));
        } catch (RuntimeException error) {
            LOG.warn("TDM armory operation failed for {}",p.getScoreboardName(),error);
            ArenaNet.send(p,new Wire.Reply(false,"装备校验失败，未更换原配装。请重开战备室。"));
        }
    }

    @SubscribeEvent
    public void tick(TickEvent.ServerTickEvent e) {
        if (e.phase!=TickEvent.Phase.END || server==null || config==null) return;
        clock++;
        if (clock%20==0) optionRates.clear();
        if (round.running()) {
            if (round.tickExpired()) { settle(); return; }
            if (!pendingSpawns.isEmpty()) {
                processRespawns();
                if (!round.running()) return;
            }
            if (clock%20==0) {
                for (UUID id:round.players()) {
                    var p=find(id);
                    if (p==null || !p.isAlive() || !round.active(id)) continue;
                    if (round.team() && !ArenaNet.has(p)) legacyScore(p);
                    if (!round.team() && (round.remaining()==1200 || round.remaining()==200))
                        p.displayClientMessage(Component.literal("本局还剩 "+round.remaining()/20+" 秒"),true);
                    var key=active.key();
                    // 自定义地图绝不套用旧试验场的 x/z ±32、y 60..110 限制。
                    // 越界只纠正位置，不回血、补弹或刷新无敌时间。
                    if (!p.level().dimension().location().toString().equals(active.points().get(0).dimension())
                            || (key.builtin() && (p.getY()<60 || p.getY()>110 || Math.abs(p.getX()-key.center())>32 || Math.abs(p.getZ())>32)))
                        relocate(p);
                }
            }
        } else if (config.shouldAutoStart(round.players().size())) {
            if (countdown<0) {
                countdown=config.autoStartSeconds*20;
                announce(config.autoStartSeconds+" 秒后开始，/ffa 投票。");
            }
            if (--countdown<=0) {
                try { startRound(null,null,false); }
                catch (IllegalArgumentException | IllegalStateException ex) { announce("无法自动开始："+ex.getMessage()); countdown=-1; }
            }
        } else countdown=-1;
    }
    @SubscribeEvent
    public void login(PlayerEvent.PlayerLoggedInEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        restoreInventory(p); lobby(p,true); resetClient(p,true);
        p.sendSystemMessage(Component.literal("右键指南针或 /ffa 选图。乱斗一条命；团队竞技先到 50 分。/ffa loadout 设置配装。"));
    }
    @SubscribeEvent
    public void logout(PlayerEvent.PlayerLoggedOutEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        UUID id=p.getUUID();
        lastOpen.remove(id); lastSave.remove(id); optionRates.remove(id);
        leave(p,false);
    }
    @SubscribeEvent
    public void clonePlayer(PlayerEvent.Clone e) {
        CompoundTag data=e.getOriginal().getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        e.getEntity().getPersistentData().put(Player.PERSISTED_NBT_TAG,data.copy());
    }
    @SubscribeEvent
    public void respawn(PlayerEvent.PlayerRespawnEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || e.isEndConquered()) return;
        UUID id=p.getUUID();
        // 原版会在重建玩家实体时再次同步位置和朝向，等它结束后再按登记位置部署。
        // 等待期间玩家仍不在存活集合内；退出、结算、停服都会取消排队。
        if (round.team() && round.contains(id) && !round.active(id) && !round.ended()) {
            // 首个确认包此时还可能按死亡地点而非原版重生点比较位移。
            // 同步原版传送后的运动基准；两 tick 后部署到队伍坐标时再同步一次。
            if (!(p instanceof FakePlayer)) p.connection.resetPosition();
            p.getInventory().clearContent();
            pendingSpawns.putIfAbsent(id,clock+2);
            return;
        }
        if (round.active(id)) return;
        // MC 需要重建死亡的玩家实体。乱斗只送回无战斗权限的大厅，绝不发枪或重新加入存活名单。
        resetClient(p,!round.team() && round.running());
        lobby(p,!round.contains(id));
        if (round.running() && !round.team() && round.contains(id))
            p.sendSystemMessage(Component.literal("本局已淘汰，请在大厅等待下一局。"));
    }
    private void processRespawns() {
        for (UUID id:List.copyOf(pendingSpawns.keySet())) {
            if (pendingSpawns.get(id)>clock) continue;
            pendingSpawns.remove(id);
            ServerPlayer p=find(id);
            if (p==null || !p.isAlive() || !round.respawn(id)) continue;
            try { spawn(p); syncBoard(Wire.LIVE); }
            catch (RuntimeException error) {
                LOG.error("TDM respawn failed",error);
                endRound("出生点或配装无效，已安全结束本局",false);
                return;
            }
        }
    }
    private boolean allowedHit(UUID attacker,UUID victim) {
        return round.canHit(attacker,victim) && shields.getOrDefault(victim,0L)<=clock
                && (attacker==null || shields.getOrDefault(attacker,0L)<=clock);
    }
    private static ServerPlayer attacker(net.minecraft.world.damagesource.DamageSource source) {
        if (source.getEntity() instanceof ServerPlayer p) return p;
        if (source.getDirectEntity() instanceof Projectile shot && shot.getOwner() instanceof ServerPlayer p) return p;
        return null; // 环境伤害不沿用上一次攻击者，避免摔死、虚空死亡被计分。
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public void attack(LivingAttackEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer victim)) return;
        var a=attacker(e.getSource());
        if (!allowedHit(a==null?null:a.getUUID(),victim.getUUID())) e.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public void shot(GunShootEvent e) {
        if (!(e.getShooter() instanceof ServerPlayer shooter) || !round.team()
                || !round.contains(shooter.getUUID()) || !e.isCancelable()) return;
        var stack=e.getGunItemStack(); IGun gun=IGun.getIGunOrNull(stack);
        if (!round.active(shooter.getUUID()) || gun==null || !armory.allowsGun(gun.getGunId(stack).toString())
                || !gun.hasAttachmentLock(stack)) e.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public void bullet(EntityHurtByGunEvent.Pre e) {
        if (!(e.getHurtEntity() instanceof ServerPlayer target) || !(e.getAttacker() instanceof ServerPlayer shooter)) return;
        if (!allowedHit(shooter.getUUID(),target.getUUID()) || (round.team() && (e.getGunId()==null
                || !armory.allowsGun(e.getGunId().toString())))) e.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void died(LivingDeathEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer victim) || !round.active(victim.getUUID())) return;
        ServerPlayer a=attacker(e.getSource());
        var result=round.death(victim.getUUID(),a==null?null:a.getUUID());
        if (!result.accepted()) return;
        shields.remove(victim.getUUID());
        if (round.team()) syncBoard(Wire.LIVE);
        else resetClient(victim,true);
        if (!result.credited() || a==null) return;
        ItemStack weapon=a.getMainHandItem();
        String gunId=weapon.hasTag()?weapon.getTag().getString("GunId"):"";
        KillSyncS2CPacket packet=new KillSyncS2CPacket(a.getUUID(),a.getId(),a.getScoreboardName(),victim.getScoreboardName(),
                weapon.getHoverName().getString(),a.distanceTo(victim),gunId,"",true);
        for (var online:server.getPlayerList().getPlayers()) send(online,packet);
    }
    @SubscribeEvent
    public void interact(PlayerInteractEvent.RightClickItem event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getItemStack().hasTag()
                && event.getItemStack().getTag().getBoolean(MENU_KEY)) {
            openMenu(player,0); event.setCanceled(true); event.setCancellationResult(InteractionResult.SUCCESS);
        }
    }
    @SubscribeEvent
    public void pickup(EntityItemPickupEvent e) {
        if (round.contains(e.getEntity().getUUID())) e.setCanceled(true);
    }
    @SubscribeEvent
    public void blockUse(PlayerInteractEvent.RightClickBlock e) {
        if (round.contains(e.getEntity().getUUID()) && e.getLevel().getBlockEntity(e.getPos())!=null) e.setCanceled(true);
    }

    @SubscribeEvent
    public void breakBlock(BlockEvent.BreakEvent event) {
        if (!event.getPlayer().hasPermissions(2) || round.contains(event.getPlayer().getUUID())) event.setCanceled(true);
    }

    @SubscribeEvent
    public void placeBlock(BlockEvent.EntityPlaceEvent event) {
        if (event.getEntity() instanceof ServerPlayer player
                && (!player.hasPermissions(2) || round.contains(player.getUUID()))) event.setCanceled(true);
    }

    @SubscribeEvent
    public void explosion(ExplosionEvent.Detonate event) {
        event.getAffectedBlocks().clear();
    }

    @SubscribeEvent
    public void toss(ItemTossEvent event) {
        if (round.contains(event.getPlayer().getUUID())) {
            event.setCanceled(true); event.getPlayer().getInventory().add(event.getEntity().getItem());
        }
    }

    @SubscribeEvent
    public void stopping(ServerStoppingEvent event) {
        endRound("服务器关闭",false);
        for (ServerPlayer p:event.getServer().getPlayerList().getPlayers()) restoreInventory(p);
        round=new RoundState(); shields.clear(); pendingSpawns.clear(); lastOpen.clear(); lastSave.clear(); optionRates.clear();
        config=null; server=null; forced=null;
    }

    private static Item mapIcon(Key key) {
        if (key.mode()==Mode.TEAM) return Items.CROSSBOW;
        for (Ground g:ARENAS) if (g.id.equals(key.name())) return g.icon;
        return Items.FILLED_MAP;
    }
    void openMenu(ServerPlayer player,int page) {
        List<Key> all=maps().playable();
        int pages=Math.max(1,(all.size()+17)/18);
        int current=Math.min(Math.max(0,page),pages-1);
        List<Key> shown=List.copyOf(all.subList(current*18,Math.min(all.size(),(current+1)*18)));
        Container contents=new SimpleContainer(27);
        for (int i=0;i<shown.size();i++) {
            Key key=shown.get(i);
            String name=key.label();
            if (key.mode()==Mode.FFA) for (Ground g:ARENAS) if (g.id.equals(key.name())) name+=" · "+g.name;
            contents.setItem(i,icon(mapIcon(key),(key.mode()==Mode.TEAM?"§b":"§e")+name+" §7| "+round.votes(key)+" 票"));
        }
        contents.setItem(18,icon(Items.EMERALD,"加入对局"));
        if (current>0) contents.setItem(19,icon(Items.ARROW,"上一页"));
        contents.setItem(21,icon(Items.ANVIL,"团队竞技 · 战备室"));
        contents.setItem(22,icon(Items.DIAMOND,"按投票结果立即开始"));
        if (current+1<pages) contents.setItem(25,icon(Items.ARROW,"下一页"));
        contents.setItem(26,icon(Items.BARRIER,"退出并恢复背包"));
        player.openMenu(new SimpleMenuProvider((id,inv,owner)->new Selector(id,inv,contents,shown,current,pages),
                Component.literal("竞技场 · 投票 "+(current+1)+"/"+pages)));
    }
    private static ItemStack icon(Item item,String label) {
        ItemStack stack=new ItemStack(item);stack.setHoverName(Component.literal(label));return stack;
    }
    private final class Selector extends ChestMenu {
        private final List<Key> visible;
        private final int page,pages;
        Selector(int id,Inventory inv,Container contents,List<Key> visible,int page,int pages) {
            super(MenuType.GENERIC_9x3,id,inv,contents,3);
            this.visible=visible;this.page=page;this.pages=pages;
        }
        @Override public void clicked(int slot,int button,ClickType type,Player player) {
            if (!(player instanceof ServerPlayer online)) return;
            if (button==0 && type==ClickType.PICKUP && slot>=0 && slot<27) {
                try {
                    if (slot<visible.size()) { online.closeContainer(); vote(online,visible.get(slot)); return; }
                    if (slot==19 && page>0) { openMenu(online,page-1);return; }
                    if (slot==25 && page+1<pages) { openMenu(online,page+1);return; }
                    if (slot==18) { online.closeContainer(); join(online); return; }
                    if (slot==21) { online.closeContainer(); openArmory(online); return; }
                    if (slot==22) { online.closeContainer(); join(online); startRound(null,null,online.hasPermissions(2));return; }
                    if (slot==26) { online.closeContainer(); leave(online,true); return; }
                } catch (IllegalArgumentException | IllegalStateException error) {
                    online.sendSystemMessage(Component.literal(error.getMessage()).withStyle(ChatFormatting.RED));return;
                }
            }
            broadcastFullState();
        }
        @Override public ItemStack quickMoveStack(Player p,int slot) { return ItemStack.EMPTY; }
        @Override public boolean stillValid(Player p) { return true; }
    }

    String checkLoadouts() {
        int armed = 0;
        int attachments = 0;
        var selectionRandom = net.minecraft.util.RandomSource.create(20261112L);
        for (int i = 0; i < 1000; i++) {
            var pair = gunPool.primaryPair(selectionRandom);
            if (pair.size() != 2 || pair.get(0).id.equals(pair.get(1).id))
                throw new IllegalStateException("双主武器重复或数量错误");
            if (gunPool.chooseKnife(selectionRandom)) {
                if (gunPool.randomKnife(selectionRandom).isEmpty())
                    throw new IllegalStateException("副武器刀为空");
            } else if (TeamArmory.fresh(gunPool.randomPistol(selectionRandom)).isEmpty())
                throw new IllegalStateException("副武器手枪为空");
        }
        for (FfaConfig.Gun spec : gunPool.guns()) {
            ItemStack stack = TeamArmory.fresh(spec);
            int installed = gunPool.installAttachments(stack, net.minecraft.util.RandomSource.create(42L));
            if (installed > 0) armed++;
            attachments += installed;
            if (!stack.getOrCreateTag().getString("GunId").equals(spec.id))
                throw new IllegalStateException("配件改变了枪械 ID");
        }
        ItemStack regression = TeamArmory.fresh(gunPool.guns().get(0));
        CompoundTag before = regression.getOrCreateTag().copy();
        int result = gunPool.transactionalInstall(regression, working -> {
            working.getOrCreateTag().putString("GunId", "ffa:injected_invalid");
            throw new IllegalStateException("rollback-regression-injection");
        });
        if (result != 0 || !before.equals(regression.getTag()))
            throw new IllegalStateException("配件异常未正确回滚");
        int checked=0;
        if (armory.ready()) {
            Wire.Kit kit=armory.defaults();
            var gun=kit.main().gun();
            var choices=armory.options(gun);
            for (Wire.Entry part:choices) {
                int slot=Wire.SLOTS.indexOf(part.type());
                var configured=kit.with(0,kit.main().with(slot,part.id()));
                var built=armory.build(configured);
                verify(IGun.getIGunOrNull(built.get(0)).hasAttachmentLock(built.get(0)),"配件锁失效");
                checked++;
            }
        }
        return "guns="+gunPool.guns().size()+" gunsWithAttachments="+armed+" attachments="+attachments
                +" rollback=PASS dualSelections=1000 TDM_firstGun_parts="+checked;
    }
    private static void verify(boolean condition,String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    String selfTest() throws ReflectiveOperationException {
        if (!server.getPlayerList().getPlayers().isEmpty() || round.running() || !round.players().isEmpty())
            throw new IllegalStateException("自检仅允许在无人在线、无回合时执行");
        for (Ground arena : ARENAS) {
            ServerLevel level = server.overworld();
            if (!level.getBlockState(new BlockPos(arena.x - 26, 63, arena.z - 26)).is(Blocks.SMOOTH_STONE)
                    || !level.getBlockState(new BlockPos(arena.x + 32, 64, arena.z)).is(Blocks.BARRIER))
                throw new IllegalStateException("场地地面或边界不正确: " + arena.id);
        }
        if (ModList.get().isLoaded("immersive_ballistic") && !Blocks.STONE_PRESSURE_PLATE.defaultBlockState()
                .is(TagKey.create(Registries.BLOCK, ResourceLocation.parse("tacztweaks:air"))))
            throw new IllegalStateException("枪弹透射标签未加载，请检查兼容数据包");
        Class<?> api = Class.forName("com.tacz.guns.api.TimelessAPI");
        Class<?> gunApi = Class.forName("com.tacz.guns.api.item.IGun");
        for (FfaConfig.Gun spec : gunPool.guns()) {
            Object index = api.getMethod("getCommonGunIndex", ResourceLocation.class)
                    .invoke(null, ResourceLocation.parse(spec.id));
            if (!(index instanceof Optional<?> optional) || optional.isEmpty())
                throw new IllegalStateException("枪械未被 TaCZ 加载: " + spec.id);
            ItemStack stack = TeamArmory.fresh(spec);
            gunPool.installAttachments(stack, server.overworld().random);
            Object gun = gunApi.getMethod("getIGunOrNull", ItemStack.class).invoke(null, stack);
            Object count = gunApi.getMethod("getCurrentAmmoCount", ItemStack.class).invoke(gun, stack);
            Object dummy = gunApi.getMethod("useDummyAmmo", ItemStack.class).invoke(gun, stack);
            if (!Integer.valueOf(spec.magazine).equals(count) || !Boolean.TRUE.equals(dummy))
                throw new IllegalStateException("枪械弹匣或备用弹药配置不正确: " + spec.id);
        }
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            KillSyncS2CPacket packet = new KillSyncS2CPacket(UUID.randomUUID(), 1, "selftest_a", "selftest_b",
                    "TaCZ", 12.5F, "tacz:m4a1", "", true);
            KillSyncS2CPacket.encode(packet, buffer);
            KillSyncS2CPacket decoded = KillSyncS2CPacket.decode(buffer);
            if (!decoded.attackerUuid().equals(packet.attackerUuid()) || !decoded.gunId().equals(packet.gunId())
                    || !decoded.countForEffects()) throw new IllegalStateException("FFA 客户端击杀协议往返失败");
        } finally { buffer.release(); }
        simulatePlayers();
        return "guns="+gunPool.guns().size()+" inventory=PASS FFA=one-life no-rejoin, TDM=balanced/shield/no-friendly-fire/50, kit=PASS, codec=PASS; "+status();
    }
    private void simulatePlayers() {
        // 只在无真人、无对局时使用；不向真实地形、配置或真人背包写入测试数据。
        var originalRound=round;
        long savedClock=clock;
        int savedCountdown=countdown;
        var savedForced=forced;
        var savedShields=new HashMap<>(shields);
        round=new RoundState(); forced=null;
        try {
            List<ServerPlayer> probes=new ArrayList<>();
            for (int i=0;i<4;i++) {
                var p=FakePlayerFactory.get(server.overworld(),new GameProfile(
                        UUID.nameUUIDFromBytes(("kewen:arena:qa:"+i).getBytes(StandardCharsets.UTF_8)),"ArenaProbe"+i));
                testPlayers.put(p.getUUID(),p);
                p.getInventory().clearContent();
                p.getPersistentData().remove(Player.PERSISTED_NBT_TAG);
                probes.add(p);
            }
            var a=probes.get(0); var b=probes.get(1); var c=probes.get(2);
            a.getInventory().setItem(0,new ItemStack(Items.DIAMOND,3));
            openMenu(a,0);
            verify(a.containerMenu instanceof Selector,"菜单未打开");
            var menu=(Selector)a.containerMenu;
            menu.clicked(0,0,ClickType.QUICK_MOVE,a);
            verify(menu.getSlot(0).getItem().is(Items.GRASS_BLOCK) && a.getInventory().getItem(0).is(Items.DIAMOND),"菜单可取物");
            menu.clicked(1,0,ClickType.PICKUP,a);
            verify(round.contains(a.getUUID()) && a.containerMenu!=menu,"投票未生效");
            join(b); join(c); startRound(null,null,false);
            verify(round.arena().equals(new Key(Mode.FFA,"cover")),"选图错误");
            var first=a.getInventory().getItem(0); var second=a.getInventory().getItem(1);
            verify(first.hasTag() && first.getTag().getInt("DummyAmmo")==9999
                    && !first.getTag().getString("GunId").equals(second.getOrCreateTag().getString("GunId"))
                    && !a.getInventory().getItem(2).isEmpty(),"乱斗配装异常");
            var hit=new LivingAttackEvent(b,a.damageSources().playerAttack(a),2);attack(hit);
            verify(hit.isCanceled()==(config.spawnProtectionSeconds>0),"出生保护异常");
            clock+=config.spawnProtectionSeconds*20L+1;
            hit=new LivingAttackEvent(b,a.damageSources().playerAttack(a),2);attack(hit);
            verify(!hit.isCanceled(),"保护期过后伤害未生效");
            died(new LivingDeathEvent(b,a.damageSources().playerAttack(a)));
            respawn(new PlayerEvent.PlayerRespawnEvent(b,false));
            verify(!round.active(b.getUUID()) && !b.getInventory().getItem(0).is(ForgeRegistries.ITEMS.getValue(
                    ResourceLocation.parse("tacz:modern_kinetic_gun"))) && round.kills(a.getUUID())==0,"乱斗阵亡后重回场内或计分");
            leave(b,true);join(b);
            verify(!round.active(b.getUUID()),"重进绕过一命规则");
            died(new LivingDeathEvent(c,a.damageSources().fall()));
            verify(round.ended() && a.getUUID().equals(round.survivor()),"乱斗未按最后生还结算");
            settle();
            verify(!round.running(),"乱斗结束失败");
            join(probes.get(3));
            var kit=armory.defaults();
            List<Wire.Entry> options=armory.options(kit.main().gun());
            if (!options.isEmpty()) {
                var part=options.get(0);
                kit=kit.with(0,kit.main().with(Wire.SLOTS.indexOf(part.type()),part.id()));
            }
            armory.save(a,kit);
            verify(kit.equals(armory.selected(a)),"保存的配装不一致");
            boolean refused=false;
            try { armory.save(a,kit.with(0,Wire.Weapon.bare("kewen:invalid_gun"))); }
            catch (IllegalArgumentException expected) { refused=true; }
            verify(refused && kit.equals(armory.selected(a)),"未拒绝无效枪械或破坏了原配装");
            startRound(Mode.TEAM,new Key(Mode.TEAM,"training"),true);
            verify(round.count(Side.RED)==2 && round.count(Side.BLUE)==2,"分队人数不均");
            var ally=probes.stream().filter(p->p!=a && round.side(p.getUUID())==round.side(a.getUUID())).findFirst().orElseThrow();
            var enemy=probes.stream().filter(p->round.side(p.getUUID())!=round.side(a.getUUID())).findFirst().orElseThrow();
            verify(a.getInventory().getItem(0).getOrCreateTag().getString("GunId").equals(kit.main().gun()),"保存配装未实际发放");
            clock+=config.spawnProtectionSeconds*20L+1;
            var friendly=new LivingAttackEvent(ally,a.damageSources().playerAttack(a),2);attack(friendly);
            verify(friendly.isCanceled(),"友军伤害未关闭");
            var shooter=a.damageSources().playerAttack(a);
            for (int n=1;n<=RoundState.TARGET;n++) {
                var normal=new LivingAttackEvent(enemy,shooter,2);attack(normal);
                verify(!normal.isCanceled(),"敌方伤害被错误取消");
                died(new LivingDeathEvent(enemy,shooter));
                died(new LivingDeathEvent(enemy,shooter));
                verify(round.red()+round.blue()==n && round.kills(a.getUUID())==n && round.deaths(enemy.getUUID())==n,
                        "分数重复或遗漏");
                if (n<RoundState.TARGET) {
                    respawn(new PlayerEvent.PlayerRespawnEvent(enemy,false));
                    verify(!round.active(enemy.getUUID()),"部署延迟期间不应允许伤害");
                    clock+=2;processRespawns();
                    verify(round.active(enemy.getUUID()) && !enemy.getInventory().getItem(0).isEmpty(),"团队竞技重生失败");
                    clock+=config.spawnProtectionSeconds*20L+1;
                }
            }
            verify(round.winner()==round.side(a.getUUID()) && round.ended(),"50 分未锁定胜方");
            FriendlyByteBuf buf=new FriendlyByteBuf(Unpooled.buffer());
            try {
                var board=makeBoard(Wire.RESULT); board.write(buf);
                verify(board.equals(Wire.Board.read(buf)),"比分同步编解码失败");
                var catalog=armory.catalog(a,true);catalog.write(buf);
                verify(catalog.equals(Wire.Catalog.read(buf)),"枪械目录编解码失败");
            } finally { buf.release(); }
            settle(); leave(a,true);
            verify(a.getInventory().getItem(0).is(Items.DIAMOND) && a.getInventory().getItem(0).getCount()==3,"退出未恢复原背包");
            LOG.info("Arena simulated player tests passed (not a real-client test)");
        } finally {
            for (var p:testPlayers.values()) {
                try { p.closeContainer();restoreInventory(p); }
                catch (RuntimeException cleanup) { LOG.warn("Fake-player cleanup",cleanup); }
            }
            testPlayers.clear(); round=originalRound; active=null; forced=savedForced;
            countdown=savedCountdown; clock=savedClock;
            pendingSpawns.clear();shields.clear();shields.putAll(savedShields);
        }
    }
}
