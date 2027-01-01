package org.omnomnom.dnd.sim.domain.scenario;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.testsupport.GoldenFile;
import org.omnomnom.dnd.sim.testsupport.GoldenStamp;
import org.omnomnom.dnd.sim.testsupport.TestJson;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Compares the scenario libraries with the golden file {@code golden/libraries.json}: the budget table, the roster,
 * the maps and every scenario for a lone hero and for parties of one to six at the four checkpoint levels. A scenario
 * or a map that changes fails here, and the recorder writes the changed file only under a higher library version.
 */
class LibraryGoldenTest {

    private static final String EVAL = "eval.json";

    static SqliteContentSource source;
    static JsonNode recorded;
    static JsonNode now;

    @BeforeAll
    static void open() {
        source = SqliteContentSource.open();
        recorded = GoldenFile.load(LibraryGoldens.FILE);
        now = LibraryGoldens.document(source);
    }

    @AfterAll
    static void close() {
        source.close();
    }

    @Test
    void theLibrariesAreTheRecordedOnes() {
        for (String part : now.propertyNames()) {
            GoldenFile.assertMatches(LibraryGoldens.FILE, part, recorded.get(part), now.get(part));
        }
        // Nothing recorded that the libraries no longer hold.
        assertThat(recorded.propertyNames()).containsExactlyInAnyOrderElementsOf(concat(GoldenStamp.MEMBER, now.propertyNames()));
    }

    private static Set<String> concat(String first, Iterable<String> rest) {
        Set<String> out = new HashSet<>();
        out.add(first);
        rest.forEach(out::add);
        return out;
    }

