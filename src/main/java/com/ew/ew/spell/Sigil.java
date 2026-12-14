package com.ew.ew.spell;

import com.ew.ew.spell.SpellDef.*;

public final class Sigil {
    private Sigil() {}
    public static int tint(Element e) {
        return switch(e) {
            case NONE -> 0xADC3EF;
            case FIRE -> 0xFF642F;
            case ICE -> 0x56E8FF;
            case THUNDER -> 0xB89AFF;
            case SHADOW -> 0xC63891;
            case HOLY -> 0xFFCF48;
        };
    }

    // Low three bits store the form. Higher bits identify the active modifiers.
    public static int encode(SpellDef d) {
        int bits=d.form().ordinal();
        for (Modifier m:d.modifiers()) bits |= 8 << m.ordinal();
        return bits;
    }
    public static boolean has(int style,Modifier m) {
        return (style & (8 << m.ordinal()))!=0;
    }
    public static int sectors(int style) {
        return switch(style & 7) {
            case 0 -> 3;
            case 1 -> 2;
            case 2 -> 6;
            default -> 4;
        };
    }
}
