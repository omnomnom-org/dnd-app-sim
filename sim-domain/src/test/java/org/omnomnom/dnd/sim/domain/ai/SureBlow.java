package org.omnomnom.dnd.sim.domain.ai;

import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/**
 * Attacks for tests that turn on what the policy expects of a blow and must not turn on how the dice fall. The policy counts
 * the chance to hit from the attack's bonus and the target's Armor Class, so a test picks that chance with the bonus. The
 * attack itself has a critical range down to 2: every roll but a natural 1 hits. Its damage is a fixed amount, which a
 * Critical Hit does not raise.
 */
final class SureBlow {

    private SureBlow() {}

    /** An attack the policy expects to hit half the time against {@code armorClass}. */
    static AttackProfile.Builder even(int armorClass, String name, AttackKind kind, int damage, DamageType type) {
        return builder(name, kind, armorClass - 11, damage, type);
    }

    /** An attack the policy expects to hit six times in ten against {@code armorClass}: what an attack bonus is made to do. */
    static AttackProfile.Builder usual(int armorClass, String name, AttackKind kind, int damage, DamageType type) {
        return builder(name, kind, armorClass - 9, damage, type);
    }

    static AttackProfile.Builder builder(String name, AttackKind kind, int attackBonus, int damage, DamageType type) {
        return AttackProfile.builder(name, kind, attackBonus, Dice.of(0, 1, damage), type).critRange(2);
    }
}
