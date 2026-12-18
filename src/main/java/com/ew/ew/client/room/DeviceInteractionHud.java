package com.ew.ew.client.room;

import com.ew.ew.client.HudKit;
import com.ew.ew.config.EWClientConfig;
import com.ew.ew.enemy.BossBrain;
import com.ew.ew.enemy.EnemyProfile.EnemyKind;
import com.ew.ew.enemy.TrialHumanoid;
import com.ew.ew.trial.RunEventState;
import com.ew.ew.trial.room.RoomDevices;
import com.ew.ew.trial.room.RoomDevices.DeviceState;
import com.ew.ew.trial.room.RoomDevices.DeviceType;
import com.ew.ew.trial.room.RoomDevices.DeviceView;
import com.ew.ew.trial.room.RoomPlan;
import com.ew.ew.trial.room.RoomRuntime;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.gui.GuiLayer;

import java.util.List;

/**
 * S26.3 房间装置极简交互 HUD（严格归属「准星下方」区域，绝不遮挡顶部目标栏与准星外圈 M7 锁定弧）：
 * <ul>
 *   <li>R1 观测装置：读条时在准星下方画图标 + 42px 20-tick 横向进度条，关闭瞬间短暂亮对勾后消失；</li>
 *   <li>R2 供能阵列：仅在玩家靠近并瞄准阵列时显示极简四态图标栏 {@code [○ 保持] [Ⅱ 切断] [⇄ 转移] [× 破坏]}，
 *       默认不常驻，无大段文字；</li>
 *   <li>M12 终端：真假终端使用完全相同的中性图标，绝不通过 HUD 文字剧透拟态身份。</li>
 * </ul>
 */
public final class DeviceInteractionHud implements GuiLayer {

    public static final Identifier ID = Identifier.fromNamespaceAndPath("ew", "room_device_hud");
    public static final DeviceInteractionHud INSTANCE = new DeviceInteractionHud();

    private static final double INTERACT_LOOK_RANGE = 5.5D;

    private static long lastCheckmarkMillis;
    private static int lastDisabledCount;
    private static int lastRecords = -1;
    private static long recordFlashUntil;

    private DeviceInteractionHud() {
    }

    public static void clear() {
        lastRecords = -1;
        recordFlashUntil = 0;
        lastCheckmarkMillis = 0L;
        lastDisabledCount = 0;
    }

    @Override
    public void render(GuiGraphicsExtractor g, DeltaTracker deltaTracker) {
        if (!EWClientConfig.HUD_ENABLED.get() || !ClientRoomStore.active()) {
            clear();
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.options.hideGui || mc.screen != null) {
            return;
        }

        List<DeviceView> devices = ClientRoomStore.devices();
        if (devices.isEmpty()) {
            clear();
            return;
        }

        int cx = g.guiWidth() / 2;
        int cy = g.guiHeight() / 2;
        float partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);
        Font font = mc.font;

