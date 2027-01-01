package org.omnomnom.dnd.sim.domain.opt.campaign;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.content.build.ClassKit;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.testsupport.ReferenceBuilds;

/**
 * What the rest between two fights and Wild Shape have to do with each other, for the druid of the reference builds: its Temporary
 * Hit Points and its uses go through the rest, and the slots it gets back there decide whether it takes a form in the next fight.
 */
class DruidsDayTest {

    private static final int HIT_DIE = 8;
    private static final int EASY_TO_HIT = 5;
    private static final String MOONBEAM = "Moonbeam";

    static SqliteContentSource source;
    static MonsterCatalog monsters;

    @BeforeAll
    static void open() {
        source = SqliteContentSource.open();
        monsters = MonsterCatalog.load(source);
    }

    @AfterAll
    static void close() {
        source.close();
    }

    /**
     * The druid of the old rules. The one of the new rules has Fire Bolt from its land and casts it here in place of a Beast's
     * attack, so what a form and a rest have to do with each other is shown with the old one.
     */
    private static Combatant druid(int level) {
        return druid(level, HeroHabits.RULES_25);
    }

    private static Combatant druid(int level, HeroHabits habits) {
        Genome genome = ReferenceBuilds.ALL.stream().filter(b -> b.name().equals("druid")).findFirst().orElseThrow().genome();
        MartialCatalog catalog = MartialCatalog.load(source, monsters, level)
                .with(genome.classSlug(), ClassKit.load(source, genome.classSlug().code(), level, habits));
        return Genomes.build(genome, catalog, "hero");
    }

    private static void spendEverySlot(Combatant druid) {
        while (!druid.availableSlotLevels().isEmpty()) {
            druid.spendSlot(druid.availableSlotLevels().getFirst());
        }
    }

    /** Hit Dice of which every one shows a 1. */
    private static HitDice ones(int count) {
        return new HitDice(count, HIT_DIE, () -> 0);
    }

