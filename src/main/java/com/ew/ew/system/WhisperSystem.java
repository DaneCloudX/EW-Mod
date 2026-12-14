package com.ew.ew.system;

import java.util.List;

import com.ew.ew.EWMod;
import com.ew.ew.config.EWConfig;
import com.ew.ew.config.EWTextConfig;
import com.ew.ew.player.PlayerStats;

import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;

/**
 * 低语：怪物态（或极低理智）时，玩家会周期性听见"有人在说话"。
 *
 * <p>两条通道同时用：
 * <ul>
 *   <li><b>音效</b>——原版 {@code ambient.cave} 做底噪，偶尔 {@code entity.enderman.ambient} 压低音调，
 *       听起来像远处有人低声说话但听不清；</li>
 *   <li><b>幻听</b>——往聊天栏塞一句似是而非的「玩家发言」，可以冒用真实玩家名。</li>
 * </ul>
 *
 * <p>音效只发给当事人（{@link ClientboundSoundPacket}），周围玩家听不见 —— 这是幻觉，不是广播。
 */
public final class WhisperSystem {

    public static void tick(ServerPlayer player) {
        if (!EWConfig.WHISPER_ENABLED.get()) {
            return;
        }
        if (com.ew.ew.item.ZeroDagger.hasAwakened(player)) return;
        int stage=player.getData(com.ew.ew.registry.EWAttachments.MIND_STAGE);
        int interval = Math.max(20, EWConfig.WHISPER_INTERVAL_TICKS.get());
        if (!MonsterSystem.isMonster(player)) interval=switch(stage) {
            case 1 -> interval*8;
            case 2 -> interval*3;
            default -> interval;
        };
        if (player.tickCount % interval != 0) {
            return;
        }

        boolean monster = MonsterSystem.isMonster(player);
        boolean lowSanity = EWConfig.WHISPER_ON_LOW_SANITY.get()
                && (stage==1 || stage==2 || PlayerStats.sanity(player) < EWConfig.WHISPER_LOW_SANITY_BELOW.get());
        if (!monster && !lowSanity) {
            return;
        }

        playWhisperSound(player);

        RandomSource random = player.getRandom();
        if (random.nextFloat() < EWConfig.WHISPER_TEXT_CHANCE.get()) {
            sendHallucination(player, random);
        }
        if (EWConfig.DEBUG_LOG.get()) {
            EWMod.LOGGER.info("[EW] 低语 → {}（monster={}, 理智={}）",
                    player.getScoreboardName(), monster,
                    String.format("%.1f", PlayerStats.sanity(player)));
        }
    }

    private static void playWhisperSound(ServerPlayer player) {
        RandomSource random = player.getRandom();
        boolean cave = random.nextFloat() < EWConfig.safe(EWConfig.WHISPER_CAVE_CHANCE);
        Holder<SoundEvent> sound = cave
                ? SoundEvents.AMBIENT_CAVE
                : Holder.direct(SoundEvents.ENDERMAN_AMBIENT);
        float pitch = cave ? 0.85F + random.nextFloat() * 0.1F : 0.5F + random.nextFloat() * 0.2F;
        float volume = EWConfig.WHISPER_VOLUME.get().floatValue();

        player.connection.send(new ClientboundSoundPacket(
                sound,
                SoundSource.VOICE,
                player.getX(),
                player.getY(),
                player.getZ(),
                volume,
                pitch,
                random.nextLong()));
    }

    private static void sendHallucination(ServerPlayer player, RandomSource random) {
        String[] lines = EWTextConfig.whisperLines();
        if (lines.length == 0) {
            return;
        }
        String speaker = pickSpeaker(player, random);
        Component message = Component.literal("<" + speaker + "> ")
                .withStyle(ChatFormatting.DARK_GRAY)
                .append(Component.literal(lines[random.nextInt(lines.length)])
                        .withStyle(ChatFormatting.GRAY));
        player.sendSystemMessage(message);
    }

    /** 说话人：多数是别的玩家，偶尔是你自己。 */
    private static String pickSpeaker(ServerPlayer player, RandomSource random) {
        if (!EWConfig.WHISPER_USE_PLAYER_NAMES.get()) {
            return "???";
        }
        if (random.nextFloat() < EWConfig.safe(EWConfig.WHISPER_SELF_SPEAKER_CHANCE)) {
            return player.getScoreboardName();
        }
        List<ServerPlayer> online = player.level().getServer() == null
                ? List.of()
                : player.level().getServer().getPlayerList().getPlayers();
        if (online.isEmpty()) {
            return "???";
        }
        ServerPlayer other = online.get(random.nextInt(online.size()));
        return other.getScoreboardName();
    }

    private WhisperSystem() {
    }
}
