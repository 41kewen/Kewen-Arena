package moe.kewen.ffa;

import java.util.ArrayList;
import java.util.List;

/** 枪池与配件策略；自动模式只使用 TaCZ 已加载的索引。 */
public final class FfaConfig {
    public int roundSeconds = 300;
    public int killLimit = 30;
    public int spawnProtectionSeconds = 3;
    public int autoStartPlayers = 2;
    public boolean autoStartEnabled = true;
    public int autoStartSeconds = 15;
    public int arenaRadius = 32;
    public List<Gun> guns = new ArrayList<>();
    public boolean autoGunPool = true;
    public boolean excludeExplosiveGuns = true;
    public List<String> gunBlacklist = new ArrayList<>();
    public boolean randomAttachments = true;
    public List<String> attachmentTypes = new ArrayList<>(List.of("SCOPE", "MUZZLE", "GRIP", "STOCK", "LASER"));
    public List<String> attachmentBlacklist = new ArrayList<>();

    public static final class Gun {
        public String id;
        public String fireMode;
        public int magazine;

        public Gun(String id, String fireMode, int magazine) {
            this.id = id;
            this.fireMode = fireMode;
            this.magazine = magazine;
        }
    }

    public void validate() {
        if (roundSeconds < 30 || roundSeconds > 3600 || killLimit < 1 || killLimit > 1000
                || spawnProtectionSeconds < 0 || spawnProtectionSeconds > 15
                || autoStartPlayers < 1 || autoStartPlayers > 64
                || autoStartSeconds < 5 || autoStartSeconds > 300
                || arenaRadius != 32 || guns == null || (!autoGunPool && guns.isEmpty())) {
            throw new IllegalArgumentException("FFA 配置不合法：检查回合时长、人数、枪池和保护时间；首版场地半径固定32");
        }
        validateIds(gunBlacklist);
        validateIds(attachmentBlacklist);
        if (attachmentTypes == null || attachmentTypes.stream().distinct().count() != attachmentTypes.size()
                || attachmentTypes.stream().anyMatch(type -> type == null || !List.of("SCOPE", "MUZZLE", "GRIP", "STOCK", "LASER").contains(type))) {
            throw new IllegalArgumentException("配件类型仅支持 SCOPE/MUZZLE/GRIP/STOCK/LASER，且不能重复");
        }
        for (Gun gun : guns) {
            if (gun == null || gun.id == null || !gun.id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")
                    || gun.magazine < 1 || gun.magazine > 200
                    || !List.of("AUTO", "SEMI", "BURST").contains(gun.fireMode)) {
                throw new IllegalArgumentException("FFA 枪械配置不合法");
            }
        }
    }

    private static void validateIds(List<String> ids) {
        if (ids == null || ids.stream().anyMatch(id -> id == null || !id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")))
            throw new IllegalArgumentException("枪械/配件黑名单必须是有效资源 ID");
    }

    public boolean shouldAutoStart(int players) {
        return autoStartEnabled && players >= autoStartPlayers;
    }
}
