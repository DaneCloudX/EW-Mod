package com.ew.ew.enemy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ew.ew.enemy.EnemyProfile.CombatPose;
import com.ew.ew.enemy.EnemyProfile.EnemyKind;
import com.ew.ew.enemy.EnemyVitals.CastOutcome;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * S26.2 双端安全 / 数据表门禁：
 * <ul>
 *   <li>{@code com.ew.ew.enemy.*} 所有文件零客户端类引用，纯逻辑类零 Minecraft 依赖；</li>
 *   <li>{@code M7_ARCHER} 的 {@code manaMax == 0}：禁施法、禁透支、禁回蓝光丝；</li>
 *   <li>S26.2 八只 {@link EnemyKind} 全部 {@code implemented() == true} 且参数合法；</li>
 *   <li>两张新皮肤是合法 64×64 PNG；中英文名与新增姿态存在。</li>
 * </ul>
 */
class EnemyCodecServerSafetyTest {

    private static final Path ENEMY_SRC = Path.of("src/main/java/com/ew/ew/enemy");
    private static final Path ROOM_SRC = Path.of("src/main/java/com/ew/ew/trial/room");
    private static final Path TEXTURE_DIR = Path.of("src/main/resources/assets/ew/textures/entity");
    private static final Path LANG_DIR = Path.of("src/main/resources/assets/ew/lang");

    private static List<Path> enemySources() throws IOException {
        assertTrue(Files.isDirectory(ENEMY_SRC), "enemy source dir missing: " + ENEMY_SRC.toAbsolutePath());
        try (Stream<Path> files = Files.walk(ENEMY_SRC)) {
            return files.filter(p -> p.toString().endsWith(".java")).sorted().toList();
        }
    }

    // ------------------------------------------------------------ 双端安全

