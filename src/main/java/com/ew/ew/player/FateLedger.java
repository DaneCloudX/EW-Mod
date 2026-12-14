package com.ew.ew.player;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/** One ledger for the entire save, including offline players and every dimension. */
public final class FateLedger extends SavedData {
    static final Codec<FateLedger> CODEC=RecordCodecBuilder.create(b->b.group(
            Codec.STRING.fieldOf("chosen").forGetter((FateLedger l)->l.owner),
            Codec.BOOL.fieldOf("spent").forGetter((FateLedger l)->l.spent)
    ).apply(b,FateLedger::new));
    static final SavedDataType<FateLedger> TYPE=new SavedDataType<>(
            Identifier.parse("ew:fate_ledger"),()->new FateLedger("",false),CODEC);
    private String owner;
    private boolean spent;
    FateLedger(String owner,boolean spent) { this.owner=owner; this.spent=spent; }

    Fate bind(String uuid,String stored,int roll) {
        if(owner.equals(uuid)) return Fate.CHOSEN;
        Fate fate=stored.isEmpty()?Fate.draw(roll,owner.isEmpty()):Fate.read(stored);
        if(fate==Fate.CHOSEN) {
            if(!owner.isEmpty()) return Fate.COMMON;
            owner=uuid;
            setDirty();
        }
        return fate;
    }
    boolean spent() { return spent; }
    boolean spend(String uuid) {
        if(!owner.equals(uuid) || spent) return false;
        spent=true;
        setDirty();
        return true;
    }
}
