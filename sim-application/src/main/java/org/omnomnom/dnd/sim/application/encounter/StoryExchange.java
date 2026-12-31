package org.omnomnom.dnd.sim.application.encounter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Who did what to whom in the fights of one request: the links between its nodes and the deeds of each, while they are added
 * up. Nodes go by their names. Not thread-safe.
 */
final class StoryExchange {

    /** The sums of one link. */
    static final class LinkSum {
        int damage;
        int toZero;
        int kills;
        int healing;
        int raised;
        int turnsTaken;
    }

    /** The sums of one deed. */
    static final class DeedSum {
        int uses;
        int damage;
    }

    private record Pair(String from, String to) {}

    private record Named(String by, String name) {}

    private final Map<Pair, LinkSum> links = new HashMap<>();
    private final Map<Named, DeedSum> deeds = new HashMap<>();
    /** Deeds that are no plain attack, whether they have been used yet or not. */
    private final Set<Named> big = new HashSet<>();

    /** The link from one node to another; asking for it makes it, so ask only when there is something to add. */
    LinkSum link(String from, String to) {
        return links.computeIfAbsent(new Pair(from, to), k -> new LinkSum());
    }

    /** The deed of a node under this name; asking for it makes it, so ask only when there is something to add. */
    DeedSum deed(String by, String name) {
        return deeds.computeIfAbsent(new Named(by, name), k -> new DeedSum());
    }

    void big(String by, String name) {
        big.add(new Named(by, name));
    }

    /** The links, in the order of the nodes they come from and then of those they go to. */
    List<Story.Link> links(List<String> nodes) {
        Comparator<Pair> order = Comparator.<Pair>comparingInt(pair -> nodes.indexOf(pair.from()))
                .thenComparingInt(pair -> nodes.indexOf(pair.to()));
        List<Story.Link> told = new ArrayList<>();
        links.keySet().stream().sorted(order).forEach(pair -> {
            LinkSum sum = links.get(pair);
            told.add(new Story.Link(pair.from(), pair.to(), sum.damage, sum.toZero, sum.kills, sum.healing, sum.raised,
                    sum.turnsTaken));
        });
        return told;
    }

    /** The deeds, in the order of the nodes and then of their names. */
    List<Story.Deed> deeds(List<String> nodes) {
        Comparator<Named> order = Comparator.<Named>comparingInt(deed -> nodes.indexOf(deed.by())).thenComparing(Named::name);
        List<Story.Deed> told = new ArrayList<>();
        deeds.keySet().stream().sorted(order).forEach(deed -> {
            DeedSum sum = deeds.get(deed);
            told.add(new Story.Deed(deed.by(), deed.name(), sum.uses, sum.damage, big.contains(deed)));
        });
        return told;
    }
}
