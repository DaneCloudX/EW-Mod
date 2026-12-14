package com.ew.ew.player;

import com.mojang.serialization.JsonOps;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FateTest {
    @Test void exactWeights() {
        int[] counts=new int[4];
        for(int i=0;i<100000;i++) counts[Fate.draw(i,true).ordinal()]++;
        assertArrayEquals(new int[]{10,89989,10000,1},counts);
        assertEquals(Fate.COMMON,Fate.draw(0,false));
    }
    @Test void attributesAndEquipment() {
        assertEquals(90,Fate.FRAIL.mana(100,10,false));
        assertEquals(140,Fate.GIFTED.mana(100,10,false));
        assertEquals(310,Fate.CHOSEN.mana(100,10,false));
        assertEquals(1024,Fate.CHOSEN.mana(500,10,false));
        assertEquals(95,Fate.COMMON.mana(100,0,true));
        assertEquals(39,Fate.GIFTED.chance(30));
        assertEquals(100,Fate.CHOSEN.chance(60));
        assertEquals(100,Fate.FRAIL.chance(100));
    }
    @Test void oneChosenAcrossReload() {
        var ledger=new FateLedger("",false);
        assertEquals(Fate.CHOSEN,ledger.bind("a","",0));
        assertEquals(Fate.COMMON,ledger.bind("b","",0));
        assertFalse(ledger.spend("b"));
        assertTrue(ledger.spend("a"));
        var json=FateLedger.CODEC.encodeStart(JsonOps.INSTANCE,ledger).getOrThrow();
        var restored=FateLedger.CODEC.parse(JsonOps.INSTANCE,json).getOrThrow();
        assertFalse(restored.spend("a"));
        assertEquals(Fate.CHOSEN,restored.bind("a","",99000));
        assertEquals(Fate.COMMON,restored.bind("b","CHOSEN",0));
        assertEquals(Fate.GIFTED,restored.bind("c","GIFTED",0));
    }
    @Test void recovery() {
        assertFalse(Fate.FRAIL.canRescue());
        assertTrue(Fate.CHOSEN.resists(false));
        assertFalse(Fate.CHOSEN.resists(true));
        assertFalse(Fate.GIFTED.resists(false));
    }
}
