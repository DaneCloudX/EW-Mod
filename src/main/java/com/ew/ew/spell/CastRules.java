package com.ew.ew.spell;

/** Shared by the HUD and the server. Confirmation is sampled once on release. */
public final class CastRules {
    private CastRules() {}

    public static boolean allows(String mode, boolean confirmed) {
        return "AUTO".equals(mode) || ("CONFIRM".equals(mode) && confirmed);
    }

    /** Null means the cast can start. Only suggest Shift when it would help. */
    public static String paymentFailure(String mode, boolean confirmed, double fixed,
                                        double sanity, double loss, boolean canPayLoss) {
        if (fixed > 0 && sanity <= fixed) return "ew.cast.no_sanity";
        if (loss <= 0) return null;
        if (!allows(mode, true)) return "ew.cast.overdraft_disabled";
        if (!canPayLoss) return "ew.cast.no_sanity";
        return allows(mode, confirmed) ? null : "ew.cast.confirm_overdraft";
    }

    public static double loss(double deficit, double maxMana, double rate) {
        if (deficit <= 1e-9) return 0;
        return maxMana > 0 ? deficit / maxMana * rate : Double.POSITIVE_INFINITY;
    }

    // Ignore accumulated floating point noise at the irreversible lock threshold.
    public static boolean belowLock(double sanity, double threshold) {
        return sanity < threshold - 1e-9;
    }

    public static boolean payable(double sanity, double loss, double minimum, boolean cap) {
        return loss == 0 || (Double.isFinite(loss) && sanity >= minimum
                && sanity > loss && (!cap || sanity - loss >= 1.0 - 1e-9));
    }
}
