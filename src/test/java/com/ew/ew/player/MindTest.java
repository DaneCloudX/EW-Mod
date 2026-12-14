package com.ew.ew.player;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class MindTest {
    @Test void thresholds() {
        double[] values={70,69.99,50,49.99,30,29.99,0};
        int[] stages={0,1,1,2,2,3,3};
        for(int i=0;i<values.length;i++) assertEquals(stages[i],Mind.stage(values[i],false,70,30,false));
        assertEquals(1,Mind.stage(80,true,70,30,false));
        assertEquals(0,Mind.stage(0,true,70,30,true));
    }
    @Test void medicine() {
        assertEquals(10,Mind.dose(70,false,70,90,0));
        assertEquals(2,Mind.dose(88,false,70,90,-1));
        assertEquals(0,Mind.dose(90,false,70,90,0));
        assertEquals(0,Mind.dose(75,true,70,90,0));
        assertEquals(0,Mind.dose(75,false,70,90,1));
        assertEquals(0,Mind.dose(69,false,70,90,0));
    }
    @Test void night() {
        assertEquals(.001,Mind.decay(.02,false,false));
        assertEquals(.002,Mind.decay(.02,true,false));
        assertEquals(.001,Mind.decay(.02,true,true));
    }
    @Test void castWarning() {
        assertEquals("",Mind.warning(71,70,70,30,false));
        assertEquals("将锁定理智",Mind.warning(70,69,70,30,false));
        assertEquals("将持续衰减",Mind.warning(30,29,70,30,true));
        assertEquals("理智归零",Mind.warning(1,0,70,30,true));
    }
}
