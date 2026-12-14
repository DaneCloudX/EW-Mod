package com.ew.ew.net;

import com.ew.ew.EWMod;
import com.ew.ew.spell.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;

public record Engrave(BlockPos pos, String code, String name, int grade) implements CustomPacketPayload {
    public static final Type<Engrave> TYPE = new Type<>(Identifier.fromNamespaceAndPath("ew","engrave"));
    public static final StreamCodec<RegistryFriendlyByteBuf, Engrave> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, Engrave::pos, ByteBufCodecs.stringUtf8(64), Engrave::code,
            ByteBufCodecs.stringUtf8(24), Engrave::name, ByteBufCodecs.VAR_INT, Engrave::grade, Engrave::new);
    public Type<Engrave> type() { return TYPE; }

    public static ItemStack find(Player player, Item item) {
        ItemStack best=ItemStack.EMPTY;
        for (int i=0; i<36; i++) {
            var stack = player.getInventory().getItem(i);
            if (stack.is(item) && (best.isEmpty() || grade(stack)>grade(best))) best=stack;
        }
        return best;
    }

    public static int grade(ItemStack stack) {
        int q=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getIntOr("ew_grade",0);
        return q>=0 && q<=3 ? q : 0;
    }

    public static String preview(SpellDef d,int q) {
        return String.format(Locale.ROOT,"%s阶上限 · 精神力 %.1f",Progression.TIERS[q],SpellCost.mana(d,SpellTier.byIndex(q)));
    }

    public void craft(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator() || !player.isWithinBlockInteractionRange(pos, 0)
                || !player.level().getBlockState(pos).is(EWMod.TABLE.get())) return;
        var spell = Inscription.parse(code);
        if (!Progression.eligible(spell,grade) || name.isBlank()
                || name.contains("§") || name.chars().anyMatch(Character::isISOControl)) return;

        // Validated rune keys are distinct. Resolve every stack before consuming anything.
        var inputs = new ArrayList<ItemStack>();
        inputs.add(find(player, Items.PAPER));
        int actual=3;
        var lore = new ArrayList<Component>();
        for (String part : code.split(",")) {
            var rune = EWMod.RUNES.get(Inscription.key(part));
            if (rune == null) return;
            var stack=find(player,rune.get());
            actual=Math.min(actual,grade(stack));
            inputs.add(stack);
            lore.add(Component.translatable("item.ew." + Inscription.key(part)));
        }
        if (actual!=grade || inputs.stream().anyMatch(ItemStack::isEmpty)) {
            player.sendSystemMessage(Component.literal("刻印失败：材料或品质已变化，请重新选择"));
            return;
        }
        lore.add(Component.literal(preview(spell,grade)));
        var result = new ItemStack(EWMod.SCROLL.get());
        var tag = new CompoundTag();
        tag.putString("ew_formula", code);
        tag.putInt("ew_grade",grade);
        result.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        result.set(DataComponents.CUSTOM_NAME, Component.literal(name.strip()));
        result.set(DataComponents.LORE, new ItemLore(lore));
        inputs.forEach(stack -> stack.shrink(1));
        player.getInventory().setChanged();
        if (!player.addItem(result)) player.drop(result, false);
        player.sendSystemMessage(Component.literal("已刻印卷轴 · " + name.strip()));
    }
}
