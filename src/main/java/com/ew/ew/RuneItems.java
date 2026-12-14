package com.ew.ew;

import com.ew.ew.spell.SpellDef;
import com.ew.ew.spell.SpellRules;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import java.util.*;

public final class RuneItems {
    private RuneItems() {}
    static Map<String,DeferredItem<Item>> register(DeferredRegister.Items items) {
        var map=new LinkedHashMap<String,DeferredItem<Item>>();
        for (String name: names()) map.put(name,items.registerSimpleItem(name));
        return Collections.unmodifiableMap(map);
    }

    public static List<String> names() {
        var names=new ArrayList<String>();
        names.add("rune_stone");
        for(var e:SpellDef.Element.values()) if(e!=SpellDef.Element.NONE) names.add("rune_"+e.name().toLowerCase(Locale.ROOT));
        for(var f:SpellDef.Form.values()) if(SpellRules.supported(f)) names.add("rune_"+f.name().toLowerCase(Locale.ROOT));
        for(var m:SpellDef.Modifier.values()) if(m.implemented()) names.add("rune_"+m.name().toLowerCase(Locale.ROOT));
        return List.copyOf(names);
    }
}
