package com.ew.ew.config;

import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.Map;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.core.io.WritingMode;
import com.electronwill.nightconfig.toml.TomlParser;
import com.electronwill.nightconfig.toml.TomlWriter;

import net.neoforged.fml.loading.FMLPaths;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 配置文件的兼容层：在 NeoForge 读取配置**之前**先处理原始文件。
 *
 * <p>做三件事：
 * <ol>
 *   <li><b>版本迁移</b>——文件里带 {@code configVersion}；版本低于当前值时执行改名映射，
 *       然后写回新版本号。老玩家调过的数值不会丢。</li>
 *   <li><b>坏文件自愈</b>——TOML 语法坏掉时，把原文件改名成 {@code *.broken-<时间戳>}，
 *       然后让 NeoForge 重新生成一份默认配置；不会崩服。</li>
 *   <li><b>缺失不报错</b>——文件不存在时什么也不做，交给 NeoForge 创建。</li>
 * </ol>
 *
 * <p>新增/删除配置项不需要写迁移：NeoForge 会自动补默认值、忽略未知键。
 * 只有**改键名或挪位置**才需要在 {@link #RENAMES} 里加一行。
 */
public final class ConfigMigrator {

    private static final Logger LOGGER = LoggerFactory.getLogger("EW/Config");

    /** 当前配置结构版本。每次做“改键”就 +1。 */
    public static final int CURRENT_VERSION = 1;

    private static final String VERSION_KEY = "configVersion";

    /**
     * 旧路径 → 新路径。版本号低于 {@link #CURRENT_VERSION} 时逐条应用。
     *
     * <p>加一条的写法：
     * <pre>{@code
     * entry("monster.freeze", "monster.freezeTicks"),
     * }</pre>
     */
    private static final Map<String, String> RENAMES = Map.ofEntries(
            // 目前没有改过键名，留空。v0 → v1 只是一次“打版本号”。
    );

    public static void run() {
        migrate("ew-server.toml");
        migrate("ew-client.toml");
        migrate("ew-text.toml");
    }

    private static void migrate(String fileName) {
        Path file;
        try {
            file = FMLPaths.CONFIGDIR.get().resolve(fileName);
        } catch (Throwable t) {
            LOGGER.warn("[EW] 无法定位配置目录，跳过 {} 的迁移", fileName, t);
            return;
        }
        if (!Files.isRegularFile(file)) {
            return; // 首次运行：交给 NeoForge 生成默认文件
        }

        CommentedConfig config;
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            config = new TomlParser().parse(reader);
        } catch (Throwable broken) {
            quarantine(file, broken);
            return;
        }
        if (config == null) {
            quarantine(file, new IllegalStateException("解析结果为空"));
            return;
        }

        int version = readVersion(config);
        if (version >= CURRENT_VERSION) {
            return;
        }

        int renamed = 0;
        for (Map.Entry<String, String> entry : RENAMES.entrySet()) {
            Object value = config.get(entry.getKey());
            if (value == null) {
                continue;
            }
            if (config.get(entry.getValue()) == null) {
                config.set(entry.getValue(), value);
            }
            config.remove(entry.getKey());
            renamed++;
            LOGGER.info("[EW] 配置迁移 {}：{} → {}", fileName, entry.getKey(), entry.getValue());
        }

        config.set(VERSION_KEY, CURRENT_VERSION);
        if (write(file, config)) {
            LOGGER.info("[EW] 配置迁移 {}：v{} → v{}（改名 {} 项）",
                    fileName, version, CURRENT_VERSION, renamed);
        }
    }

    private static int readVersion(CommentedConfig config) {
        Object raw = config.get(VERSION_KEY);
        return raw instanceof Number number ? number.intValue() : 0;
    }

    /** 把坏文件挪走，让 NeoForge 重新生成默认值。 */
    private static void quarantine(Path file, Throwable cause) {
        Path backup = file.resolveSibling(file.getFileName() + ".broken-" + Instant.now().getEpochSecond());
        try {
            Files.move(file, backup, StandardCopyOption.REPLACE_EXISTING);
            LOGGER.error("[EW] 配置文件 {} 无法解析，已备份为 {}，将重新生成默认值。原因：{}",
                    file.getFileName(), backup.getFileName(), cause.toString());
        } catch (Exception e) {
            LOGGER.error("[EW] 配置文件 {} 无法解析，且备份失败；尝试直接删除以便重建。", file.getFileName(), e);
            try {
                Files.deleteIfExists(file);
            } catch (Exception ignored) {
                LOGGER.error("[EW] 删除失败，本次将使用内存中的默认值运行。", ignored);
            }
        }
    }

    private static boolean write(Path file, CommentedConfig config) {
        try {
            new TomlWriter().write(config, file, WritingMode.REPLACE_ATOMIC);
            return true;
        } catch (Exception e) {
            LOGGER.error("[EW] 写回配置 {} 失败，本次将使用内存中的默认值运行。", file.getFileName(), e);
            return false;
        }
    }

    private ConfigMigrator() {
    }
}
