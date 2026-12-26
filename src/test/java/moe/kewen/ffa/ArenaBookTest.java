package moe.kewen.ffa;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.io.IOException;
import java.util.*;
import static moe.kewen.ffa.ArenaBook.*;
import static org.junit.jupiter.api.Assertions.*;

final class ArenaBookTest {
    @TempDir Path dir;
    final Key tdm=new Key(Mode.TEAM,DEFAULT),ffa=new Key(Mode.FFA,DEFAULT);
    final ArenaBook empty=new ArenaBook(List.of());
    static Point p(Side s,String name,double x) { return new Point(s,name,OVERWORLD,x,88.5,-7254,33,2); }
    static Site site(Side s,String name,double x) { return new Site(new Key(s.mode(),DEFAULT),p(s,name,x)); }

    @Test void preserveOldBuiltinMapsAndTwoTeamSpawns() {
        assertEquals(4,empty.all().size());
        for (var key:empty.playable()) assertEquals(key.mode()==Mode.FFA?8:2,empty.get(key).points().size());
        assertEquals(4,empty.playable().size());
    }
    @Test void pairedOnlyWhenBothSidesExistAndNoAccidentalReplacement() {
        var red=empty.put(site(Side.RED,"red_a",1));
        assertFalse(red.playable().contains(tdm));assertTrue(red.get(tdm).status().contains("蓝方"));
        assertThrows(IllegalArgumentException.class,()->red.put(site(Side.RED,"red_b",2)));
        var pair=red.put(site(Side.BLUE,"blue_a",3));
        assertTrue(pair.playable().contains(tdm));assertEquals(2,pair.get(tdm).points().size());
        var updated=pair.put(site(Side.BLUE,"blue_a",4.875));
        assertEquals(4.875,updated.get(tdm).forSide(Side.BLUE).x());assertEquals(3,pair.get(tdm).forSide(Side.BLUE).x());
        assertFalse(pair.remove(tdm,Side.RED,"red_a").playable().contains(tdm));
        assertThrows(IllegalArgumentException.class,()->red.put(site(Side.BLUE,"blue",1.7)));
    }
    @Test void multipleMapsPerModeIndependentCustomCoordinates() {
        var mixed=empty.put(site(Side.FREE,"a",-5000)).put(site(Side.FREE,"b",8000))
                .put(site(Side.FREE,"c",42.25)).put(site(Side.RED,"a",-5000)).put(site(Side.BLUE,"b",8000));
        assertEquals(3,mixed.get(ffa).points().size());
        assertEquals(2,mixed.get(tdm).points().size());
        assertEquals(6,mixed.playable().size());
        var changed=mixed.removeMap(ffa);assertTrue(changed.has(tdm));assertFalse(changed.has(ffa));
        assertEquals(2,changed.sites().size());
        assertThrows(IllegalArgumentException.class,()->mixed.removeMap(new Key(Mode.FFA,"flat")));
    }
    @Test void canAppendToBuiltInsButCannotReplaceOrMoveTheirOriginalSpawns() {
        Key old=new Key(Mode.FFA,"flat");
        Point extra=new Point(Side.FREE,"middle",OVERWORLD,256,64,0,0,0);
        var book=empty.put(new Site(old,extra));assertEquals(9,book.get(old).points().size());
        assertThrows(IllegalArgumentException.class,()->book.remove(old,Side.FREE,"base_1"));
        assertThrows(IllegalArgumentException.class,()->book.put(new Site(old,p(Side.FREE,"other",0))));
        assertThrows(IllegalArgumentException.class,()->book.put(new Site(old,new Point(Side.FREE,"base_1",OVERWORLD,249,64,1,0,0))));
    }
    @Test void invalidNamesMixedDimensionsAndNonFiniteCoordinatesRejected() {
        for (String bad:List.of("",".","..","a/b","bad name","aa:bb","x".repeat(25),"中文指令"))
            assertThrows(IllegalArgumentException.class,()->new Key(Mode.FFA,bad));
        for (Double bad:List.of(Double.NaN,Double.POSITIVE_INFINITY,-30000000.0))
            assertThrows(IllegalArgumentException.class,()->p(Side.FREE,"a",bad));
        assertThrows(IllegalArgumentException.class,()->new Site(ffa,p(Side.RED,"red",1)));
        assertThrows(IllegalArgumentException.class,()->empty.put(site(Side.FREE,"a",1))
                .put(new Site(ffa,new Point(Side.FREE,"b","minecraft:the_nether",1,74,25,12,0))));
    }
    @Test void jsonRoundTripPreservesPointRotationAndRulesAndPreviousRevision() throws Exception {
        var file=dir.resolve("kewen-arenas.json");
        var store=new ArenaStore(file);
        var initial=Files.readString(file);
        var book=store.maps().put(site(Side.FREE,"first",-44.55)).put(site(Side.FREE,"second",5.125));
        var rules=new PackRules(true,List.of("sfms","tacz"));
        store.save(book,rules);
        assertEquals(initial,Files.readString(file.resolveSibling("kewen-arenas.json.bak")));
        var verify=new ArenaStore(file);
        assertEquals(book.sites(),verify.maps().sites());assertEquals(rules,verify.rules());
    }
    @Test void doNotClobberConcurrentOrInvalidAdminEdit() throws Exception {
        var file=dir.resolve("kewen-arenas.json");
        var store=new ArenaStore(file);
        Files.writeString(file,"{not valid");
        assertThrows(IOException.class,()->store.save(empty,new PackRules(true,List.of("tacz"))));
        assertThrows(RuntimeException.class,()->new ArenaStore(file));
        assertEquals("{not valid",Files.readString(file));assertEquals(PackRules.open(),store.rules());
    }
    @Test void englishOnlyCommandModeKeys() {
        assertEquals("ffa",Mode.FFA.id);assertEquals("tdm",Mode.TEAM.id);
        assertEquals("red",Side.RED.id);assertEquals("blue",Side.BLUE.id);assertEquals("spawn",Side.FREE.id);
        assertEquals("default",DEFAULT);
        assertThrows(IllegalArgumentException.class,()->Mode.parse("团队竞技"));
    }
    @Test void exactCoordinateDisplayKeepsPrecisionForReuse() {
        var point=new Point(Side.RED,"base",OVERWORLD,246.25,64,-9.875,37,-12);
        assertTrue(point.display().contains("246.25 64 -9.875"));
        assertTrue(new Point(Side.RED,"base",OVERWORLD,0.000001,64,-2,0,0).display().contains("0.000001 64 -2"));
    }
    @Test void simultaneousTeamLandingsStayAtOneAnchorWithoutClippingTeammates() {
        Point home=p(Side.RED,"base",9.125);
        Set<Point> occupied=new HashSet<>();
        for (int n=0;n<9;n++) {
            var pos=home.landing(v->!occupied.contains(v));
            assertTrue(occupied.add(pos));
            if (n==0) assertSame(home,pos);
            assertTrue(Math.abs(pos.x()-home.x())<=1 && Math.abs(pos.z()-home.z())<=1);
            assertEquals(home.y(),pos.y()); assertEquals(home.yaw(),pos.yaw()); assertEquals(home.pitch(),pos.pitch());
        }
        assertSame(home,home.landing(p->false));
        var ffaPoint=p(Side.FREE,"east",12.5);
        assertSame(ffaPoint,ffaPoint.landing(p->false));
        assertEquals(home.x()-1,home.landing(v->v.x()<home.x()).x());
    }
}
