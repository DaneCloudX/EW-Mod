package com.ew.ew.trial;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GalleryTest {
    @Test void gateBounds(){
        assertTrue(Gallery.gate(0,-50));
        assertTrue(Gallery.gate(-5,-50));
        assertFalse(Gallery.gate(0,0));
        assertFalse(Gallery.gate(11,-50));
    }
    @Test void threeDistinctOpenings(){
        var a=new TrialRun(8);a.opening(1);
        assertEquals(1.15f,a.outgoing());
        assertEquals(1f,a.incoming());
        var b=new TrialRun(8);b.opening(2);
        assertEquals(.88f,b.incoming());
        assertEquals(1f,b.outgoing());
        var c=new TrialRun(8);c.opening(3);
        assertEquals(2,c.regen());
        assertEquals(0,new TrialRun(8).regen());
    }
    @Test void lockedAfterEntry(){
        var run=new TrialRun(1);
        assertThrows(IllegalArgumentException.class,()->run.opening(4));
        run.opening(2);
        assertThrows(IllegalArgumentException.class,()->run.opening(1));
        run.clear();run.pick(1);
        assertThrows(IllegalArgumentException.class,()->run.opening(3));
    }
}
