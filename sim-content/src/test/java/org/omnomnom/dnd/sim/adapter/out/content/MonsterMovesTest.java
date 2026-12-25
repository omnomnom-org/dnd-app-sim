package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.ai.TacticsWeights;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Cost;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Usage;
import org.omnomnom.dnd.sim.domain.combat.SpecialMove;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Move;
import org.omnomnom.dnd.sim.domain.content.MonsterSource;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCompiler;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterFidelity;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** The charges, rampages and teleports of the seed's monsters: what each is compiled to, and that the monster makes it in a fight. */
class MonsterMovesTest {

    private static final Usage AT_WILL = new Usage.AtWill();
    private static final Usage ONCE_A_DAY = new Usage.PerDay(1);

    /** With it the first attacks of the gnoll warrior and of the giant hyena miss somebody with an Armor Class of 18. */
    private static final long A_MISS_FIRST = 1;

    static MonsterCatalog catalog;
    static List<MonsterSource> sources;

    @BeforeAll
    static void load() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            catalog = MonsterCatalog.load(source);
            sources = source.monsterSources();
        }
    }

    @AfterAll
    static void letGo() {
        catalog = null;
        sources = null;
    }

    private static AttackProfile attack(String slug, String name) {
        return catalog.require(slug).attacks().stream().filter(a -> a.name().equals(name)).findFirst().orElseThrow();
    }

    /** The numbers are the stat blocks': the Speed and the range from the text, the limit from the row's name. */
    @Test
    void theseMonstersHaveOne() {
        Map<String, List<SpecialMove>> moves = new TreeMap<>();
        catalog.all().stream().filter(t -> !t.specialMoves().isEmpty()).forEach(t -> moves.put(t.slug(), t.specialMoves()));
        assertThat(moves).containsOnly(
                Map.entry("balor", List.of(new SpecialMove.Teleport("Teleport", Cost.BONUS_ACTION, 60, AT_WILL))),
                Map.entry("blink-dog", List.of(new SpecialMove.Teleport("Teleport", Cost.BONUS_ACTION, 40, new Usage.Recharge(4)))),
                Map.entry("giant-hyena", List.of(new SpecialMove.Rampage("Rampage", attack("giant-hyena", "Bite"), ONCE_A_DAY))),
                Map.entry("gnoll-warrior", List.of(new SpecialMove.Rampage("Rampage", attack("gnoll-warrior", "Rend"), ONCE_A_DAY))),
                Map.entry("marilith", List.of(new SpecialMove.Teleport("Teleport", Cost.BONUS_ACTION, 120, new Usage.Recharge(5)))),
                Map.entry("nalfeshnee", List.of(new SpecialMove.Teleport("Teleport", Cost.ACTION, 120, AT_WILL))),
                Map.entry("troll", List.of(new SpecialMove.Charge("Charge", true))),
                Map.entry("xorn", List.of(new SpecialMove.Charge("Charge", false))));
    }

    /** The monster with this one row beside its attacks. */
    private static MonsterSource with(MonsterSource src, MonsterMechanics.Row row) {
        MonsterMechanics mechanics = new MonsterMechanics(List.of(), List.of(), 0, List.of(), Map.of(), Map.of(), Map.of(), Map.of(), List.of(row));
        return new MonsterSource(src.monster(), src.actions(), src.damage(), src.saves(), src.defenses(), src.speeds(), mechanics);
    }

    /** A rampage with an attack that the monster does not have, or a move that the seed has no row for, stays a gap. */
    @Test
    void aMoveThatCannotBeMadeStaysAGap() {
        MonsterSource gnoll = sources.stream().filter(s -> s.monster().monsterSlug().equals("gnoll-warrior")).findFirst().orElseThrow();
        for (MonsterMechanics.Row row : List.of(
                new MonsterMechanics.Row("bonus-action", "Rampage", "rampage", new Move.Rampage("Bite")),
                new MonsterMechanics.Row("bonus-action", "Rampage", "rampage", new Move.Rampage("Bone Bow")),
                new MonsterMechanics.Row("action", "Rampage", "teleport", new Move.Teleport(30)))) {
            MonsterTemplate compiled = MonsterCompiler.compile(with(gnoll, row));
            assertThat(compiled.specialMoves()).isEmpty();
            assertThat(compiled.fidelity().gaps()).containsExactly(new MonsterFidelity.Gap(row.section(), "Rampage"));
        }
    }

    // ---- in a fight ----------------------------------------------------------------------------

    private static final Cell HOME = new Cell(2, 20);

    /**
     * A hero that stands still, this many feet east of the monster, with this share of its Hit Points gone. It is as easy to hit
     * as somebody without armour, and no easier: a creature that hits nearly always goes by damage alone.
     */
    private static Combatant hero(int feetAway, int hp, int lost) {
        return hero(feetAway, hp, lost, 10);
    }

    private static Combatant hero(int feetAway, int hp, int lost, int ac) {
        Combatant hero = new Combatant(CombatantSpec.builder("hero", "hero", Side.PARTY, 10, AbilityScores.allTens(), ac, hp)
                .position(new Cell(HOME.x() + feetAway / 5, HOME.y())).build());
        hero.takeDamage(lost);
        return hero;
    }

    private static List<CombatEvent> fight(String slug, int rounds, long seed, Combatant hero) {
        return fight(Grid.open(60, 40), slug, rounds, seed, hero);
    }

    private static List<CombatEvent> fight(Grid grid, String slug, int rounds, long seed, Combatant hero) {
        Combatant monster = MonsterCompiler.spawn(catalog.require(slug), new MonsterCompiler.Placement("it", Side.ENEMY, HOME));
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(grid, List.of(monster, hero), new LabeledRandom(seed))
                .policyFor(c -> c == monster ? TacticalPolicy.create(TacticsWeights.DEFAULT) : TurnPolicy.IDLE).sink(log).build();
        e.rollInitiative();
        for (int round = 0; round < rounds; round++) {
            e.runRound();
        }
        return log.events();
    }

    private static List<String> deeds(List<CombatEvent> events) {
        List<String> out = new ArrayList<>();
        for (CombatEvent event : events) {
            switch (event) {
                case CombatEvent.Attack a -> out.add(a.weapon());
                case CombatEvent.AbilityUse use -> out.add(use.ability() + "/" + use.cost());
                case CombatEvent.Move move when move.id().equals("it") -> out.add("to " + (move.to().x() - HOME.x()) * 5);
                case CombatEvent.Dash dash -> out.add("Dash");
                default -> { /* what the monster does, and no more */ }
            }
        }
        return out;
    }

    /**
     * Each at a distance that its Speed does not bridge and its move does: the troll at 30 + 15 ft and a reach of 10, the xorn at
     * 20 + 20 ft and a reach of 5. After it, the whole routine; the balor's whip pulls the hero into its Fire Aura.
     */
    @ParameterizedTest
    @CsvSource({"troll, 55, Charge, 45, 3", "xorn, 45, Charge, 40, 4", "balor, 70, Teleport, 60, 3",
            "marilith, 120, Teleport, 115, 7"})
    void theMoveBringsItsAttacksToBearInTheSameTurn(String slug, int feetAway, String move, int endsAt, int deeds) {
        List<String> turn = deeds(fight(slug, 1, 1, hero(feetAway, 5000, 0)));
        assertThat(turn).startsWith(move + "/bonus-action", "to " + endsAt).hasSize(2 + deeds);
    }

    /** It teleports no farther than it walks: the move is for what stands in its way, here a wall across the whole ground. */
    @Test
    void theBlinkDogTeleportsPastAWall() {
        assertThat(deeds(fight("blink-dog", 1, 1, hero(45, 5000, 0)))).containsExactly("to 40", "Bite");
        Grid.Builder ground = Grid.builder(60, 40);
        for (int y = 0; y < 40; y++) {
            ground.wall(new Cell(HOME.x() + 4, y));
        }
        assertThat(deeds(fight(ground.build(), "blink-dog", 1, 1, hero(45, 5000, 0)))).containsExactly("Teleport/bonus-action", "to 40", "Bite");
    }

    /** The nalfeshnee's costs the action, and leaves its Bonus Action: the turn after, it attacks. */
    @Test
    void theNalfeshneeTeleportsAndAttacksTheTurnAfter() {
        assertThat(deeds(fight("nalfeshnee", 2, 1, hero(100, 5000, 0)))).startsWith("Teleport/action", "to 90").endsWith("Rend", "Rend", "Rend");
    }

    @ParameterizedTest
    @ValueSource(strings = {"gnoll-warrior", "giant-hyena"})
    void aRampageComesOnceAndOnlyAfterItHasHurtTheBloodied(String slug) {
        String attack = slug.equals("giant-hyena") ? "Bite" : "Rend";
        List<CombatEvent> healthy = fight(slug, 3, 1, hero(5, 5000, 0));
        assertThat(deeds(healthy)).containsOnly(attack);
        List<CombatEvent> bloodied = fight(slug, 10, A_MISS_FIRST, hero(5, 5000, 2500, 18));
        int rampage = deeds(bloodied).indexOf("Rampage/bonus-action");
        List<CombatEvent.Attack> before = bloodied.stream().takeWhile(e -> !(e instanceof CombatEvent.AbilityUse))
                .flatMap(e -> e instanceof CombatEvent.Attack a ? Optional.of(a).stream() : Optional.<CombatEvent.Attack>empty().stream()).toList();
        assertThat(before.subList(0, before.size() - 1)).as("missed until the one that hits").isNotEmpty().noneMatch(CombatEvent.Attack::hit);
        assertThat(before.getLast().damage()).isPositive();
        assertThat(deeds(bloodied)).filteredOn("Rampage/bonus-action"::equals).hasSize(1);
        assertThat(deeds(bloodied).get(rampage + 1)).isEqualTo(attack);
        assertThat(deeds(bloodied)).hasSize(10 + 2);
    }

    /** Quick Grapple before the attacks; the Morningstar, "with Advantage if the target is Grappled by the bugbear", when it took hold. */
    @Test
    void theBugbearStalkerTakesHoldBeforeItAttacks() {
        Set<String> weapons = new TreeSet<>();
        for (int seed = 1; seed <= 20; seed++) {
            List<CombatEvent> events = fight("bugbear-stalker", 1, seed, hero(30, 5000, 0));
            String weapon = events.stream().anyMatch(CombatEvent.ConditionChange.class::isInstance) ? "Morningstar" : "Javelin";
            weapons.add(weapon);
            assertThat(deeds(events)).as("seed " + seed).containsExactly("to 20", "Quick Grapple/bonus-action", weapon, weapon);
        }
        assertThat(weapons).as("some save and some do not").hasSize(2);
    }
}
