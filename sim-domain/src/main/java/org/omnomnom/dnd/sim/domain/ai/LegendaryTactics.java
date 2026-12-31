package org.omnomnom.dnd.sim.domain.ai;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.DoubleSupplier;
import java.util.function.ToDoubleFunction;
import org.omnomnom.dnd.sim.domain.combat.Aim;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Conditions;
import org.omnomnom.dnd.sim.domain.combat.Outlook;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SelfSpell;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Picks;
import org.omnomnom.dnd.sim.domain.grid.Area;

/**
 * What the options of its legendary actions are worth to a boss, by the measures of its own turn: an attack counts what it does
 * times its chance to hit ({@link Footing}), a save action what {@link SaveActionTactics#worth} says of each opponent that it catches,
 * and neither counts more than a creature has left. So a dragon breathes on its turn and casts between those of others by one scale.
 *
 * <p>A boss that hides behind a spell of its own weighs one thing more. What it does would end that ("The spell ends early immediately
 * after the target makes an attack roll, deals damage, or casts a spell"), and an option has to be worth more than what the
 * hiding still spares it ({@link #sparedByHiding}).
 */
final class LegendaryTactics {

    private LegendaryTactics() {}

    static double worthOf(Outlook outlook, AttackProfile attack, Combatant target) {
        return Math.min(expected(outlook, attack, target), target.hp()) - givenAwayByADeed(outlook);
    }

    private static double expected(Outlook outlook, AttackProfile attack, Combatant target) {
        return Footing.outsideItsTurn(outlook).against(target).worth(outlook.self(), attack);
    }

    /** Whom an attack goes at: whom it takes the greatest share from of what it has left, the first of equals. A sleeper is let lie. */
    static List<Combatant> inOrder(Outlook outlook, AttackProfile attack, List<Combatant> opponents) {
        return TacticalPolicy.worthAttacking(opponents).stream()
                .sorted(Comparator.comparingDouble(o -> -expected(outlook, attack, o) / o.hp())).toList();
    }

    /**
     * What an option is worth ends at what a victim has left. Whom it goes at does not: a spell for one creature goes at whom it takes
     * the most from, and one that is cast for its damage, like an attack, at whom it takes the greatest share from of what it has left.
     * A sleeper is let lie.
     */
    static Optional<Aim> bestAim(Outlook outlook, SaveAction action) {
        ToDoubleFunction<Combatant> worth = victim -> SaveActionTactics.worth(outlook, action, victim);
        Optional<Aim> best = action.area() instanceof Area.Single each
                ? atCreatures(outlook, action, each.creatures(), worth)
                : Aim.best(outlook, action, worth, friend -> SaveActionTactics.harm(outlook, action, friend));
        return action.givesItsUserAway() ? best.map(aim -> aim.less(givenAwayByADeed(outlook))) : best;
    }

    private static Optional<Aim> atCreatures(Outlook outlook, SaveAction action, int most, ToDoubleFunction<Combatant> worth) {
        List<Combatant> awake = TacticalPolicy.worthAttacking(outlook.enemies());
        ToDoubleFunction<Combatant> taken = victim -> SaveActionTactics.worthWhateverItHasLeft(outlook, action, victim);
        ToDoubleFunction<Combatant> share = victim -> taken.applyAsDouble(victim) / victim.hp();
        return Aim.atCreatures(outlook, action, most, isForItsDamage(action) ? share : taken,
                victim -> awake.contains(victim) ? worth.applyAsDouble(victim) : 0);
    }

    /**
     * Whether the action is there to bring somebody down. One that keeps its victim from acting is not, whatever damage it does beside:
     * nearly all it is worth is the turns that it denies, and Hit Points say nothing about those (the gold dragons' Banish).
     */
    private static boolean isForItsDamage(SaveAction action) {
        return action.dealsDamage() && !SaveActionTactics.incapacitates(action);
    }

    /** A spell that makes its caster Invisible is worth what that spares it; not while it concentrates on another, or is Invisible. */
    static double worthOf(Outlook outlook, SelfSpell spell) {
        Combatant self = outlook.self();
        boolean another = spell.mark().concentration() && self.concentratingOn() != null;
        boolean hides = spell.effect().conditions().contains(Condition.INVISIBLE) && !spell.effect().isNothingNewTo(self);
        return hides && !another ? sparedByHiding(outlook) : 0;
    }

    /**
     * On the creature's own turn: spend the action on the best of its spells on itself, if that is worth something and strictly more
     * than whatever else the action could do.
     */
    static boolean castOnItself(TurnApi api, DoubleSupplier otherwise) {
        Optional<SelfSpell> best = Picks.firstMax(api.self().spec().selfSpells(), spell -> worthOf(api, spell));
        double worth = best.map(spell -> worthOf(api, spell)).orElse(0.0);
        return worth > 0 && worth > otherwise.getAsDouble() && api.castOnItself(best.get());
    }

    /** What a deed would cost a creature that hides behind a spell of its own; 0 for any other. */
    private static double givenAwayByADeed(Outlook outlook) {
        return outlook.self().isHiddenUntilItActs() ? sparedByHiding(outlook) : 0;
    }

    /**
     * What being Invisible spares a creature until its next turn: two fifths of the attacks, with a weapon or a spell, of each opponent
     * that still has a turn before that and can act on it. A spell that asks for a saving throw finds it all the same.
     */
    private static double sparedByHiding(Outlook outlook) {
        double attacks = 0;
        for (Combatant opponent : outlook.enemies()) {
            if (Conditions.canAct(opponent) && outlook.actsBefore(opponent, outlook.self())) {
                attacks += TacticalPolicy.worthOfItsAttacks(opponent, outlook.self());
            }
        }
        return attacks * SaveActionTactics.SHARE_HINDERED;
    }
}
