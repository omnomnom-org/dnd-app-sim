package org.omnomnom.dnd.sim.domain.combat;

/**
 * What the mastery property of a weapon does with an attack that is made with it ({@link AttackProfile#mastery}). What it puts
 * on a creature goes through {@link Riders#impose}, so what a creature is immune to stays off it, and nothing comes upon one that
 * is no longer up.
 */
final class WeaponMasteries {

    /** The names of the effects: two of one property are one effect, so that two Slows take 10 feet off and not 20. */
    private static final String SAP = "mastery-sap";
    private static final String VEX = "mastery-vex";
    private static final String SLOW = "mastery-slow";

    private static final int SLOW_FT = 10;

    private final Riders riders;

    WeaponMasteries(Riders riders) {
        this.riders = riders;
    }

    /** What the property does to the target of a hit, after everything else that the hit does. */
    void afterAHit(WeaponHit hit, Dealt dealt) {
        Mastery mastery = hit.profile().mastery();
        if (mastery == null || !hit.target().isConscious()) {
            return;
        }
        boolean hurt = dealt.damage() > 0;
        String wielder = hit.self().id();
        switch (mastery) {
            case SAP -> impose(hit, EffectSpec.of(wielder, SAP, Ending.startOfTurnOf(wielder))
                    .limiting(Limits.NONE.withNextAttack(Limits.NextAttack.OWN_WITH_DISADVANTAGE)));
            case SLOW -> {
                if (hurt) {
                    impose(hit, EffectSpec.of(wielder, SLOW, Ending.startOfTurnOf(wielder))
                            .limiting(Limits.NONE.withSpeed(new Limits.Speed.Slower(SLOW_FT))));
                }
            }
            case VEX -> {
                if (hurt) {
                    impose(hit, EffectSpec.of(wielder, VEX, Ending.endOfTurnOf(wielder))
                            .limiting(Limits.NONE.withNextAttack(Limits.NextAttack.FROM_ITS_SOURCE_WITH_ADVANTAGE)));
                }
            }
            // The other properties are not played.
            case TOPPLE, PUSH, CLEAVE, GRAZE, NICK -> { }
        }
    }

    private void impose(WeaponHit hit, EffectSpec effect) {
        riders.impose(hit.target(), effect);
    }

}
