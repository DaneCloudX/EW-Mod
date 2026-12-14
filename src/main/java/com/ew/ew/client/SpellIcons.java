package com.ew.ew.client;

import com.ew.ew.spell.SpellDef;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

/**
 * 构式的"图标"：用原版物品当立绘。
 *
 * <p>没有自己画贴图，是因为物品图标本身就带光影、而且玩家一眼就能认出来；
 * 自己画的 16×16 图在轮盘那种小尺寸下反而糊。
 */
public final class SpellIcons {

    /** 一个构式对应哪个物品图标。 */
    public static ItemStack icon(@Nullable SpellDef def) {
        if (def == null) {
            return ItemStack.EMPTY;
        }
        return switch (def.element()) {
            case FIRE -> new ItemStack(Items.FIRE_CHARGE);
            case ICE -> new ItemStack(Items.BLUE_ICE);
            case THUNDER -> new ItemStack(Items.LIGHTNING_ROD);
            case HOLY -> new ItemStack(Items.GLOWSTONE_DUST);
            case SHADOW -> new ItemStack(Items.ECHO_SHARD);
            case NONE -> new ItemStack(Items.AMETHYST_SHARD);
        };
    }

    private SpellIcons() {
    }
}
