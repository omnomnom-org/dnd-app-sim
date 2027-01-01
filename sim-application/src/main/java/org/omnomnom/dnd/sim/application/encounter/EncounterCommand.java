package org.omnomnom.dnd.sim.application.encounter;

import java.util.List;

/**
 * Simulate one encounter, possibly many times. Exactly one of {@code enemies}, {@code scenarioId} or
 * {@code challenge} is given.
 *
 * @param level the level of every party member that names none, and the one a scenario library is picked by; null only
 *     where every member names its own and the enemies are listed
 * @param enemies monster groups, or null
 * @param scenarioId a library scenario id, or null
 * @param mapId a map id, or null for the default (open field for one hero, the party field for more)
 * @param seed null to have the server draw one
 * @param challenge the size of fight to pick monsters for, or null
 * @param story whether the answer also tells what the fights were like ({@link Story})
 * @param storyFights fights that the answer tells round by round ({@link ToldFight}); empty for none
 */
public record EncounterCommand(
        Integer level,
        List<PartyMemberSpec> party,
        List<EnemyGroup> enemies,
        String scenarioId,
        String mapId,
        int runs,
        Long seed,
        int roundCap,
        boolean includeLog,
        int logRun,
        ChallengeSpec challenge,
        boolean story,
        List<FightPick> storyFights) {

    public static final int DEFAULT_ROUND_CAP = 50;

    public EncounterCommand {
        storyFights = storyFights == null ? List.of() : List.copyOf(storyFights);
    }

    /** A request that asks for no fight told round by round. */
    public EncounterCommand(Integer level, List<PartyMemberSpec> party, List<EnemyGroup> enemies, String scenarioId, String mapId,
            int runs, Long seed, int roundCap, boolean includeLog, int logRun, ChallengeSpec challenge, boolean story) {
        this(level, party, enemies, scenarioId, mapId, runs, seed, roundCap, includeLog, logRun, challenge, story, List.of());
    }

    /** A request that asks for no story. */
    public EncounterCommand(Integer level, List<PartyMemberSpec> party, List<EnemyGroup> enemies, String scenarioId, String mapId,
            int runs, Long seed, int roundCap, boolean includeLog, int logRun, ChallengeSpec challenge) {
        this(level, party, enemies, scenarioId, mapId, runs, seed, roundCap, includeLog, logRun, challenge, false);
    }

    /** A request that names its enemies or its scenario. */
    public EncounterCommand(Integer level, List<PartyMemberSpec> party, List<EnemyGroup> enemies, String scenarioId, String mapId,
            int runs, Long seed, int roundCap, boolean includeLog, int logRun) {
        this(level, party, enemies, scenarioId, mapId, runs, seed, roundCap, includeLog, logRun, null);
    }

    /** This request with these enemies in place of its challenge. */
    EncounterCommand withEnemies(List<EnemyGroup> picked) {
        return new EncounterCommand(
                level, party, picked, scenarioId, mapId, runs, seed, roundCap, includeLog, logRun, null, story, storyFights);
    }

    public record EnemyGroup(String monsterSlug, int count) {}
}
