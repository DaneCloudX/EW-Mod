package com.ew.ew.client;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import com.ew.ew.EWMod;
import com.ew.ew.spell.SpellDef;
import com.ew.ew.spell.Spells;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;

import net.neoforged.fml.loading.FMLPaths;
import org.jspecify.annotations.Nullable;

/**
 * 轮盘布局：哪一格放哪个构式。**纯客户端**，存 {@code config/ew-wheel.json}。
 *
 * <p>布局归玩家，所以网络包里发的是构式 id 而不是槽位号 —— 服务端只校验这个 id
 * 是内置构式之一，然后照常算代价。阶段 1 没有「学会法术」的概念，这是有意的简化；
 * 等阶段 3 有了法术书，改成「服务端发已学列表 + 客户端只能排自己会的」。
 */
public final class SpellWheel {

    /** 轮盘格数。6 个正好围一圈，也够放下现有的构式。 */
    public static final int SLOTS = 6;

    private static final String[] IDS = new String[SLOTS];
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static boolean loaded, trial;
    private static int selected;

    private SpellWheel() {
    }

    /** 默认布局：按内置顺序填，剩下的留空。 */
    private static void defaults() {
        Arrays.fill(IDS, null);
        for (int i = 0; i < Math.min(SLOTS, ClientSpells.all().size()); i++) {
            IDS[i] = ClientSpells.all().get(i).id();
        }
    }

    public static String id(int index) {
        ensureLoaded();
        return index >= 0 && index < SLOTS ? IDS[index] : null;
    }

    public static @Nullable SpellDef def(int index) {
        return ClientSpells.byId(id(index));
    }

    public static void set(int index, @Nullable String spellId) {
        ensureLoaded();
        if (index < 0 || index >= SLOTS) {
            return;
        }
        IDS[index] = spellId;
        save();
    }

    public static int selected() {
        ensureLoaded();
        return selected;
    }

    public static void select(int index) {
        ensureLoaded();
        if (index >= 0 && index < SLOTS && index != selected) {
            selected = index;
            save();
        }
    }

    /** 当前选中的构式（右键施法打的就是它）。 */
    public static @Nullable SpellDef active() {
        return def(selected());
    }

    // ================================================================ 存取

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("ew-wheel.json");
    }

    private static void ensureLoaded() {
        var level=net.minecraft.client.Minecraft.getInstance().level;
        boolean now=level!=null && level.dimension().identifier().toString().equals("ew:trial");
        if(trial!=now){ trial=now; loaded=false; selected=0; }
        if (loaded) {
            return;
        }
        if (ClientSpells.all().isEmpty()) return;
        loaded = true;
        defaults();
        if(trial) return;
        Path path = file();
        if (!Files.exists(path)) {
            save();
            return;
        }
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            JsonObject json = GSON.fromJson(reader, JsonObject.class);
            if (json == null) {
                return;
            }
            if (json.has("selected")) {
                selected = json.get("selected").getAsInt();
            }
            if (json.has("slots")) {
                var array = json.getAsJsonArray("slots");
                for (int i = 0; i < SLOTS && i < array.size(); i++) {
                    // Keep unknown IDs for servers with a different spell pool.
                    IDS[i] = array.get(i).isJsonNull() ? null : array.get(i).getAsString();
                }
            }
        } catch (Exception broken) {
            EWMod.LOGGER.warn("[EW] 读不了轮盘布局，用默认值: {}", broken.toString());
            defaults();
        }
        selected = Math.clamp(selected, 0, SLOTS - 1);
    }

    private static void save() {
        if(trial) return;
        JsonObject json = new JsonObject();
        json.addProperty("selected", selected);
        var array = new com.google.gson.JsonArray();
        for (String id : IDS) {
            array.add(id == null ? com.google.gson.JsonNull.INSTANCE : new com.google.gson.JsonPrimitive(id));
        }
        json.add("slots", array);
        try {
            Files.createDirectories(file().getParent());
            try (Writer writer = Files.newBufferedWriter(file(), StandardCharsets.UTF_8)) {
                GSON.toJson(json, writer);
            }
        } catch (IOException problem) {
            EWMod.LOGGER.warn("[EW] 存不了轮盘布局: {}", problem.toString());
        }
    }
}
