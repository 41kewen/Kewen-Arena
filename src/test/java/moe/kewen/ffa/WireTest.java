package moe.kewen.ffa;

import java.util.*;
import java.util.function.*;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import static moe.kewen.protocol.Wire.*;
import static org.junit.jupiter.api.Assertions.*;

final class WireTest {
    final Weapon gun=Weapon.bare("tacz:m4a1").with(0,"tacz:scope_1").with(4,"abc:laser");
    final Kit kit=new Kit(gun,Weapon.bare("mod:rifle"),Weapon.bare("tacz:glock_17"));
    private static <T> void rt(T value,BiConsumer<T,FriendlyByteBuf> write,Function<FriendlyByteBuf,T> read) {
        FriendlyByteBuf b=new FriendlyByteBuf(Unpooled.buffer());
        try { write.accept(value,b);assertEquals(value,read.apply(b));assertEquals(0,b.readableBytes()); }
        finally { b.release(); }
    }
    @Test void requestRoundTripOnlyIds() {
        for (var call:List.of(Call.open(),Call.options("tacz:m4a1"),Call.save(kit))) rt(call,Call::write,Call::read);
    }
    @Test void catalogAndOptionsWithUnicodeAndReply() {
        var entry=new Entry("tacz:m4a1","自动步枪","rifle","tacz");
        rt(new Catalog(List.of(entry),kit,true),Catalog::write,Catalog::read);
        rt(new Options(entry.id(),List.of(new Entry("tacz:scope_1","光学瞄具","SCOPE","tacz"))),Options::write,Options::read);
        rt(new Reply(false,"配件已不兼容"),Reply::write,Reply::read);
    }
    @Test void boardHandlesBothTeamsAndClear() {
        var me=new Member(UUID.randomUUID(),"CheckOne",true,12,7);
        var b=new Board(RESULT,"depot",50,48,List.of(me,new Member(UUID.randomUUID(),"CheckTwo",false,8,11)));
        assertEquals(me,b.player(me.id()));assertNull(b.player(UUID.randomUUID()));
        rt(b,Board::write,Board::read);rt(Board.clear(),Board::write,Board::read);
    }
    @Test void boundedCountsAndArgumentsRejected() {
        assertThrows(IllegalArgumentException.class,()->new Call(4,"",kit));
        assertThrows(IllegalArgumentException.class,()->new Call(SAVE,"",null));
        assertThrows(IllegalArgumentException.class,()->Call.options("unknown"));
        assertThrows(IllegalArgumentException.class,()->new Weapon("tacz:gun",List.of()));
        assertThrows(IllegalArgumentException.class,()->Weapon.bare("").with(2,"tacz:stock"));
        assertThrows(IllegalArgumentException.class,()->Weapon.bare("tacz:"+"a".repeat(170)));
        assertThrows(IllegalArgumentException.class,()->new Kit(gun,gun,Weapon.bare("")));
        assertThrows(IllegalArgumentException.class,()->new Kit(Weapon.bare(""),gun,Weapon.bare("")));
        assertThrows(IllegalArgumentException.class,()->new Board(1,"test",51,7,List.of()));
        FriendlyByteBuf b=new FriendlyByteBuf(Unpooled.buffer());
        try {
            b.writeVarInt(MAX_ENTRIES+1);assertThrows(IllegalArgumentException.class,()->Catalog.read(b));
            b.writeVarInt(-1);assertThrows(IllegalArgumentException.class,()->Catalog.read(b));
        } finally { b.release(); }
    }
}
