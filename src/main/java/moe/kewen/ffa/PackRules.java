package moe.kewen.ffa;

import java.util.*;

/** 按枪包主命名空间授权，而非只取枪 ID 的冒号前缀。默认全部启用。 */
record PackRules(boolean allowList, List<String> ids) {
    PackRules {
        if (ids==null || ids.stream().anyMatch(id -> !valid(id)))
            throw new IllegalArgumentException("枪包规则含无效的主命名空间");
        ids = List.copyOf(new TreeSet<>(ids));
    }
    static boolean valid(String id) { return id!=null && id.matches("[a-z0-9_.-]{1,96}"); }
    static PackRules open() { return new PackRules(false,List.of()); }
    boolean permits(String id) { return ids.contains(id)==allowList; }
    PackRules toggle(String id, boolean enable) {
        List<String> changed = new ArrayList<>(ids);
        if (enable==allowList) changed.add(id); else changed.remove(id);
        return new PackRules(allowList,changed);
    }
    String summary() {
        return (allowList ? "仅允许：" : "已禁用：") + (ids.isEmpty()?"无":String.join(", ",ids));
    }
}
