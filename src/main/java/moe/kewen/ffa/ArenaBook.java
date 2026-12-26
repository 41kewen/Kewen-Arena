package moe.kewen.ffa;

import java.util.*;
import java.util.regex.Pattern;

/** 仅保存管理员添加的坐标。旧场地的地形初始化仍归原服务端负责。 */
final class ArenaBook {
    static final String DEFAULT = "default";
    static final String OVERWORLD = "minecraft:overworld";
    private static final Pattern NAME = Pattern.compile("[a-zA-Z0-9_.-]{1,24}");
    private static final Pattern DIMENSION = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private static final int[][] OFFSETS = {{-26,-26},{26,26},{-26,26},{26,-26},{0,-26},{0,26},{-26,0},{26,0}};
    private static final int MAX_MAPS = 128;
    private static final int MAX_POINTS = 128;

    record Key(Mode mode, String name) {
        Key {
            if (mode == null) throw new IllegalArgumentException("缺少模式");
            validateName(name);
        }
        String label() { return mode.label + " · " + name; }
        int center() {
            if (mode == Mode.TEAM) return name.equals("training") ? 512 : 0;
            return switch (name) { case "flat" -> 256; case "cover" -> 512; case "cross" -> 768; default -> 0; };
        }
        boolean builtin() { return center() != 0; }
    }

    record Point(Side side, String name, String dimension,
                 double x, double y, double z, float yaw, float pitch) {
        Point {
            validateName(name);
            if (side == null || dimension == null || !DIMENSION.matcher(dimension).matches()
                    || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                    || Math.abs(x) >= 29999984 || Math.abs(z) >= 29999984 || y < -2048 || y >= 2048
                    || !Float.isFinite(yaw) || !Float.isFinite(pitch) || Math.abs(pitch) > 90)
                throw new IllegalArgumentException("出生点维度、坐标或朝向不合法");
        }
        boolean sameBlock(Point other) {
            return dimension.equals(other.dimension) && Math.floor(x) == Math.floor(other.x)
                    && Math.floor(y) == Math.floor(other.y) && Math.floor(z) == Math.floor(other.z);
        }
        private static String number(double value) {
            return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
        }
        String display() {
            return side.label+" "+name+"  "+dimension+"  "+number(x)+" "+number(y)+" "+number(z)
                    +"  朝向 "+yaw+"/"+pitch;
        }
        // One registered anchor per team. Keep its original fractional coordinates and orientation.
        // The remaining eight slots are only considered when the anchor is physically occupied.
        Point landing(java.util.function.Predicate<Point> free) {
            if (side==Side.FREE || free.test(this)) return this;
            for (int[] v:NEIGHBORS) {
                double px=x+v[0],pz=z+v[1];
                if (Math.abs(px)>=29999984 || Math.abs(pz)>=29999984) continue;
                Point next=new Point(side,name,dimension,px,y,pz,yaw,pitch);
                if (free.test(next)) return next;
            }
            return this;
        }
    }
    private static final int[][] NEIGHBORS={{1,0},{-1,0},{0,1},{0,-1},{1,1},{-1,1},{1,-1},{-1,-1}};

