package moe.kewen.ffa;

import com.google.gson.Gson;
import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import moe.kewen.protocol.Wire;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;

import java.util.*;
import static moe.kewen.protocol.Wire.*;

/** 团队竞技独立白名单。只信任服务端已加载的 TaCZ 索引，既不接收客户端 NBT，也不读取客户端磁盘。 */
final class TeamArmory {
    private static final Gson JSON = new Gson();
    private static final String SAVED = "KewenArenaKitV2";
    private static final List<String> TYPES = List.of("rifle","smg","sniper","shotgun","mg","pistol");
    private final Map<String,FfaConfig.Gun> specs = new LinkedHashMap<>();
    private final Map<String,Entry> guns = new LinkedHashMap<>();
    private final Map<String,Entry> attachments = new TreeMap<>();
    private final Map<String,List<Entry>> choices = new HashMap<>();
    private final Set<String> packs = new TreeSet<>();
    private final Set<String> warned = new HashSet<>();
    private final Logger log;
    private final PackSources sources;
    private final PackRules rules;
    private final List<String> primaries = new ArrayList<>(), pistols = new ArrayList<>();

    TeamArmory(FfaConfig config, LoadedGunPool pool, PackSources sources, PackRules rules, Logger log) {
        this.sources=sources; this.rules=rules; this.log=log;
        for (var gun:pool.guns()) {
            if (!Wire.valid(gun.id)) continue;
            var idx=TimelessAPI.getCommonGunIndex(ResourceLocation.parse(gun.id)).orElseThrow();
            String type=idx.getType().toLowerCase(Locale.ROOT);
            if (!TYPES.contains(type)) continue;
            var keys=sources.owners(true,gun.id);
            packs.addAll(keys);
            if (!sources.allowed(true,gun.id,rules)) continue;
            var builtIn=idx.getGunData().getBuiltInAttachments();
            if (builtIn!=null && builtIn.values().stream().filter(Objects::nonNull)
                    .filter(id->!DefaultAssets.isEmptyAttachmentId(id))
                    .anyMatch(id->!sources.allowed(false,id.toString(),rules) || config.attachmentBlacklist.contains(id.toString()))) continue;
            specs.put(gun.id,gun);
            guns.put(gun.id,new Entry(gun.id,label(idx.getPojo().getName(),gun.id),type,keys.iterator().next()));
            (type.equals("pistol")?pistols:primaries).add(gun.id);
        }
        // randomAttachments 只控制乱斗；手工配件仍需遵守全服槽位和黑名单。
        for (var pair: TimelessAPI.getAllCommonAttachmentIndex()) {
            String id=pair.getKey().toString();
            var idx=pair.getValue();
            if (!Wire.valid(id) || idx.getType()==null || !SLOTS.contains(idx.getType().name())
                    || !config.attachmentTypes.contains(idx.getType().name()) || config.attachmentBlacklist.contains(id)
                    || idx.getPojo().isHidden()) continue;
            var keys=sources.owners(false,id);
            packs.addAll(keys);
            if (!sources.allowed(false,id,rules)) continue;
            attachments.put(id,new Entry(id,label(idx.getPojo().getName(),id),idx.getType().name(),keys.iterator().next()));
        }
        moveFirst(primaries,"tacz:ak47"); moveFirst(primaries,"tacz:m4a1"); moveFirst(pistols,"tacz:glock_17");
        // 停用后即使从磁盘移除了某包，管理员仍可清理旧规则。
        packs.addAll(rules.ids());
        log.info("TDM catalog: packs={}, primaries={}, pistols={}, parts={}, rules={}",
                packs.size(),primaries.size(),pistols.size(),attachments.size(),rules.summary());
    }
    private static void moveFirst(List<String> list,String value) { if (list.remove(value)) list.add(0,value); }
    private static String label(String key,String id) {
        return key==null || key.isEmpty() || key.length()>192 ? id : key;
    }
    boolean ready() { return !primaries.isEmpty() && guns.size()<=MAX_ENTRIES && attachments.size()<=MAX_ENTRIES; }
    Set<String> packs() { return Collections.unmodifiableSet(packs); }
    String display(String pack) { return sources.display(pack); }
    int gunCount() { return guns.size(); }
    int partCount() { return attachments.size(); }
    boolean allowsGun(String id) { return guns.containsKey(id); }
    void requireReady() {
        if (!ready()) throw new IllegalArgumentException("团队枪池需要至少一把可用主武器，枪械和配件分别不能超过 4096 项，请检查 /gunpack list");
    }
    Kit defaults() {
        requireReady();
        return new Kit(Weapon.bare(primaries.get(0)),Weapon.bare(primaries.size()>1?primaries.get(1):""),
                Weapon.bare(pistols.isEmpty()?"":pistols.get(0)));
    }
    Catalog catalog(ServerPlayer player,boolean playing) {
        return new Catalog(List.copyOf(guns.values()),selected(player),playing);
    }
    Kit selected(ServerPlayer player) {
        var tag=player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        if (tag.contains(SAVED)) {
            try {
                Kit kit=JSON.fromJson(tag.getString(SAVED),Kit.class);
                validate(kit);
                return kit;
            } catch (RuntimeException stale) {
                // 管理员变更枪包或升级配置时，不把旧 ID 交还给客户端。
                if (warned.add("stale:"+player.getUUID())) log.info("TDM using allowed defaults for stale saved kit: {}",player.getScoreboardName());
            }
        }
        return defaults();
    }
    void save(ServerPlayer player,Kit kit) {
        build(kit); // 四项检查：白名单、武器类别、真实槽位、安装回读。成功前不保存任何部分。
        CompoundTag tag=player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        tag.putString(SAVED,JSON.toJson(kit));
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG,tag);
    }
    List<ItemStack> issue(ServerPlayer player) {
        try { return build(selected(player)); }
        catch (RuntimeException failure) {
            log.warn("TDM stale equipment fallback: {}",failure.getMessage());
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal("原配装不可用，已改发当前枪包允许的基础配装。"));
            return build(defaults());
        }
    }
    static ItemStack fresh(FfaConfig.Gun spec) {
        var item=ForgeRegistries.ITEMS.getValue(ResourceLocation.parse("tacz:modern_kinetic_gun"));
        if (item==null || item==Items.AIR) throw new IllegalStateException("TaCZ 枪械未注册");
        ItemStack gun=new ItemStack(item);
        CompoundTag tag=gun.getOrCreateTag();
        tag.putString("GunId",spec.id); tag.putString("GunFireMode",spec.fireMode);
        tag.putInt("GunCurrentAmmoCount",spec.magazine); tag.putBoolean("HasBulletInBarrel",true);
        tag.putInt("DummyAmmo",9999); tag.putInt("MaxDummyAmmo",9999);
        return gun;
    }
    private static boolean install(ItemStack gun,Entry part) {
        IGun accessor=IGun.getIGunOrNull(gun);
        AttachmentType slot=AttachmentType.valueOf(part.type());
        if (accessor==null || !accessor.allowAttachmentType(gun,slot)) return false;
        ResourceLocation builtin=accessor.getBuiltInAttachmentId(gun,slot);
        if (builtin!=null && !DefaultAssets.isEmptyAttachmentId(builtin)) return false;
        var item=ForgeRegistries.ITEMS.getValue(ResourceLocation.parse("tacz:attachment"));
        if (item==null || item==Items.AIR) return false;
        ItemStack stack=new ItemStack(item);
        IAttachment api=IAttachment.getIAttachmentOrNull(stack);
        if (api==null) return false;
        var expected=ResourceLocation.parse(part.id());
        api.setAttachmentId(stack,expected);
        if (api.getType(stack)!=slot || !accessor.allowAttachment(gun,stack)) return false;
        accessor.installAttachment(gun,stack);
        ItemStack actual=accessor.getAttachment(gun,slot);
        IAttachment installed=IAttachment.getIAttachmentOrNull(actual);
        return installed!=null && expected.equals(installed.getAttachmentId(actual));
    }
    List<Entry> options(String id) {
        if (!allowsGun(id)) throw new IllegalArgumentException("此枪已禁用或未加载，请重新打开战备室");
        return choices.computeIfAbsent(id,key->{
            ItemStack template=fresh(specs.get(key));
            List<Entry> good=new ArrayList<>();
            for (Entry part:attachments.values()) {
                try { if (install(template.copy(),part)) good.add(part); }
                catch (RuntimeException bad) {
                    if (warned.add(key)) log.warn("TDM incompatible candidate {} on {}: {}",part.id(),key,bad.toString());
                }
            }
            return List.copyOf(good);
        });
    }
    private void validate(Kit kit) {
        requireReady();
        if (kit==null) throw new IllegalArgumentException("配装为空");
        int pos=0;
        for (Weapon w:kit.weapons()) {
            boolean pistol=pos++==2;
            if (w.gun().isEmpty()) continue;
            var entry=guns.get(w.gun());
            if (entry==null || pistol!=entry.type().equals("pistol"))
                throw new IllegalArgumentException("该武器已禁用或不属于此武器栏");
            for (int i=0;i<SLOTS.size();i++) {
                String id=w.parts().get(i);
                if (id.isEmpty()) continue;
                Entry part=attachments.get(id);
                if (part==null || !part.type().equals(SLOTS.get(i)) || !options(w.gun()).contains(part))
                    throw new IllegalArgumentException("配件已禁用或与枪械、槽位不兼容");
            }
        }
    }
    List<ItemStack> build(Kit kit) {
        validate(kit);
        List<ItemStack> result=new ArrayList<>(3);
        for (Weapon weapon:kit.weapons()) {
            if (weapon.gun().isEmpty()) { result.add(ItemStack.EMPTY); continue; }
            ItemStack stack=fresh(specs.get(weapon.gun()));
            for (String part:weapon.parts()) if (!part.isEmpty() && !install(stack,attachments.get(part)))
                throw new IllegalArgumentException("配件组合冲突，未保存");
            IGun gun=IGun.getIGunOrNull(stack);
            if (gun==null || !gun.getGunId(stack).toString().equals(weapon.gun()))
                throw new IllegalStateException("组装后枪械校验失败");
            for (int i=0;i<SLOTS.size();i++) {
                String expected=weapon.parts().get(i);
                if (expected.isEmpty()) continue;
                var actual=gun.getAttachment(stack, AttachmentType.valueOf(SLOTS.get(i)));
                var a=IAttachment.getIAttachmentOrNull(actual);
                if (a==null || !expected.equals(a.getAttachmentId(actual).toString()))
                    throw new IllegalArgumentException("组合安装后配件发生冲突");
            }
            gun.setAttachmentLock(stack,true);
            result.add(stack);
        }
        return List.copyOf(result);
    }
}