        // 1) 追踪 R1 观测装置 / R3 记录 / R5 祷告祭坛的进度与完成瞬间
        int records = 0;
        int totalRecords = 0;
        int altarsDisrupted = 0;
        int totalAltars = 0;
        int brokenStructures = 0;
        int totalBreakables = 0;
        int cachesTaken = 0;
        int totalCaches = 0;
        int switchesOpened = 0;
        int totalSwitches = 0;
        int lockedTerminals = 0;
        int totalBossTerminals = 0;
        int intactPillars = 0;
        int totalPillars = 0;
        int activeManaNodes = 0;
        int totalManaNodes = 0;
        DeviceView latestPing = null;
        int disabledNow = 0;
        DeviceView channeling = null;
        RunEventState.EventKind activeEvent = null;
        for (DeviceView d : devices) {
            if (d.type() == DeviceType.R3_RECORD_TERMINAL) {
                totalRecords++;
                if (d.state() == DeviceState.RECORD_COLLECTED) records++;
            } else if (d.type() == DeviceType.R5_PRAYER_ALTAR) {
                totalAltars++;
                if (d.state() == DeviceState.DISABLED) {
                    altarsDisrupted++;
                    disabledNow++;
                } else if (d.state() == DeviceState.CHANNELING && d.targetEntityId() == player.getId()) {
                    channeling = d;
                }
            } else if (d.type() == DeviceType.R1_OBSERVATION) {
                if (d.state() == DeviceState.DISABLED) {
                    disabledNow++;
                } else if (d.state() == DeviceState.CHANNELING && d.targetEntityId() == player.getId()) {
                    channeling = d;
                }
            } else if (d.type() == DeviceType.EVENT_OPTION && activeEvent == null) {
                activeEvent = RunEventState.EventKind.byOrdinal(RoomDevices.decodeEventOrdinal(d.visualFlags()));
            } else if (d.type() == DeviceType.R4_BREAKABLE) {
                totalBreakables++;
                if (d.state() == DeviceState.STRUCTURE_BROKEN) brokenStructures++;
            } else if (d.type() == DeviceType.R4_TEMP_CACHE) {
                totalCaches++;
                if (d.state() == DeviceState.CACHE_COLLECTED) cachesTaken++;
            } else if (d.type() == DeviceType.R6_HIDDEN_SWITCH) {
                totalSwitches++;
                if (d.state() == DeviceState.SWITCH_TRIGGERED) switchesOpened++;
            } else if (d.type() == DeviceType.SCOUT_PING && d.state() == DeviceState.PING_ACTIVE) {
                latestPing = d;
            } else if (d.type() == DeviceType.B1_MODULE_TERMINAL) {
                totalBossTerminals++;
                if (d.state() == DeviceState.LOCK_ACTIVE) lockedTerminals++;
            } else if (d.type() == DeviceType.B1_COVER_PILLAR) {
                totalPillars++;
                if (d.state() == DeviceState.STRUCTURE_INTACT) intactPillars++;
            } else if (d.type() == DeviceType.B2_MANA_NODE) {
                totalManaNodes++;
                if (d.state() == DeviceState.NODE_DISRUPTED) {
                    disabledNow++;
                } else {
                    activeManaNodes++;
                    if (d.state() == DeviceState.CHANNELING && d.targetEntityId() == player.getId()) {
                        channeling = d;
                    }
                }
            }
        }
        int counterDone = totalAltars > 0 ? altarsDisrupted : records;
        int counterTotal = totalAltars > 0 ? totalAltars : totalRecords;
        if (counterTotal > 0) {
            long now = System.currentTimeMillis();
            if (lastRecords >= 0 && counterDone > lastRecords) recordFlashUntil = now + 650;
            boolean flash = now < recordFlashUntil;
            String prefix = totalAltars > 0 ? (flash ? "✓ 祷告中断 " : "◇ 祷告中断 ") : (flash ? "✓ " : "◇ ");
            String count = prefix + counterDone + "/" + counterTotal;
            g.text(font, count, g.guiWidth() - font.width(count) - 9, 9,
                    flash ? 0xFFFFFFFF : 0xDDB6E7ED, true);
            lastRecords = counterDone;
        } else if (totalBreakables > 0 || totalCaches > 0) {
            String summary = "◇ 破拆 " + brokenStructures + "/" + totalBreakables
                    + " · 资源 " + cachesTaken + "/" + totalCaches;
            g.text(font, summary, g.guiWidth() - font.width(summary) - 9, 9, 0xE6FFE082, true);
            lastRecords = -1;
            recordFlashUntil = 0;
        } else if (totalSwitches > 0) {
            String summary = "◇ 认知机关 " + switchesOpened + "/" + totalSwitches;
            g.text(font, summary, g.guiWidth() - font.width(summary) - 9, 9, 0xE6C696FF, true);
            lastRecords = -1;
            recordFlashUntil = 0;
        } else if (totalBossTerminals > 0) {
            String summary = "◇ 模块封锁 " + lockedTerminals + "/2 · 掩体柱 " + intactPillars + "/" + totalPillars;
            g.text(font, summary, g.guiWidth() - font.width(summary) - 9, 9, 0xE6FFD97D, true);
            lastRecords = -1;
            recordFlashUntil = 0;
        } else if (totalManaNodes > 0) {
            String summary = "◇ 供能节点 " + activeManaNodes + "/" + totalManaNodes;
            g.text(font, summary, g.guiWidth() - font.width(summary) - 9, 9,
                    activeManaNodes > 0 ? 0xE6AEEBFF : 0xE6FFBC6B, true);
            lastRecords = -1;
            recordFlashUntil = 0;
        } else {
            lastRecords = -1;
            recordFlashUntil = 0;
        }
        if (latestPing != null) {
            renderScoutPingCallout(g, font, latestPing);
        }
        if (ClientRoomStore.roomKind() == RoomPlan.RoomKind.EVENT_CHAMBER && activeEvent != null) {
            renderEventHeader(g, font, cx, activeEvent);
        }
        if (disabledNow > lastDisabledCount) {
            lastCheckmarkMillis = System.currentTimeMillis();
        }
        lastDisabledCount = disabledNow;

