package org.omnomnom.dnd.sim.application.encounter;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.core.Side;

/**
 * The single uses of deeds in one fight: one attack roll with a weapon, one casting, one use of an action, each with whom it
 * reached. A deed can be under way in several pieces (the rolls of a monster's spell and then what it bursts into, the swing
 * that goes on by Cleave), so a use is over only when the fight has told of it and no piece of it is under way. Use one per
 * fight.
 */
final class StoryUses {

    /** One use of a deed. */
    static final class Use {
        final String by;
        final String deed;
        /** Of two uses, the one that began first has the smaller number. */
        final int number;
        /** The heroes that stood above 0 Hit Points when it began, if a monster uses it. */
        final Set<String> standing;
        /** Those of the other side that lost Hit Points to it while it was under way. */
        final Set<String> damaged = new HashSet<>();
        /** Those of the other side that it put a condition or a hindrance on while it was under way. */
        final Set<String> held = new HashSet<>();
        boolean big;
        /** It was aimed at the other side. */
        boolean atFoe;
        private int pieces;
        private boolean told;

        private Use(String by, String deed, int number, Set<String> standing) {
            this.by = by;
            this.deed = deed;
            this.number = number;
            this.standing = standing;
        }
    }

    /** Hears of every use that is over. */
    interface Listener {
        void over(Use use);
    }

    private final Map<String, Combatant> fighters = new HashMap<>();
    private final List<Combatant> heroes;
    private final List<Listener> listeners;
    /** The uses that are not over, the first begun first. */
    private final List<Use> open = new ArrayList<>();
    /** The pieces under way, the latest first. */
    private final Deque<Use> underWay = new ArrayDeque<>();
    /** Who has just aimed something at the other side that has not begun yet. */
    private String aiming;
    private int number;

    StoryUses(List<Combatant> combatants, Listener... listeners) {
        combatants.forEach(c -> fighters.put(c.id(), c));
        this.heroes = combatants.stream().filter(c -> c.side() == Side.PARTY).toList();
        this.listeners = List.of(listeners);
    }

    void aimedAtFoes(String by) {
        aiming = by;
    }

    void aimed(String by, String at) {
        Use use = underWay.peek();
        if (use != null && use.by.equals(by) && foes(by, at)) {
            use.atFoe = true;
        }
    }

    void begins(String by, String deed, boolean big) {
        Use use = find(by, deed);
        if (use == null) {
            use = start(by, deed);
        }
        if (by.equals(aiming)) {
            use.atFoe = true;
            aiming = null;
        }
        use.big |= big;
        use.pieces++;
        underWay.push(use);
    }

    void ends() {
        Use use = underWay.pop();
        use.pieces--;
        if (use.told) {
            closeIfDone(use);
        }
    }

    /** The fight has told of a use: an attack roll counted, a casting or a use of an action logged. */
    void told(String by, String deed) {
        Use use = find(by, deed);
        if (use != null) {
            use.told = true;
            closeIfDone(use);
        }
    }

    /** Whether a use of this that is no plain attack is under way or not yet told of. */
    boolean isBig(String by, String deed) {
        Use use = find(by, deed);
        return use != null && use.big;
    }

    void hurt(String source, String target) {
        for (Use use : underWay) {
            if (use.by.equals(source) && foes(source, target)) {
                use.damaged.add(target);
            }
        }
    }

    void tookHold(String by, String on) {
        for (Use use : underWay) {
            if (use.by.equals(by) && foes(by, on)) {
                use.held.add(on);
            }
        }
    }

    /** What has not been told of by now will not be: a turn or a round is over. */
    void flush() {
        aiming = null;
        if (open.isEmpty()) {
            return;
        }
        List<Use> done = open.stream().filter(use -> use.pieces == 0).toList();
        open.removeAll(done);
        done.forEach(this::announce);
    }

    private Use start(String by, String deed) {
        Use use = new Use(by, deed, number++, standingHeroesFacing(by));
        open.add(use);
        return use;
    }

    private Use find(String by, String deed) {
        for (Use use : open) {
            if (use.by.equals(by) && use.deed.equals(deed)) {
                return use;
            }
        }
        return null;
    }

    private void closeIfDone(Use use) {
        if (use.pieces == 0) {
            open.remove(use);
            announce(use);
        }
    }

    private void announce(Use use) {
        listeners.forEach(listener -> listener.over(use));
    }

    private boolean foes(String one, String other) {
        return fighters.get(one).side() != fighters.get(other).side();
    }

    private Set<String> standingHeroesFacing(String by) {
        if (fighters.get(by).side() == Side.PARTY) {
            return Set.of();
        }
        Set<String> standing = new HashSet<>();
        for (Combatant hero : heroes) {
            if (hero.hp() > 0 && !hero.dead()) {
                standing.add(hero.id());
            }
        }
        return standing;
    }
}
