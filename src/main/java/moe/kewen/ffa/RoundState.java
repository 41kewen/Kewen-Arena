package moe.kewen.ffa;

import java.util.*;
import moe.kewen.ffa.ArenaBook.Key;

/** 所有状态变更只在服务端主线程进行。只在 death() 消费一次存活资格，避免重复结算。 */
final class RoundState {
    static final int TARGET = moe.kewen.protocol.Wire.GOAL;
    private final Set<UUID> players = new LinkedHashSet<>();
    private final Map<UUID, Key> votes = new LinkedHashMap<>();
    private final Map<UUID, Side> sides = new LinkedHashMap<>();
    private final Set<UUID> alive = new LinkedHashSet<>();
    private final Map<UUID,Integer> kills = new HashMap<>(), deaths = new HashMap<>();
    private Key arena;
    private int remaining, red, blue;
    private boolean solo;
    record Death(boolean accepted, boolean credited) { }

    boolean contains(UUID id) { return players.contains(id); }
    List<UUID> players() { return List.copyOf(players); }
    boolean running() { return arena != null; }
    boolean team() { return running() && arena.mode() == Mode.TEAM; }
    Key arena() { return arena; }
    int remaining() { return remaining; }
    Side side(UUID id) { return sides.getOrDefault(id,Side.FREE); }
    int kills(UUID id) { return kills.getOrDefault(id,0); }
    int deaths(UUID id) { return deaths.getOrDefault(id,0); }
    int red() { return red; }
    int blue() { return blue; }
    boolean active(UUID id) { return running() && alive.contains(id); }
    int aliveCount() { return alive.size(); }
    UUID survivor() { return alive.size() == 1 ? alive.iterator().next() : null; }
    int count(Side side) { return (int)players.stream().filter(id -> side(id)==side).count(); }
    boolean join(UUID id) {
        if (!players.add(id)) return false;
        // 乱斗开局之后所有加入者（含重登）都只能等待下一局。
        if (team() && !ended()) assign(id);
        return true;
    }
    private void assign(UUID id) {
        Side next = count(Side.RED) <= count(Side.BLUE) ? Side.RED : Side.BLUE;
        sides.put(id,next);
        alive.add(id);
    }
    void leave(UUID id) {
        players.remove(id); votes.remove(id); alive.remove(id); sides.remove(id);
    }
    boolean vote(UUID id, Key key, List<Key> options) {
        if (!contains(id) || !options.contains(key)) return false;
        votes.put(id,key);
        return true;
    }
    int votes(Key key) { return Collections.frequency(votes.values(),key); }
    void prune(List<Key> options) { votes.values().removeIf(k -> !options.contains(k)); }
    Key selection(List<Key> options) {
        if (options.isEmpty()) throw new IllegalArgumentException("无可用地图");
        Key best = options.get(0);
        for (Key key : options) if (votes(key)>votes(best)) best=key;
        return best;
    }
    boolean start(Key map, int durationTicks, Random random) {
        if (running() || players.isEmpty() || map == null || durationTicks < 1
                || (map.mode()==Mode.TEAM && players.size()<2)) return false;
        arena=map; remaining=team()?0:durationTicks; red=blue=0;
        solo=players.size()==1;
        votes.clear(); kills.clear(); deaths.clear(); sides.clear(); alive.clear();
        List<UUID> shuffled = new ArrayList<>(players);
        Collections.shuffle(shuffled,random);
        if (team()) shuffled.forEach(this::assign);
        else alive.addAll(shuffled);
        return true;
    }
    boolean canHit(UUID attacker, UUID victim) {
        if (!active(victim) || winner()!=Side.FREE) return false;
        if (attacker == null || attacker.equals(victim)) return true;
        return active(attacker) && (!team() || side(victim)!=side(attacker));
    }
    Death death(UUID victim, UUID attacker) {
        if (!running() || winner()!=Side.FREE || !alive.remove(victim)) return new Death(false,false);
        boolean credit = attacker!=null && !attacker.equals(victim) && contains(attacker)
                && (team()?side(attacker)!=Side.FREE && side(attacker)!=side(victim):alive.contains(attacker));
        if (team()) {
            deaths.merge(victim,1,Integer::sum);
            if (credit) {
                kills.merge(attacker,1,Integer::sum);
                if (side(attacker)==Side.RED) red++; else blue++;
            }
        }
        return new Death(true,credit);
    }
    boolean respawn(UUID id) {
        return team() && contains(id) && sides.containsKey(id) && !ended() && alive.add(id);
    }
    Side winner() { return red>=TARGET?Side.RED:blue>=TARGET?Side.BLUE:Side.FREE; }
    boolean ended() {
        if (!running()) return false;
        if (players.isEmpty()) return true;
        if (team()) return winner()!=Side.FREE || count(Side.RED)==0 || count(Side.BLUE)==0;
        return alive.isEmpty() || (!solo && alive.size()==1) || remaining<=0;
    }
    boolean tickExpired() {
        if (running() && !team() && remaining>0) remaining--;
        return ended();
    }
    void finish() {
        arena=null; remaining=red=blue=0; solo=false;
        sides.clear(); alive.clear(); kills.clear(); deaths.clear();
    }
}
