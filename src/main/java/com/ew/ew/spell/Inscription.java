package com.ew.ew.spell;

import java.util.*;
import com.ew.ew.spell.SpellDef.*;

public final class Inscription {
    private Inscription() {}

    public static SpellDef parse(String code) {
        String[] parts = code.split(",", -1);
        if (parts.length < 2 || parts.length > 5) return null;
        try {
            Element e = Element.valueOf(parts[0]);
            Form f = Form.valueOf(parts[1]);
            if (e == Element.NONE || !SpellRules.supported(f)) return null;
            var mods = Arrays.stream(parts).skip(2).map(Modifier::valueOf).toList();
            boolean self = f == Form.SELF;
            return new SpellDef("ew:custom", self ? Intent.BUFF : Intent.DAMAGE,
                    e, f, mods, 0, 0, self ? 0 : 6, 0, 20, 16, 0.4, 3, 100);
        } catch (IllegalArgumentException invalidRune) {
            return null;
        }
    }

    public static String key(String rune) {
        return "rune_" + rune.toLowerCase(Locale.ROOT);
    }

    public static String cost(SpellDef spell) {
        return String.format(Locale.ROOT, "白阶 · 精神力 %.1f", SpellCost.mana(spell, SpellTier.WHITE));
    }
}
