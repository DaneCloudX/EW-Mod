package com.ew.ew.trial;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.ew.ew.trial.TrialRun.Phase.*;
import static com.ew.ew.trial.TrialRun.Gift.*;

class TrialRunTest {
    @Test void branchingRooms(){
        for(int seed=0;seed<200;seed++){
            TrialRun r=new TrialRun(seed);
            for(int room=1;room<TrialRun.LAST;room++){
                assertEquals(room,r.room());
                assertNull(r.pick(1));
                r.clear();
                assertEquals(PICK,r.phase());
                assertEquals(3,new HashSet<>(r.offers()).size());
                assertTrue(r.offers().stream().noneMatch(r::has));
                var options=r.offers();
                r.clear();
                assertEquals(options,r.offers());
                assertNull(r.pick(0)); assertNull(r.pick(4));
                assertEquals(options.get(seed%3),r.pick(1+seed%3));
                assertNull(r.pick(1));
                assertEquals(ROUTE,r.phase());
                assertEquals(room==4?1:2,new HashSet<>(r.doors()).size());
                assertFalse(r.travel(0));
                assertFalse(r.travel(r.doors().size()+1));
                var doors=r.doors();
                int choice=seed%doors.size();
                assertTrue(r.travel(choice+1));
                assertEquals(doors.get(choice),r.site());
                assertFalse(r.travel(1));
            }
            assertEquals(TrialRun.Room.CORE,r.site());
            r.clear();
            assertEquals(WON,r.phase());
            assertTrue(r.offers().isEmpty());
            assertNull(r.pick(2));
        }
    }
    @Test void defeat(){
        TrialRun r=new TrialRun(1);
        r.clear();r.fail();r.clear();
        assertNull(r.pick(1));
        assertEquals(FAILED,r.phase());
    }
    @Test void invalidFateRolls(){
        assertThrows(IllegalArgumentException.class,()->TrialRun.draw(-1));
        assertThrows(IllegalArgumentException.class,()->TrialRun.draw(100));
    }
    @Test void noCarryOver(){
        TrialRun previous=new TrialRun(5);
        previous.clear();
        var old=previous.pick(1);
        previous.fail();
        var next=new TrialRun(5);
        assertFalse(next.has(old));
        assertEquals(FIGHT,next.phase());
        assertEquals(1,next.room());
        assertEquals(1f,next.outgoing());
        assertEquals(1f,next.incoming());
    }
    @Test void trialFateDistribution(){
        var r=new TrialRun(1);
        assertEquals(1f,r.outgoing());
        int[] n=new int[4];for(int i=0;i<100;i++)n[TrialRun.draw(i).ordinal()]++;
        assertArrayEquals(new int[]{10,65,24,1},n);
    }
    @Test void pactCost(){
        for(int i=0;i<100;i++){
            var r=new TrialRun(i);
            r.clear();
            if(!r.offers().contains(PACT)) continue;
            r.pick(1+r.offers().indexOf(PACT));
            assertEquals(1.5f,r.outgoing());
            assertEquals(1.25f,r.incoming());
            return;
        }
        fail("No pact offered");
    }

    @Test void allPathsTerminateAndNeverRepeat(){
        var paths=new HashSet<String>();
        for(int seed=0;seed<100;seed++)for(int bits=0;bits<8;bits++){
            var r=new TrialRun(seed);
            var visited=EnumSet.of(r.site());
            for(int i=0;i<4;i++){
                r.clear();
                r.pick(1);
                assertTrue(Collections.disjoint(visited,r.doors()));
                assertTrue(r.travel(1+((bits>>i)&1)));
                assertTrue(visited.add(r.site()));
                if(r.site()==TrialRun.Room.VAULT){
                    float base=r.outgoing();
                    r.clear();
                    assertEquals(base+.2f,r.outgoing(),.0001f);
                }
                if(r.site()==TrialRun.Room.NEST){
                    float base=r.incoming();
                    r.clear();
                    assertEquals(base*.88f,r.incoming(),.0001f);
                }
            }
            r.clear();
            assertEquals(WON,r.phase());
            paths.add(r.route());
        }
        assertEquals(24,paths.size());
    }
    @Test void failedRouteCannotContinue(){
        var r=new TrialRun(123);
        r.clear();r.pick(3);r.fail();
        assertFalse(r.travel(1));
        assertEquals(1,r.room());
    }
}
