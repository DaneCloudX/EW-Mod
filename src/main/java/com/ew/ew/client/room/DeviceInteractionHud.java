package com.ew.ew.client.room;

import com.ew.ew.client.HudKit;
import com.ew.ew.config.EWClientConfig;
import com.ew.ew.trial.room.RoomDevices;
import com.ew.ew.trial.room.RoomDevices.DeviceState;
import com.ew.ew.trial.room.RoomDevices.DeviceType;
import com.ew.ew.trial.room.RoomDevices.DeviceView;
import com.ew.ew.trial.room.RoomRuntime;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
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

        // 1) 追踪 R1 观测装置刚完成关闭的那一瞬间（短暂闪 0.65 秒绿色对勾）
        int records = 0;
        int total = 0;
        int disabledNow = 0;
        DeviceView channeling = null;
        for (DeviceView d : devices) {
            if (d.type() == DeviceType.R3_RECORD_TERMINAL) {
                total++;
                if (d.state() == DeviceState.RECORD_COLLECTED) records++;
            } else if (d.type() == DeviceType.R1_OBSERVATION) {
                if (d.state() == DeviceState.DISABLED) {
                    disabledNow++;
                } else if (d.state() == DeviceState.CHANNELING && d.targetEntityId() == player.getId()) {
                    channeling = d;
                }
            }
        }
        if (total > 0) {
            long now = System.currentTimeMillis();
            if (lastRecords >= 0 && records > lastRecords) recordFlashUntil = now + 650;
            boolean flash = now < recordFlashUntil;
            String count = (flash ? "✓ " : "◇ ") + records + "/" + total;
            g.text(font, count, g.guiWidth() - font.width(count) - 9, 9,
                    flash ? 0xFFFFFFFF : 0xDDB6E7ED, true);
            lastRecords = records;
        } else {
            lastRecords = -1;
            recordFlashUntil = 0;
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
                    g.text(font, "◇", cx - font.width("◇") / 2, cy + 44, 0xE6B5F8FF, true);
                }
                // S27 最小兜底：记录终端的专属提示与特效由后续表现层统一精装。
            }
        }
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
        };
    }
}
