package com.ew.ew.spell;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SpellRulesTest {
    private static SpellDef parse(String form, String mods, String extra) {
        String json="{\"id\":\"demo\",\"intent\":\"damage\",\"element\":\"none\",\"form\":\""
                +form+"\",\"modifiers\":"+mods+extra+"}";
        return SpellRegistry.parseChecked(JsonParser.parseString(json), new ArrayList<>());
    }

    @Test void shippedSpellsRoundTrip() throws Exception {
        var g=new Gson();
        var spells=new ArrayList<>(Spells.ALL);
        var list=JsonParser.parseString(Files.readString(Path.of("src/main/resources/data/ew/spell/spells.json")))
                .getAsJsonObject().getAsJsonArray("spells");
        var warnings=new ArrayList<String>();
        for(var item:list) spells.add(SpellRegistry.parseChecked(item,warnings));
        assertTrue(warnings.isEmpty(), warnings.toString());
        assertEquals(9,spells.size());
        for(var s:spells) {
            assertNull(SpellRules.error(s));
            assertEquals(s,SpellRegistry.parseChecked(JsonParser.parseString(g.toJson(s)),warnings));
        }
    }
    @Test void invalidFormsDoNotBecomeWaves() {
        for(String form: List.of("summon","aura","enchant","unknown"))
            assertNull(parse(form,"[]",""));
        assertNotNull(parse("wave","[]",""));
    }
    @Test void incompatibleModifiersNeverCharged() {
        assertNull(parse("self","[\"pierce\"]",""));
        assertNull(parse("array","[\"rapid\"]",""));
        assertNull(parse("projectile","[\"area\"]",""));
        assertNull(parse("projectile","[\"persist\"]",",\"durationTicks\":100"));
        assertNull(parse("wave","[\"knockback\",\"knockback\"]",""));
        assertNull(parse("projectile","[\"mystery\"]",""));
        assertNull(parse("self","null",""));
        assertNull(parse("self","[]",",\"tierMin\":3,\"tierMax\":1"));
        assertNull(parse("wave","[]",",\"range\":\"bad\""));
        assertNotNull(parse("self","[\"persist\"]",",\"durationTicks\":40"));
    }
    @Test void areaChangesWidthEvenWithDefaultRadius() {
        assertEquals(.45,SpellCost.radius(parse("wave","[]","")),1e-6);
        assertEquals(.72,SpellCost.radius(parse("wave","[\"area\"]","")),1e-6);
        assertEquals(6.4,SpellCost.radius(parse("array","[\"area\"]","")),1e-6);
        assertEquals(9.6,SpellCost.radius(parse("array","[\"area\"]",",\"radius\":6")),1e-6);
    }
    @Test void fanAndBurstCompose() {
        assertEquals(1,Volley.plan(Spells.ARC_BOLT).size());
        assertEquals(3,Volley.plan(Spells.FLAME_BARRAGE).size());
        var plan=Volley.plan(parse("projectile","[\"rapid\",\"split\"]",""));
        assertEquals(9,plan.size());
        assertEquals(1,plan.stream().filter(Volley::first).count());
        for(int tick:List.of(0,2,4)) {
            assertEquals(List.of(-12.0,0.0,12.0),plan.stream().filter(v->v.delay()==tick).map(Volley::angle).toList());
        }
        assertEquals(plan,Volley.plan(parse("projectile","[\"split\",\"rapid\"]","")));
    }
    @Test void cancelledCasterDoesNotClearOtherPlayers() {
        CastQueue<String> q=new CastQueue<>();
        List<String> calls=new ArrayList<>();
        for(String id:List.of("a","b","a")) q.release(20,20,id,calls::add);
        q.removeIf("a"::equals);
        q.tick(40,calls::add);
        assertEquals(List.of("b"),calls);
    }
}
