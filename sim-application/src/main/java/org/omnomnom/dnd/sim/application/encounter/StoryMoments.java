package org.omnomnom.dnd.sim.application.encounter;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.event.FightWatch;
import org.omnomnom.dnd.sim.domain.core.Side;

/** What happened in which round of one fight, each at most once for a round. Use one per fight. */
final class StoryMoments implements StoryUses.Listener {

    private final Map<String, Combatant> fighters = new HashMap<>();
    private final UnaryOperator<String> nodeOf;
    private final Set<StoryHappenings.Key> moments = new LinkedHashSet<>();
    /** Who has had a turn to act in. */
    private final Set<String> acted = new HashSet<>();
    private int round;

    StoryMoments(List<Combatant> combatants, UnaryOperator<String> nodeOf) {
        combatants.forEach(c -> fighters.put(c.id(), c));
        this.nodeOf = nodeOf;
    }

    void round(int number) {
        round = number;
    }

    void turnCame(String who, FightWatch.TurnFate fate) {
        if (fate == FightWatch.TurnFate.LOST) {
            note(StoryHappenings.What.LOST_TURN, who);
        } else if (fate == FightWatch.TurnFate.ACTS) {
            if (acted.isEmpty()) {
                note(StoryHappenings.What.FIRST_TURN, who);
            }
            acted.add(who);
        }
    }

    /** {@code who} has been brought from above 0 Hit Points to 0, or killed outright. */
    void fell(String who) {
        if (isHero(who)) {
            note(StoryHappenings.What.WENT_DOWN, who);
            if (!acted.contains(who)) {
                note(StoryHappenings.What.DOWN_BEFORE_FIRST_TURN, who);
            }
        } else {
            note(StoryHappenings.What.ONE_BROUGHT_DOWN, who);
            String kind = nodeOf.apply(who);
            if (fighters.values().stream().noneMatch(c -> c.hp() > 0 && nodeOf.apply(c.id()).equals(kind))) {
                note(StoryHappenings.What.LAST_BROUGHT_DOWN, who);
            }
        }
    }

    void died(String who) {
        if (isHero(who)) {
            note(StoryHappenings.What.KILLED, who);
        }
    }

    void broughtBackUp(String who) {
        if (isHero(who)) {
            note(StoryHappenings.What.BROUGHT_BACK_UP, who);
        }
    }

    void bigDeed(String by, String deed) {
        moments.add(new StoryHappenings.Key(StoryHappenings.What.BIG_DEED, nodeOf.apply(by), deed, round));
    }

    /**
     * A deed that took Hit Points from every hero that stood when it began, two at least. Only a monster's use has any in
     * {@code standing}.
     */
    @Override
    public void over(StoryUses.Use use) {
        if (use.standing.size() > 1 && use.damaged.containsAll(use.standing)) {
            moments.add(new StoryHappenings.Key(StoryHappenings.What.HURT_ALL_STANDING, nodeOf.apply(use.by), use.deed, round));
        }
    }

    void ended() {
        moments.add(new StoryHappenings.Key(StoryHappenings.What.ENDED, null, null, round));
    }

    private boolean isHero(String who) {
        return fighters.get(who).side() == Side.PARTY;
    }

    private void note(StoryHappenings.What what, String who) {
        moments.add(new StoryHappenings.Key(what, nodeOf.apply(who), null, round));
    }

    Set<StoryHappenings.Key> moments() {
        return moments;
    }
}