    @Test
    void enemyPackageHasZeroClientClassReferencesInEveryFile() throws IOException {
        List<Path> sources = enemySources();
        // S26.2 新增三只纯逻辑文件必须在扫描范围内（防止空目录假绿）。
        List<String> names = sources.stream().map(p -> p.getFileName().toString()).toList();
        assertTrue(names.containsAll(List.of("EnemyLock.java", "Perception.java", "EnemyLinks.java",
                "EnemyProfile.java", "EnemyVitals.java", "EnemyBrain.java", "TrialHumanoid.java",
                "EnemyGoals.java", "EnemyLinkService.java")), "scanned files: " + names);

        List<String> violations = new ArrayList<>();
        for (Path file : sources) {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                if (line.contains("net.minecraft.client") || line.contains("com.ew.ew.client")) {
                    violations.add(file + ":" + (i + 1) + " -> " + line.trim());
                }
            }
        }
        assertTrue(violations.isEmpty(),
                "com.ew.ew.enemy.* must not reference client classes:\n" + String.join("\n", violations));
    }

    @Test
    void pureLogicEnemyFilesHaveZeroMinecraftDependency() throws IOException {
        for (String name : List.of("EnemyProfile.java", "EnemyVitals.java", "EnemyBrain.java",
                "EnemyLock.java", "Perception.java", "EnemyLinks.java")) {
            Path file = ENEMY_SRC.resolve(name);
            assertTrue(Files.isRegularFile(file), "missing pure logic file " + name);
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                assertFalse(line.contains("net.minecraft."),
                        name + ":" + (i + 1) + " must stay Minecraft-free -> " + line.trim());
            }
        }
    }

    // ------------------------------------------------------------ S26.3 房间层双端安全

    @Test
    void roomPackageHasZeroClientClassReferencesInEveryFile() throws IOException {
        assertTrue(Files.isDirectory(ROOM_SRC), "room source dir missing: " + ROOM_SRC.toAbsolutePath());
        List<Path> sources;
        try (Stream<Path> files = Files.walk(ROOM_SRC)) {
            sources = files.filter(p -> p.toString().endsWith(".java")).sorted().toList();
        }
        // S26.3 新增的四个房间文件必须在扫描范围内（防止空目录 / 改名假绿）。
        List<String> names = sources.stream().map(p -> p.getFileName().toString()).toList();
        assertTrue(names.containsAll(List.of("RoomPlan.java", "RoomDevices.java", "RoomBuilder.java",
                "RoomRuntime.java")), "scanned files: " + names);

        List<String> violations = new ArrayList<>();
        for (Path file : sources) {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                if (line.contains("net.minecraft.client") || line.contains("com.ew.ew.client")) {
                    violations.add(file + ":" + (i + 1) + " -> " + line.trim());
                }
            }
        }
        assertTrue(violations.isEmpty(),
                "com.ew.ew.trial.room.* must not reference client classes:\n" + String.join("\n", violations));
    }

    @Test
    void roomDevicesStateMachineStaysOneHundredPercentPureJava() throws IOException {
        Path file = ROOM_SRC.resolve("RoomDevices.java");
        assertTrue(Files.isRegularFile(file), "missing pure logic RoomDevices.java");
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            assertFalse(line.contains("net.minecraft."),
                    "RoomDevices.java:" + (i + 1) + " must stay Minecraft-free -> " + line.trim());
            assertFalse(line.contains("TrialHumanoid"),
                    "RoomDevices.java:" + (i + 1) + " must not touch entities -> " + line.trim());
        }
    }

    // ------------------------------------------------------------ M7 世界观数值

    @Test
    void m7ArcherHasZeroManaAndCannotCastOverdraftOrReceiveMana() {
        EnemyProfile.Entry entry = EnemyProfile.of(EnemyKind.M7_ARCHER);
        assertEquals(0.0D, entry.manaMax(), 1.0E-9D, "M7 Relc automaton must have manaMax = 0");
        assertEquals(0.0D, entry.manaStart(), 1.0E-9D, "M7 must start with 0 mana");
        assertEquals(0.0D, entry.manaRegenPerTick(), 1.0E-9D, "M7 must not regenerate mana");
        assertTrue(entry.zeroMana());
        assertTrue(EnemyKind.M7_ARCHER.implemented());
        assertFalse(EnemyKind.M7_ARCHER.isCaster(), "M7 is a physical archer, not a caster kind");

        EnemyVitals vitals = EnemyVitals.forProfile(entry);
        assertEquals(0.0D, vitals.manaMax(), 1.0E-9D);
        assertEquals(0.0D, vitals.mana(), 1.0E-9D);
        assertEquals(100.0D, vitals.sanity(), 1.0E-9D);

        EnemyVitals.CastQuote normal = vitals.quote(entry.castManaCost(), entry.tierCap(), false);
        assertEquals(CastOutcome.NO_MANA_STAT, normal.outcome());
        assertFalse(normal.allowed());

        EnemyVitals.CastQuote overdraft = vitals.cast(115.0D, 0, true);
        assertEquals(CastOutcome.NO_MANA_STAT, overdraft.outcome(), "M7 cannot overdraft either");
        assertFalse(overdraft.allowed());
        assertFalse(vitals.cast(1.0D, 0, true).allowed());
        // a failed cast leaves every resource untouched
        assertEquals(0.0D, vitals.mana(), 1.0E-9D);
        assertEquals(100.0D, vitals.sanity(), 1.0E-9D);
        assertFalse(vitals.isMutated());

        // incoming mana from a MANA light-thread is a no-op on a zero-mana automaton
        vitals.addMana(EnemyLinks.MANA_PER_TICK);
        vitals.addMana(30.0D);
        assertEquals(0.0D, vitals.mana(), 1.0E-9D, "addMana never creates mana for M7");
        assertEquals(0.0D, vitals.manaRatio(), 1.0E-9D);
        assertTrue(Double.isInfinite(EnemyVitals.overdraftSanityCost(10.0D, 0.0D, 100.0D)));

        // M2 / M7 are the two Relc zero-mana kinds used by the light-thread guard
        assertEquals(0.0D, EnemyProfile.of(EnemyKind.M2_HEAVY).manaMax(), 1.0E-9D);
        assertEquals(0.0D, EnemyProfile.of(EnemyKind.M2_OPPORTUNIST).manaMax(), 1.0E-9D);
    }

    @Test
    void m5SupportAndM7ArcherMatchTheS262Numbers() {
        EnemyProfile.Entry support = EnemyProfile.of(EnemyKind.M5_SUPPORT);
        assertEquals(40.0D, support.maxHealth(), 1.0E-9D);
        assertEquals(0.22D, support.moveSpeed(), 1.0E-9D);
        assertEquals(100.0D, support.manaMax(), 1.0E-9D);
        assertTrue(EnemyKind.M5_SUPPORT.implemented());

        EnemyProfile.Entry archer = EnemyProfile.of(EnemyKind.M7_ARCHER);
        assertEquals(28.0D, archer.maxHealth(), 1.0E-9D);
        assertEquals(0.27D, archer.moveSpeed(), 1.0E-9D);
        assertEquals(22.0D, archer.castRange(), 1.0E-9D, "archer range is 22 blocks");
        assertEquals(10.0D, archer.attackDamage(), 1.0E-9D, "physical arrow damage is 10.0");
        assertEquals(0.0D, archer.spellDamage(), 1.0E-9D, "M7 fires arrows, not spell bolts");
        assertEquals(0, archer.tierCap(), "M7 has no spell tier");
        assertEquals(0.0D, archer.castManaCost(), 1.0E-9D);

        // all eight kinds in the S26.2 milestone are implemented, with legal profiles
        EnemyKind[] kinds = EnemyKind.values();
        assertEquals(8, kinds.length, "S26.2 has exactly eight trial enemy kinds");
        assertEquals(8, EnemyProfile.playableIds().size());
        for (EnemyKind kind : kinds) {
            assertTrue(kind.implemented(), kind + " must be implemented in S26.2");
            EnemyProfile.Entry entry = EnemyProfile.of(kind);
            assertNotNull(entry, "profile for " + kind);
            assertEquals(kind, entry.kind());
            assertTrue(entry.maxHealth() > 0.0D, kind + " maxHealth");
            assertTrue(entry.moveSpeed() > 0.0D && entry.moveSpeed() < 2.0D, kind + " moveSpeed");
            assertTrue(entry.attackDamage() >= 0.0D, kind + " attackDamage");
            assertTrue(entry.spellDamage() >= 0.0D, kind + " spellDamage");
            assertTrue(entry.manaMax() >= 0.0D, kind + " manaMax");
            assertTrue(entry.manaStart() >= 0.0D && entry.manaStart() <= entry.manaMax() + 1.0E-9D,
                    kind + " manaStart within [0, manaMax]");
            assertTrue(entry.sanityMax() >= 0.0D, kind + " sanityMax");
            assertTrue(entry.tierCap() >= 0, kind + " tierCap");
            assertTrue(entry.windupTicks() >= 1, kind + " windupTicks");
            assertTrue(entry.cooldownTicks() >= 0, kind + " cooldownTicks");
            assertTrue(entry.reach() >= 0.0D, kind + " reach");
            assertTrue(entry.triggerRange() >= 0.0D, kind + " triggerRange");
            assertTrue(entry.castManaCost() >= 0.0D, kind + " castManaCost");
            assertTrue(entry.castRange() >= 0.0D, kind + " castRange");
            assertTrue(entry.manaRegenPerTick() >= 0.0D, kind + " manaRegenPerTick");
            // a zero-mana profile can never be allowed to cast, no matter the tier or overdraft flag
            if (entry.zeroMana()) {
                EnemyVitals v = EnemyVitals.forProfile(entry);
                assertEquals(CastOutcome.NO_MANA_STAT, v.quote(0.0D, 0, true).outcome(),
                        kind + " zero-mana must reject even a free overdraft cast");
            }
        }
        List<String> ids = EnemyProfile.playableIds();
        assertTrue(ids.contains("m5_support"), "debug spawn list must include m5_support");
        assertTrue(ids.contains("m7_archer"), "debug spawn list must include m7_archer");
        assertEquals("m5_support", EnemyKind.M5_SUPPORT.id());
        assertEquals("m7_archer", EnemyKind.M7_ARCHER.id());
    }

    @Test
    void s262PosesExistAndRoundTripByName() {
        for (CombatPose pose : List.of(CombatPose.SUPPORT_CHANT, CombatPose.ARCHER_AIM)) {
            assertEquals(pose, CombatPose.byName(pose.name()));
        }
        assertFalse(CombatPose.SUPPORT_CHANT.isCast(), "support chant is not a spell cast pose");
        assertFalse(CombatPose.ARCHER_AIM.isCast(), "archer aim is not a spell cast pose");
        assertFalse(EnemyLock.DEFAULT_CONFIG.emptyStringVariant(),
                "S26.2 must leave the empty-string variant disabled (reserved only)");
    }

    // ------------------------------------------------------------ 资源：PNG 与本地化

    @Test
    void newSkinsAreValidSixtyFourBySixtyFourPngs() throws IOException {
        for (String name : List.of("trial_support.png", "trial_archer.png")) {
            Path png = TEXTURE_DIR.resolve(name);
            assertTrue(Files.isRegularFile(png), "missing skin " + png);
            byte[] bytes = Files.readAllBytes(png);
            assertTrue(bytes.length > 24, name + " too small");
            assertEquals((byte) 0x89, bytes[0], name + " PNG signature");
            assertEquals((byte) 'P', bytes[1]);
            assertEquals((byte) 'N', bytes[2]);
            assertEquals((byte) 'G', bytes[3]);
            int width = ((bytes[16] & 0xFF) << 24) | ((bytes[17] & 0xFF) << 16)
                    | ((bytes[18] & 0xFF) << 8) | (bytes[19] & 0xFF);
            int height = ((bytes[20] & 0xFF) << 24) | ((bytes[21] & 0xFF) << 16)
                    | ((bytes[22] & 0xFF) << 8) | (bytes[23] & 0xFF);
            assertEquals(64, width, name + " width must be 64");
            assertEquals(64, height, name + " height must be 64");
        }
    }

    @Test
    void localizationHasBothNewEntityNames() throws IOException {
        String zh = Files.readString(LANG_DIR.resolve("zh_cn.json"), StandardCharsets.UTF_8);
        String en = Files.readString(LANG_DIR.resolve("en_us.json"), StandardCharsets.UTF_8);
        for (String key : List.of("entity.ew.trial_humanoid.m5_support", "entity.ew.trial_humanoid.m7_archer")) {
            assertTrue(zh.contains("\"" + key + "\""), "zh_cn missing " + key);
            assertTrue(en.contains("\"" + key + "\""), "en_us missing " + key);
        }
        assertTrue(zh.contains("圣典辅策体"), "zh_cn M5 display name");
        assertTrue(zh.contains("Relc 观测长弓手"), "zh_cn M7 display name");
    }
}
