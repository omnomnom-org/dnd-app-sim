package org.omnomnom.dnd.sim.application.encounter;

import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.FightWatch;

/**
 * What one fight remembers until it is over: its {@link Story.Fact facts} and what happened in which round. It is told by
 * the {@link StoryWatch} of the fight, and passes no event on. Use one per fight.
 */
final class StoryMemory implements FightWatch {

    private final StoryOpenings openings;
    private final StoryMoments moments;
    private final StoryUses uses;

    StoryMemory(List<Combatant> fighters, UnaryOperator<String> nodeOf) {
        this.openings = new StoryOpenings(fighters, nodeOf);
        this.moments = new StoryMoments(fighters, nodeOf);
        this.uses = new StoryUses(fighters, openings, moments);
    }

    @Override
    public void accept(CombatEvent event) {
        switch (event) {
            case CombatEvent.Initiative(var order) -> openings.order(order);
            case CombatEvent.Round(var number) -> {
                uses.flush();
                moments.round(number);
            }
            case CombatEvent.Death(var id) -> moments.died(id);
            case CombatEvent.End ignored -> {
                uses.flush();
                moments.ended();
            }
            case CombatEvent.SpellCast cast -> told(cast.caster(), cast.spell(), cast.slotLevel() > 0);
            // What costs nothing is a passive, or what an earlier deed costs somebody later: no use of anything.
            case CombatEvent.AbilityUse use when !CombatEvent.AbilityUse.NO_COST.equals(use.cost()) ->
                told(use.source(), use.ability(), false);
            default -> {
                // Nothing to remember.
            }
        }
    }

    private void told(String by, String deed, boolean big) {
        if (big || uses.isBig(by, deed)) {
            moments.bigDeed(by, deed);
        }
        uses.told(by, deed);
    }

    @Override
    public void used(String by, String deed, boolean big) {
        if (big) {
            moments.bigDeed(by, deed);
        }
        uses.told(by, deed);
    }

    @Override
    public void turnCame(String who, TurnFate fate) {
        uses.flush();
        openings.turnCame(who, fate);
        moments.turnCame(who, fate);
    }

    @Override
    public void turnEnded(String who) {
        uses.flush();
        openings.settle();
    }

    @Override
    public void aimed(String by, String at) {
        uses.aimed(by, at);
    }

    @Override
    public void aimedAtFoes(String by) {
        uses.aimedAtFoes(by);
    }

    @Override
    public void deedBegins(String by, String deed, boolean big) {
        uses.begins(by, deed, big);
    }

    @Override
    public void deedEnds() {
        uses.ends();
    }

    @Override
    public void tookHold(String by, String on) {
        uses.tookHold(by, on);
    }

    @Override
    public void hurt(String source, String target, int lost, boolean toZero, boolean died) {
        // A hit that is deflected, or that Temporary Hit Points take whole, has reached nobody.
        if (lost > 0) {
            uses.hurt(source, target);
        }
        if (toZero) {
            moments.fell(target);
        }
    }

    @Override
    public void healed(String healer, String target, int amount, boolean wasDown) {
        if (wasDown && amount > 0) {
            moments.broughtBackUp(target);
        }
    }

    Set<StoryFacts.Key> facts() {
        uses.flush();
        return openings.facts();
    }

    Set<StoryHappenings.Key> moments() {
        return moments.moments();
    }
}
