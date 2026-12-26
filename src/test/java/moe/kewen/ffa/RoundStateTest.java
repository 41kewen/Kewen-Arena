package moe.kewen.ffa;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static moe.kewen.ffa.ArenaBook.Key;

final class RoundStateTest {
    final RoundState r=new RoundState();
    final Key ffa=new Key(Mode.FFA,"flat"),team=new Key(Mode.TEAM,"training"),depot=new Key(Mode.FFA,"depot");
    final List<Key> maps=List.of(ffa,team,depot);
    final UUID a=UUID.randomUUID(),b=UUID.randomUUID(),c=UUID.randomUUID(),d=UUID.randomUUID();
    final Random random=new Random(42);
    void start(Key key,UUID... players) {
        for (var p:players) r.join(p);
        assertTrue(r.start(key,3,random));
    }
    @Test void noStartWithoutPlayersOrInvalidDuration() {
        assertFalse(r.start(ffa,1,random));r.join(a);
        assertFalse(r.start(team,1,random));assertFalse(r.start(ffa,0,random));
        assertTrue(r.start(ffa,1,random));assertFalse(r.start(ffa,1,random));
    }
    @Test void oneVoteEachOnlyByParticipantsWithValidMaps() {
        assertFalse(r.vote(a,team,maps));r.join(a);
        assertFalse(r.vote(a,new Key(Mode.FFA,"missing"),maps));
        r.vote(a,depot,maps);r.vote(a,team,maps);assertEquals(team,r.selection(maps));
        assertEquals(0,r.votes(depot));r.leave(a);assertEquals(ffa,r.selection(maps));
    }
    @Test void nextVotesKeepStableKeysWhenMapsChange() {
        start(ffa,a,b); r.vote(a,depot,maps);
        assertEquals(ffa,r.arena());r.finish();
        assertEquals(depot,r.selection(List.of(ffa,depot)));
        r.prune(List.of(team,ffa));assertEquals(0,r.votes(depot));
    }
    @Test void countdownAppliesOnlyToFfaAndSoloPracticeWorks() {
        start(ffa,a);assertFalse(r.tickExpired());assertFalse(r.tickExpired());assertTrue(r.tickExpired());
        r.finish();assertFalse(r.tickExpired());start(team,a,b);
        for (int i=0;i<30000;i++) assertFalse(r.tickExpired());
        assertEquals(0,r.remaining());
    }
    @Test void oneLifeNoScoreOrRejoinEvenIfDisconnecting() {
        start(ffa,a,b,c);assertTrue(r.death(b,a).credited());
        assertFalse(r.active(b));assertFalse(r.respawn(b));assertFalse(r.death(b,a).accepted());
        assertEquals(0,r.kills(a));assertEquals(0,r.deaths(b));
        assertFalse(r.canHit(a,b));assertFalse(r.canHit(b,a));
        r.leave(b);r.join(b);r.join(d);
        assertFalse(r.active(b));assertFalse(r.active(d));assertFalse(r.ended());
        assertFalse(r.death(c,null).credited());assertTrue(r.ended());assertEquals(a,r.survivor());
        r.finish();start(ffa);assertTrue(r.active(b));assertTrue(r.active(d));
    }
    @Test void simultaneousDeathsCanDraw() {
        start(ffa,a,b);r.death(a,b);r.death(b,null);assertTrue(r.ended());assertNull(r.survivor());
    }
    @Test void disconnectSettlesLastSurvivor() {
        start(ffa,a,b);r.leave(b);assertTrue(r.ended());assertEquals(a,r.survivor());
    }
    @Test void balancedTeamsAndLateJoinForEveryLobbySize() {
        for (int n=2;n<=64;n++) {
            var state=new RoundState();
            for (int k=0;k<n;k++) state.join(UUID.randomUUID());
            assertTrue(state.start(team,3,random));
            assertEquals((n+1)/2,state.count(Side.RED));
            assertEquals(n/2,state.count(Side.BLUE));
            state.join(a);
            assertTrue(state.active(a));
            assertTrue(Math.abs(state.count(Side.BLUE)-state.count(Side.RED))<=1);
            if (n%2==1) assertEquals(Side.BLUE,state.side(a));
        }
    }
    @Test void noFriendlyOutsiderEnvironmentalOrSuicideScore() {
        start(team,a,b,c,d);
        UUID mate=r.players().stream().filter(u->!u.equals(a)&&r.side(u)==r.side(a)).findFirst().orElseThrow();
        UUID foreign=UUID.randomUUID();
        assertFalse(r.canHit(a,mate));assertFalse(r.canHit(foreign,a));assertFalse(r.canHit(a,foreign));
        for (UUID source:Arrays.asList(mate,a,null,foreign)) {
            var death=r.death(a,source);assertTrue(death.accepted());assertFalse(death.credited());
            assertTrue(r.respawn(a));assertFalse(r.respawn(a));
        }
        assertFalse(r.death(foreign,a).accepted());assertEquals(4,r.deaths(a));assertEquals(0,r.red()+r.blue());
    }
    @Test void firstToExactlyFiftyWinsEitherSideNoOvertimeOrDoubleCount() {
        for (Side winner:List.of(Side.RED,Side.BLUE)) {
            start(team,a,b);
            UUID hitter=r.side(a)==winner?a:b, victim=hitter.equals(a)?b:a;
            for (int k=1;k<=50;k++) {
                assertTrue(r.canHit(hitter,victim));assertTrue(r.death(victim,hitter).credited());
                assertFalse(r.death(victim,hitter).accepted());
                assertEquals(k,r.kills(hitter));assertEquals(k,r.deaths(victim));
                assertEquals(k,r.red()+r.blue());
                if (k<50) {
                    assertEquals(Side.FREE,r.winner());assertFalse(r.ended());
                    assertTrue(r.respawn(victim));assertEquals(winner,r.side(hitter));
                }
            }
            assertTrue(r.ended());assertFalse(r.respawn(victim));assertFalse(r.death(hitter,victim).accepted());
            assertEquals(winner,r.winner());assertEquals(50,r.red()+r.blue());r.finish();
            assertEquals(0,r.red()+r.blue());assertEquals(0,r.kills(hitter));assertEquals(0,r.deaths(victim));
        }
    }
    @Test void teamPointsSurviveLeavingPlayerAndEmptyTeamDoesNotWinByScore() {
        start(team,a,b,c,d);
        UUID target=r.players().stream().filter(u->r.side(u)!=r.side(a)).findFirst().orElseThrow();
        r.death(target,a);r.respawn(target);Side former=r.side(a);r.leave(a);
        assertEquals(1,r.red()+r.blue());assertFalse(r.ended());
        for (var u:r.players()) if (r.side(u)==former) r.leave(u);
        assertTrue(r.ended());assertEquals(Side.FREE,r.winner());
    }
}
