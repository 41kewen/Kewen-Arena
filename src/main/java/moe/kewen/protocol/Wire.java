package moe.kewen.protocol;

import net.minecraft.network.FriendlyByteBuf;
import java.util.*;
import java.util.function.*;
import java.util.regex.Pattern;

/** Small, sided messages. Players submit resource IDs, never item stacks, NBT, scores or target UUIDs. */
public final class Wire {
    private Wire() {}
    public static final int GOAL=50;
    public static final int CLEAR=0, LIVE=1, RESULT=2;
    public static final int OPEN=0, OPTIONS=1, SAVE=2;
    public static final List<String> SLOTS=List.of("SCOPE","MUZZLE","GRIP","STOCK","LASER");
    public static final int MAX_ENTRIES=4096, MAX_ROSTER=256;
    private static final Pattern ID=Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    public static final int ID_LIMIT=160;

    public static boolean valid(String id) {
        return id!=null && id.length()<=ID_LIMIT && ID.matcher(id).matches();
    }
    private static void optionalId(String id) {
        if (!"".equals(id) && !valid(id)) throw new IllegalArgumentException("无效的资源 ID");
    }
    public record Weapon(String gun, List<String> parts) {
        public Weapon {
            optionalId(gun); parts=List.copyOf(parts);
            if (parts.size()!=SLOTS.size()) throw new IllegalArgumentException("槽位数不匹配");
            parts.forEach(Wire::optionalId);
            if (gun.isEmpty() && parts.stream().anyMatch(s -> !s.isEmpty())) throw new IllegalArgumentException("空武器不能安装配件");
        }
        public static Weapon bare(String id) { return new Weapon(id, Collections.nCopies(SLOTS.size(),"")); }
        public Weapon with(int pos,String id) {
            var next=new ArrayList<>(parts);
            next.set(pos,id);
            return new Weapon(gun,next);
        }
        private void write(FriendlyByteBuf b) {
            b.writeUtf(gun,ID_LIMIT);
            parts.forEach(id -> b.writeUtf(id,ID_LIMIT));
        }
        private static Weapon read(FriendlyByteBuf b) {
            String id=b.readUtf(ID_LIMIT);
            List<String> parts=new ArrayList<>();
            for (int i=0;i<SLOTS.size();i++) parts.add(b.readUtf(ID_LIMIT));
            return new Weapon(id,parts);
        }
    }
    public record Kit(Weapon main, Weapon second, Weapon pistol) {
        public Kit {
            Objects.requireNonNull(main); Objects.requireNonNull(second); Objects.requireNonNull(pistol);
            if (main.gun.isEmpty()) throw new IllegalArgumentException("需要选择主武器");
            if (main.gun.equals(second.gun)) throw new IllegalArgumentException("两把主武器不能相同");
        }
        public List<Weapon> weapons() { return List.of(main,second,pistol); }
        public Kit with(int index, Weapon weapon) {
            var next=new ArrayList<>(weapons());
            next.set(index,weapon);
            return new Kit(next.get(0),next.get(1),next.get(2));
        }
        private void write(FriendlyByteBuf b) { for (var w:weapons()) w.write(b); }
        private static Kit read(FriendlyByteBuf b) { return new Kit(Weapon.read(b),Weapon.read(b),Weapon.read(b)); }
    }
    public record Entry(String id,String label,String type,String pack) {
        public Entry {
            if (!valid(id) || label==null || label.length()>192 || type==null || type.length()>32
                    || pack==null || pack.length()>96) throw new IllegalArgumentException("目录项超出限制");
        }
        private void write(FriendlyByteBuf b) { b.writeUtf(id,ID_LIMIT); b.writeUtf(label,192); b.writeUtf(type,32); b.writeUtf(pack,96); }
        private static Entry read(FriendlyByteBuf b) { return new Entry(b.readUtf(ID_LIMIT),b.readUtf(192),b.readUtf(32),b.readUtf(96)); }
    }
    public record Call(int action,String gun,Kit kit) {
        public Call {
            if (action<OPEN || action>SAVE || (action==SAVE)!=(kit!=null)
                    || (action==OPTIONS?!valid(gun):!"".equals(gun)))
                throw new IllegalArgumentException("战备请求格式不正确");
        }
        public static Call open() { return new Call(OPEN,"",null); }
        public static Call options(String id) { return new Call(OPTIONS,id,null); }
        public static Call save(Kit kit) { return new Call(SAVE,"",kit); }
        public void write(FriendlyByteBuf b) {
            b.writeByte(action);
            if (action==OPTIONS) b.writeUtf(gun,ID_LIMIT);
            if (action==SAVE) kit.write(b);
        }
        public static Call read(FriendlyByteBuf b) {
            int action=b.readUnsignedByte();
            return new Call(action,action==OPTIONS?b.readUtf(ID_LIMIT):"",action==SAVE?Kit.read(b):null);
        }
    }
    public record Catalog(List<Entry> guns,Kit kit,boolean playing) {
        public Catalog {
            guns=List.copyOf(guns);
            if (guns.isEmpty() || guns.size()>MAX_ENTRIES) throw new IllegalArgumentException("枪池为空或过大");
        }
        public void write(FriendlyByteBuf b) {
            b.writeVarInt(guns.size()); guns.forEach(e->e.write(b)); kit.write(b); b.writeBoolean(playing);
        }
        public static Catalog read(FriendlyByteBuf b) {
            return new Catalog(list(b,MAX_ENTRIES,Entry::read), Kit.read(b), b.readBoolean());
        }
    }
    public record Options(String gun,List<Entry> entries) {
        public Options {
            entries=List.copyOf(entries);
            if (!valid(gun) || entries.size()>MAX_ENTRIES) throw new IllegalArgumentException("配件目录不合法");
        }
        public void write(FriendlyByteBuf b) {
            b.writeUtf(gun,ID_LIMIT); b.writeVarInt(entries.size()); entries.forEach(e->e.write(b));
        }
        public static Options read(FriendlyByteBuf b) { return new Options(b.readUtf(ID_LIMIT),list(b,MAX_ENTRIES,Entry::read)); }
    }
    public record Reply(boolean saved,String info) {
        public void write(FriendlyByteBuf b) { b.writeBoolean(saved); b.writeUtf(info,256); }
        public static Reply read(FriendlyByteBuf b) { return new Reply(b.readBoolean(),b.readUtf(256)); }
    }
    public record Member(UUID id,String name,boolean red,int kills,int deaths) {
        private void write(FriendlyByteBuf b) {
            b.writeUUID(id); b.writeUtf(name,64); b.writeBoolean(red); b.writeVarInt(kills); b.writeVarInt(deaths);
        }
        private static Member read(FriendlyByteBuf b) {
            return new Member(b.readUUID(),b.readUtf(64),b.readBoolean(),b.readVarInt(),b.readVarInt());
        }
    }
    public record Board(int phase,String map,int red,int blue,List<Member> roster) {
        public Board {
            roster=List.copyOf(roster);
            if (phase<CLEAR || phase>RESULT || red<0 || red>GOAL || blue<0 || blue>GOAL || roster.size()>MAX_ROSTER)
                throw new IllegalArgumentException("比分超出范围");
        }
        public static Board clear() { return new Board(CLEAR,"",0,0,List.of()); }
        public Member player(UUID id) { return roster.stream().filter(r->r.id.equals(id)).findFirst().orElse(null); }
        public void write(FriendlyByteBuf b) {
            b.writeByte(phase); b.writeUtf(map,64); b.writeVarInt(red); b.writeVarInt(blue);
            b.writeVarInt(roster.size()); roster.forEach(row->row.write(b));
        }
        public static Board read(FriendlyByteBuf b) {
            return new Board(b.readUnsignedByte(),b.readUtf(64),b.readVarInt(),b.readVarInt(),list(b,MAX_ROSTER,Member::read));
        }
    }
    private static <T> List<T> list(FriendlyByteBuf b,int limit,Function<FriendlyByteBuf,T> read) {
        int n=b.readVarInt();
        if (n<0 || n>limit) throw new IllegalArgumentException("列表过长");
        List<T> result=new ArrayList<>(n);
        for (int i=0;i<n;i++) result.add(read.apply(b));
        return result;
    }
}
