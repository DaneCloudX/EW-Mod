package com.ew.ew.spell;
import java.nio.file.*;
import java.util.*;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SigilTest {
    @Test void distinctAccents() {
        assertEquals(6,Arrays.stream(SpellDef.Element.values()).map(Sigil::tint).distinct().count());
        assertEquals(4,Arrays.stream(SpellDef.Form.values()).filter(SpellRules::supported)
                .mapToInt(Enum::ordinal).map(Sigil::sectors).distinct().count());
    }
    @Test void modifiersRemainIndependent() {
        for(var m:SpellDef.Modifier.values()) {
            var d=Inscription.parse("FIRE,PROJECTILE,"+m.name());
            for(var other:SpellDef.Modifier.values()) assertEquals(m==other,Sigil.has(Sigil.encode(d),other));
        }
    }
    @Test void audioFiles() throws Exception {
        var root=Path.of("src/main/resources/assets/ew");
        var sounds=JsonParser.parseString(Files.readString(root.resolve("sounds.json"))).getAsJsonObject();
        for(String key:List.of("draw","draw_chime","impact_low","impact_bell","release_small","release_big","shatter_black")) {
            String path="rune/"+key;
            assertEquals("ew:"+path,sounds.getAsJsonObject(path).getAsJsonArray("sounds").get(0).getAsString());
            byte[] ogg=Files.readAllBytes(root.resolve("sounds/"+path+".ogg"));
            assertEquals("OggS",new String(ogg,0,4,java.nio.charset.StandardCharsets.US_ASCII));
        }
    }
}
