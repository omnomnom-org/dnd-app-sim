package org.omnomnom.dnd.sim.domain.scenario;

import java.util.Set;

/**
 * The ids of the scenarios that were written by hand before the libraries were built by rule. They name no scenario
 * any more: a level 3 party was sent to the level 5 {@code horde}, and nothing sized any of them. The names are kept
 * so that a client that still sends one is told that it was retired and where the present ids are, instead of being
 * told only that the id is unknown. Their monsters can still be sent as an encounter's enemies.
 */
public final class RetiredScenarios {

    /** The thirteen solo and six party ids of the hand-written libraries. */
    public static final Set<String> IDS = Set.of(
            "l3-pair-goblins", "l3-single-bugbear", "l3-swarm-minions", "l3-mixed-hobgoblin", "l3-choke-gnolls",
            "l11-single-troll", "l11-pack-owlbears", "l11-swarm-wolves", "l11-mixed-troll-wolf",
            "l17-single-hezrou", "l17-elite-trex", "l17-pack-trolls", "l17-mixed-troll-owlbear",
            "horde", "mixed", "boss-young-dragon", "troll-pack", "boss-adult-dragon", "giant-pack");

    private RetiredScenarios() {}

    public static boolean isRetired(String id) {
        return IDS.contains(id);
    }
}
