package org.omnomnom.dnd.sim.domain.ai;

import java.util.List;
import java.util.Optional;
import java.util.function.DoubleSupplier;
import org.omnomnom.dnd.sim.domain.combat.ActiveForm;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Conditions;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;

/**
 * When the shared policy takes the form of a Beast (a druid's Wild Shape), and when it leaves it. A druid in a form casts
 * nothing, so it keeps its own while a slot is left for a spell that it knows. A slot that only heals is one only while an ally
 * of the druid lives: alone, it does not keep its own form to heal itself. After that it has its cantrips and the attacks of the
 * Beast, and takes the form when those are worth more to it on this turn: against whom it can get at with the Beast's Speed,
 * against the best cantrip from where it stands. By the same comparison it leaves the form.
 *
 * <p>Both are the damage expected of the action, by the measure the policy has for all attacks, up to the Hit Points the target
 * has left. The chance to hit is the one place where the two differ: a cantrip hits with the druid's spell attack bonus, which
 * grows with it, and the Beast with the bonus in its stat block, which does not. So the policy's one assumed chance to hit is
 * taken for the cantrip, and each point the Beast has less costs it a face of the d20.
 *
 * <p>Not weighed: the Temporary Hit Points and the Armor Class that come with the form, and Advantage (Pack Tactics). A druid
 * whose attacks would not reach anybody this turn takes no form to get nearer.
 */
final class WildShapeTactics {

    private static final double ONE_FACE = 0.05;
    private static final double LEAST_CHANCE = ONE_FACE;
    private static final double BEST_CHANCE = 1 - ONE_FACE;

    private WildShapeTactics() {}

    /**
     * Take the form of the Beast, or leave it, for the Bonus Action, if the action is still there and worth more that way.
     *
     * @param preferred whom the creature would rather attack
     * @param enemies those it would attack
     * @param cantrip what its best cantrip is expected to do from where it stands; asked only of a creature that has the choice
     */
    static void chooseForm(
            TurnApi api, MovementTactics moves, Combatant preferred, List<Combatant> enemies, DoubleSupplier cantrip, TacticsWeights weights) {
        if (!api.resources().action()) {
            return;
        }
        Combatant self = api.self();
        ActiveForm form = self.activeForm();
        boolean changed;
        if (form != null) {
            changed = worthInTheForm(api, form.beast(), preferred, enemies, weights) < cantrip.getAsDouble() && api.leaveForm();
        } else {
            changed = formToTake(self)
                    .filter(beast -> !hasASlotForASpell(api))
                    .filter(beast -> worthInTheForm(api, beast, preferred, enemies, weights) > cantrip.getAsDouble())
                    .isPresent() && api.takeForm();
        }
        if (changed) {
            moves.afterAChangeOfForm();
        }
    }

    private static Optional<CombatantSpec> formToTake(Combatant self) {
        return self.features().stream().flatMap(feature -> feature.formToTake(self).stream()).findFirst();
    }

    /** Whether a slot is left for one of its spells. A heal is no such spell for a druid that has nobody else to heal, now or later. */
    private static boolean hasASlotForASpell(TurnApi api) {
        List<Integer> slots = api.self().availableSlotLevels();
        boolean hasAnAlly = !api.allAllies().isEmpty();
        return api.self().spells().stream()
                .filter(spell -> hasAnAlly || !(spell.kind() instanceof SpellKind.Heal))
                .anyMatch(spell -> slots.stream().anyMatch(slot -> slot >= spell.level()));
    }

    /** What the Beast's action is expected to do to whomever the creature could get at with its Speed; 0 if that is nobody. */
    private static double worthInTheForm(
            TurnApi api, CombatantSpec beast, Combatant preferred, List<Combatant> enemies, TacticsWeights weights) {
        List<AttackRoutine> routines = beast.routines();
        if (routines.isEmpty()) {
            return 0;
        }
        Combatant self = api.self();
        int furtherFt = Conditions.effectiveSpeedFt(self, beast.speedFt()) - Conditions.effectiveSpeedFt(self);
        MovementTactics there = new MovementTactics(api, weights, furtherFt);
        int rangeFt = TacticalPolicy.routineRangeFt(routines);
        Combatant target = there.weaponTarget(preferred, rangeFt, enemies);
        if (!there.reachesThisTurn(target, rangeFt)) {
            return 0;
        }
        Footing footing = Footing.of(api, weights).against(target);
        double expected = routines.stream()
                .mapToDouble(routine -> routine.slots().stream().mapToDouble(slot -> expected(slot, self, footing, weights)).sum())
                .max().orElse(0);
        return Math.min(expected, target.hp());
    }

    private static double expected(AttackRoutine.Slot slot, Combatant self, Footing footing, TacticsWeights weights) {
        return slot.options().stream().mapToDouble(attack -> footing.worth(attack) * chanceToHit(attack, self, weights)).max().orElse(0);
    }

    private static double chanceToHit(AttackProfile attack, Combatant self, TacticsWeights weights) {
        int morePoints = attack.attackBonus() - self.spellAttackBonus();
        return Math.clamp(weights.assumedHitChance() + ONE_FACE * morePoints, LEAST_CHANCE, BEST_CHANCE);
    }
}
