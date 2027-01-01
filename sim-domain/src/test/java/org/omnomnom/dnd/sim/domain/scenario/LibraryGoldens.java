package org.omnomnom.dnd.sim.domain.scenario;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.content.ContentSource;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.testsupport.TestJson;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * What the golden file {@code golden/libraries.json} records: the budget table at the difficulties that the libraries
 * use, the roster with each monster's kind,
 * the maps as they are laid out, every scenario the rule makes for the four checkpoint levels, a lone hero and
 * parties of one to six, and the fights of each level's adventuring day. A changed scenario or a changed map anywhere
 * changes this file, and the recorder writes a changed file only under a higher {@link LibraryVersion}.
 *
 * <p>A map is recorded as its layout, not as a digest of it: a scenario names its map by id, so without the layout a
 * moved wall or start cell would change fights and leave this file as it was, and the recorder would say that the
 * rules changed. With it the file's own diff shows which cell of which map moved, as it shows which monster of which
 * scenario did.
 */
public final class LibraryGoldens {

    public static final String FILE = "libraries.json";

    static final String BUDGET = "budget";
    static final String ROSTER = "roster";
    static final String MAPS = "maps";
    static final String SOLO = "solo";
    static final String PARTY = "party";
    static final String DAY = "day";

    /** The levels the service builds libraries for, and the party sizes the encounter endpoint takes. */
    static final List<Integer> LEVELS = List.of(3, 5, 11, 17);
    static final List<Integer> PARTY_SIZES = List.of(1, 2, 3, 4, 5, 6);

    private LibraryGoldens() {}

    /** The document of {@value #FILE}. */
    public static ObjectNode document(ContentSource source) {
        return document(source, Maps.all());
    }

    /** The document as it would be if the maps were these: what a change to a map does to the file. */
    static ObjectNode document(ContentSource source, List<MapLayout> maps) {
        MonsterCatalog catalog = MonsterCatalog.load(source);
        MonsterRoster roster = MonsterRoster.load(catalog, source.xpByChallengeRating());
        ObjectNode doc = TestJson.MAPPER.createObjectNode();
        ObjectNode budget = doc.putObject(BUDGET);
        for (int level = XpBudget.MIN_LEVEL; level <= XpBudget.MAX_LEVEL; level++) {
            ObjectNode row = budget.putObject(String.valueOf(level));
            for (Difficulty d : used()) {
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
        doc.set(MAPS, maps(maps));
        ObjectNode solo = doc.putObject(SOLO);
        ObjectNode day = doc.putObject(DAY);
        ObjectNode party = doc.putObject(PARTY);
        for (int level : LEVELS) {
            solo.set(String.valueOf(level), scenarios(EncounterRule.soloLibrary(roster, level, ScenarioLibrary.difficulties(level))));
            ArrayNode fights = day.putArray(String.valueOf(level));
            ScenarioLibrary.day(ScenarioLibrary.load(catalog, source.xpByChallengeRating(), level)).forEach(s -> fights.add(s.id()));
            ObjectNode bySize = party.putObject(String.valueOf(level));
            for (int size : PARTY_SIZES) {
                bySize.set(String.valueOf(size), scenarios(EncounterRule.partyLibrary(roster, level, size, PartyScenarios.difficulties(level))));
            }
        }
        return doc;
    }

    /** The difficulties that some library of the recorded levels has, lowest first. */
    static List<Difficulty> used() {
        return LEVELS.stream()
                .flatMap(level -> Stream.concat(ScenarioLibrary.difficulties(level).stream(), PartyScenarios.difficulties(level).stream()))
                .distinct()
                .sorted()
                .toList();
    }

    /**
     * Each map as it is laid out: its size, its terrain drawn row by row from the top ({@code .} open ground,
     * {@code #} a wall, {@code ~} difficult terrain), and the cells the party and the enemies start on, in the order
     * they are filled.
     */
    static ArrayNode maps(List<MapLayout> layouts) {
        ArrayNode out = TestJson.MAPPER.createArrayNode();
        for (MapLayout layout : layouts) {
            Grid grid = layout.grid();
            ObjectNode map = out.addObject();
            map.put("id", layout.id());
            map.put("width", grid.width());
            map.put("height", grid.height());
            map.put("cellFt", grid.cellFt());
            ArrayNode terrain = map.putArray("terrain");
            for (int y = 0; y < grid.height(); y++) {
                StringBuilder row = new StringBuilder();
                for (int x = 0; x < grid.width(); x++) {
                    row.append(sign(grid, Cell.of(x, y)));
                }
                terrain.add(row.toString());
            }
            map.set("partyStarts", cells(layout.partyStarts()));
            map.set("enemyStarts", cells(layout.enemyStarts()));
        }
        return out;
    }

    private static char sign(Grid grid, Cell cell) {
        if (grid.isWall(cell)) {
            return '#';
        }
        return grid.isDifficult(cell) ? '~' : '.';
    }

    private static ArrayNode cells(List<Cell> cells) {
        ArrayNode out = TestJson.MAPPER.createArrayNode();
        cells.forEach(c -> out.addArray().add(c.x()).add(c.y()));
        return out;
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
