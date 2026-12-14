package com.ew.ew.spell;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.util.*;

class CastingTest {
    @Test void scalesWithMana() {
        for (double max : new double[]{50,100,200,500,1000})
            assertEquals(500/max, CastRules.loss(50,max,10),1e-10);
        assertEquals(0.75, CastRules.loss(50,200,3));
        assertEquals(0, CastRules.loss(-10,100,10));
    }
    @Test void previewMatchesDrain() {
        for (int ticks : new int[]{1,10,60,1200,2400}) {
            double mana=31, paid=0;
            for(int i=0;i<ticks;i++) {
                double need=81.0/ticks;
                paid+=CastRules.loss(need-mana,200,10);
                mana=Math.max(0,mana-need);
            }
            assertEquals(CastRules.loss(81-31,200,10),paid,1e-8);
        }
    }
    @Test void authorization() {
        for (boolean shift : new boolean[]{false,true}) {
            assertFalse(CastRules.allows("REFUSE",shift));
            assertEquals(shift,CastRules.allows("CONFIRM",shift));
            assertTrue(CastRules.allows("AUTO",shift));
            assertFalse(CastRules.allows("invalid",shift));
        }
    }
    @Test void lockBoundary() {
        double sanity = 75;
        for (int i=0; i<1200; i++) sanity -= CastRules.loss(50.0/1200,100,10);
        assertFalse(CastRules.belowLock(sanity,70));
        assertTrue(CastRules.belowLock(69.99,70));
    }
    @Test void limits() {
        assertTrue(CastRules.payable(6,5,1,true));
        assertFalse(CastRules.payable(5.9,5,1,true));
        assertFalse(CastRules.payable(6,1,7,true));
        assertFalse(CastRules.payable(6,CastRules.loss(1,0,10),1,true));
        assertTrue(CastRules.payable(5.5,5,1,false));
    }
    @Test void blackPrice() {
        assertEquals(200,SpellCost.castMana(Spells.TEST_RUNE,SpellTier.BLACK,200));
        assertEquals(10,SpellCost.castSanity(Spells.TEST_RUNE,SpellTier.BLACK));
    }
    @Test void releaseExactlyOnce() {
        var q=new CastQueue<String>();
        List<String> log=new ArrayList<>();
        q.release(100,SpellCost.DELAY_TICKS,"delayed",log::add);
        q.release(100,0,"instant",log::add);
        q.tick(119,log::add);
        assertEquals(List.of("instant"),log);
        q.tick(120,log::add);
        assertEquals(List.of("instant","delayed"),log);
        q.tick(121,log::add);
        assertEquals(2,log.size());
    }
    @Test void stopDiscardsQueue() {
        var q=new CastQueue<Integer>();
        q.release(0,20,1,i->fail());
        q.clear();
        q.tick(30,i->fail());
    }
}
