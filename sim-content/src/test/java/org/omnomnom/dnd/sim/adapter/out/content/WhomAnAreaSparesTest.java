package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.TargetState;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCompiler;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * An area catches whoever stands in it, on either side, but for those that its text takes out: "each enemy", "that isn't an Undead",
 * "demons succeed automatically". Every area that a monster is played with is held to the words of its stat block, and every spell
 * with an area to those of the seed's spells.
 */
class WhomAnAreaSparesTest {

    private static final Map<String, List<MonsterMechanicsGenerator.Row>> SEED = MonsterMechanicsGenerator.readStatBlocks();

    static MonsterCatalog catalog;

    @BeforeAll
    static void load() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            catalog = MonsterCatalog.load(source);
        }
    }

    /** Every area the monster is played with that its stat block describes: its actions, those of its legendary options, auras and bursts. */
    private static List<SaveAction> areasOf(MonsterTemplate t) {
        Combatant spawned = MonsterCompiler.spawn(t, new MonsterCompiler.Placement("monster", Side.ENEMY, new Cell(1, 1)));
        return Stream.of(
                        t.saveActions().stream(),
                        t.legendaryOptions().stream().map(LegendaryOption::saveAction).filter(Objects::nonNull),
                        spawned.features().stream().map(feature -> feature.aura(spawned)).flatMap(Optional::stream),
                        spawned.features().stream().map(Feature::onDeath).flatMap(Optional::stream))
                .flatMap(actions -> actions)
                .filter(action -> action.spell() == null && !(action.area() instanceof Area.Single)).toList();
    }

    /** What the words of the row say, read as plainly as can be. */
    private static TargetState spares(String text) {
        if (text.contains("each enemy") || text.contains("any enemy")) {
            return TargetState.ENEMY;
        }
        if (text.contains("isn't an Undead")) {
            return TargetState.NOT_UNDEAD;
        }
        return text.contains("demons succeed automatically") ? TargetState.NOT_A_DEMON : null;
    }

    @Test
    void everyAreaOfAMonsterSparesWhomItsTextSays() {
        Map<String, TargetState> sparing = new TreeMap<>();
        int areas = 0;
        for (Map.Entry<String, List<MonsterMechanicsGenerator.Row>> monster : SEED.entrySet()) {
            for (SaveAction action : areasOf(catalog.require(monster.getKey()))) {
                String where = monster.getKey() + ": " + action.name();
                List<String> texts = monster.getValue().stream().filter(row -> row.name().equals(action.name()))
                        .map(MonsterMechanicsGenerator.Row::text).toList();
                assertThat(texts).as(where).hasSize(1);
                TargetState said = spares(texts.getFirst());
                TargetState played = action.targetNeeds() != null && action.targetNeeds().sparesOnlyItsOwn() ? action.targetNeeds() : null;
                assertThat(played).as(where + " / " + texts.getFirst()).isEqualTo(said);
                if (said != null) {
                    sparing.put(where, said);
                }
                areas++;
            }
        }
        assertThat(areas).isGreaterThan(80);
        assertThat(sparing).containsExactlyInAnyOrderEntriesOf(Map.of(
                "ghost: Horrific Visage", TargetState.NOT_UNDEAD, "lich: Disrupt Life", TargetState.NOT_UNDEAD,
                "pit-fiend: Fear Aura", TargetState.ENEMY, "planetar: Holy Burst", TargetState.ENEMY, "rakshasa: Baleful Command", TargetState.ENEMY,
                "sphinx-of-lore: Mind-Rending Roar", TargetState.ENEMY, "vrock: Stunning Screech", TargetState.NOT_A_DEMON));
    }

    /** The seed's type of all of them is Fiend. Those that say of themselves that they are demons are the ones with this trait. */
    @Test
    void demonsAreThoseWhoseTraitSaysSo() {
        Set<String> said = new TreeSet<>();
        SEED.forEach((slug, rows) -> rows.stream().filter(row -> row.text().contains("the demon dies outside the Abyss")
                || row.name().equals("Demonic Restoration")).forEach(row -> said.add(slug)));
        assertThat(SEED.keySet().stream().filter(slug -> catalog.require(slug).demon()).toList())
                .containsExactlyElementsOf(said).containsExactly("glabrezu", "hezrou", "marilith", "nalfeshnee", "vrock");
    }

    /**
     * A spell with an area is for "each creature" in it, but for the caster of one that says so and for one that is for those the
     * caster chooses, and its school is the seed's: what an evoker sculpts are Evocations.
     */
    @Test
    void everySpellWithAnAreaCatchesEachCreatureInIt() throws SQLException {
        List<String> withAnArea = SpellCatalog.all().values().stream().filter(spell -> spell.area() != null).map(Spell::name).toList();
        List<String> evocations = new ArrayList<>();
        try (Connection c = SeedDatabase.open(); Statement st = c.createStatement();
                ResultSet rs = st.executeQuery("SELECT spellSlug, spellName, schoolName, spellDescription FROM Spell JOIN MagicSchool USING (schoolID)")) {
            while (rs.next()) {
                if (withAnArea.contains(rs.getString("spellName"))) {
                    // Entangle takes out its caster, and only that one: it is played as a hold, which does.
                    String whom = switch (rs.getString("spellName")) {
                        case "Entangle" -> "each creature (other than you) in";
                        case "Weird" -> "each creature of your choice in";
                        // It has no word for each: whoever comes is hurt, on either side.
                        case "Spike Growth" -> "a creature moves into or within the area";
                        default -> "each creature in";
                    };
                    assertThat(rs.getString("spellDescription")).as(rs.getString("spellName")).containsIgnoringCase(whom)
                            .doesNotContain("enemy");
                    if (rs.getString("schoolName").equals("Evocation")) {
                        evocations.add(rs.getString("spellSlug"));
                    }
                }
            }
        }
        assertThat(withAnArea).containsExactlyInAnyOrder("Burning Hands", "Entangle", "Fireball", "Hypnotic Pattern", "Moonbeam",
                "Vitriolic Sphere", "Ice Storm", "Cone of Cold", "Flame Strike", "Circle of Death", "Fire Storm", "Sunburst", "Meteor Swarm",
                "Weird", "Spike Growth");
        assertThat(evocations).containsExactlyInAnyOrderElementsOf(Stream
                .concat(SpellCatalog.EVOCATIONS_WITH_AN_AREA.stream(), SpellCatalog.HIGHER_EVOCATIONS_WITH_AN_AREA.stream()).toList());
    }

    // ---- in a fight ------------------------------------------------------------------------------

    private static Combatant monster(String slug, String id, Cell at) {
        Combatant spawned = MonsterCompiler.spawn(catalog.require(slug), new MonsterCompiler.Placement(id, Side.ENEMY, at));
        return new Combatant(spawned.spec().toBuilder().legendaryActions(0).saveBonuses(Map.of(Ability.DEX, -60, Ability.CON, -60)).build());
    }

    /**
     * The planetar's burst spares the deva, the lich's the zombie and not the cultist, the vrock's screech the hezrou and not the dretch, which
     * is a demon by its lore and not by anything in its stat block, and a dragon's breath spares nobody.
     */
    @ParameterizedTest
    @CsvSource({
        "planetar, Holy Burst, deva, false", "planetar, Holy Burst, priest, false", "lich, Disrupt Life, zombie, false", "lich, Disrupt Life, cultist, true",
        "vrock, Stunning Screech, hezrou, false", "vrock, Stunning Screech, dretch, true", "adult-red-dragon, Fire Breath, ogre, true"
    })
    void whoseSideStandsBesideTheHero(String slug, String area, String friend, boolean caught) {
        SaveAction action = areasOf(catalog.require(slug)).stream().filter(a -> a.name().equals(area)).findFirst().orElseThrow().at(SaveAction.Cost.ACTION);
        Combatant boss = new Combatant(monster(slug, "boss", new Cell(5, 5)).spec().toBuilder().saveActions(List.of(action)).build());
        Combatant beside = monster(friend, "friend", new Cell(7, 5));
        Combatant hero = new Combatant(CombatantSpec.builder("hero", "hero", Side.PARTY, 5, AbilityScores.allTens(), 10, 1000)
                .saveBonuses(Map.of(Ability.DEX, -60, Ability.CON, -60)).position(new Cell(8, 5)).build());
        EventLog log = new EventLog();
        TurnPolicy uses = turn -> assertThat(turn.useSaveAction(action, hero.position())).isPresent();
        Encounter.builder(Grid.open(20, 12), List.of(boss, beside, hero), new LabeledRandom(3))
                .policyFor(c -> c == boss ? uses : TurnPolicy.IDLE).sink(log).build().runRound();
        assertThat(hero.hp()).isLessThan(1000);
        // The hezrou's Stench, which is for "any creature", comes upon the vrock besides.
        assertThat(log.of(CombatEvent.CaughtFriends.class).stream().filter(event -> event.what().equals(area)).map(CombatEvent.CaughtFriends::friends))
                .containsExactlyElementsOf(caught ? List.of(1) : List.of());
    }

    /** The words that {@code SculptSpellsFeature} plays. */
    @Test
    void theFeatureOfTheEvokerIsInTheSeedAsItIsPlayed() throws SQLException {
        try (Connection c = SeedDatabase.open(); Statement st = c.createStatement();
                ResultSet rs = st.executeQuery("SELECT featureDescription FROM ClassFeature WHERE featureSlug = 'evoker-sculpt-spells'")) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString(1).replace('\u2019', '\'')).contains("cast an Evocation spell that affects other creatures that you can see",
                    "equal to 1 plus the spell's level", "automatically succeed on their saving throws");
        }
    }
}
