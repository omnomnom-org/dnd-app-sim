package org.omnomnom.dnd.sim.domain.combat;

import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;

/**
 * The mark a creature has on another by its concentration (Hunter's Mark, Hex): what it adds to the creature's hits, and when
 * it can be moved. It is cast like any other spell ({@link SpellResolver}); it is gone when the concentration ends
 * ({@link Concentration#end}).
 */
final class Marks {

    private Marks() {}

    /** The mark spell the creature concentrates on; empty when it concentrates on something else or on nothing. */
    private static Optional<Spell> sustainedBy(Combatant caster) {
        if (caster.concentratingOn() == null || caster.markedTarget() == null) {
            return Optional.empty();
        }
        return caster.spells().stream()
                .filter(spell -> spell.kind() instanceof SpellKind.Mark && spell.id().equals(caster.concentratingOn()))
                .findFirst();
    }

    /**
     * The extra damage of a hit by {@code attacker} on {@code target}, if that is the creature it has marked. The seed, of
     * Hunter's Mark and of Hex: "you deal an extra 1d6 ... damage to the target whenever you hit it with an attack roll", so
     * with a weapon or with a spell, on the creature's own turn or not.
     */
    static Optional<ExtraDamage> extraDamage(Combatant attacker, Combatant target) {
        if (!target.id().equals(attacker.markedTarget())) {
            return Optional.empty();
        }
        return sustainedBy(attacker)
                .map(spell -> (SpellKind.Mark) spell.kind())
                .map(mark -> new ExtraDamage(mark.extraDamage(), mark.damageType()));
    }

    /** Whether the creature concentrates on a mark and the creature it marked is down: the mark can be moved. */
    static boolean isLoose(Combatant caster, Roster roster) {
        return sustainedBy(caster).isPresent() && roster.find(caster.markedTarget()).filter(Combatant::isConscious).isEmpty();
    }

    /**
     * Whether {@code caster} can move its mark to {@code target} now, as far as the mark is concerned. The creature it
     * marked is down. The seed, Hunter's Mark: "If the target drops to 0 Hit Points before this spell ends, you can take a
     * Bonus Action to move the mark to a new creature you can see within range."; Hex: "... you can take a Bonus Action on a
     * later turn to curse a new creature.", so it must have been down when the caster's turn began.
     */
    static boolean canMove(Combatant caster, Combatant target, TurnResources turn, FightContext ctx) {
        return isLoose(caster, ctx.roster())
                && target.side() != caster.side()
                && target.isInTheFight()
                && !caster.isCharmedBy(target)
                && sustainedBy(caster)
                        .filter(spell -> ctx.distanceFt(caster, target) <= spell.rangeFt())
                        .filter(spell -> turn.markWasLoose || !((SpellKind.Mark) spell.kind()).movedOnALaterTurnOnly())
                        .isPresent();
    }
}
