package com.ew.ew.spell;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GrimoireTest {
    @Test void previousScrollSurvivesRoundTrip() {
        var d=Grimoire.decode("FIRE,WAVE,AREA");
        assertEquals(10,SpellCost.mana(d,SpellTier.WHITE));
        assertEquals(d,Grimoire.fromId(d.id()));
        assertFalse(d.allowsTier(1));
    }
    @Test void swappingModifiersDoesNotCreateNewCooldown() {
        assertEquals(Grimoire.decode("ICE,WAVE,AREA,DELAY"),Grimoire.decode("ICE,WAVE,DELAY,AREA"));
        assertNotEquals(Grimoire.decode("ICE,WAVE"),Grimoire.decode("FIRE,WAVE"));
    }
    @Test void rejectInvalidScroll() {
        assertNull(Grimoire.decode("FIRE,PROJECTILE,AREA"));
        assertNull(Grimoire.decode("FIRE,WAVE,AREA,AREA"));
        assertNull(Grimoire.fromId("ew:arc_bolt"));
        assertNull(Grimoire.fromId("ew:learned/fire/WAVE"));
    }
}
