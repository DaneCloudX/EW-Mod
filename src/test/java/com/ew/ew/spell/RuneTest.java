package com.ew.ew.spell;
import com.ew.ew.RuneItems;
import com.google.gson.JsonParser;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class RuneTest {
    Path root=Path.of("src/main/resources");
    @Test void completeAssets() throws Exception {
        var names=RuneItems.names();
        assertEquals(20,new HashSet<>(names).size());
        var a=root.resolve("assets/ew");
        for(String key:names){
            for(String dir:List.of("items","models/item"))
                assertTrue(JsonParser.parseString(Files.readString(a.resolve(dir+"/"+key+".json"))).isJsonObject());
            assertTrue(Files.size(a.resolve("textures/item/"+key+".png"))>0);
            for(String lang:List.of("zh_cn","en_us"))
                assertTrue(JsonParser.parseString(Files.readString(a.resolve("lang/"+lang+".json"))).getAsJsonObject().has("item.ew."+key));
        }
    }
    @Test void onlyUsableFormsCraftable() throws Exception {
        var data=root.resolve("data/ew");
        var unlock=Files.readString(data.resolve("advancement/recipes/runes.json"));
        for(var f:SpellDef.Form.values()){
            String key="rune_"+f.name().toLowerCase(Locale.ROOT);
            var recipe=data.resolve("recipe/"+key+".json");
            assertEquals(SpellRules.supported(f),Files.exists(recipe));
            if(!Files.exists(recipe)) continue;
            assertTrue(unlock.contains("ew:"+key));
            var o=JsonParser.parseString(Files.readString(recipe)).getAsJsonObject();
            assertEquals("ew:"+key,o.getAsJsonObject("result").get("id").getAsString());
            assertTrue(o.getAsJsonArray("ingredients").size()>=3);
        }
    }
}
