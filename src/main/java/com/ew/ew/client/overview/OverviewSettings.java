package com.ew.ew.client.overview;

import com.ew.ew.EWMod;
import com.ew.ew.overview.OverviewModel.PersonalMode;
import com.ew.ew.overview.OverviewModel.SortMode;
import com.ew.ew.overview.OverviewModel.TeamTabMode;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;

/**
 * 独立客户端总览配置：{@code config/ew-overview.properties}，schemaVersion=1。
 *
 * <p>只影响显示。{@link #decode(Properties)} / {@link #encode(Properties)} 不接触磁盘；
 * 缺失字段取默认值，单个非法值只回退该字段，未知字段尽量按原值保留。
 * 磁盘加载只在 {@link #ensureLoaded()} / {@link #reload()} 中发生，渲染帧只读缓存的
 * {@link #active()}，不会逐帧读文件。
 */
public final class OverviewSettings {

    public static final String FILE_NAME = "ew-overview.properties";
    public static final int SCHEMA_VERSION = 1;

    private static final String K_SCHEMA = "schemaVersion";
    private static final String K_ENABLED = "enabled";
    private static final String K_TEAM_MODE = "team.mode";
    private static final String K_TEAM_SORT = "team.sort";
    private static final String K_TEAM_AVATAR = "team.showAvatar";
    private static final String K_TEAM_PING = "team.showPing";
    private static final String K_TEAM_MANA = "team.showMana";
    private static final String K_TEAM_SANITY = "team.showSanity";
    private static final String K_TEAM_SPECTATORS = "team.showSpectators";
    private static final String K_TEAM_SUMMARY = "team.showSummary";
    private static final String K_TEAM_OPACITY = "team.opacity";
    private static final String K_TEAM_SCALE = "team.scale";
    private static final String K_TEAM_MAX_ROWS = "team.maxRows";
    private static final String K_TEAM_WHEEL_PAGE = "team.wheelPage";
    private static final String K_TEAM_TRIGGER = "team.trigger";
    private static final String K_PERSONAL_MODE = "personal.mode";
    private static final String K_PERSONAL_PAGE = "personal.defaultPage";
    private static final String K_PERSONAL_OPACITY = "personal.opacity";
    private static final String K_PERSONAL_SCALE = "personal.scale";
    private static final String K_ACCESSIBILITY_ICONS = "accessibility.statusIcons";

    private static final Set<String> KNOWN_KEYS = Set.of(
            K_SCHEMA, K_ENABLED, K_TEAM_MODE, K_TEAM_SORT, K_TEAM_AVATAR, K_TEAM_PING,
            K_TEAM_MANA, K_TEAM_SANITY, K_TEAM_SPECTATORS, K_TEAM_SUMMARY, K_TEAM_OPACITY,
            K_TEAM_SCALE, K_TEAM_MAX_ROWS, K_TEAM_WHEEL_PAGE, K_TEAM_TRIGGER,
            K_PERSONAL_MODE, K_PERSONAL_PAGE,
            K_PERSONAL_OPACITY, K_PERSONAL_SCALE, K_ACCESSIBILITY_ICONS);

    public final int schemaVersion;
    public final boolean enabled;
    public final TeamTabMode teamMode;
    public final SortMode teamSort;
    public final boolean teamShowAvatar;
    public final boolean teamShowPing;
    public final boolean teamShowMana;
    public final boolean teamShowSanity;
    public final boolean teamShowSpectators;
    public final boolean teamShowSummary;
    public final int teamOpacity;
    public final int teamScale;
    public final int teamMaxRows;
    public final boolean teamWheelPage;
    public final PersonalMode teamTrigger;
    public final PersonalMode personalMode;
    public final int personalDefaultPage;
    public final int personalOpacity;
    public final int personalScale;
    public final boolean accessibilityStatusIcons;

    /** 解码时见到的未知字符串字段；编码时优先保留目标 Properties 中已有的值。 */
    private final Map<String, String> extras;

