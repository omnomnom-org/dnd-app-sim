package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.core.Picks;
import org.omnomnom.dnd.sim.domain.grid.Passage;

/**
 * The rules of movement that planning a walk and walking it share: what another creature's cell is to a mover, which
 * opponents strike at a creature that walks out of their reach, and what they strike with. They are kept here, and
 * nowhere else, so that a rule is changed in one place.
 */
final class MovementRules {

    private MovementRules() {}

    /**
     * How {@code mover} may cross the grid right now. Every other creature that is not dead occupies its cell, and
     * nobody may stop on an occupied cell. Whether the mover may pass through it is decided here and only here:
     *
     * <ul>
     *   <li>an ally's cell is passed freely;</li>
     *   <li>the cell of an opponent that is unconscious or Incapacitated is passed at double cost;</li>
     *   <li>the cell of any other opponent may not be entered.</li>
     * </ul>
     *
     * <p>A dead creature is no obstacle. A creature standing on a wall or off the grid is the caller's error and is
     * refused by the passage: {@link Encounter} lets no fight start that way.
     */
    static Passage passageFor(FightContext ctx, Combatant mover) {
        Passage.Builder marks = Passage.builder(ctx.grid());
        ctx.roster().forEach(other -> {
            if (other == mover || other.dead()) {
                return;
            }
            if (other.side() == mover.side()) {
                marks.shared(other.position());
            } else if (!other.isConscious() || Conditions.isIncapacitated(other)) {
                marks.sharedSlow(other.position());
            } else {
                marks.blocked(other.position());
            }
        });
        return marks.build();
    }

    /**
     * The attack {@code c} makes as an opportunity attack: the strongest of the melee attacks it can make right now
     * (a Wild Shape form strikes with the form's attack), the first of equals; empty when it has none.
     */
    static Optional<AttackProfile> opportunityWeapon(Combatant c) {
        List<AttackProfile> melee = new ArrayList<>();
        for (AttackProfile attack : c.activeAttacks()) {
            if (attack.kind() == AttackKind.MELEE) {
                melee.add(attack);
            }
        }
        return Picks.firstMax(melee, AttackProfile::averageDamage);
    }

    /**
     * The opponents that would strike at {@code mover} if it walked out of their reach now, in roster order: each
     * one that can take a reaction (so is conscious and not Incapacitated), has not used its reaction this round and
     * has a melee attack. Every walk provokes; a teleport is not a walk and never asks.
     *
     * <p>Whatever later lets a creature move without provoking (Disengage, Flyby) belongs here, as a reason for this
     * list to be empty or shorter.
     */
    static List<Threat> threatsTo(FightContext ctx, Combatant mover) {
        List<Threat> threats = new ArrayList<>();
        ctx.roster().forEach(other -> {
            if (other.side() != mover.side() && ctx.reactions().available(other) && Conditions.canReact(other)) {
                opportunityWeapon(other).ifPresent(weapon -> threats.add(new Threat(other, weapon)));
            }
        });
        return threats;
    }
}
