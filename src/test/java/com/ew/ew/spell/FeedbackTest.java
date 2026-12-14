package com.ew.ew.spell;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

class FeedbackTest {
    @Test void onlySuggestShiftWhenItWorks() {
        for (boolean shift : new boolean[]{true,false}) {
            assertEquals("ew.cast.overdraft_disabled", CastRules.paymentFailure("REFUSE",shift,0,80,0.25,true));
            assertNull(CastRules.paymentFailure("AUTO",shift,0,80,0.25,true));
            assertNull(CastRules.paymentFailure("REFUSE",shift,0,80,0,true));
            assertEquals("ew.cast.no_sanity",CastRules.paymentFailure("CONFIRM",shift,0,1,0.25,false));
        }
        assertEquals("ew.cast.confirm_overdraft",CastRules.paymentFailure("CONFIRM",false,0,80,0.25,true));
        assertNull(CastRules.paymentFailure("CONFIRM",true,0,80,0.25,true));
        assertEquals("ew.cast.no_sanity",CastRules.paymentFailure("AUTO",false,10,10,0,true));
    }
    @Test void allShippedSpellsHaveNames() throws Exception {
        var keys = new HashSet<String>();
        for (var def : Spells.ALL) keys.add(def.translationKey());
        Path root = Path.of("src/main/resources");
        var ids = Pattern.compile("\"id\"\\s*:\\s*\"ew:([^\"]+)\"").matcher(Files.readString(root.resolve("data/ew/spell/spells.json")));
        while (ids.find()) keys.add("ew.spell."+ids.group(1));
        assertTrue(keys.size()>=8);
        for (String lang : List.of("zh_cn","en_us")) {
            String text=Files.readString(root.resolve("assets/ew/lang/"+lang+".json"));
            for(String k:keys) assertTrue(text.contains("\""+k+"\""),lang+" "+k);
            assertFalse(text.lines().filter(l->l.contains("ew.cast.overdraft_disabled")).findFirst().orElseThrow().contains("Shift"));
        }
    }
}