    private OverviewSettings(
            int schemaVersion,
            boolean enabled,
            TeamTabMode teamMode,
            SortMode teamSort,
            boolean teamShowAvatar,
            boolean teamShowPing,
            boolean teamShowMana,
            boolean teamShowSanity,
            boolean teamShowSpectators,
            boolean teamShowSummary,
            int teamOpacity,
            int teamScale,
            int teamMaxRows,
            boolean teamWheelPage,
            PersonalMode teamTrigger,
            PersonalMode personalMode,
            int personalDefaultPage,
            int personalOpacity,
            int personalScale,
            boolean accessibilityStatusIcons,
            Map<String, String> extras) {
        this.schemaVersion = schemaVersion;
        this.enabled = enabled;
        this.teamMode = teamMode;
        this.teamSort = teamSort;
        this.teamShowAvatar = teamShowAvatar;
        this.teamShowPing = teamShowPing;
        this.teamShowMana = teamShowMana;
        this.teamShowSanity = teamShowSanity;
        this.teamShowSpectators = teamShowSpectators;
        this.teamShowSummary = teamShowSummary;
        this.teamOpacity = teamOpacity;
        this.teamScale = teamScale;
        this.teamMaxRows = teamMaxRows;
        this.teamWheelPage = teamWheelPage;
        this.teamTrigger = teamTrigger;
        this.personalMode = personalMode;
        this.personalDefaultPage = personalDefaultPage;
        this.personalOpacity = personalOpacity;
        this.personalScale = personalScale;
        this.accessibilityStatusIcons = accessibilityStatusIcons;
        Map<String, String> copy = new LinkedHashMap<>();
        if (extras != null) {
            copy.putAll(extras);
        }
        this.extras = Collections.unmodifiableMap(copy);
    }

    public static OverviewSettings defaults() {
        return new OverviewSettings(
                SCHEMA_VERSION,
                true,
                TeamTabMode.AUTO,
                SortMode.STABLE,
                true,
                true,
                true,
                true,
                true,
                true,
                85,
                100,
                8,
                true,
                PersonalMode.HOLD,
                PersonalMode.HOLD,
                0,
                90,
                100,
                true,
                Map.of());
    }

    /** 缺失 / 非法字段单字段回退；未知字段收进 extras 供再次编码保留。 */
    public static OverviewSettings decode(Properties source) {
        if (source == null) {
            return defaults();
        }
        Map<String, String> extras = new LinkedHashMap<>();
        for (String key : source.stringPropertyNames()) {
            if (!KNOWN_KEYS.contains(key)) {
                extras.put(key, source.getProperty(key));
            }
        }
        return new OverviewSettings(
                SCHEMA_VERSION,
                bool(source, K_ENABLED, true),
                enumValue(source, K_TEAM_MODE, TeamTabMode.AUTO, TeamTabMode.class),
                enumValue(source, K_TEAM_SORT, SortMode.STABLE, SortMode.class),
                bool(source, K_TEAM_AVATAR, true),
                bool(source, K_TEAM_PING, true),
                bool(source, K_TEAM_MANA, true),
                bool(source, K_TEAM_SANITY, true),
                bool(source, K_TEAM_SPECTATORS, true),
                bool(source, K_TEAM_SUMMARY, true),
                intValue(source, K_TEAM_OPACITY, 85, 0, 100),
                intValue(source, K_TEAM_SCALE, 100, 50, 200),
                intValue(source, K_TEAM_MAX_ROWS, 8, 1, 32),
                bool(source, K_TEAM_WHEEL_PAGE, true),
                enumValue(source, K_TEAM_TRIGGER, PersonalMode.HOLD, PersonalMode.class),
                enumValue(source, K_PERSONAL_MODE, PersonalMode.HOLD, PersonalMode.class),
                intValue(source, K_PERSONAL_PAGE, 0, 0, 1),
                intValue(source, K_PERSONAL_OPACITY, 90, 0, 100),
                intValue(source, K_PERSONAL_SCALE, 100, 50, 200),
                bool(source, K_ACCESSIBILITY_ICONS, true),
                extras);
    }

