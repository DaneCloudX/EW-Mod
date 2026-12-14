package com.ew.ew.judge;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.neoforged.fml.loading.FMLPaths;

/**
 * 判定表。
 *
 * <h2>为什么不是数据包</h2>
 * 检测台的评分在**客户端**算（方块实体只同步「台面上是什么」），
 * 而服务端数据包客户端根本不加载——判定表如果只放在数据包里，检测台就永远显示不了判定。
 *
 * <p>所以这里用「jar 内置默认 + config 覆盖」，由服务端把整表下发给客户端（D2）。
 *
 * <h2>容错</h2>
 * 坏条目**跳过并点名**，绝不让一条写错的 JSON 把游戏搞崩。
 */
public final class JudgeRegistry {

    private static final Gson GSON = new Gson();

    private static volatile Map<String, JudgeDefinition> BY_ID = Map.of();

    /** 绑定表：物品 id（或 tag，带 # 前缀）→ 判定 id 列表。 */
    private static volatile Map<String, List<String>> BINDINGS = Map.of();

    /** 加载摘要，给 {@code /ew judge dump} 用。 */
    private static volatile List<String> warnings = List.of();
    private static volatile String source = "未加载";

    private JudgeRegistry() {
    }

    public static Map<String, JudgeDefinition> all() {
        return BY_ID;
    }

    public static JudgeDefinition byId(String id) {
        return BY_ID.get(id);
    }

    public static Map<String, List<String>> bindings() {
        return BINDINGS;
    }

    /** 某件物品的判定 id 列表（先按 id 精确匹配，再按 tag 匹配）。 */
    public static List<String> judgesFor(String itemId, java.util.Collection<String> itemTags) {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        out.addAll(BINDINGS.getOrDefault(itemId, List.of()));
        for (String tag : itemTags) {
            out.addAll(BINDINGS.getOrDefault("#" + tag, List.of()));
        }
        return List.copyOf(out);
    }

    public static List<String> warnings() {
        return warnings;
    }

    public static String source() {
        return source;
    }

    /** 某个触发器下的判定，按 priority 升序、id 字典序兜底（保证 dump 可 diff）。 */
    public static List<JudgeDefinition> forTrigger(JudgeDefinition.Trigger trigger) {
        return BY_ID.values().stream()
                .filter(d -> d.trigger() == trigger)
                .sorted(Comparator.comparingInt(JudgeDefinition::priority)
                        .thenComparing(JudgeDefinition::id))
                .toList();
    }

    /**
     * 加载判定表。
     *
     * <p>优先读 {@code config/ew-judge.json}；不存在则读 jar 内置的
     * {@code data/ew/judge/judges.json}。
     */
    public static synchronized void reload() {
        List<String> issues = new ArrayList<>();
        Map<String, JudgeDefinition> loaded = new LinkedHashMap<>();

        String text = null;
        Path override = FMLPaths.CONFIGDIR.get().resolve("ew-judge.json");
        if (Files.isRegularFile(override)) {
            try {
                text = Files.readString(override, StandardCharsets.UTF_8);
                source = "config/ew-judge.json";
            } catch (Exception e) {
                issues.add("读取 " + override + " 失败：" + e.getMessage());
            }
        }
        if (text == null) {
            try (InputStream in = JudgeRegistry.class
                    .getResourceAsStream("/data/ew/judge/judges.json")) {
                if (in == null) {
                    issues.add("jar 内置判定表缺失");
                } else {
                    text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                    source = "jar 内置";
                }
            } catch (Exception e) {
                issues.add("读取内置判定表失败：" + e.getMessage());
            }
        }

        if (text != null) {
            try {
                JsonObject root = JsonParser.parseString(text).getAsJsonObject();
                JsonArray arr = root.has("judges") ? root.getAsJsonArray("judges") : new JsonArray();
                for (JsonElement el : arr) {
                    JudgeDefinition def = parseOne(el, issues);
                    if (def == null) {
                        continue;
                    }
                    if (loaded.containsKey(def.id())) {
                        issues.add("重复 id，后一条被忽略：" + def.id());
                        continue;
                    }
                    loaded.put(def.id(), def);
                }
            } catch (Exception e) {
                issues.add("判定表解析失败：" + e.getMessage());
            }
        }

        Map<String, List<String>> binds = new LinkedHashMap<>();
        // bindings 在第一遍里没解析，这里单独扫一次原文
        if (text != null) {
            try {
                JsonObject root = JsonParser.parseString(text).getAsJsonObject();
                if (root.has("bindings") && root.get("bindings").isJsonObject()) {
                    for (Map.Entry<String, JsonElement> e
                            : root.getAsJsonObject("bindings").entrySet()) {
                        if (!e.getValue().isJsonArray()) {
                            issues.add("bindings[" + e.getKey() + "] 不是数组，已跳过");
                            continue;
                        }
                        List<String> ids = new ArrayList<>();
                        for (JsonElement v : e.getValue().getAsJsonArray()) {
                            String jid = v.getAsString();
                            if (!loaded.containsKey(jid)) {
                                issues.add("bindings[" + e.getKey() + "] 引用了不存在的判定 "
                                        + jid + "，已跳过");
                                continue;
                            }
                            ids.add(jid);
                        }
                        if (!ids.isEmpty()) {
                            binds.put(e.getKey(), List.copyOf(ids));
                        }
                    }
                }
            } catch (Exception ignored) {
                // 上面的主解析已经报过错，这里不重复
            }
        }
        BINDINGS = Map.copyOf(binds);
        BY_ID = Map.copyOf(loaded);
        warnings = List.copyOf(issues);
    }

