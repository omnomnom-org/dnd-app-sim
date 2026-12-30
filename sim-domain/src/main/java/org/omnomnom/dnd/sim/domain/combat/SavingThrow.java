package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;

/**
 * A saving throw as whatever forces it asks for it.
 *
 * @param magical a spell forces it, or the effect of one. Not in the seed; the 2024 rules as remembered, of what counts as
 *     magical: an effect made by a spell, a magic item or something a rule calls magical. A monk's Stunning Strike is not,
 *     and neither is a monster's own action
 * @param conditionAtStake a failure brings a condition or a limit on what the creature may do on its turns, or keeps one
 *     going. Damage is not that, and neither is Disadvantage on one attack roll (Vicious Mockery): nobody spends a Legendary
 *     Resistance on either
 * @param turnAtStake what the failure brings takes more from the creature than half a walk ({@link Burden#takesMoreThanHalfAWalk}):
 *     to be knocked Prone does not
 * @param mindAtStake it is a save "against an effect that applies the Charmed or Frightened condition" (Countercharm), whether or not
 *     the creature would feel that one of what the effect brings
 * @param concentrationAtStake a failure ends the creature's concentration
 * @param damageAtStake the damage a failure lets through, after the creature's defenses; 0 when it is no save against damage
 */
public record SavingThrow(
        Ability ability, int dc, boolean magical, boolean conditionAtStake, boolean turnAtStake, boolean mindAtStake,
        boolean concentrationAtStake, int damageAtStake) {

    /**
     * Damage up to this share of the Hit Points it has left a creature takes sooner than it spends a use of something to roll
     * again. The policy walks past a blow by the same measure ({@code TacticsWeights.DEFAULT_PROVOKE_TOLERANCE}).
     */
    static final double SHARE_OF_HIT_POINTS_TO_BEAR = 0.25;

    /** A save that no spell forces, with nothing said yet of what is at stake. */
    static SavingThrow against(Ability ability, int dc) {
        return new SavingThrow(ability, dc, false, false, false, false, false, 0);
    }

    /**
     * The save that a use of {@code action} asks of {@code victim}, but for the damage at stake, which hangs on the roll. A failure
     * brings the action's effects to none but a creature that is in the fight.
     */
    public static SavingThrow askedBy(SaveAction action, Combatant victim) {
        return against(action.save(), action.dc()).ofMagic(action.spell() != null)
                .withAtStake(victim.isInTheFight() ? action.onFail().stream().map(Rider::burden) : Stream.empty(), victim);
    }

    /** The save that a control spell with this save DC asks for. */
    public static SavingThrow askedBy(SpellKind.Control spell, int dc) {
        return against(spell.save(), dc).ofMagic(true).withConditionAtStake(true).withMindAtStake(spell.condition(), spell.carrier());
    }

    /** The save that a damage spell with this save DC asks for, but for the damage at stake. */
    public static SavingThrow askedBy(SpellKind.SaveDamage spell, int dc) {
        return against(spell.save(), dc).ofMagic(true);
    }

    SavingThrow ofMagic(boolean yes) {
        return new SavingThrow(ability, dc, yes, conditionAtStake, turnAtStake, mindAtStake, concentrationAtStake, damageAtStake);
    }

    /** With a condition at stake that takes the creature's turns, or a good part of them; or with none. */
    SavingThrow withConditionAtStake(boolean yes) {
        return new SavingThrow(ability, dc, magical, yes, yes, mindAtStake, concentrationAtStake, damageAtStake);
    }

    /**
     * With these at stake: a failure brings {@code saver} all of them, but for what it is immune to, or will be on its turn before that
     * costs it anything of the turn (a barbarian that is about to rage).
     */
    SavingThrow withAtStake(Stream<Burden> burdens, Combatant saver) {
        List<Burden> all = burdens.toList();
        List<Burden> felt = all.stream().map(burden -> burden.against(saver::isImmuneOnItsTurnTo)).flatMap(Optional::stream).toList();
        return new SavingThrow(ability, dc, magical, felt.stream().anyMatch(Burden::weighsMoreThanARoll),
                felt.stream().anyMatch(Burden::takesMoreThanHalfAWalk),
                !felt.isEmpty() && all.stream().anyMatch(Burden::charmsOrFrightens),
                concentrationAtStake, damageAtStake);
    }

    /**
     * Against a spell that holds with {@code condition}, through {@code carrier} or through nothing else: with either of them Charmed
     * or Frightened it is an effect that applies that condition.
     */
    SavingThrow withMindAtStake(Condition condition, Condition carrier) {
        boolean mind = Burden.isOfTheMind(condition) || Burden.isOfTheMind(carrier);
        return new SavingThrow(ability, dc, magical, conditionAtStake, turnAtStake, mind, concentrationAtStake, damageAtStake);
    }

    SavingThrow withConcentrationAtStake() {
        return new SavingThrow(ability, dc, magical, conditionAtStake, turnAtStake, mindAtStake, true, damageAtStake);
    }

    SavingThrow withDamageAtStake(int v) {
        return new SavingThrow(ability, dc, magical, conditionAtStake, turnAtStake, mindAtStake, concentrationAtStake, v);
    }

    /**
     * Whether {@code saver} spends a use of something to roll this save again once it has failed: for a condition or a limit that takes
     * more from it than half a walk, for its concentration, and for damage above a quarter of the Hit Points it has left. A creature that has none left spends nothing.
     * That is a choice of this simulator, which has nobody to ask.
     */
    boolean isWorthAReroll(Combatant saver) {
        return saver.hp() > 0
                && (turnAtStake || concentrationAtStake || damageAtStake > SHARE_OF_HIT_POINTS_TO_BEAR * saver.hp());
    }
}
