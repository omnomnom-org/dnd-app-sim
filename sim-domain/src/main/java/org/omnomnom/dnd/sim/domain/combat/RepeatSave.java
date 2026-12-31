package org.omnomnom.dnd.sim.domain.combat;

import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/**
 * A save the bearer of an effect repeats to end it early: at the end of each of its turns or, for an effect in two stages, once,
 * at the end of its next turn.
 *
 * @param magical a spell brought the effect ({@link SavingThrow#magical})
 * @param then the second stage: the effect that takes the place of this one when the save fails ("Second Failure"). The save is
 *     then repeated once, and not at the end of a turn that was going on when the effect came. Null for an effect that has none
 * @param onFailure what each failure of the save costs the bearer ("On a failed save, it takes 5d10 Psychic damage"); null for
 *     nothing
 */
public record RepeatSave(Ability ability, int dc, boolean endsOnSuccess, boolean magical, EffectSpec then, Toll onFailure) {

    /** Damage that a failed save brings. */
    public record Toll(Dice dice, DamageType type) {}

    /** A save repeated at the end of each turn. */
    public RepeatSave(Ability ability, int dc, boolean endsOnSuccess, boolean magical) {
        this(ability, dc, endsOnSuccess, magical, null, null);
    }

    /** The same, for an effect that no spell brought. */
    public RepeatSave(Ability ability, int dc, boolean endsOnSuccess) {
        this(ability, dc, endsOnSuccess, false);
    }

    /**
     * The same, of an effect that a spell brought: a save against magic, as is that of its second stage.
     *
     * @param concentrationOwner whose concentration holds the second stage; null for nobody's
     */
    RepeatSave ofSpell(String concentrationOwner) {
        return new RepeatSave(ability, dc, endsOnSuccess, true, then == null ? null : then.ofSpell(concentrationOwner), onFailure);
    }

    /** The same save, each failure of which costs this. */
    public RepeatSave costing(Toll toll) {
        return new RepeatSave(ability, dc, endsOnSuccess, magical, then, toll);
    }

    /** The save of the first stage of an effect that no spell brought: a success ends it, a failure brings {@code then}. */
    static RepeatSave onceOr(Ability ability, int dc, EffectSpec then) {
        return new RepeatSave(ability, dc, true, false, then, null);
    }
}