    private static JsonNode map(JsonNode maps, String id) {
        return maps.valueStream().filter(m -> m.get("id").asString().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void aMapIsRecordedAsItIsLaidOut() {
        JsonNode maps = now.get(LibraryGoldens.MAPS);
        assertThat(maps.valueStream().map(m -> m.get("id").asString()))
                .containsExactly(Maps.OPEN_FIELD_ID, Maps.CORRIDOR_CHOKEPOINT_ID, Maps.PARTY_FIELD_ID);
        JsonNode corridor = map(maps, Maps.CORRIDOR_CHOKEPOINT_ID);
        assertThat(corridor.get("width").asInt()).isEqualTo(16);
        assertThat(corridor.get("height").asInt()).isEqualTo(9);
        assertThat(corridor.get("cellFt").asInt()).isEqualTo(5);
        // A wall down column 8 with its one door in row 4.
        assertThat(corridor.get("terrain").valueStream().map(JsonNode::asString).toList()).hasSize(9)
                .allSatisfy(row -> assertThat(row).hasSize(16))
                .element(4).isEqualTo("................");
        assertThat(corridor.get("terrain").get(0).asString()).isEqualTo("........#.......")
                .isEqualTo(corridor.get("terrain").get(8).asString());
        assertThat(corridor.get("partyStarts")).hasToString("[[6,4]]");
        assertThat(corridor.get("enemyStarts")).hasSize(6).first().hasToString("[12,4]");
        JsonNode field = map(maps, Maps.PARTY_FIELD_ID);
        assertThat(field.get("partyStarts")).hasSize(6).first().hasToString("[1,5]");
        assertThat(field.get("enemyStarts")).hasSize(30);
        assertThat(field.get("terrain").valueStream().map(JsonNode::asString)).hasSize(14).containsOnly(".".repeat(22));
        // Difficult terrain has a sign of its own.
        MapLayout rough = new MapLayout("rough", Grid.builder(3, 1).difficult(Cell.of(1, 0)).wall(Cell.of(2, 0)).build(), List.of(Cell.of(0, 0)), List.of());
        assertThat(LibraryGoldens.maps(List.of(rough)).get(0).get("terrain")).hasToString("[\".~#\"]");
    }

    private static List<MapLayout> with(MapLayout changed) {
        return Maps.all().stream().map(m -> m.id().equals(changed.id()) ? changed : m).toList();
    }

    /** One cell of one map, each way a map can change: the hero's start, an enemy's start, a wall, the ground. */
    private static List<MapLayout> mapsChangedByOneCell() {
        MapLayout field = Maps.OPEN_FIELD;
        MapLayout party = Maps.PARTY_FIELD;
        List<Cell> enemies = new ArrayList<>(party.enemyStarts());
        enemies.set(enemies.size() - 1, Cell.of(17, 11));
        return List.of(
                new MapLayout(field.id(), field.grid(), List.of(Cell.of(1, 5)), field.enemyStarts()),
                new MapLayout(party.id(), party.grid(), party.partyStarts(), enemies),
                new MapLayout(field.id(), Grid.builder(16, 12).wall(Cell.of(7, 6)).build(), field.partyStarts(), field.enemyStarts()),
                new MapLayout(field.id(), Grid.builder(16, 12).difficult(Cell.of(7, 6)).build(), field.partyStarts(), field.enemyStarts()));
    }

    /**
     * A scenario names its map by id, so a changed layout used to leave this file as it was: the evaluations moved and
     * the recorder said that the rules had changed. A map is part of the libraries. With its layout recorded, a map
     * changed by one cell changes the libraries, and the refusal names the library version.
     */
    @Test
    void aMapChangedByOneCellIsRefusedAsAChangeToTheLibraries(@TempDir Path directory) throws Exception {
        ObjectNode evaluation = TestJson.MAPPER.createObjectNode().put("winRate", 50);
        GoldenStamp.writeAll(directory, List.of(new GoldenStamp.Entry(EVAL, evaluation, GoldenStamp.Content.OUTCOMES),
                new GoldenStamp.Entry(LibraryGoldens.FILE, LibraryGoldens.document(source), GoldenStamp.Content.LIBRARIES)));
        String libraries = Files.readString(directory.resolve(LibraryGoldens.FILE));
        // The evaluations that are played on a map move with it.
        ObjectNode evaluationOnTheChangedMap = TestJson.MAPPER.createObjectNode().put("winRate", 60);
        List<MapLayout> changedMaps = mapsChangedByOneCell();
        assertThat(changedMaps).hasSize(4);
        for (MapLayout changed : changedMaps) {
            List<GoldenStamp.Entry> entries = List.of(new GoldenStamp.Entry(EVAL, evaluationOnTheChangedMap, GoldenStamp.Content.OUTCOMES),
                    new GoldenStamp.Entry(LibraryGoldens.FILE, LibraryGoldens.document(source, with(changed)), GoldenStamp.Content.LIBRARIES));
            assertThatThrownBy(() -> GoldenStamp.writeAll(directory, entries)).as(changed.id())
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(LibraryGoldens.FILE + ": the scenario libraries changed. Raise LibraryVersion.CURRENT above "
                            + LibraryVersion.CURRENT)
                    .hasMessageNotContaining("RulesVersion");
        }
        assertThat(Files.readString(directory.resolve(LibraryGoldens.FILE))).isEqualTo(libraries);
        // The maps as they are give the file as it is: nothing to refuse.
        GoldenStamp.writeAll(directory, List.of(new GoldenStamp.Entry(LibraryGoldens.FILE, LibraryGoldens.document(source, Maps.all()),
                GoldenStamp.Content.LIBRARIES)));
        assertThat(Files.readString(directory.resolve(LibraryGoldens.FILE))).isEqualTo(libraries);
    }

    @Test
    void theFileIsStampedWithTheLibraryVersionAndNoInput() {
        assertThat(GoldenStamp.Stamp.of(recorded)).as(GoldenFile.HOW_TO_RECORD).contains(GoldenStamp.Stamp.now(null));
    }

    @Test
    void noScenarioSpendsMoreThanItsBudgetAndEveryIdIsItsLevelShapeAndDifficulty() {
        int scenarios = 0;
        MonsterRoster roster = MonsterRoster.load(MonsterCatalog.load(source), source.xpByChallengeRating());
        int planned = 0;
        for (int level : LibraryGoldens.LEVELS) {
            planned += EncounterRule.soloLibrary(roster, level, ScenarioLibrary.difficulties(level)).size();
            for (int size : LibraryGoldens.PARTY_SIZES) {
                planned += EncounterRule.partyLibrary(roster, level, size, PartyScenarios.difficulties(level)).size();
            }
        }
        for (String kind : new String[] {LibraryGoldens.SOLO, LibraryGoldens.PARTY}) {
            for (var level : now.get(kind).properties()) {
                // A party's libraries are one more level down: by party size.
                Iterable<JsonNode> libraries = kind.equals(LibraryGoldens.SOLO) ? List.of(level.getValue()) : level.getValue();
                for (JsonNode library : libraries) {
                    Set<String> ids = new HashSet<>();
                    for (JsonNode s : library) {
                        scenarios++;
                        assertThat(s.get("xp").asInt()).as(s.get("id").asString()).isPositive().isLessThanOrEqualTo(s.get("budget").asInt());
                        assertThat(s.get("id").asString())
                                .isEqualTo(kind + "-l" + level.getKey() + "-" + s.get("shape").asString() + "-" + s.get("difficulty").asString());
                        assertThat(ids.add(s.get("id").asString())).as("one id, one scenario").isTrue();
                    }
                }
            }
        }
        assertThat(scenarios).isPositive().isEqualTo(planned);
    }
}
