package com.ew.ew.spell;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.neoforged.fml.loading.FMLPaths;

/**
 * 构式表：内置（{@link Spells}）+ JSON。
 *
 * <h2>为什么现在才做</h2>
 * 自创魔法拼出来的构式**必须**是数据——否则每拼一次都要写死一个类。
 * 但内置的 5 个构式暂时**不迁**（见阶段 5 建议稿的裁决 ①），
 * 所以这里是一个**合并视图**：内置的打底，JSON 的往里加。
 *
 * <h2>和判定表同构</h2>
 * 载入方式与 {@code JudgeRegistry} 一致：jar 内置 + {@code config/ew-spells.json} 覆盖，
 * 坏条目跳过并点名，绝不让一条写错的 JSON 把游戏搞崩。
 */
public final class SpellRegistry {

    private static volatile List<SpellDef> ALL = List.of();
    private static volatile Map<String, SpellDef> BY_ID = Map.of();
    private static volatile List<String> warnings = List.of();
    private static volatile String source = "未加载";

    private SpellRegistry() {
    }

    public static List<SpellDef> all() {
        return ALL;
    }

    public static SpellDef byId(String id) {
        return BY_ID.get(normalize(id));
    }

    public static List<String> warnings() {
        return warnings;
    }

    public static String source() {
        return source;
    }

    /** 补全命名空间：命令里写 {@code arc_bolt} 也能找到 {@code ew:arc_bolt}。 */
    public static String normalize(String id) {
        if (id == null || id.isBlank()) {
            return "";
        }
        return id.indexOf(':') >= 0 ? id : "ew:" + id;
    }

    /** 载入 JSON 并与内置合并。启动时调一次，{@code /ew spell reload} 可重调。 */
    public static synchronized void reload() {
        List<String> issues = new ArrayList<>();
        Map<String, SpellDef> merged = new LinkedHashMap<>();

        // 内置打底
        for (SpellDef def : Spells.ALL) {
            String problem = SpellRules.error(def);
            if (problem == null) merged.put(def.id(), def);
            else issues.add(def.id() + "：" + problem);
        }

        String text = null;
        Path override = FMLPaths.CONFIGDIR.get().resolve("ew-spells.json");
        if (Files.isRegularFile(override)) {
            try {
                text = Files.readString(override, StandardCharsets.UTF_8);
                source = "内置 + config/ew-spells.json";
            } catch (Exception e) {
                issues.add("读取 " + override + " 失败：" + e.getMessage());
            }
        }
        if (text == null) {
            try (InputStream in = SpellRegistry.class
                    .getResourceAsStream("/data/ew/spell/spells.json")) {
                if (in != null) {
                    text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                    source = "内置 + jar";
                } else {
                    source = "仅内置";
                }
            } catch (Exception e) {
                issues.add("读取内置构式表失败：" + e.getMessage());
            }
        }

        if (text != null && !text.isBlank()) {
            try {
                JsonObject root = JsonParser.parseString(text).getAsJsonObject();
                JsonArray arr = root.has("spells") ? root.getAsJsonArray("spells") : new JsonArray();
                for (JsonElement el : arr) {
                    SpellDef def = parseChecked(el, issues);
                    if (def == null) {
                        continue;
                    }
                    if (merged.containsKey(def.id())) {
                        issues.add("重复 id，JSON 覆盖内置：" + def.id());
                    }
                    merged.put(def.id(), def);
                }
            } catch (Exception e) {
                issues.add("构式表解析失败：" + e.getMessage());
            }
        }

        ALL = List.copyOf(merged.values());
        BY_ID = Map.copyOf(merged);
        warnings = List.copyOf(issues);
        issues.forEach(issue -> com.ew.ew.EWMod.LOGGER.warn("[EW] {}", issue));
    }

    public static SpellDef parseChecked(JsonElement el, List<String> issues) {
        try {
            SpellDef def = parseOne(el, issues);
            if (def == null) return null;
            String problem = SpellRules.error(def);
            if (problem == null) return def;
            issues.add(def.id() + "：" + problem + "，已跳过");
        } catch (RuntimeException e) {
            String name = el.isJsonObject() ? String.valueOf(el.getAsJsonObject().get("id")) : "?";
            issues.add(name + "：构式字段格式错误，已跳过 " + e.getMessage());
        }
        return null;
    }

    private static SpellDef parseOne(JsonElement el, List<String> issues) {
        if (!el.isJsonObject()) {
            issues.add("条目不是对象，已跳过");
            return null;
        }
        JsonObject o = el.getAsJsonObject();
        String id = o.has("id") ? o.get("id").getAsString() : null;
        if (id == null || id.isBlank()) {
            issues.add("条目缺 id，已跳过");
            return null;
        }
        id = normalize(id);

        SpellDef.Intent intent = enumOf(SpellDef.Intent.class,
                o.has("intent") ? o.get("intent").getAsString() : null);
        SpellDef.Element element = enumOf(SpellDef.Element.class,
                o.has("element") ? o.get("element").getAsString() : null);
        SpellDef.Form form = enumOf(SpellDef.Form.class,
                o.has("form") ? o.get("form").getAsString() : null);
        if (intent == null || element == null || form == null) {
            issues.add(id + "：intent/element/form 有未知值，已跳过");
            return null;
        }

        List<SpellDef.Modifier> modifiers = new ArrayList<>();
        if (o.has("modifiers")) {
            for (JsonElement m : o.getAsJsonArray("modifiers")) {
                SpellDef.Modifier mod = enumOf(SpellDef.Modifier.class, m.getAsString());
                if (mod == null) {
                    issues.add(id + "：未知修正 " + m.getAsString() + "，已跳过构式");
                    return null;
                }
                modifiers.add(mod);
            }
        }

        return new SpellDef(
                id, intent, element, form, List.copyOf(modifiers),
                intOf(o, "tierMin", 0), intOf(o, "tierMax", 2),
                (float) dblOf(o, "baseDamage", 3.0D),
                intOf(o, "castTimeTicks", 4),
                intOf(o, "cooldownTicks", 30),
                dblOf(o, "range", 20.0D),
                dblOf(o, "knockback", 0.0D),
                dblOf(o, "radius", 0.0D),
                intOf(o, "durationTicks", 0));
    }

    private static <E extends Enum<E>> E enumOf(Class<E> type, String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        try {
            return Enum.valueOf(type, name.toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static int intOf(JsonObject o, String key, int fallback) {
        return o.has(key) ? o.get(key).getAsInt() : fallback;
    }

    private static double dblOf(JsonObject o, String key, double fallback) {
        return o.has(key) ? o.get(key).getAsDouble() : fallback;
    }
}