    record Site(Key map, Point spawn) {
        Site {
            if (map == null || spawn == null || map.mode != spawn.side.mode())
                throw new IllegalArgumentException("团队竞技只接受红蓝出生点，乱斗只接受普通出生点");
            if (map.builtin()) {
                if (map.mode == Mode.TEAM) throw new IllegalArgumentException("training 为内置示例，请换一个地图名");
                if (!spawn.dimension.equals(OVERWORLD) || Math.abs(spawn.x - map.center()) >= 32
                        || Math.abs(spawn.z) >= 32 || spawn.y < 60 || spawn.y > 110)
                    throw new IllegalArgumentException("此坐标不在内置场内；请指定新的地图名");
            }
        }
    }
    record Arena(Key key, List<Point> points) {
        Arena { points = List.copyOf(points); }
        boolean ready() { return points.size() >= 2; }
        String status() {
            if (ready()) return points.size() + " 个出生点";
            if (key.mode == Mode.FFA) return "待补第 2 个出生点";
            return "待补" + (points.get(0).side == Side.RED ? Side.BLUE : Side.RED).label;
        }
        Point forSide(Side side) {
            return points.stream().filter(p -> p.side == side).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("缺少" + side.label));
        }
    }

    private final List<Site> custom;
    private final Map<Key,Arena> maps = new LinkedHashMap<>();
    ArenaBook(List<Site> saved) {
        custom = List.copyOf(saved);
        Map<Key, List<Point>> all = new LinkedHashMap<>();
        for (String id : List.of("flat","cover","cross")) {
            Key key = new Key(Mode.FFA, id);
            List<Point> defaults = new ArrayList<>();
            for (int[] v : OFFSETS) defaults.add(new Point(Side.FREE, "base_" + (defaults.size()+1), OVERWORLD,
                    key.center()+v[0]+.5, 64, v[1]+.5, 0, 0));
            all.put(key, defaults);
        }
        all.put(new Key(Mode.TEAM,"training"), new ArrayList<>(List.of(
                new Point(Side.RED,"red_base",OVERWORLD,486.5,64,.5,-90,0),
                new Point(Side.BLUE,"blue_base",OVERWORLD,538.5,64,.5,90,0))));
        for (Site site : custom) {
            List<Point> points = all.computeIfAbsent(site.map, k -> new ArrayList<>());
            Point p = site.spawn;
            if (all.size() > MAX_MAPS || points.size() >= MAX_POINTS)
                throw new IllegalArgumentException("地图或出生点已到上限（各 128）");
            for (Point existing : points) {
                if (!existing.dimension.equals(p.dimension))
                    throw new IllegalArgumentException("同一张地图的出生点必须在同一维度");
                if (existing.sameBlock(p)) throw new IllegalArgumentException("同一格已有出生点，请换个位置");
                if (existing.side == p.side && (p.side != Side.FREE || existing.name.equals(p.name)))
                    throw new IllegalArgumentException("该位置类型已登记为 " + existing.name + "；同名可更新，改名请先删除");
            }
            points.add(p);
        }
        all.forEach((key,points) -> maps.put(key,new Arena(key,points)));
    }
    static void validateName(String name) {
        if (name == null || !NAME.matcher(name).matches() || name.equals(".") || name.equals(".."))
            throw new IllegalArgumentException("名字限 1–24 个英文字母、数字、点、横线或下划线，不能带空格");
    }
    List<Site> sites() { return custom; }
    List<Arena> all() { return List.copyOf(maps.values()); }
    List<Key> playable() { return maps.values().stream().filter(Arena::ready).map(Arena::key).toList(); }
    Arena get(Key key) {
        Arena arena = maps.get(key);
        if (arena == null) throw new IllegalArgumentException("地图不存在：" + key.label());
        return arena;
    }
    boolean has(Key key) { return maps.containsKey(key); }
    ArenaBook put(Site site) {
        List<Site> next = new ArrayList<>(custom);
        int index = indexOf(site.map,site.spawn.side,site.spawn.name);
        if (index < 0) next.add(site); else next.set(index,site);
        return new ArenaBook(next);
    }
    private int indexOf(Key key, Side side, String name) {
        for (int i=0;i<custom.size();i++) {
            Site site = custom.get(i);
            if (site.map.equals(key) && site.spawn.side == side && site.spawn.name.equals(name)) return i;
        }
        return -1;
    }
    ArenaBook remove(Key key, Side side, String name) {
        int index = indexOf(key,side,name);
        if (index < 0) throw new IllegalArgumentException("无此自定义出生点；内置点不能删除");
        List<Site> next = new ArrayList<>(custom);
        next.remove(index);
        return new ArenaBook(next);
    }
    ArenaBook removeMap(Key key) {
        get(key);
        if (key.builtin()) throw new IllegalArgumentException("内置场地不可删除，可逐个移除追加点");
        return new ArenaBook(custom.stream().filter(s -> !s.map.equals(key)).toList());
    }
}