    /** 将全部已知字段与 extras 写入目标 Properties；目标里新出现的未知字段也会保留。 */
    public Properties encode(Properties target) {
        Objects.requireNonNull(target, "target");
        target.setProperty(K_SCHEMA, Integer.toString(SCHEMA_VERSION));
        target.setProperty(K_ENABLED, Boolean.toString(enabled));
        target.setProperty(K_TEAM_MODE, teamMode.name());
        target.setProperty(K_TEAM_SORT, teamSort.name());
        target.setProperty(K_TEAM_AVATAR, Boolean.toString(teamShowAvatar));
        target.setProperty(K_TEAM_PING, Boolean.toString(teamShowPing));
        target.setProperty(K_TEAM_MANA, Boolean.toString(teamShowMana));
        target.setProperty(K_TEAM_SANITY, Boolean.toString(teamShowSanity));
        target.setProperty(K_TEAM_SPECTATORS, Boolean.toString(teamShowSpectators));
        target.setProperty(K_TEAM_SUMMARY, Boolean.toString(teamShowSummary));
        target.setProperty(K_TEAM_OPACITY, Integer.toString(teamOpacity));
        target.setProperty(K_TEAM_SCALE, Integer.toString(teamScale));
        target.setProperty(K_TEAM_MAX_ROWS, Integer.toString(teamMaxRows));
        target.setProperty(K_TEAM_WHEEL_PAGE, Boolean.toString(teamWheelPage));
        target.setProperty(K_TEAM_TRIGGER, teamTrigger.name());
        target.setProperty(K_PERSONAL_MODE, personalMode.name());
        target.setProperty(K_PERSONAL_PAGE, Integer.toString(personalDefaultPage));
        target.setProperty(K_PERSONAL_OPACITY, Integer.toString(personalOpacity));
        target.setProperty(K_PERSONAL_SCALE, Integer.toString(personalScale));
        target.setProperty(K_ACCESSIBILITY_ICONS, Boolean.toString(accessibilityStatusIcons));
        for (Map.Entry<String, String> extra : extras.entrySet()) {
            target.putIfAbsent(extra.getKey(), extra.getValue());
        }
        return target;
    }

    public Properties encode() {
        return encode(new Properties());
    }

    /**
     * 设置页的草稿分组重置：只改 team.* 字段，绝不影响 personal.*、总开关、无障碍项、
     * 未知字段或 S24 的 HudLayout 草稿。
     */
    public static Properties resetTeamDraft(Properties draft) {
        return resetDraftGroup(draft, "team.");
    }

    /** 草稿分组重置：只改 personal.* 字段，绝不影响 team.* 或全局项。 */
    public static Properties resetPersonalDraft(Properties draft) {
        return resetDraftGroup(draft, "personal.");
    }

    private static Properties resetDraftGroup(Properties draft, String prefix) {
        Objects.requireNonNull(draft, "draft");
        Properties defaults = defaults().encode();
        for (String key : defaults.stringPropertyNames()) {
            if (key.startsWith(prefix)) {
                draft.setProperty(key, defaults.getProperty(key));
            }
        }
        return draft;
    }

    public static Path defaultFile() {
        return Path.of("config", FILE_NAME);
    }