        // 优先级 1：主动读条进度（准星下方 22px）
        if (channeling != null) {
            renderChannelBar(g, font, cx, cy + 22, channeling);
            return;
        }
        long sinceCheck = System.currentTimeMillis() - lastCheckmarkMillis;
        if (lastCheckmarkMillis > 0L && sinceCheck >= 0L && sinceCheck < 650L) {
            float alpha = 1.0F - (sinceCheck / 650.0F);
            int a = Mth.clamp(Math.round(alpha * 255.0F), 20, 255);
            String mark = "✓";
            g.text(font, mark, cx - font.width(mark) / 2, cy + 22, (a << 24) | 0x73ECF3, true);
            return;
        }

        // 优先级 2：瞄准并靠近某台可交互装置时的极简提示
        DeviceView aimed = aimedDevice(player, partialTick);
        if (aimed == null) {
            return;
        }
        switch (aimed.type()) {
            case R1_OBSERVATION -> {
                if (aimed.state() == DeviceState.ACTIVE) {
                    String icon = "◇";
                    g.text(font, icon, cx - font.width(icon) / 2, cy + 22, 0xE6FFC24B, true);
                }
            }
            case R2_POWER_ARRAY -> renderPowerModeStrip(g, font, cx, cy + 22, aimed);
            case M12_TERMINAL -> {
                if (aimed.state() == DeviceState.TERMINAL_IDLE
                        || aimed.state() == DeviceState.TERMINAL_ARMED) {
                    // 真假终端使用完全相同的中性图标，绝不剧透。
                    String icon = aimed.state() == DeviceState.TERMINAL_ARMED ? "◈" : "◇";
                    int col = aimed.state() == DeviceState.TERMINAL_ARMED ? 0xE6FFC24B : 0xE65CEBF5;
                    g.text(font, icon, cx - font.width(icon) / 2, cy + 22, col, true);
                }
            }
            case R3_RECORD_TERMINAL -> {
                if (aimed.state() == DeviceState.RECORD_UNREAD) {
                    g.text(font, "◇", cx - font.width("◇") / 2, cy + 22, 0xE6B5F8FF, true);
                }
            }
            case R5_PRAYER_ALTAR -> {
                if (aimed.state() == DeviceState.ACTIVE) {
                    String tip = "◇ 右键中断祷告";
                    g.text(font, tip, cx - font.width(tip) / 2, cy + 22, 0xF0D8EEFF, true);
                } else if (aimed.state() == DeviceState.DISABLED) {
                    String tip = "✓ 祷告已中断";
                    g.text(font, tip, cx - font.width(tip) / 2, cy + 22, 0xAA89A4B8, true);
                }
            }
            case R5_INNER_BASIN -> {
                if (aimed.state() == DeviceState.BASIN_READY) {
                    String tip = "◇ 清心补给 (+25 精神 / +12% 理智)";
                    g.text(font, tip, cx - font.width(tip) / 2, cy + 22, 0xF07CF2E8, true);
                } else {
                    String tip = "已枯竭";
                    g.text(font, tip, cx - font.width(tip) / 2, cy + 22, 0xAA8896A6, true);
                }
            }
            case EVENT_OPTION -> renderEventOptionPrompt(g, font, cx, cy + 22, aimed);
            case R4_BREAKABLE -> {
                if (aimed.state() == DeviceState.STRUCTURE_INTACT) {
                    String tip = "◇ 脆弱结构 · 诱导崩解者砸穿";
                    g.text(font, tip, cx - font.width(tip) / 2, cy + 22, 0xF0FFC857, true);
                }
            }
            case R4_TEMP_CACHE -> {
                String tip = switch (aimed.state()) {
                    case CACHE_AVAILABLE -> "◇ [右键] 抢占临时资源 (+20 精神 / +4 生命 / +1 流派)";
                    case CACHE_SEALED -> "× 封存中 · 砸开脆弱隔墙解锁";
                    case CACHE_CONSUMED_BY_MOB -> "× 已被拾取者吞噬 · 击杀夺双倍奖励";
                    default -> "✓ 已拾取";
                };
                int col = switch (aimed.state()) {
                    case CACHE_AVAILABLE -> 0xF0FFE082;
                    case CACHE_CONSUMED_BY_MOB -> 0xE6FFAE52;
                    default -> 0xAA8896A6;
                };
                g.text(font, tip, cx - font.width(tip) / 2, cy + 22, col, true);
            }
            case R6_HIDDEN_SWITCH -> {
                String tip = aimed.state() == DeviceState.SWITCH_CONCEALED
                        ? "◇ [右键] 激活认知机关（开捷径 + 清零解析层）"
                        : "✓ 认知机关已激活";
                int col = aimed.state() == DeviceState.SWITCH_CONCEALED ? 0xF0C696FF : 0xAA73ECF3;
                g.text(font, tip, cx - font.width(tip) / 2, cy + 22, col, true);
            }
            case SCOUT_PING -> {
                // 标点纯展示，不拦截准星交互。
            }
            case B1_MODULE_TERMINAL -> {
                String modName = switch (aimed.visualFlags() & 3) {
                    case 1 -> "速袭";
                    case 2 -> "长弓";
                    default -> "重刃";
                };
                if (aimed.state() == DeviceState.LOCK_AVAILABLE) {
                    String tip = "◇ [右键] 封锁" + modName + "模块 (12s · 重置解析层)";
                    g.text(font, tip, cx - font.width(tip) / 2, cy + 22, 0xF0FFD97D, true);
                } else {
                    int secs = Math.max(1, (aimed.interactionTicks() + 19) / 20);
                    String tip = "✓ " + modName + "模块已封锁 · 剩余 " + secs + "s";
                    g.text(font, tip, cx - font.width(tip) / 2, cy + 22, 0xE6FFE699, true);
                }
            }
            case B1_COVER_PILLAR -> {
                if (aimed.state() == DeviceState.STRUCTURE_INTACT) {
                    String tip = "◇ 战术掩体柱 · 可挡长弓锁定（P3 可被重劈破拆）";
                    g.text(font, tip, cx - font.width(tip) / 2, cy + 22, 0xD8D4DCE6, true);
                }
            }
            case B2_MANA_NODE -> {
                if (aimed.state() == DeviceState.NODE_DISRUPTED) {
                    String tip = "✓ 供能节点已永久断供";
                    g.text(font, tip, cx - font.width(tip) / 2, cy + 22, 0xAA8896A6, true);
                } else if (isPrayerBossInPhase1(mc.level)) {
                    String tip = "◇ P1 节点护盾中 · 压低至 70% 血量后可断供";
                    g.text(font, tip, cx - font.width(tip) / 2, cy + 22, 0xE6C8E2F2, true);
                } else {
                    String tip = "◇ [右键] 引导断供精神力节点 (1.0s)";
                    g.text(font, tip, cx - font.width(tip) / 2, cy + 22, 0xF073ECF3, true);
                }
            }
        }
    }

    private static boolean isPrayerBossInPhase1(ClientLevel level) {
        if (level == null) {
            return false;
        }
        for (Entity entity : level.entitiesForRendering()) {
            if (entity instanceof TrialHumanoid th && th.isAlive()
                    && th.getKind() == EnemyKind.B2_PRAYER) {
                return th.getBossPhase() == BossBrain.Phase.PHASE_1;
            }
        }
        return false;
    }

    private static void renderScoutPingCallout(GuiGraphicsExtractor g, Font font, DeviceView ping) {
        RoomDevices.PingKind[] pingValues = RoomDevices.PingKind.values();
        int idx = ping.visualFlags() & 3;
        RoomDevices.PingKind kind = (idx >= 0 && idx < pingValues.length)
                ? pingValues[idx] : RoomDevices.PingKind.SUSPICIOUS_TARGET;
        String key = switch (kind) {
            case IMMINENT_MUTATION -> "ew.ping.mutation";
            case ANOMALOUS_DEVICE -> "ew.ping.device";
            default -> "ew.ping.target";
        };
        int col = switch (kind) {
            case IMMINENT_MUTATION -> 0xFFFF7A96;
            case ANOMALOUS_DEVICE -> 0xFF5CEBF5;
            default -> 0xFFFFC273;
        };
        int secs = Math.max(1, (ping.interactionTicks() + 19) / 20);
        Component line = Component.translatable(key).append(" · " + secs + "s");
        int w = font.width(line) + 12;
        HudKit.panel(g, 10, 10, w, 13, 3);
        g.text(font, line, 16, 12, col, true);
    }

    private static void renderEventHeader(GuiGraphicsExtractor g, Font font, int cx,
                                          RunEventState.EventKind event) {
        Component title = Component.translatable("ew.event." + event.id() + ".title");
        Component prompt = Component.translatable("ew.event." + event.id() + ".prompt");
        int w = Math.max(font.width(title) + 28, font.width(prompt) + 18);
        int x = cx - w / 2;
        int y = 10;
        HudKit.panel(g, x, y, w, 24, 5);
        g.text(font, title, cx - font.width(title) / 2, y + 2, 0xFF8CF2FF, true);
        g.text(font, prompt, cx - font.width(prompt) / 2, y + 13, 0xFFDDE5EE, true);
    }

    private static void renderEventOptionPrompt(GuiGraphicsExtractor g, Font font, int cx, int y,
                                                DeviceView d) {
        RunEventState.EventKind event = RunEventState.EventKind.byOrdinal(
                RoomDevices.decodeEventOrdinal(d.visualFlags()));
        int idx = RoomDevices.decodeEventOptionIndex(d.visualFlags());
        if (event == null) {
            return;
        }
        Component line = Component.translatable("ew.event." + event.id() + ".opt" + idx);
        String tag = switch (d.state()) {
            case EVENT_AVAILABLE -> "[右键] 确认选择";
            case EVENT_CHOSEN -> "✓ 已选择";
            default -> "× 已锁定";
        };
        int tagCol = switch (d.state()) {
            case EVENT_AVAILABLE -> 0xFF73ECF3;
            case EVENT_CHOSEN -> 0xFFFFE699;
            default -> 0xAA8896A6;
        };
        int w = Math.max(font.width(line), font.width(tag)) + 16;
        int x = cx - w / 2;
        HudKit.panel(g, x, y, w, 24, 4);
        g.text(font, line, cx - font.width(line) / 2, y + 2,
                d.state() == DeviceState.EVENT_LOCKED ? 0xAA94A0AD : 0xFFF2F6FA, true);
        g.text(font, tag, cx - font.width(tag) / 2, y + 13, tagCol, true);
    }

    private static void renderChannelBar(GuiGraphicsExtractor g, Font font, int cx, int y,
                                         DeviceView d) {
        float prog = d.durationTicks() > 0
                ? Mth.clamp(d.interactionTicks() / (float) d.durationTicks(), 0.0F, 1.0F)
                : 0.0F;
        String icon = "◇";
        g.text(font, icon, cx - font.width(icon) / 2, y, 0xFF73ECF3, true);

        int barW = 44;
        int x0 = cx - barW / 2;
        int by = y + 11;
        g.fill(x0 - 1, by - 1, x0 + barW + 1, by + 4, 0xD00B111C);
        int fill = Math.round(barW * prog);
        if (fill > 0) {
            g.fill(x0, by, x0 + fill, by + 3, 0xFF5CEBF5);
        }
    }

    private static void renderPowerModeStrip(GuiGraphicsExtractor g, Font font, int cx, int y,
                                             DeviceView d) {
        if (d.state() == DeviceState.POWER_DESTROYED) {
            String dead = "× 已毁";
            g.text(font, dead, cx - font.width(dead) / 2, y, 0xAA8896A6, true);
            return;
        }
        boolean confirming = (d.visualFlags() & RoomDevices.FLAG_DESTROY_CONFIRM) != 0;
        String[] icons = {"○", "Ⅱ", "⇄", "×"};
        String[] labels = {"保持", "切断", "转移", confirming ? "确认" : "破坏"};
        DeviceState[] states = {
                DeviceState.POWER_HOLD,
                DeviceState.POWER_CUT,
                DeviceState.POWER_TRANSFER,
                DeviceState.POWER_DESTROYED
        };

        int cellW = 34;
        int gap = 4;
        int totalW = cellW * 4 + gap * 3;
        int startX = cx - totalW / 2;
        HudKit.panel(g, startX, y, totalW, 22, 4);

        for (int i = 0; i < 4; i++) {
            int x = startX + i * (cellW + gap);
            boolean active = d.state() == states[i] || (i == 3 && confirming);
            int bg = active ? (i == 3 ? 0x904A1B1E : 0x801A3644) : 0x550C111B;
            int fg = active
                    ? (i == 3 ? 0xFFFFB066 : (i == 2 ? 0xFFD8FAFF : 0xFF5CEBF5))
                    : 0xFF8A97A8;
            g.fill(x, y, x + cellW, y + 20, bg);
            if (active) {
                g.fill(x, y, x + cellW, y + 1, fg);
            }
            String ico = icons[i];
            String lbl = labels[i];
            g.text(font, ico, x + (cellW - font.width(ico)) / 2, y + 2, fg, true);
            g.text(font, lbl, x + (cellW - font.width(lbl)) / 2, y + 11, fg, true);
        }

        // 转移槽底部极细储能残量条（一眼看出还剩多少可转精神力）
        int tx = startX + 2 * (cellW + gap);
        g.fill(tx + 2, y + 20, tx + cellW - 2, y + 22, 0xCC0A0F18);
        int eFill = Math.round((cellW - 4) * Mth.clamp(d.energyRatio(), 0.0F, 1.0F));
        if (eFill > 0) {
            g.fill(tx + 2, y + 20, tx + 2 + eFill, y + 22, 0xFF73ECF3);
        }
    }

    /** 当前玩家视线瞄准的可交互房间装置（含悬浮 3D 晶体与终端全息区，不依赖实心方块命中）。 */
    public static DeviceView aimedDevice(LocalPlayer player, float partialTick) {
        if (player == null || !ClientRoomStore.active()) {
            return null;
        }
        List<DeviceView> devices = ClientRoomStore.devices();
        if (devices.isEmpty()) {
            return null;
        }
        Vec3 eye = player.getEyePosition(partialTick);
        Vec3 look = player.getViewVector(partialTick);
        Vec3 end = eye.add(look.scale(INTERACT_LOOK_RANGE));

        DeviceView best = null;
        double bestDistSq = INTERACT_LOOK_RANGE * INTERACT_LOOK_RANGE;
        for (DeviceView d : devices) {
            AABB box = RoomRuntime.hitBox(d).inflate(0.35D);
            var hit = box.clip(eye, end);
            if (hit.isEmpty()) {
                continue;
            }
            double distSq = eye.distanceToSqr(hit.get());
            if (distSq < bestDistSq) {
                bestDistSq = distSq;
                best = d;
            }
        }
        return best;
    }

    /** 该装置当前状态是否接受玩家右键交互（用于决定是否拦截空手/法杖右键并发送动作包）。 */
    public static boolean isInteractable(DeviceView d) {
        if (d == null) {
            return false;
        }
        return switch (d.type()) {
            case R1_OBSERVATION -> d.state() == DeviceState.ACTIVE;
            case R2_POWER_ARRAY -> d.state() != DeviceState.POWER_DESTROYED;
            case M12_TERMINAL -> d.state() == DeviceState.TERMINAL_IDLE
                    || d.state() == DeviceState.TERMINAL_ARMED;
            case R3_RECORD_TERMINAL -> d.state() == DeviceState.RECORD_UNREAD;
            case R5_PRAYER_ALTAR -> d.state() == DeviceState.ACTIVE;
            case R5_INNER_BASIN -> d.state() == DeviceState.BASIN_READY;
            case EVENT_OPTION -> d.state() == DeviceState.EVENT_AVAILABLE;
            case R4_TEMP_CACHE -> d.state() == DeviceState.CACHE_AVAILABLE;
            case R4_BREAKABLE -> false;
            case R6_HIDDEN_SWITCH -> d.state() == DeviceState.SWITCH_CONCEALED;
            case SCOUT_PING, B1_COVER_PILLAR -> false;
            case B1_MODULE_TERMINAL -> d.state() == DeviceState.LOCK_AVAILABLE;
            case B2_MANA_NODE -> d.state() == DeviceState.NODE_ACTIVE;
        };
    }
}
