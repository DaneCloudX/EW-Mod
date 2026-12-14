package com.ew.ew.spell;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;
import com.ew.ew.net.SpellSyncPayload;

public final class Grimoire {
    private static final String BOOK = "ew:learned";
    private static final String PREFIX = "ew:learned/";
    private Grimoire() {}

    // Keep the same identity when the two modifier slots are exchanged.
    public static SpellDef decode(String code) {
        if (code.length()>64) return null;
        var d = Inscription.parse(code);
        if (d==null || SpellRules.error(d)!=null) return null;
        var mods = d.modifiers().stream().sorted().toList();
        StringJoiner key = new StringJoiner(",");
        key.add(d.element().name()).add(d.form().name());
        mods.forEach(m -> key.add(m.name()));
        return new SpellDef(PREFIX+key.toString().toLowerCase(Locale.ROOT).replace(',','/'),
                d.intent(),d.element(),d.form(),mods,d.tierMin(),d.tierMax(),d.baseDamage(),
                d.castTimeTicks(),d.cooldownTicks(),d.range(),d.knockback(),d.radius(),d.durationTicks());
    }

    private static CompoundTag book(ServerPlayer p) {
        return p.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG).getCompoundOrEmpty(BOOK);
    }

    static SpellDef fromId(String id) {
        if (!id.startsWith(PREFIX)) return null;
        var d=decode(id.substring(PREFIX.length()).replace('/',',').toUpperCase(Locale.ROOT));
        return d!=null && d.id().equals(id) ? d : null;
    }

    private static CompoundTag details(ServerPlayer p) {
        var saved=p.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        var state=saved.getCompoundOrEmpty("ew:progress");
        saved.put("ew:progress",state);
        p.getPersistentData().put(Player.PERSISTED_NBT_TAG,saved);
        return state;
    }

    public static int xp(ServerPlayer p,String id) {
        return Math.clamp(details(p).getIntOr(id+"#xp",0),0,Progression.MAX);
    }

    public static void practice(ServerPlayer p,SpellDef d) {
        if (!d.id().startsWith(PREFIX) || !book(p).contains(d.id())) return;
        int old=xp(p,d.id());
        if (old>=Progression.MAX) return;
        var state=details(p);
        String fraction=d.id()+"#fraction";
        int tenths=state.getIntOr(fraction,0)+com.ew.ew.player.Destiny.of(p).tenths;
        int next=Math.min(Progression.MAX,old+tenths/10);
        state.putInt(fraction,tenths%10);
        if(next==old) return;
        state.putInt(d.id()+"#xp",next);
        if (Progression.level(old)!=Progression.level(next)) {
            p.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                    book(p).getStringOr(d.id(),"")+" · 熟练度提升，冷却缩短 0.1 秒"));
            sync(p);
        } else PacketDistributor.sendToPlayer(p,new com.ew.ew.net.Practice(d.id(),next));
    }

    public static SpellDef resolve(ServerPlayer p,String raw) {
        String id=SpellRegistry.normalize(raw);
        if (!id.startsWith(PREFIX)) return SpellRegistry.byId(id);
        return book(p).contains(id) ? Progression.apply(fromId(id),details(p).getIntOr(id,0),xp(p,id)) : null;
    }

    public static Map<SpellDef,String> known(ServerPlayer p) {
        var data=book(p);
        var result=new LinkedHashMap<SpellDef,String>();
        for (String id : new TreeSet<>(data.keySet())) {
            var d=resolve(p,id);
            if (d!=null) result.put(d,data.getStringOr(id,id));
        }
        return result;
    }

    public static void sync(ServerPlayer p) {
        PacketDistributor.sendToPlayer(p,SpellSyncPayload.current(p));
    }

    public static String learn(ServerPlayer p,String code,String name,int grade) {
        var d=decode(code);
        if (!Progression.eligible(d,grade) || name.isBlank() || name.length()>24 || name.contains("§")
                || name.chars().anyMatch(Character::isISOControl)) return "卷轴构式或名称无效";
        var saved=p.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        var data=saved.getCompoundOrEmpty(BOOK);
        if (data.contains(d.id()) && details(p).getIntOr(d.id(),0)>=grade) return "已掌握该构式：" + data.getStringOr(d.id(),name);
        if (!data.contains(d.id()) && data.size()>=128) return "已达到 128 个自创构式上限";
        data.putString(d.id(),name);
        saved.put(BOOK,data);
        p.getPersistentData().put(Player.PERSISTED_NBT_TAG,saved);
        details(p).putInt(d.id(),grade);
        sync(p);
        return null;
    }
}