    private static JudgeDefinition parseOne(JsonElement el, List<String> issues) {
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
        String triggerKey = o.has("trigger") ? o.get("trigger").getAsString() : null;
        JudgeDefinition.Trigger trigger = JudgeDefinition.Trigger.byKey(triggerKey);
        if (trigger == null) {
            // 未知 id 在加载期就拒绝，而不是运行时静默失效
            issues.add(id + "：未知触发器 " + triggerKey + "，已跳过");
            return null;
        }
        String costKey = o.has("cost") ? o.get("cost").getAsString() : "none";
        JudgeDefinition.Cost cost = JudgeDefinition.Cost.byKey(costKey);
        if (cost == null) {
            issues.add(id + "：未知代价类型 " + costKey + "，按 none 处理");
            cost = JudgeDefinition.Cost.NONE;
        }

        List<JudgeDefinition.Condition> conditions = parseList(o, "conditions", issues, id, true);
        List<JudgeDefinition.Effect> effects = parseList(o, "effects", issues, id, false);

        return new JudgeDefinition(
                id,
                trigger,
                conditions,
                effects,
                o.has("cooldown_ticks") ? o.get("cooldown_ticks").getAsInt() : 0,
                o.has("priority") ? o.get("priority").getAsInt() : 100,
                cost,
                o.has("hint") ? o.get("hint").getAsString() : "",
                o.has("text") ? o.get("text").getAsString() : "");
    }

    @SuppressWarnings("unchecked")
    private static <T> List<T> parseList(JsonObject o, String key, List<String> issues,
                                         String id, boolean isCondition) {
        List<T> out = new ArrayList<>();
        if (!o.has(key)) {
            return out;
        }
        JsonArray arr = o.getAsJsonArray(key);
        for (JsonElement e : arr) {
            if (!e.isJsonObject()) {
                issues.add(id + "：" + key + " 里有非对象条目，已跳过");
                continue;
            }
            JsonObject obj = e.getAsJsonObject();
            String type = obj.has("type") ? obj.get("type").getAsString() : null;
            if (type == null || type.isBlank()) {
                issues.add(id + "：" + key + " 里条目缺 type，已跳过");
                continue;
            }
            Map<String, Object> params = new HashMap<>();
            if (obj.has("params") && obj.get("params").isJsonObject()) {
                params = GSON.fromJson(obj.get("params"), Map.class);
            }
            if (isCondition) {
                out.add((T) new JudgeDefinition.Condition(type, params));
            } else {
                out.add((T) new JudgeDefinition.Effect(type, params));
            }
        }
        return out;
    }

    /**
     * 某档品质允许挂几条判定。
     *
     * <p>`skillChance` 在定稿里被重新定义成「该档允许的判定强度上限」，
     * 落到这里就是条数配额：史诗 3 / 传说 4 / 超传说 5。
     *
     * <p>超配**只警告不阻断**——内容团队可以临时越界，但 dump 里会点名。
     */
    public static int quota(String qualityId) {
        return switch (qualityId) {
            case "epic" -> 3;
            case "legendary", "mythic" -> qualityId.equals("mythic") ? 5 : 4;
            default -> 0;
        };
    }

    /** 给 dump 用的一行摘要。 */
    public static String describe(JudgeDefinition def) {
        StringBuilder sb = new StringBuilder();
        sb.append(def.id())
                .append("  [").append(def.trigger().key()).append(']')
                .append("  P").append(def.priority())
                .append("  cd=").append(def.cooldownTicks());
        if (!def.conditions().isEmpty()) {
            sb.append("  条件×").append(def.conditions().size());
        }
        sb.append("  效果×").append(def.effects().size());
        return sb.toString();
    }

    private JudgeRegistry(int unused) {
    }
}
