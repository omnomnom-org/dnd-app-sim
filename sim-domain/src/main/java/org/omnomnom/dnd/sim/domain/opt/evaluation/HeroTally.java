package org.omnomnom.dnd.sim.domain.opt.evaluation;

import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventSink;
import org.omnomnom.dnd.sim.domain.content.feature.RelentlessEnduranceFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RelentlessRageFeature;

/**
 * Accumulates one combatant's contribution to a fight as events arrive, so the optimizer's hot path never allocates
 * an event log. Not thread-safe; use one per run.
 */
final class HeroTally implements EventSink {

    /** What a hero drops with and rises by: the rise is no healing. */
    private static final Set<String> STANDS = Set.of(RelentlessRageFeature.NAME, RelentlessEnduranceFeature.NAME);

    private final String id;
    private double taken;
    private double healing;
    private int denied;
    private int buffAssists;
    private double boosted;
    /** The last event was the hero's Relentless Rage or Endurance: a rise that follows is what it stands up with. */
    private boolean standsUp;

    HeroTally(String id) {
        this.id = id;
    }

    @Override
    public void accept(CombatEvent event) {
        boolean rises = standsUp;
        standsUp = event instanceof CombatEvent.AbilityUse u && u.source().equals(id) && STANDS.contains(u.ability());
        switch (event) {
            case CombatEvent.Attack a when a.attacker().equals(id) -> taken += a.taken();
            case CombatEvent.Opportunity o when o.attacker().equals(id) -> taken += o.taken();
            case CombatEvent.SpellCast s when s.caster().equals(id) -> {
                taken += s.taken();
                healing += s.healing();
            }
            case CombatEvent.AbilityUse u when u.source().equals(id) -> taken += u.taken();
            case CombatEvent.Heal h when h.source().equals(id) -> healing += rises ? 0 : h.amount(); // Lay on Hands
            case CombatEvent.ControlDenied c when c.source().equals(id) -> denied++;
            case CombatEvent.BuffBoost b when b.source().equals(id) -> {
                buffAssists++;
                boosted += b.taken();
            }
            default -> {
                // every other event carries nothing to tally
            }
        }
    }

    /**
     * The Hit Points its attacks, opportunity attacks, spells and abilities took away, temporary ones included. Damage beyond
     * what a target had left counts for nothing: it brought nobody nearer to the end of the fight.
     */
    double taken() {
        return taken;
    }

    /**
     * Healing from spells and Lay on Hands. The Hit Points a hero stands up with by Relentless Rage or Relentless Endurance are
     * none: they would make a supporter of whoever drops most often.
     */
    double healing() {
        return healing;
    }

    /** Enemy actions denied through control conditions. */
    int actionsDenied() {
        return denied;
    }

    /** Attack rolls the hero's buffs added to, whatever came of them, and attacks its Haste gave: how many there were. */
    int buffAssists() {
        return buffAssists;
    }

    /** The Hit Points those attacks took away that would have missed without the buff, and those of the attacks Haste gave. */
    double boosted() {
        return boosted;
    }
}
