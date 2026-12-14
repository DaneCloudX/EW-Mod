package com.ew.ew.player;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class PathRoleTest {
    @Test void oldSave(){assertNull(PathRole.read(""));assertEquals("采集中",PathRole.model(2,1,0,0));}
    @Test void allPaths(){
        for(var role:PathRole.values()){
            if(role==PathRole.HUNTER) {assertSame(role,PathRole.read("hunter")); continue;}
            assertSame(role,PathRole.read(role.id()));
            int[] n=new int[4]; n[role.ordinal()]=3;
            assertEquals(role.title,PathRole.model(n[0],n[1],n[2],n[3]));
        }
    }
    @Test void tie(){assertEquals("多向共鸣",PathRole.model(3,0,3,0));}
    @Test void prefix(){assertEquals("守望·救赎者",PathRole.model(1,4,0,5));}
    @Test void change(){assertEquals("复仇者",PathRole.model(3,2,7,0));}
}
