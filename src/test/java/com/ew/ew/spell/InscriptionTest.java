package com.ew.ew.spell;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class InscriptionTest {
    @Test void rejectsBadSlots() {
        for (String code : new String[]{"","FIRE","FIRE,SELF,","NONE,WAVE","ICE,AURA",
                "FIRE,WAVE,ICE","FIRE,WAVE,AREA,CHARGE,DELAY,PERSIST","WAVE,FIRE"})
            assertNull(Inscription.parse(code),code);
    }
    @Test void checksCompatibilityAndDuplicates() {
        assertNotNull(SpellRules.error(Inscription.parse("FIRE,PROJECTILE,AREA")));
        assertNotNull(SpellRules.error(Inscription.parse("FIRE,WAVE,AREA,AREA")));
        assertNull(SpellRules.error(Inscription.parse("FIRE,WAVE,AREA,DELAY")));
    }
    @Test void usesSharedCost() {
        var wave=Inscription.parse("FIRE,WAVE");
        var wide=Inscription.parse("FIRE,WAVE,AREA");
        assertTrue(SpellCost.mana(wide,SpellTier.WHITE)>SpellCost.mana(wave,SpellTier.WHITE));
        assertEquals(SpellDef.Intent.BUFF,Inscription.parse("ICE,SELF").intent());
    }
}
