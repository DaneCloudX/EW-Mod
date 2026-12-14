package com.ew.ew.spell;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProgressionTest {
    @Test void oldScroll() {
        var d=Grimoire.decode("FIRE,WAVE,AREA");
        assertEquals(d,Progression.apply(d,0,0));
        assertEquals(d.id(),Progression.apply(d,3,30).id());
        assertNull(Progression.apply(d,4,0));
    }
    @Test void thirdSlot() {
        var d=Grimoire.decode("FIRE,WAVE,AREA,DELAY,CHARGE");
        assertFalse(Progression.eligible(d,1));
        assertTrue(Progression.eligible(d,2));
        assertEquals(d,Grimoire.fromId(d.id()));
        assertTrue(Progression.apply(d,3,0).allowsTier(3));
    }
    @Test void growth() {
        var d=Grimoire.decode("ICE,SELF");
        for (int xp:new int[]{0,4,5,14,15,29,30,31}) {
            int expected=xp<5?20:xp<15?18:xp<30?16:14;
            assertEquals(expected,Progression.apply(d,1,xp).cooldownTicks());
        }
    }
}
