package com.ew.ew.client;

import com.ew.ew.net.SpellSyncPayload;
import com.ew.ew.spell.SpellDef;
import com.ew.ew.spell.SpellRegistry;
import com.google.gson.JsonParser;
import java.util.*;
import net.minecraft.client.Minecraft;

/** Separate from the integrated server's static registry, even in single player. */
public final class ClientSpells {
    private static List<SpellDef> spells = List.of();
    private static Map<String,SpellDef> index = Map.of();
    private static final Map<String,String> names = new HashMap<>();
    private static final Map<String,Integer> progress=new HashMap<>();
    public static void practice(com.ew.ew.net.Practice msg) { progress.put(msg.id(),msg.xp()); }
    /** 总览第 2 页读取构式熟练度；仍只读客户端已同步的数据。 */
    public static int xp(String id) { return progress.getOrDefault(id,0); }
    public static net.minecraft.network.chat.MutableComponent title(SpellDef d) {
        String name = names.get(d.id());
        return name == null ? net.minecraft.network.chat.Component.translatable(d.translationKey())
                            : net.minecraft.network.chat.Component.literal(name);
    }
    private ClientSpells() {}

    public static void accept(SpellSyncPayload packet) {
        names.clear();
        progress.clear();
        var next = new LinkedHashMap<String,SpellDef>();
        var issues = new ArrayList<String>();
        for (String json : packet.definitions()) {
            var obj = JsonParser.parseString(json).getAsJsonObject();
            var spell = SpellRegistry.parseChecked(obj,issues);
            if (spell!=null && obj.has("xp")) progress.put(spell.id(),obj.get("xp").getAsInt());
            if (spell != null && obj.has("displayName")) names.put(spell.id(),obj.get("displayName").getAsString());
            if (spell != null) next.put(spell.id(),spell);
        }
        spells = List.copyOf(next.values());
        index = Map.copyOf(next);
        if (Minecraft.getInstance().screen instanceof SpellWheelScreen screen) screen.refresh();
    }

    public static List<SpellDef> all() { return spells; }
    public static SpellDef byId(String id) { return index.get(SpellRegistry.normalize(id)); }
    static void clear() {
        names.clear();
        progress.clear();
        spells = List.of();
        index = Map.of();
    }
}
