package com.ew.ew.item;

import com.ew.ew.spell.Grimoire;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;

public final class ScrollItem extends Item {
    public ScrollItem(Properties properties) { super(properties); }

    @Override public InteractionResult use(Level level,Player player,InteractionHand hand) {
        if (player instanceof ServerPlayer p && !p.isSpectator()) {
            var stack=p.getItemInHand(hand);
            var code=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getStringOr("ew_formula","");
            String name=stack.getOrDefault(DataComponents.CUSTOM_NAME,Component.empty()).getString().strip();
            String error=Grimoire.learn(p,code,name,stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getIntOr("ew_grade",0));
            if (error==null) stack.shrink(1);
            p.sendSystemMessage(Component.literal(error==null ? "已学会 "+name+" · 按 G 配置轮盘" : error));
        }
        return InteractionResult.SUCCESS;
    }
}