    /**
     * 原子保存：先写同目录临时文件，再以 ATOMIC_MOVE 替换；文件系统不支持时安全回退到
     * 普通 REPLACE_EXISTING 移动。临时文件在失败路径一定清理，旧配置不会先被截断。
     */
    public static void save(Path file, OverviewSettings settings) throws IOException {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(settings, "settings");
        Path absolute = file.toAbsolutePath();
        Path parent = absolute.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path temp = absolute.resolveSibling(absolute.getFileName().toString() + ".tmp");
        boolean moved = false;
        try {
            Properties p = settings.encode();
            try (OutputStream out = Files.newOutputStream(temp)) {
                p.store(out, "EW overview display settings (schemaVersion=1)");
            }
            Exception atomicFailure = null;
            try {
                Files.move(temp, absolute, StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
                moved = true;
            } catch (IOException | UnsupportedOperationException notAtomic) {
                atomicFailure = notAtomic;
            }
            if (!moved) {
                try {
                    Files.move(temp, absolute, StandardCopyOption.REPLACE_EXISTING);
                    moved = true;
                } catch (IOException fallbackFailure) {
                    if (atomicFailure != null) {
                        fallbackFailure.addSuppressed(atomicFailure);
                    }
                    throw fallbackFailure;
                }
            }
        } finally {
            if (!moved) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // 清理临时文件失败不能掩盖真正的保存错误。
                }
            }
        }
    }

    public static void saveActive(OverviewSettings settings) throws IOException {
        save(defaultFile(), settings);
        active = settings;
        loaded = true;
    }

    /** 只读磁盘；解析失败或 IO 失败返回默认值，由调用方日志记录。 */
    public static OverviewSettings load(Path file) {
        Objects.requireNonNull(file, "file");
        if (!Files.exists(file)) {
            return defaults();
        }
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(file)) {
            p.load(in);
            return decode(p);
        } catch (IOException | IllegalArgumentException broken) {
            EWMod.LOGGER.warn("[EW] 读不了总览配置 {}，使用默认值: {}", file, broken.toString());
            return defaults();
        }
    }

    private static volatile OverviewSettings active = defaults();
    private static volatile boolean loaded;

    /** 渲染帧可安全调用：永远只返回内存中的缓存值，不读磁盘。 */
    public static OverviewSettings active() {
        return active;
    }

    /** 由客户端 tick / 初始化阶段调用一次；以后渲染只读 active()。 */
    public static void ensureLoaded() {
        if (loaded) {
            return;
        }
        synchronized (OverviewSettings.class) {
            if (!loaded) {
                active = load(defaultFile());
                loaded = true;
            }
        }
    }

    /** 调试或外部编辑后显式重载；同样不放在渲染帧路径上。 */
    public static OverviewSettings reload() {
        synchronized (OverviewSettings.class) {
            active = load(defaultFile());
            loaded = true;
            return active;
        }
    }

    private static boolean bool(Properties p, String key, boolean fallback) {
        String raw = p.getProperty(key);
        if (raw == null) {
            return fallback;
        }
        String value = raw.trim().toLowerCase(Locale.ROOT);
        if ("true".equals(value)) {
            return true;
        }
        if ("false".equals(value)) {
            return false;
        }
        return fallback;
    }

    private static int intValue(Properties p, String key, int fallback, int min, int max) {
        String raw = p.getProperty(key);
        if (raw == null) {
            return fallback;
        }
        try {
            int value = Integer.parseInt(raw.trim());
            return value >= min && value <= max ? value : fallback;
        } catch (NumberFormatException invalid) {
            return fallback;
        }
    }

    private static <E extends Enum<E>> E enumValue(
            Properties p, String key, E fallback, Class<E> type) {
        String raw = p.getProperty(key);
        if (raw == null) {
            return fallback;
        }
        try {
            return Enum.valueOf(type, raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            return fallback;
        }
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof OverviewSettings that)) {
            return false;
        }
        return schemaVersion == that.schemaVersion
                && enabled == that.enabled
                && teamMode == that.teamMode
                && teamSort == that.teamSort
                && teamShowAvatar == that.teamShowAvatar
                && teamShowPing == that.teamShowPing
                && teamShowMana == that.teamShowMana
                && teamShowSanity == that.teamShowSanity
                && teamShowSpectators == that.teamShowSpectators
                && teamShowSummary == that.teamShowSummary
                && teamOpacity == that.teamOpacity
                && teamScale == that.teamScale
                && teamMaxRows == that.teamMaxRows
                && teamWheelPage == that.teamWheelPage
                && teamTrigger == that.teamTrigger
                && personalMode == that.personalMode
                && personalDefaultPage == that.personalDefaultPage
                && personalOpacity == that.personalOpacity
                && personalScale == that.personalScale
                && accessibilityStatusIcons == that.accessibilityStatusIcons
                && extras.equals(that.extras);
    }

    @Override
    public int hashCode() {
        return Objects.hash(schemaVersion, enabled, teamMode, teamSort, teamShowAvatar,
                teamShowPing, teamShowMana, teamShowSanity, teamShowSpectators, teamShowSummary,
                teamOpacity, teamScale, teamMaxRows, teamWheelPage, teamTrigger,
                personalMode, personalDefaultPage,
                personalOpacity, personalScale, accessibilityStatusIcons, extras);
    }
}
