package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCompiler;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** What the shared policy makes of the stat blocks of the dragons: when a spell comes before the claws, and at whom. */
class DragonChoicesTest {

    private static final Cell LAIR = new Cell(20, 20);
    private static final String REND = "Rend";

    static MonsterCatalog catalog;

    @BeforeAll
    static void load() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            catalog = MonsterCatalog.load(source);
        }
    }

    /** One that fails every Wisdom save and stands where it is; its axe is worth 30 a turn. */
    private static CombatantSpec.Builder hero(String id, int dexterity, int ac, Cell at) {
        AttackProfile axe = AttackProfile.builder("Axe", AttackKind.MELEE, 8, Dice.of(0, 1, 50), DamageType.SLASHING).reachFt(5).build();
        return CombatantSpec.builder(id, id, Side.PARTY, 17, AbilityScores.of(10, dexterity, 10, 10, 10, 10), ac, 5000)
                .saveBonuses(Map.of(Ability.WIS, -50)).attacks(List.of(axe)).position(at);
    }

    /** So many rounds of the dragon in its lair; the heroes do nothing. */
    private static EventLog fight(String slug, int rounds, UnaryOperator<CombatantSpec.Builder> as, CombatantSpec.Builder... heroes) {
        Combatant spawned = MonsterCompiler.spawn(catalog.require(slug), new MonsterCompiler.Placement(slug, Side.ENEMY, LAIR));
        List<Combatant> all = new ArrayList<>(List.of(new Combatant(as.apply(spawned.spec().toBuilder()).build())));
        Arrays.stream(heroes).map(CombatantSpec.Builder::build).map(Combatant::new).forEach(all::add);
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(Grid.open(40, 40), all, new LabeledRandom(5))
                .policyFor(c -> c.id().equals(slug) ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE).sink(log).build();
        for (int i = 0; i < rounds; i++) {
            fight.runRound();
        }
        return log;
    }

    /** What the dragon does in so many rounds, with whose turn it came after. */
    private static List<String> deeds(String slug, int rounds, UnaryOperator<CombatantSpec.Builder> as, CombatantSpec.Builder... heroes) {
        return deeds(slug, fight(slug, rounds, as, heroes));
    }

    private static List<String> deeds(String slug, EventLog log) {
        List<String> deeds = new ArrayList<>();
        String turn = "";
        for (CombatEvent event : log.events()) {
            switch (event) {
                case CombatEvent.Turn t -> turn = t.id().equals(slug) ? "" : t.id() + ": ";
                case CombatEvent.Attack attack when attack.attacker().equals(slug) -> deeds.add(turn + attack.weapon());
                case CombatEvent.Legendary attack -> deeds.add(turn + REND);
                case CombatEvent.AbilityUse use -> deeds.add(turn + use.ability());
                case CombatEvent.SpellCast cast -> deeds.add(turn + cast.spell());
                default -> { /* nothing that the dragon does */ }
            }
        }
        return deeds;
    }

    private static List<String> onItsTurn(String slug, UnaryOperator<CombatantSpec.Builder> as, CombatantSpec.Builder... heroes) {
        return deeds(slug, 1, dragon -> as.apply(dragon).legendaryActions(0), heroes);
    }

    /** Three rays that hit an Armor Class of 18 three times in four are worth 15.75, and a Rend 15.3; beside a hero the rays are 11.8. */
    @ParameterizedTest
    @CsvSource({"5, Rend", "10, Scorching Ray"})
    void theRedDragonThrowsRaysInThePlaceOfARendWhenNobodyStandsAtItsElbow(int distanceFt, String third) {
        assertThat(onItsTurn("adult-red-dragon", dragon -> dragon.saveActions(List.of()), hero("hero", 1, 18, new Cell(20 + distanceFt / 5, 20))))
                .containsExactly(REND, REND, third);
    }

    /** The dragon with its breaths gone, and of its other save actions this one alone. */
    private static UnaryOperator<CombatantSpec.Builder> with(String slug, String spell) {
        MonsterTemplate block = catalog.require(slug);
        List<AttackRoutine> attacksAlone = block.routines().stream()
                .map(routine -> new AttackRoutine(routine.slots().stream().map(slot -> new AttackRoutine.Slot(slot.options())).toList())).toList();
        return dragon -> dragon.routines(attacksAlone).saveActions(block.saveActions().stream().filter(a -> a.name().equals(spell)).toList());
    }

    /**
     * Two heroes stand 65 ft away. The silver dragon throws its Ice Storm at them, and as its action is spent it walks its 40 ft: on
     * its next turn they are in reach of its Rends, which are worth more at an Armor Class of 10.
     */
    @Test
    void theSilverDragonClosesInAfterItsIceStorm() {
        String slug = "adult-silver-dragon";
        EventLog log = fight(slug, 2, dragon -> with(slug, "Ice Storm").apply(dragon).legendaryActions(0),
                hero("one", 1, 10, new Cell(33, 20)), hero("two", 0, 10, new Cell(33, 21)));

        assertThat(deeds(slug, log)).containsExactly("Ice Storm", REND, REND, REND);
        assertThat(log.of(CombatEvent.Move.class)).extracting(CombatEvent.Move::costFt).startsWith(40);
    }

    /** With its breath gone: three Rends at an Armor Class of 22 are worth 35, and a Fireball 21 for each hero in it. */
    @Test
    void theRedDragonThrowsItsFireballAtTwoAndNotAtOne() {
        UnaryOperator<CombatantSpec.Builder> withoutItsBreath = with("adult-red-dragon", "Fireball");
        CombatantSpec.Builder one = hero("one", 1, 22, new Cell(21, 20));

        assertThat(onItsTurn("adult-red-dragon", withoutItsBreath, one)).containsExactly(REND, REND, REND);
        assertThat(onItsTurn("adult-red-dragon", withoutItsBreath, one, hero("other", 0, 22, new Cell(19, 20)))).containsExactly("Fireball");
    }

    /** One comes before the dragon, whose turn is the second, and two after it. They stand around it and are worth 30 a turn each. */
    private static List<String> inThreeRounds(String slug) {
        return deeds(slug, 3, dragon -> dragon, hero("first", 300, 18, new Cell(21, 20)), hero("third", -200, 18, new Cell(19, 20)),
                hero("last", -400, 18, new Cell(20, 19)));
    }

    /** Before anything else, and then not again: whom it holds never saves, and to hold another it would have to let go. */
    @ParameterizedTest
    @CsvSource({"adult-silver-dragon, Hold Monster", "adult-black-dragon, Fear", "adult-white-dragon, Fear"})
    void aDragonThatConcentratesOnWhatItHoldsBeginsWithThatAndDoesItOnce(String slug, String spell) {
        List<String> deeds = inThreeRounds(slug);

        assertThat(deeds).startsWith("first: " + spell);
        assertThat(Collections.frequency(deeds, "first: " + spell)).isEqualTo(1);
        assertThat(deeds).filteredOn(deed -> deed.endsWith(spell)).hasSize(1);
    }

    /**
     * Away until the dragon's next turn: only one that still has a turn before that loses it. After the first hero's turn the dragon's is the
     * next, and nobody has.
     */
    @Test
    void theGoldDragonBanishesWhoStillHasATurn() {
        assertThat(inThreeRounds("adult-gold-dragon")).contains("third: Banish", "first: Rend").doesNotContain("first: Banish");
    }
}
