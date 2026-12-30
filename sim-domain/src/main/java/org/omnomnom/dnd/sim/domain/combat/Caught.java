package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.List;

/**
 * Whom an area catches with a certain aim. An area makes no difference between the sides ("each creature in a 30-foot Cone"), but
 * whoever uses it does: it is used on opponents that are in the fight, and what it does to anybody else comes with that.
 * Each of the three groups is in roster order.
 *
 * @param victims the opponents of the user that are in the fight; an area that catches none of them is not used
 * @param fallen its opponents that lie at 0 Hit Points or stand there as stone: an area hurts them too
 * @param friends those of the user's own side, in the fight or not, and the user itself if it stands in the area
 */
public record Caught(List<Combatant> victims, List<Combatant> fallen, List<Combatant> friends) {

    static final Caught NOBODY = new Caught(List.of(), List.of(), List.of());

    public Caught {
        victims = List.copyOf(victims);
        fallen = List.copyOf(fallen);
        friends = List.copyOf(friends);
    }

    /** These alone, opponents that a use has been aimed at one by one. */
    static Caught only(List<Combatant> victims) {
        return new Caught(victims, List.of(), List.of());
    }

    /** All of these, sorted by what they are to {@code user}. */
    static Caught of(Combatant user, List<Combatant> there) {
        List<Combatant> victims = new ArrayList<>();
        List<Combatant> fallen = new ArrayList<>();
        List<Combatant> friends = new ArrayList<>();
        for (Combatant c : there) {
            if (c.side() == user.side()) {
                friends.add(c);
            } else if (c.isInTheFight()) {
                victims.add(c);
            } else {
                fallen.add(c);
            }
        }
        return new Caught(victims, fallen, friends);
    }

    /** The same without some of the friends. */
    Caught without(List<Combatant> spared) {
        return spared.isEmpty() ? this : new Caught(victims, fallen, friends.stream().filter(friend -> !spared.contains(friend)).toList());
    }

    /** Whether there is an opponent among them, in the fight or not. */
    boolean hasOpponents() {
        return !victims.isEmpty() || !fallen.isEmpty();
    }

    boolean isNobody() {
        return !hasOpponents() && friends.isEmpty();
    }
}
