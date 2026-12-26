package moe.kewen.ffa;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/** 反射对接已验证的 TaCZ 1.1.7 公共 API，避免将第三方实现嵌入核心。 */
final class LoadedGunPool {
    private static final Logger LOG = com.mojang.logging.LogUtils.getLogger();
    private final java.util.Set<String> warned = new java.util.HashSet<>();
    private record Attachment(ResourceLocation id, Object type) { }
    private final List<FfaConfig.Gun> guns;
    private final List<Attachment> attachments;
    private final Class<?> gunApi;
    private final Class<?> typeApi;
    private List<FfaConfig.Gun> primaryGuns = List.of();
    private List<FfaConfig.Gun> pistols = List.of();
    private List<ItemStack> knives = List.of();

    private LoadedGunPool(List<FfaConfig.Gun> guns, List<Attachment> attachments,
                          Class<?> gunApi, Class<?> typeApi) {
        this.guns = List.copyOf(guns);
        this.attachments = List.copyOf(attachments);
        this.gunApi = gunApi;
        this.typeApi = typeApi;
    }

    static LoadedGunPool load(FfaConfig config, Logger log) {
        try {
            Class<?> api = Class.forName("com.tacz.guns.api.TimelessAPI");
            Class<?> gunApi = Class.forName("com.tacz.guns.api.item.IGun");
            Class<?> typeApi = Class.forName("com.tacz.guns.api.item.attachment.AttachmentType");
            List<FfaConfig.Gun> guns = new ArrayList<>();
            Collection<?> entries = (Collection<?>) api.getMethod("getAllCommonGunIndex").invoke(null);
            for (Object value : entries) {
                Map.Entry<?, ?> entry = (Map.Entry<?, ?>) value;
                String id = entry.getKey().toString();
                if (config.gunBlacklist.contains(id)) continue;
                if (!config.autoGunPool && config.guns.stream().noneMatch(gun -> gun.id.equals(id))) continue;
                Object index = entry.getValue();
                Object data = call(index, "getGunData");
                Object bullet = call(index, "getBulletData");
                if (data == null || bullet == null) continue;
                Object explosion = call(bullet, "getExplosionData");
                if (config.excludeExplosiveGuns && explosion != null && Boolean.TRUE.equals(call(explosion, "isExplode"))) continue;
                int magazine = ((Number) call(data, "getAmmoAmount")).intValue();
                List<?> modes = (List<?>) call(data, "getFireModeSet");
                if (magazine < 1 || magazine > 10000 || modes == null || modes.isEmpty()) {
                    log.warn("FFA skipped invalid loaded gun: {}", id);
                    continue;
                }
                String mode = modes.get(0).toString();
                if (!List.of("AUTO", "SEMI", "BURST").contains(mode)) continue;
                if (config.autoGunPool) guns.add(new FfaConfig.Gun(id, mode, magazine));
                else guns.add(config.guns.stream().filter(gun -> gun.id.equals(id)).findFirst().orElseThrow());
            }
            guns.sort(java.util.Comparator.comparing(gun -> gun.id));
            if (guns.isEmpty()) throw new IllegalStateException("FFA 没有可用枪械：检查 TaCZ 枪包加载结果及黑名单");
            List<Attachment> attachments = new ArrayList<>();
            if (config.randomAttachments) {
                Collection<?> attachmentEntries = (Collection<?>) api.getMethod("getAllCommonAttachmentIndex").invoke(null);
                for (Object value : attachmentEntries) {
                    Map.Entry<?, ?> entry = (Map.Entry<?, ?>) value;
                    ResourceLocation id = (ResourceLocation) entry.getKey();
                    Object type = call(entry.getValue(), "getType");
                    if (type != null && config.attachmentTypes.contains(type.toString()) && !config.attachmentBlacklist.contains(id.toString()))
                        attachments.add(new Attachment(id, type));
                }
            }
            log.info("FFA loaded gun pool: {} guns, {} attachment candidates", guns.size(), attachments.size());
            LoadedGunPool pool = new LoadedGunPool(guns, attachments, gunApi, typeApi);
            List<FfaConfig.Gun> primaries = new ArrayList<>();
            List<FfaConfig.Gun> pistols = new ArrayList<>();
            for (FfaConfig.Gun gun : guns) {
                java.util.Optional<?> index = (java.util.Optional<?>) api.getMethod("getCommonGunIndex", ResourceLocation.class)
                        .invoke(null, ResourceLocation.parse(gun.id));
                String type = call(index.orElseThrow(), "getType").toString().toLowerCase(java.util.Locale.ROOT);
                if (type.equals("pistol")) pistols.add(gun);
                else if (List.of("rifle", "smg", "sniper", "shotgun", "mg").contains(type)) primaries.add(gun);
            }
            List<ItemStack> knives = new ArrayList<>();
            try {
                Class<?> meleeApi = Class.forName("me.xjqsh.lrtactical.api.LrTacticalAPI");
                for (Object index : (Collection<?>) meleeApi.getMethod("getMeleeIndexes").invoke(null)) {
                    String id = call(index, "getId").toString();
                    // 不把斧头、大锤等所有近战武器当作刀；只收录带明确刀标识的索引。
                    if (id.contains("knife") || id.contains("dagger") || id.contains("bayonet")) {
                        ItemStack stack = (ItemStack) call(index, "createItemStack");
                        if (!stack.isEmpty()) knives.add(stack);
                    }
                }
            } catch (ClassNotFoundException absent) {
                log.info("LR Tactical absent: secondary weapons use pistols only");
            }
            if (primaries.size() < 2 || (pistols.isEmpty() && knives.isEmpty()))
                throw new IllegalStateException("双主武器配置要求至少两把主武器，以及一把手枪或刀");
            pool.primaryGuns = List.copyOf(primaries);
            pool.pistols = List.copyOf(pistols);
            pool.knives = List.copyOf(knives);
            log.info("FFA loadout pools: primaries={} pistols={} knives={}", primaries.size(), pistols.size(), knives.size());
            return pool;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("TaCZ 枪池 API 不兼容，未使用虚假的默认枪池", error);
        }
    }

