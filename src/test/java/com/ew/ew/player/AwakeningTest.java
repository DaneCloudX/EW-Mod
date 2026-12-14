package com.ew.ew.player;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.ew.ew.player.PathRole.*;

class AwakeningTest {
    @Test void matchingOnly() {
        for(var r:values()) {
            assertEquals(r==HUNTER?6:12,r.goal());
            assertEquals(12,r.progress(12,12,12,12));
            assertEquals(0,r.progress(0,0,0,0));
        }
        assertEquals(4,GUARDIAN.progress(100,4,12,20));
        assertEquals(5,HUNTER.progress(100,6,5,20));
        assertEquals(6,HUNTER.progress(100,6,9,20));
    }
    @Test void hybrid() {
        assertEquals("巡猎者",model(2,3,5,1));
        assertEquals("巡猎者",model(0,3,3,0));
        assertEquals("复仇者",model(0,3,6,0));
        assertEquals("多向共鸣",model(3,3,3,3));
    }
    @Test void breaker() {
        assertEquals(1.25f,bonus(BREAKER,true,true,true,false,false,false));
        assertEquals(1.1f,bonus(BREAKER,false,true,true,false,false,false));
        assertEquals(1f,bonus(BREAKER,true,false,true,false,false,false));
    }
    @Test void avenger() {
        assertEquals(1f,bonus(AVENGER,false,false,false,false,true,false));
        assertEquals(1.3f,bonus(AVENGER,true,false,false,false,true,false));
        assertEquals(1f,bonus(AVENGER,true,false,false,false,false,false));
    }
    @Test void hunter() {
        assertEquals(1f,bonus(HUNTER,true,false,false,true,true,false));
        assertEquals(1.2f,bonus(HUNTER,true,false,false,false,false,true));
        assertEquals(1.4f,bonus(HUNTER,true,false,false,true,true,true));
    }
}
