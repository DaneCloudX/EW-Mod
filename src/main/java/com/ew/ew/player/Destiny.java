package com.ew.ew.player;

import com.ew.ew.registry.EWAttachments;
import com.ew.ew.registry.EWAttributes;
import com.ew.ew.config.EWConfig;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

public final class Destiny {
    private Destiny() {}
    private static FateLedger ledger(ServerPlayer p) {
        return p.level().getServer().getDataStorage().computeIfAbsent(FateLedger.TYPE);
    }
    public static Fate of(Player p) { return Fate.read(p.getData(EWAttachments.FATE)); }
    public static boolean cursed(Player p) { return p.getData(EWAttachments.FATE_CURSE); }
    public static boolean spent(Player p) { return p.getData(EWAttachments.FATE_SPENT); }
    public static double max(Player p,double base) {
        return of(p).mana(base,p.getAttributeValue(EWAttributes.MAX_MANA)-100,cursed(p));
    }
    public static void bind(ServerPlayer p) {
        String id=p.getData(EWAttachments.FATE);
        var saved=ledger(p);
        Fate f=saved.bind(p.getStringUUID(),id,id.isEmpty()?p.getRandom().nextInt(100000):0);
        p.setData(EWAttachments.FATE,f.name());
        p.setData(EWAttachments.FATE_SPENT,f==Fate.CHOSEN && saved.spent());
        p.syncData(EWAttachments.FATE);
        p.syncData(EWAttachments.FATE_SPENT);
        updateCurse(p);
        if(id.isEmpty()) p.sendSystemMessage(Component.literal("天命已定 · "+f.title+"   按 J 查看").withColor(f.color));
    }
    public static boolean resist(ServerPlayer p) {
        if(!of(p).resists(spent(p)) || (!com.ew.ew.trial.RunProfile.active(p) && !ledger(p).spend(p.getStringUUID()))) return false;
        p.setData(EWAttachments.FATE_SPENT,true);
        p.syncData(EWAttachments.FATE_SPENT);
        PlayerStats.setSanity(p,1);
        p.sendSystemMessage(Component.literal("天命反抗 · 理智保留 1 点，此生仅此一次").withColor(Fate.CHOSEN.color));
        return true;
    }
    public static void updateCurse(ServerPlayer p) {
        boolean next=false;
        if(p.getTeam()!=null && !p.isSpectator() && of(p)!=Fate.CHOSEN) {
            for(var other:p.level().players()) {
                if(!other.isSpectator() && other.isAlive() && other.getTeam()==p.getTeam()
                        && p.distanceToSqr(other)<=4096 && of(other)==Fate.CHOSEN) {
                    next=true;
                    break;
                }
            }
        }
        if(cursed(p)==next) return;
        p.setData(EWAttachments.FATE_CURSE,next);
        p.syncData(EWAttachments.FATE_CURSE);
        if(next && PlayerStats.mana(p)>PlayerStats.maxMana(p))
            PlayerStats.setMana(p,PlayerStats.maxMana(p));
        p.sendSystemMessage(Component.literal(next?"天骄诅咒 · 精神力上限降低 5%":"天骄诅咒已消散"));
    }
}
