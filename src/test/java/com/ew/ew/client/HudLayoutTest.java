package com.ew.ew.client;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HudLayoutTest {
    @Test void presetsStayAligned(){
        for(int h:new int[]{240,406,720,1080})for(int mode:new int[]{0,1,2}){
            var l=HudLayout.preset(mode);
            assertEquals(l.top(0,h)+14,l.top(1,h));
            assertEquals(l.top(1,h)+14,l.top(2,h));
            if(mode!=1)assertEquals(h-50,l.top(2,h)+14);
            assertEquals(mode!=2,l.visible(0));
        }
    }
    @Test void saveAndResize(){
        var l=HudLayout.preset(0);var b=l.bars[2];
        l.free[2]=true;b.style=1;b.scale=120;b.color=5;b.alpha=40;b.numbers=2;
        b.move(360,102,590,406);
        var copy=HudLayout.decode(l.encode());
        assertEquals(l.encode(),copy.encode());
        assertEquals(360,copy.left(2,590));
        assertEquals(102,copy.top(2,406));
        assertTrue(copy.left(2,320)+b.w()<=320);
        assertEquals(69,copy.left(1,320));
    }
    @Test void rejectCorruption(){
        var p=HudLayout.preset(1).encode();
        p.setProperty("bar.1","true,0,0,1000,2000,5,1,99,300");
        var b=HudLayout.decode(p).bars[1];
        assertEquals(5,b.color);assertEquals(100,b.alpha);
        p.setProperty("mode","bad");assertEquals(0,HudLayout.decode(p).mode);
    }
}
