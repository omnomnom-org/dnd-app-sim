package org.omnomnom.dnd.sim.domain.combat;

import org.omnomnom.dnd.sim.domain.dice.Advantage;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/**
 * Attack-roll and saving-throw resolution (SRD "Attack Rolls", "Saving Throws").
 *
 * <p>Attack rolls: a natural 20 always hits and is a Critical Hit; a natural 1 always misses. The crit range can
 * be widened (Champion 19-20, then 18-20); any die face in the crit range is a hit and a crit. Saving throws:
 * d20 + bonus &gt;= DC, with no natural 1/20 special case.
 */
public final class AttackResolver {

    private AttackResolver() {}

    /** @param rerollsOnes the attacker rolls a 1 on the d20 again (Luck) */
    public record AttackParams(int attackBonus, int targetAc, Advantage advantage, int critRange, boolean rerollsOnes) {

        /** For an attacker who keeps every face. */
        public AttackParams(int attackBonus, int targetAc, Advantage advantage, int critRange) {
            this(attackBonus, targetAc, advantage, critRange, false);
        }

        public static AttackParams of(int attackBonus, int targetAc) {
            return new AttackParams(attackBonus, targetAc, Advantage.NORMAL, AttackProfile.DEFAULT_CRIT_RANGE);
        }

        public AttackParams withAdvantage(Advantage adv) {
            return new AttackParams(attackBonus, targetAc, adv, critRange, rerollsOnes);
        }

        public AttackParams withCritRange(int range) {
            return new AttackParams(attackBonus, targetAc, advantage, range, rerollsOnes);
        }

        public AttackParams withRerollsOnes(boolean yes) {
            return new AttackParams(attackBonus, targetAc, advantage, critRange, yes);
        }
    }

    public record AttackResult(int d20, int total, boolean hit, boolean crit) {}

    /** @param rerollsOnes the saver rolls a 1 on the d20 again (Luck) */
    public record SaveParams(int saveBonus, int dc, Advantage advantage, boolean rerollsOnes) {

        /** For a saver who keeps every face. */
        public SaveParams(int saveBonus, int dc, Advantage advantage) {
            this(saveBonus, dc, advantage, false);
        }

        public static SaveParams of(int saveBonus, int dc) {
            return new SaveParams(saveBonus, dc, Advantage.NORMAL);
        }
    }

    /** @param d20 the roll; 0 for a save that was decided without one */
    public record SaveResult(int d20, int total, boolean success) {

        /** The save of a creature that automatically fails it (Paralyzed, on a Dexterity save): nothing is rolled. */
        static final SaveResult FAILED_WITHOUT_A_ROLL = new SaveResult(0, 0, false);
        /** The save of a creature that automatically succeeds on it (the rakshasa, against a spell): nothing is rolled. */
        static final SaveResult SUCCEEDED_WITHOUT_A_ROLL = new SaveResult(0, 0, true);

        /** This save, failed as it was, turned into a success (Legendary Resistance). */
        SaveResult turned() {
            return new SaveResult(d20, total, true);
        }
    }

    public static AttackResult resolveAttack(Rng rng, AttackParams params) {
        int d20 = Dice.rollD20(rng, params.advantage(), params.rerollsOnes());
        int total = d20 + params.attackBonus();
        if (d20 == 1) {
            return new AttackResult(d20, total, false, false);
        }
        if (d20 >= params.critRange()) {
            return new AttackResult(d20, total, true, true);
        }
        return new AttackResult(d20, total, total >= params.targetAc(), false);
    }

    /** Probability an attack hits (crit included), accounting for the natural-1 auto-miss and natural-20 auto-hit. */
    public static double chanceAttackHits(AttackParams params) {
        int needed = Math.clamp((long) params.targetAc() - params.attackBonus(), 2, 20);
        return Dice.chanceToHit(needed, params.advantage(), params.rerollsOnes());
    }

    /** Probability an attack is a Critical Hit. */
    public static double chanceAttackCrits(AttackParams params) {
        return Dice.chanceToHit(params.critRange(), params.advantage(), params.rerollsOnes());
    }

    public static SaveResult resolveSave(Rng rng, SaveParams params) {
        return rollSave(rng, params).result();
    }

    /**
     * A saving throw, and whether one of its dice rolled again could still make it: not if it was made with Disadvantage and the
     * higher die falls short as well.
     */
    record RolledSave(SaveResult result, boolean oneDieCanMend) {}

    static RolledSave rollSave(Rng rng, SaveParams params) {
        Dice.Faces faces = Dice.rollD20Faces(rng, params.advantage(), params.rerollsOnes());
        int total = faces.counted() + params.saveBonus();
        boolean mendable = params.advantage() != Advantage.DISADVANTAGE || faces.other() + params.saveBonus() >= params.dc();
        return new RolledSave(new SaveResult(faces.counted(), total, total >= params.dc()), mendable);
    }

    /** Probability a saving throw succeeds. */
    public static double chanceSaveSucceeds(SaveParams params) {
        int needed = Math.clamp((long) params.dc() - params.saveBonus(), 1, 21);
        return Dice.chanceToHit(needed, params.advantage(), params.rerollsOnes());
    }
}
