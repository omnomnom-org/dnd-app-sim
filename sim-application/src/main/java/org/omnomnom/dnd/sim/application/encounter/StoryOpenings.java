package org.omnomnom.dnd.sim.application.encounter;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.FightWatch;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.core.Side;

/**
 * The {@link Story.Fact facts} of one fight: whose turn came before whose, and what each node opened with. Use one per
 * fight.
 */
final class StoryOpenings implements StoryUses.Listener {

    private final List<Combatant> fighters;
    private final UnaryOperator<String> nodeOf;
    /** The spells by which a creature marks another, by the creature. */
    private final Map<String, Set<String>> marks;
    private final Set<StoryFacts.Key> facts = new LinkedHashSet<>();
    /** The nodes of which one has had its first turn to act in. */
    private final Set<String> opened = new HashSet<>();
    /** Who is acting in the first such turn of its node; null in every other turn. */
    private String opener;
    private StoryUses.Use opening;

    StoryOpenings(List<Combatant> fighters, UnaryOperator<String> nodeOf) {
        this.fighters = fighters;
        this.nodeOf = nodeOf;
        this.marks = fighters.stream().collect(Collectors.toMap(Combatant::id, StoryOpenings::marksOf));
    }

    private static Set<String> marksOf(Combatant c) {
        return c.spells().stream()
                .filter(spell -> spell.kind() instanceof SpellKind.Mark)
                .map(Spell::name)
                .collect(Collectors.toSet());
    }

    /**
     * The order of the turns, which Initiative fixes before anything is done: a hero comes before a kind of monster when its
     * turn comes before the first of any of that kind, whether or not the fight lasts as long as either.
     */
    void order(List<CombatEvent.Initiative.Entry> order) {
        List<String> ids = order.stream().map(CombatEvent.Initiative.Entry::id).toList();
        for (Combatant hero : fighters) {
            if (hero.side() != Side.PARTY) {
                continue;
            }
            int mine = ids.indexOf(hero.id());
            Set<String> earlier = ids.subList(0, mine).stream().map(nodeOf).collect(Collectors.toSet());
            fighters.stream()
                    .filter(c -> c.side() != Side.PARTY)
                    .map(c -> nodeOf.apply(c.id()))
                    .filter(kind -> !earlier.contains(kind))
                    .forEach(kind -> facts.add(new StoryFacts.Key(StoryFacts.Kind.BEFORE, nodeOf.apply(hero.id()), kind)));
        }
    }

    /** A turn has come; the one before it is over. */
    void turnCame(String who, FightWatch.TurnFate fate) {
        settle();
        if (fate == FightWatch.TurnFate.ACTS && opened.add(nodeOf.apply(who))) {
            opener = who;
        }
    }

    @Override
    public void over(StoryUses.Use use) {
        boolean theOpeners = use.by.equals(opener) && use.atFoe && !marks.get(use.by).contains(use.deed);
        if (theOpeners && (opening == null || use.number < opening.number)) {
            opening = use;
        }
    }

    /** The turn is over: what opened it is settled. */
    void settle() {
        if (opening != null) {
            String node = nodeOf.apply(opening.by);
            facts.add(new StoryFacts.Key(StoryFacts.Kind.OPEN, node, opening.deed));
            Set<String> reached = new HashSet<>(opening.damaged);
            reached.addAll(opening.held);
            if (!reached.isEmpty()) {
                facts.add(new StoryFacts.Key(StoryFacts.Kind.LANDED, node, opening.deed));
            }
            if (reached.size() > 1) {
                facts.add(new StoryFacts.Key(StoryFacts.Kind.CAUGHT2, node, opening.deed));
            }
        }
        opener = null;
        opening = null;
    }

    /** What was so in this fight, each at most once; ask when it is over. */
    Set<StoryFacts.Key> facts() {
        settle();
        return facts;
    }
}
