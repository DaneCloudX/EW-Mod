package com.ew.ew.system;

import com.ew.ew.EWMod;
import com.ew.ew.spell.SpellDef;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.entries.LootItem;
import net.minecraft.world.level.storage.loot.predicates.*;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.LootTableLoadEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import java.util.Locale;

@EventBusSubscriber(modid=EWMod.MODID)
public final class RuneDrops {
    private RuneDrops() {}
    @SubscribeEvent
    public static void mine(BlockDropsEvent event) {
        var pos=event.getPos();
        if(pos.getY()>=0 || !event.getState().is(Blocks.DEEPSLATE)
                || !(event.getBreaker() instanceof ServerPlayer player) || player.isCreative()
                || event.getDrops().stream().noneMatch(drop -> drop.getItem().is(Items.COBBLED_DEEPSLATE))
                || event.getLevel().getRandom().nextFloat()>=0.02F) return;
        event.getDrops().add(new ItemEntity(event.getLevel(),pos.getX()+0.5,pos.getY()+0.5,pos.getZ()+0.5,
                new ItemStack(EWMod.RUNES.get("rune_stone").get())));
    }

    @SubscribeEvent
    public static void loot(LootTableLoadEvent event) {
        if(!event.getName().getNamespace().equals("minecraft")) return;
        String path=event.getName().getPath();
        String kind=switch(path) {
            case "entities/blaze","entities/magma_cube","entities/ghast" -> "fire";
            case "entities/stray","entities/snow_golem" -> "ice";
            case "entities/creeper","entities/phantom" -> "thunder";
            case "entities/enderman","entities/wither_skeleton","entities/warden" -> "shadow";
            case "entities/iron_golem","entities/pillager" -> "holy";
            case "chests/simple_dungeon","chests/abandoned_mineshaft","chests/desert_pyramid",
                 "chests/stronghold_corridor","chests/ancient_city","chests/nether_bridge",
                 "chests/end_city_treasure" -> "modifier";
            default -> null;
        };
        if(kind==null) return;
        var pool=LootPool.lootPool().name("ew_runes");
        if(kind.equals("modifier")) {
            pool.when(LootItemRandomChanceCondition.randomChance(0.25F));
            for(var mod:SpellDef.Modifier.values()) if(mod.implemented())
                pool.add(LootItem.lootTableItem(EWMod.RUNES.get("rune_"+mod.name().toLowerCase(Locale.ROOT)).get()));
        } else {
            pool.when(LootItemKilledByPlayerCondition.killedByPlayer())
                .when(LootItemRandomChanceCondition.randomChance(0.10F))
                .add(LootItem.lootTableItem(EWMod.RUNES.get("rune_"+kind).get()));
        }
        event.getTable().addPool(pool.build());
    }
}
