package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Picks;

/**
 * What a creature takes off itself at the end of its turns by a feature of its own ({@link Feature#removesOneAfterItsTurn}): one
 * condition, whatever gave it and however many effects do. Which one is a choice of this simulator, the one that costs it the most.
 */
final class SelfRestoration {

    /** What the log calls it. */
    private static final String NAME = "Self-Restoration";

    private SelfRestoration() {}

    /**
     * A turn of {@code c} is over, one that it lost too, and with it whatever ended by itself or by a save at the end of it. A dead
     * one does nothing more, and mostly there is nothing to take off. Returns whether an effect ended.
     */
    static boolean afterTheTurnOf(Combatant c, Effects effects, FightContext ctx) {
        if (c.dead() || c.effects().active().isEmpty()) {
            return false;
        }
        boolean any = false;
        for (Feature f : c.features()) {
            List<Condition> there = f.removesOneAfterItsTurn().stream().filter(c.effects()::isGiven).toList();
            if (!there.isEmpty()) {
                Condition worst = Picks.firstMax(there, condition -> costOf(condition, c, ctx)).orElseThrow();
                ctx.log(CombatEvent.AbilityUse.harmless(c.id(), NAME, CombatEvent.AbilityUse.NO_COST));
                any |= effects.endConditions(c, Set.of(worst), CombatEvent.ConditionChange.ENDED);
            }
        }
        return any;
    }

    /**
     * What a condition costs the creature, to be compared with another: the most when it loses its turns by it; next when it is Charmed
     * by whoever is left to fight; then a poison, with what comes with one, before a fright, which is over with whom it fears; then
     * to be Charmed by one of several.
     */
    private static int costOf(Condition condition, Combatant c, FightContext ctx) {
        if (c.effects().losesItsTurnsBy(condition)) {
            return 4;
        }
        return switch (condition) {
            case CHARMED -> ctx.roster().opponentsToFight(c).isEmpty() ? 3 : 0;
            case POISONED -> 2;
            default -> 1;
        };
    }
}
