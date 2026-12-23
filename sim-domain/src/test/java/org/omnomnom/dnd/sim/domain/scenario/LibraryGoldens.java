package org.omnomnom.dnd.sim.domain.scenario;

import java.util.List;
import java.util.Locale;
import org.omnomnom.dnd.sim.domain.content.ContentSource;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.testsupport.TestJson;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * What the golden file {@code golden/libraries.json} records: the budget table, the roster with each monster's kind,
 * every scenario the rule makes for the four checkpoint levels, a lone hero and parties of one to six, and the fights
 * of each level's adventuring day. A changed scenario anywhere changes this file, and the recorder writes a changed file only under a higher
 * {@link LibraryVersion}.
 */
public final class LibraryGoldens {

    public static final String FILE = "libraries.json";

    static final String BUDGET = "budget";
    static final String ROSTER = "roster";
    static final String SOLO = "solo";
    static final String PARTY = "party";
    static final String DAY = "day";

    /** The levels the service builds libraries for, and the party sizes the encounter endpoint takes. */
    static final List<Integer> LEVELS = List.of(3, 5, 11, 17);
    static final List<Integer> PARTY_SIZES = List.of(1, 2, 3, 4, 5, 6);

    private LibraryGoldens() {}

    /** The document of {@value #FILE}. */
    public static ObjectNode document(ContentSource source) {
        MonsterCatalog catalog = MonsterCatalog.load(source);
        MonsterRoster roster = MonsterRoster.load(catalog, source.xpByChallengeRating());
        ObjectNode doc = TestJson.MAPPER.createObjectNode();
        ObjectNode budget = doc.putObject(BUDGET);
        for (int level = XpBudget.MIN_LEVEL; level <= XpBudget.MAX_LEVEL; level++) {
            ObjectNode row = budget.putObject(String.valueOf(level));
            for (Difficulty d : Difficulty.values()) {
                row.put(d.code(), XpBudget.perCharacter(level, d));
            }
        }
        ArrayNode monsters = doc.putArray(ROSTER);
        for (MonsterRoster.Entry e : roster.entries()) {
            ObjectNode m = monsters.addObject();
            m.put("slug", e.monster().slug());
            m.put("cr", e.monster().cr());
            m.put("xp", e.xp());
            m.put("kind", e.kind().name().toLowerCase(Locale.ROOT));
            m.put("legendary", e.legendary());
            m.put("fidelity", e.monster().fidelity().tier().code());
        }
        ObjectNode solo = doc.putObject(SOLO);
        ObjectNode day = doc.putObject(DAY);
        ObjectNode party = doc.putObject(PARTY);
        for (int level : LEVELS) {
            solo.set(String.valueOf(level), scenarios(EncounterRule.soloLibrary(roster, level, ScenarioLibrary.DIFFICULTIES)));
            ArrayNode fights = day.putArray(String.valueOf(level));
            ScenarioLibrary.day(ScenarioLibrary.load(catalog, source.xpByChallengeRating(), level)).forEach(s -> fights.add(s.id()));
            ObjectNode bySize = party.putObject(String.valueOf(level));
            for (int size : PARTY_SIZES) {
                bySize.set(String.valueOf(size), scenarios(EncounterRule.partyLibrary(roster, level, size, PartyScenarios.DIFFICULTIES)));
            }
        }
        return doc;
    }

    private static ArrayNode scenarios(List<EncounterRule.Plan> plans) {
        ArrayNode out = TestJson.MAPPER.createArrayNode();
        for (EncounterRule.Plan plan : plans) {
            ObjectNode s = out.addObject();
            s.put("id", plan.id());
            s.put("shape", plan.shape().code());
            s.put("difficulty", plan.difficulty().code());
            s.put("map", plan.mapId());
            s.put("budget", plan.budget());
            s.put("xp", plan.xp());
            ArrayNode enemies = s.putArray("enemies");
            for (EncounterRule.Group g : plan.groups()) {
                enemies.addObject().put("monster", g.monster().slug()).put("count", g.count());
            }
        }
        return out;
    }
}
