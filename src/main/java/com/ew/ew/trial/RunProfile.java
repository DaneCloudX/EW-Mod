package com.ew.ew.trial;

import com.ew.ew.EWMod;
import com.ew.ew.player.*;
import com.ew.ew.spell.Grimoire;
import com.ew.ew.system.SpellCaster;
import com.mojang.serialization.Codec;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.storage.*;
import net.neoforged.neoforge.attachment.AttachmentType;
import java.util.*;
import java.util.function.Supplier;
import static com.ew.ew.registry.EWAttachments.*;

/** Server-only backup, serialized in the same player record as the temporary inventory. */
public final class RunProfile {
    private RunProfile(){}
    private static final List<String> BOOK=List.of("ew:learned","ew:progress","ew:tear_used","ew:tear_given","ew:calm_until");
    private record Field<T>(String id,Supplier<AttachmentType<T>> key,Codec<T> codec,T initial){
        void capture(ServerPlayer p,CompoundTag tag){
            tag.put(id,codec.encodeStart(NbtOps.INSTANCE,p.getData(key)).getOrThrow());
        }
        Runnable decode(ServerPlayer p,CompoundTag tag){
            T v=codec.parse(NbtOps.INSTANCE,Objects.requireNonNull(tag.get(id))).getOrThrow();
            return ()->p.setData(key,v);
        }
        void reset(ServerPlayer p){p.setData(key,initial);}
    }
    private static final List<Field<?>> FIELDS=List.of(
        new Field<>("mana",MANA,Codec.DOUBLE,0d),new Field<>("mind",SANITY,Codec.DOUBLE,100d),
        new Field<>("locked",SANITY_LOCKED,Codec.BOOL,false),new Field<>("stage",MIND_STAGE,Codec.INT,0),
        new Field<>("fate",FATE,Codec.STRING,""),new Field<>("spent",FATE_SPENT,Codec.BOOL,false),
        new Field<>("curse",FATE_CURSE,Codec.BOOL,false),new Field<>("path",PATH,Codec.STRING,""),
        new Field<>("break",BREAK,Codec.INT,0),new Field<>("guard",GUARD,Codec.INT,0),
        new Field<>("revenge",REVENGE,Codec.INT,0),new Field<>("rescue",RESCUE,Codec.INT,0),
        new Field<>("monster",MONSTER,Codec.BOOL,false),new Field<>("since",MONSTER_SINCE,Codec.LONG,0L),
        new Field<>("cool",MONSTER_COOLDOWN_UNTIL,Codec.LONG,0L),
        new Field<>("pending",MONSTER_PENDING,Codec.BOOL,false),new Field<>("until",MONSTER_PENDING_UNTIL,Codec.LONG,0L),
        new Field<>("ax",LOCK_ANCHOR_X,Codec.DOUBLE,0d),new Field<>("ay",LOCK_ANCHOR_Y,Codec.DOUBLE,0d),
        new Field<>("az",LOCK_ANCHOR_Z,Codec.DOUBLE,0d));
    public static boolean active(ServerPlayer p){return !p.getData(RUN_BACKUP).isEmpty();}
    private static CompoundTag memory(ServerPlayer p){
        var root=p.getPersistentData();
        var m=root.getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        root.put(Player.PERSISTED_NBT_TAG,m);
        return m;
    }
    private static void clean(ServerPlayer p){
        p.closeContainer();
        p.stopUsingItem();
        p.removeAllEffects();
        p.clearFire();
        p.setAbsorptionAmount(0);
        p.getInventory().clearContent();
        p.experienceLevel=0;p.totalExperience=0;p.experienceProgress=0;
        SpellCaster.clearInFlight(p);
        SpellCaster.resetCooldown(p);
        var m=memory(p);
        BOOK.forEach(m::remove);
    }
    private static void sync(ServerPlayer p){
        p.inventoryMenu.broadcastFullState();
        p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket(p.getInventory().getSelectedSlot()));
        Grimoire.sync(p);
    }
    public static CompoundTag capture(ServerPlayer p){
        var tag=new CompoundTag();
        tag.put("cooldowns",SpellCaster.saveCooldowns(p));
        var ops=p.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        var inv=p.getInventory();
        List<ItemStack> items=new ArrayList<>();
        for(int i=0;i<inv.getContainerSize();i++) items.add(inv.getItem(i));
        tag.put("items",ItemStack.OPTIONAL_CODEC.listOf().encodeStart(ops,items).getOrThrow());
        tag.put("effects",MobEffectInstance.CODEC.listOf().encodeStart(ops,List.copyOf(p.getActiveEffects())).getOrThrow());
        tag.putInt("slot",inv.getSelectedSlot());
        tag.putFloat("hp",p.getHealth());tag.putFloat("absorb",p.getAbsorptionAmount());
        tag.putInt("xp",p.totalExperience);tag.putInt("level",p.experienceLevel);tag.putFloat("progress",p.experienceProgress);
        var out=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,p.registryAccess());
        p.getFoodData().addAdditionalSaveData(out);
        tag.put("food",out.buildResult());
        var m=memory(p);
        for(String k:BOOK) if(m.contains(k)) tag.put(k,m.get(k).copy());
        FIELDS.forEach(f->f.capture(p,tag));
        return tag;
    }
    public static void enter(ServerPlayer p,CompoundTag tag,PathRole role,Fate fate){
        p.setData(RUN_BACKUP,tag);
        clean(p);
        FIELDS.forEach(f->f.reset(p));
        p.setData(FATE,fate.name());p.setData(PATH,role.id());
        p.getInventory().setSelectedSlot(0);
        p.getInventory().setItem(0,new ItemStack(EWMod.APPRENTICE_STAFF.get()));
        p.getInventory().setItem(1,new ItemStack(Items.IRON_SWORD));
        p.getInventory().setItem(2,new ItemStack(Items.BREAD,6));
        p.setHealth(p.getMaxHealth());
        p.getFoodData().setFoodLevel(20);p.getFoodData().setSaturation(5);
        PlayerStats.setMana(p,PlayerStats.maxMana(p));
        sync(p);
    }
    public static void restore(ServerPlayer p){
        var tag=p.getData(RUN_BACKUP);
        if(tag.isEmpty()) return;
        // Decode everything before replacing the temporary inventory.
        var ops=p.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        var items=ItemStack.OPTIONAL_CODEC.listOf().parse(ops,tag.get("items")).getOrThrow();
        var effects=MobEffectInstance.CODEC.listOf().parse(ops,tag.get("effects")).getOrThrow();
        var values=FIELDS.stream().map(f->f.decode(p,tag)).toList();
        var inv=p.getInventory();
        if(items.size()!=inv.getContainerSize()) throw new IllegalStateException("EW inventory size changed");
        clean(p);
        for(int i=0;i<items.size();i++) inv.setItem(i,items.get(i));
        inv.setSelectedSlot(tag.getIntOr("slot",0));
        effects.forEach(p::addEffect);
        p.setHealth(tag.getFloatOr("hp",1));
        p.setAbsorptionAmount(tag.getFloatOr("absorb",0));
        p.experienceLevel=tag.getIntOr("level",0);p.totalExperience=tag.getIntOr("xp",0);
        p.experienceProgress=tag.getFloatOr("progress",0);
        p.getFoodData().readAdditionalSaveData(TagValueInput.create(ProblemReporter.DISCARDING,p.registryAccess(),tag.getCompoundOrEmpty("food")));
        values.forEach(Runnable::run);
        var m=memory(p);
        for(String k:BOOK) if(tag.contains(k)) m.put(k,tag.get(k).copy());
        SpellCaster.restoreCooldowns(p,tag.getCompoundOrEmpty("cooldowns"));
        p.removeData(RUN_BACKUP);
        sync(p);
    }
}