    /**
     * What the druid attacks with and casts on its next turn, alone in a fight against somebody near it who does nothing, and whom a
     * Beast hits as surely as a druid's cantrip does: of an Armor Class that a Beast's bonus misses more often the cantrip is worth more.
     */
    private static List<String> deeds(Combatant druid) {
        druid.setPosition(new Cell(5, 5));
        Combatant target = new Combatant(CombatantSpec.builder("enemy-0", "Target", Side.ENEMY, 5, AbilityScores.allTens(), EASY_TO_HIT, 1000)
                .position(new Cell(8, 5)).build());
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(Grid.open(20, 12), List.of(druid, target), new LabeledRandom(3))
                .policyFor(c -> c == druid ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        return log.events().stream().flatMap(event -> switch (event) {
            case CombatEvent.Attack attack -> Stream.of(attack.weapon());
            case CombatEvent.SpellCast cast -> Stream.of(cast.spell());
            default -> Stream.<String>empty();
        }).toList();
    }

    /**
     * They last until they are lost: a rest takes the form and leaves them. They are no health, so the druid spends its Hit Dice as if
     * it had none. The next form gives as many as the druid has levels, and not those on top of what is left.
     */
    @Test
    void theTemporaryHitPointsOfAFormGoIntoTheNextFight() {
        Combatant druid = druid(5);
        spendEverySlot(druid);
        druid.takeDamage(20);
        int hurt = druid.hp();
        assertThat(deeds(druid)).isNotEmpty().containsOnly("Bite");
        assertThat(druid.activeForm()).isNotNull();
        assertThat(druid.tempHp()).isEqualTo(5);
        druid.takeDamage(2);

        HitDice dice = ones(3);
        Campaign.rest(druid, dice, false);

        assertThat(druid.activeForm()).isNull();
        assertThat(druid.tempHp()).isEqualTo(3);
        assertThat(dice.left()).isZero();
        assertThat(druid.hp()).as("by its own Constitution").isEqualTo(hurt + 3 * (1 + druid.abilityMod(Ability.CON)));

        assertThat(deeds(druid)).isNotEmpty().containsOnly("Bite");
        assertThat(druid.tempHp()).isEqualTo(5);
    }

    /** "You regain one expended use when you finish a Short Rest": one at each rest, in a form or out of it, and never more than it has. */
    @ParameterizedTest
    @CsvSource({"3, 1, 2, 2", "5, 2, 1, 2", "11, 3, 1, 2", "17, 4, 1, 2"})
    void oneUseOfWildShapeComesBackAtEachRestOfTheDay(int level, int used, int afterOneRest, int afterTwo) {
        for (HeroHabits habits : List.of(HeroHabits.RULES_25, HeroHabits.RULES_26)) {
            Combatant druid = druid(level, habits);
            for (int use = 0; use < used; use++) {
                assertThat(druid.features().stream().anyMatch(f -> f.takeForm(druid))).isTrue();
            }

            Campaign.rest(druid, ones(0), false);
            assertThat(druid.activeForm()).isNull();
            assertThat(druid.resourceCount(ResourceIds.WILD_SHAPE)).isEqualTo(afterOneRest);

            Campaign.rest(druid, ones(0), true);
            assertThat(druid.resourceCount(ResourceIds.WILD_SHAPE)).isEqualTo(afterTwo);
        }
    }

    /**
     * A druid of level 11 without a slot fights as a Beast. Natural Recovery then gives it back a slot of level 5 and one of level 1: in
     * the next fight it casts the Moonbeam, and with nobody else to heal the small slot does not keep it from the form afterwards. The
     * recovery comes once a day: after the next rest it has its form from the first turn on.
     */
    @Test
    void theSlotsThatComeBackComeBeforeTheForm() {
        Combatant druid = druid(11);
        spendEverySlot(druid);
        assertThat(deeds(druid)).isNotEmpty().containsOnly("Rend");

        Campaign.rest(druid, ones(0), false);
        assertThat(druid.availableSlotLevels()).containsExactly(1, 5);
        assertThat(deeds(druid)).containsExactly(MOONBEAM);
        assertThat(druid.activeForm()).isNull();
        assertThat(druid.availableSlotLevels()).containsExactly(1);
        assertThat(deeds(druid)).isNotEmpty().containsOnly("Rend");
        assertThat(druid.availableSlotLevels()).containsExactly(1);

        spendEverySlot(druid);
        Campaign.rest(druid, ones(0), true);
        assertThat(druid.availableSlotLevels()).isEmpty();
        assertThat(deeds(druid)).isNotEmpty().containsOnly("Rend");
    }

    /**
     * Half of level 11, rounded up, is 6 levels of slots: a druid that has spent less keeps the recovery, and a use of Wild Shape comes
     * back all the same.
     */
    @ParameterizedTest
    @CsvSource({
        "false, 2, false, 0, Moonbeam", "false, 2, true, 2, Moonbeam", "false, 3, false, 3, Moonbeam",
        "true, 2, false, 0, Blight", "true, 2, true, 2, Blight", "true, 3, false, 3, Blight"})
    void aDruidThatKeepsItsSlotsKeepsItsRecoveryAndItsOwnForm(boolean newRules, int secondLevelSlotsSpent, boolean lastOfTheDay,
            int back, String cast) {
        Combatant druid = druid(11, newRules ? HeroHabits.RULES_26 : HeroHabits.RULES_25);
        druid.spendResource(ResourceIds.WILD_SHAPE);
        for (int slot = 0; slot < secondLevelSlotsSpent; slot++) {
            assertThat(druid.spendSlot(2)).isTrue();
        }

        Campaign.rest(druid, ones(0), lastOfTheDay);

        assertThat(druid.slotsExpended(2)).isEqualTo(secondLevelSlotsSpent - back);
        assertThat(druid.resourceCount(ResourceIds.SLOT_RECOVERY)).isEqualTo(back == 0 ? 1 : 0);
        assertThat(druid.resourceCount(ResourceIds.WILD_SHAPE)).isEqualTo(3);
        assertThat(deeds(druid)).containsExactly(cast);
        assertThat(druid.activeForm()).isNull();
    }
}
