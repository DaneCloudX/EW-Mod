package com.ew.ew.registry;

import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Only the gallery builder translates its palette. No vanilla asset overrides. */
public final class TaleMaterials {
    private static final Map<Block,DeferredBlock<Block>> PALETTE = new IdentityHashMap<>();
    // Registry compatibility only. Never place new S20 panels.
    private static DeferredBlock<Block> legacyPanel;
    public static Block legacyPanel() { return legacyPanel.get(); }
    private TaleMaterials() {}
    public static Block replacement(Block original) {
        var target = PALETTE.get(original);
        return target == null ? original : target.get();
    }
    public static void register(DeferredRegister.Blocks blocks) {
        legacyPanel = blocks.registerSimpleBlock("tale_panel", p -> p.strength(3.0F).lightLevel(state -> 15));
        PALETTE.put(Blocks.SMOOTH_QUARTZ, blocks.registerSimpleBlock("tale_ceramic", p -> p.strength(3.0F)));
        PALETTE.put(Blocks.WAXED_CUT_COPPER, blocks.registerSimpleBlock("tale_titanium", p -> p.strength(3.0F)));
        PALETTE.put(Blocks.POLISHED_DEEPSLATE, blocks.registerSimpleBlock("tale_deck", p -> p.strength(3.0F)));
        PALETTE.put(Blocks.DEEPSLATE_TILES, blocks.registerSimpleBlock("tale_vent", p -> p.strength(3.0F)));
        PALETTE.put(Blocks.WAXED_OXIDIZED_CUT_COPPER, blocks.registerSimpleBlock("tale_flux", p -> p.strength(3.0F)));
        PALETTE.put(Blocks.WARPED_PLANKS, blocks.registerSimpleBlock("tale_rack", p -> p.strength(3.0F)));
        PALETTE.put(Blocks.SEA_LANTERN, blocks.registerSimpleBlock("tale_strip", p -> p.strength(3.0F).lightLevel(state -> 15)));
        PALETTE.put(Blocks.OCHRE_FROGLIGHT, blocks.registerSimpleBlock("tale_signal", p -> p.strength(3.0F).lightLevel(state -> 15)));
        PALETTE.put(Blocks.GRAY_CONCRETE, blocks.registerSimpleBlock("tale_door", p -> p.strength(3.0F)));
        PALETTE.put(Blocks.CYAN_CONCRETE, blocks.registerSimpleBlock("tale_monitor", p -> p.strength(3.0F)));
    }
}
