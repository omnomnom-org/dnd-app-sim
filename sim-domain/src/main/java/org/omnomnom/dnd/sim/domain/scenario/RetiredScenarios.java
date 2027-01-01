package org.omnomnom.dnd.sim.domain.scenario;

import java.util.Set;

/**
 * The ids of the scenarios that were in a library once and are in none now. Some were written by hand before the
 * libraries were built by rule: a level 3 party was sent to the level 5 {@code horde}, and nothing sized any of them.
 * The others were built by the rule, at a difficulty that their level has no longer. The names are kept so that a client
 * that still sends one is told that it was retired and where the present ids are, instead of being told only that the
 * id is unknown. Their monsters can still be sent as an encounter's enemies. An adventuring day of level 17 still plays
 * the fights of that level's four Easy ids ({@link ScenarioLibrary#day}); they are in no library, so nobody asks for one.
 */
public final class RetiredScenarios {

    /**
     * The thirteen solo and six party ids of the hand-written libraries, then the party ids of level 5, 11 and 17 at
     * Moderate and the solo ids of level 17 at Easy.
     */
    public static final Set<String> IDS = Set.of(
            "l3-pair-goblins", "l3-single-bugbear", "l3-swarm-minions", "l3-mixed-hobgoblin", "l3-choke-gnolls",
            "l11-single-troll", "l11-pack-owlbears", "l11-swarm-wolves", "l11-mixed-troll-wolf",
            "l17-single-hezrou", "l17-elite-trex", "l17-pack-trolls", "l17-mixed-troll-owlbear",
            "horde", "mixed", "boss-young-dragon", "troll-pack", "boss-adult-dragon", "giant-pack",
            "party-l5-pack-moderate", "party-l5-swarm-moderate", "party-l5-mixed-moderate",
            "party-l11-pack-moderate", "party-l11-swarm-moderate", "party-l11-mixed-moderate",
            "party-l17-pack-moderate", "party-l17-swarm-moderate", "party-l17-mixed-moderate",
            "solo-l17-single-easy", "solo-l17-pack-easy", "solo-l17-swarm-easy", "solo-l17-mixed-easy");

    private RetiredScenarios() {}

    public static boolean isRetired(String id) {
        return IDS.contains(id);
    }
}