    private static Object call(Object target, String name) throws ReflectiveOperationException {
        return target.getClass().getMethod(name).invoke(target);
    }

    List<FfaConfig.Gun> guns() { return guns; }

    List<FfaConfig.Gun> primaryPair(RandomSource random) {
        int first = random.nextInt(primaryGuns.size());
        int second = random.nextInt(primaryGuns.size() - 1);
        if (second >= first) second++;
        return List.of(primaryGuns.get(first), primaryGuns.get(second));
    }

    boolean chooseKnife(RandomSource random) {
        return !knives.isEmpty() && (pistols.isEmpty() || random.nextBoolean());
    }

    ItemStack randomKnife(RandomSource random) { return knives.get(random.nextInt(knives.size())).copy(); }
    FfaConfig.Gun randomPistol(RandomSource random) { return pistols.get(random.nextInt(pistols.size())); }

    @FunctionalInterface
    interface Installer {
        int install(ItemStack working) throws ReflectiveOperationException;
    }

    int installAttachments(ItemStack gun, RandomSource random) {
        return transactionalInstall(gun, working -> installChecked(working, random));
    }

    int transactionalInstall(ItemStack gun, Installer installer) {
        ItemStack working = gun.copy();
        try {
            int count = installer.install(working);
            gun.setTag(working.getTag() == null ? null : working.getTag().copy());
            return count;
        } catch (ReflectiveOperationException | RuntimeException error) {
            String id = gun.getOrCreateTag().getString("GunId");
            if (warned.add(id + ":" + error.getMessage()))
                LOG.warn("FFA attachment rollback, issuing unmodified gun {}: {}", id, error.toString());
            return 0;
        }
    }

    private int installChecked(ItemStack gun, RandomSource random) throws ReflectiveOperationException {
        if (attachments.isEmpty()) return 0;
            Object accessor = gunApi.getMethod("getIGunOrNull", ItemStack.class).invoke(null, gun);
            if (accessor == null) throw new IllegalStateException("随机枪械不是 TaCZ 枪械");
            var item = ForgeRegistries.ITEMS.getValue(ResourceLocation.parse("tacz:attachment"));
            if (item == null || item == Items.AIR) throw new IllegalStateException("TaCZ 配件物品未注册");
            Class<?> attachmentApi = Class.forName("com.tacz.guns.api.item.IAttachment");
            Object emptyAttachment = Class.forName("com.tacz.guns.api.DefaultAssets").getField("EMPTY_ATTACHMENT_ID").get(null);
            Method compatible = gunApi.getMethod("allowAttachment", ItemStack.class, ItemStack.class);
            int installed = 0;
            for (Object type : typeApi.getEnumConstants()) {
                // allowAttachment 对部分专属配件会放行，但取出配件仍要求槽位开放。
                if (!Boolean.TRUE.equals(gunApi.getMethod("allowAttachmentType", ItemStack.class, typeApi).invoke(accessor, gun, type))) continue;
                // 保留内置配件；每个槽最多安装一个，只从允许安装的候选中抽取。
                Object builtin = gunApi.getMethod("getBuiltInAttachmentId", ItemStack.class, typeApi).invoke(accessor, gun, type);
                if (builtin != null && !builtin.equals(emptyAttachment)) continue;
                List<ItemStack> candidates = new ArrayList<>();
                for (Attachment attachment : attachments) {
                    if (!attachment.type.equals(type)) continue;
                    ItemStack stack = new ItemStack(item);
                    Object attachmentAccessor = attachmentApi.getMethod("getIAttachmentOrNull", ItemStack.class).invoke(null, stack);
                    attachmentApi.getMethod("setAttachmentId", ItemStack.class, ResourceLocation.class).invoke(attachmentAccessor, stack, attachment.id);
                    Object actualType = attachmentApi.getMethod("getType", ItemStack.class).invoke(attachmentAccessor, stack);
                    if (!type.equals(actualType)) continue;
                    if (Boolean.TRUE.equals(compatible.invoke(accessor, gun, stack))) candidates.add(stack);
                }
                if (candidates.isEmpty()) continue;
                ItemStack selected = candidates.get(random.nextInt(candidates.size()));
                gunApi.getMethod("installAttachment", ItemStack.class, ItemStack.class).invoke(accessor, gun, selected);
                ItemStack installedStack = (ItemStack) gunApi.getMethod("getAttachment", ItemStack.class, typeApi).invoke(accessor, gun, type);
                Object installedAccessor = attachmentApi.getMethod("getIAttachmentOrNull", ItemStack.class).invoke(null, installedStack);
                Object actual = installedAccessor == null ? null : attachmentApi.getMethod("getAttachmentId", ItemStack.class).invoke(installedAccessor, installedStack);
                Object expected = attachmentApi.getMethod("getAttachmentId", ItemStack.class).invoke(
                        attachmentApi.getMethod("getIAttachmentOrNull", ItemStack.class).invoke(null, selected), selected);
                if (!expected.equals(actual)) throw new IllegalStateException("gun=" + gun.getOrCreateTag().getString("GunId")
                        + " slot=" + type + " expected=" + expected + " actual=" + actual);
                installed++;
            }
            return installed;
    }
}
