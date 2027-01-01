package org.omnomnom.dnd.sim.domain.opt.evaluation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.event.EventSink;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.content.build.Fillers;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.content.feature.WildShapeFeature;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCompiler;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.rng.Seeds;
import org.omnomnom.dnd.sim.domain.scenario.EncounterRule;
import org.omnomnom.dnd.sim.domain.scenario.MonsterRoster;
import org.omnomnom.dnd.sim.domain.scenario.PartyScenario;
import org.omnomnom.dnd.sim.domain.scenario.PartyScenarios;
import org.omnomnom.dnd.sim.domain.scenario.PartyTemplate;
import org.omnomnom.dnd.sim.domain.scenario.Scenario;
import org.omnomnom.dnd.sim.testsupport.ReferenceBuilds;

/** What counts as a hero's work in a fight: of one event, and over whole fights against what its enemies really lost. */
class HeroTallyTest {

    private static final String HERO = "hero";
    private static final String OTHER = "other";

    private static HeroTally of(CombatEvent... events) {
        HeroTally tally = new HeroTally(HERO);
        List.of(events).forEach(tally::accept);
        return tally;
    }

    /** A miss that does damage all the same (Graze) is logged as a miss, and counts as work done. */
    @Test
    void theDamageOfAMissedAttackCounts() {
        HeroTally tally = new HeroTally(HERO);

        tally.accept(new CombatEvent.Attack(HERO, "foe", "Greatsword", 3, false, false, 4, 4));
        tally.accept(new CombatEvent.Opportunity(HERO, "foe", false, 4, 4));

        assertThat(tally.taken()).isEqualTo(8);
    }

    @Test
    void theHitPointsTakenCountAndNotTheDamage() {
        assertThat(of(new CombatEvent.Attack(HERO, OTHER, "Maul", 15, true, false, 30, 4)).taken()).isEqualTo(4);
        assertThat(of(new CombatEvent.Opportunity(HERO, OTHER, true, 30, 5)).taken()).isEqualTo(5);
        assertThat(of(new CombatEvent.SpellCast(HERO, "Fireball", 3, 3, 90, 41, 0)).taken()).isEqualTo(41);
        assertThat(of(new CombatEvent.AbilityUse(HERO, "Roar", "action", 2, 60, 7)).taken()).isEqualTo(7);
    }

    /** The fighter that its own Fireball burned is nobody's success, and there is no penalty for it either: the fight has that. */
    @Test
    void whatItDoesToItsOwnSideIsNoWorkOfIts() {
        assertThat(of(new CombatEvent.CaughtFriends(HERO, "Fireball", 1, 28, 28),
                new CombatEvent.SpellCast(HERO, "Fireball", 3, 1, 28, 28, 0)).taken()).isEqualTo(28);
    }

    @Test
    void whatOthersDoIsTheirs() {
        HeroTally tally = of(
                new CombatEvent.Attack(OTHER, HERO, "Maul", 15, true, false, 30, 30),
                new CombatEvent.Opportunity(OTHER, HERO, true, 30, 30),
                new CombatEvent.SpellCast(OTHER, "Fireball", 3, 3, 90, 90, 12),
                new CombatEvent.AbilityUse(OTHER, "Roar", "action", 2, 60, 60),
                new CombatEvent.Heal(OTHER, HERO, 9));
        assertThat(tally.taken()).isZero();
        assertThat(tally.healing()).isZero();
    }

    /** What a barbarian stands up with is no support, or whoever drops most would be the best at it; what it heals otherwise is. */
    @Test
    void whatItStandsUpWithByRelentlessRageIsNoHealing() {
        CombatEvent.AbilityUse stands = CombatEvent.AbilityUse.harmless(HERO, "Relentless Rage", "none");
        CombatEvent.Heal rise = new CombatEvent.Heal(HERO, HERO, 21);
        assertThat(of(stands, rise).healing()).isZero();
        assertThat(of(stands, rise, rise).healing()).isEqualTo(21);
        assertThat(of(stands, new CombatEvent.Down(HERO), rise).healing()).isEqualTo(21);
        assertThat(of(CombatEvent.AbilityUse.harmless(OTHER, "Relentless Rage", "none"), rise).healing()).isEqualTo(21);
        assertThat(of(CombatEvent.AbilityUse.harmless(HERO, "Rage", "bonus"), rise).healing()).isEqualTo(21);
    }

    /** An orc stands up with 1, and that is no more support than a barbarian's rise. */
    @Test
    void whatItStandsUpWithByRelentlessEnduranceIsNoHealing() {
        CombatEvent.AbilityUse stands = CombatEvent.AbilityUse.harmless(HERO, "Relentless Endurance", "none");
        CombatEvent.Heal rise = new CombatEvent.Heal(HERO, HERO, 1);

        assertThat(of(stands, rise).healing()).isZero();
        assertThat(of(stands, rise, rise).healing()).isEqualTo(1);
    }

    /** What a fighter heals itself with is no support either, and what another heals after it is counted. */
    @Test
    void whatItHealsItselfWithBySecondWindIsNoHealing() {
        CombatEvent.AbilityUse wind = CombatEvent.AbilityUse.harmless(HERO, "Second Wind", "bonus-action");
        CombatEvent.Heal own = new CombatEvent.Heal(HERO, HERO, 9);

        assertThat(of(wind, own).healing()).isZero();
        assertThat(of(wind, own, new CombatEvent.Heal(HERO, OTHER, 4)).healing()).isEqualTo(4);
        assertThat(of(CombatEvent.AbilityUse.harmless(OTHER, "Second Wind", "bonus-action"), own).healing()).isEqualTo(9);
    }

    /** Support is in Hit Points: a boosted attack counts what the boost was worth, and how many there were is counted beside it. */
    @Test
    void aBuffCountsWhatItWasWorthAndThatItWasThere() {
        HeroTally tally = of(
                new CombatEvent.BuffBoost(HERO, "bless", OTHER, 3, 0),
                new CombatEvent.BuffBoost(HERO, "bless", OTHER, 2, 11),
                new CombatEvent.BuffBoost(HERO, "haste", OTHER, 1, 8),
                new CombatEvent.BuffBoost(OTHER, "bless", HERO, 4, 20),
                new CombatEvent.SpellCast(HERO, "Cure Wounds", 1, 1, 0, 0, 9),
                new CombatEvent.Heal(HERO, OTHER, 5));
        assertThat(tally.boosted()).isEqualTo(19);
        assertThat(tally.buffAssists()).isEqualTo(3);
        assertThat(tally.healing()).isEqualTo(14);
        assertThat(tally.taken()).as("the attacks are in it when they are its own").isZero();
    }

    /**
     * A druid that a bard has hasted takes the form of a Beast, whose routine is a Bite and a Roar, and makes the attack that Haste gives
     * after it. That one is the bard's support, for the 5 Hit Points it took of its 10 damage; the routine is not. All of it is the
     * druid's offense.
     */
    @Test
    void theAttackAfterARoutineIsTheWorkOfWhoeverCastTheHaste() {
        AttackProfile bite = AttackProfile.builder("Bite", AttackKind.MELEE, 50, Dice.of(0, 1, 10), DamageType.PIERCING).reachFt(5).build();
        SaveAction roar = new SaveAction("Roar", SaveAction.Cost.ACTION, new Area.Cone(30), Ability.DEX, 15, Dice.of(0, 1, 20), DamageType.THUNDER,
                List.of(), false, false, new SaveAction.Usage.AtWill(), List.of(), null, null);
        AttackRoutine routine = new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(bite)), new AttackRoutine.Slot(List.of(), List.of(roar))));
        CombatantSpec beast = CombatantSpec.builder("beast", "Beast", Side.PARTY, 5, AbilityScores.allTens(), 12, 30).attacks(List.of(bite))
                .extraAttacks(1).routines(List.of(routine)).saveActions(List.of(roar)).build();
        Combatant druid = new Combatant(CombatantSpec.builder(HERO, "Druid", Side.PARTY, 5, AbilityScores.allTens(), 12, 40)
                .position(new Cell(5, 5)).features(List.of(() -> new WildShapeFeature(beast, 5)))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.WILD_SHAPE, 1))).build());
        druid.applyBuff(new BuffSpec("haste", OTHER, 10, null, null, 2, true, null, false));
        Combatant ogre = new Combatant(CombatantSpec.builder("ogre", "Ogre", Side.ENEMY, 5, AbilityScores.allTens(), 1, 35)
                .saveBonuses(Map.of(Ability.DEX, -50)).position(new Cell(6, 5)).build());
        HeroTally druids = new HeroTally(HERO);
        HeroTally bards = new HeroTally(OTHER);

        Encounter.builder(Grid.open(12, 12), List.of(druid, ogre), new LabeledRandom(1))
                .policyFor(c -> c == druid ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE).sink(event -> {
                    druids.accept(event);
                    bards.accept(event);
                }).build().run(1);

        assertThat(druid.activeForm()).isNotNull();
        assertThat(ogre.hp()).isZero();
        assertThat(druids.taken()).isEqualTo(10 + 20 + 5);
        assertThat(druids.buffAssists()).isZero();
        assertThat(bards.boosted()).isEqualTo(5);
        assertThat(bards.buffAssists()).isEqualTo(1);
        assertThat(bards.taken()).isZero();
    }

    /**
     * One hit of 5 that poisons, on 12 Hit Points: the poison takes 5 at the start of the next turn and the last 2 at the one after. All
     * 12 are the work of the hero that gave it.
     */
    @Test
    void whatItsEffectsGoOnTakingIsTheHerosWork() {
        AttackProfile dart = AttackProfile.builder("Dart", AttackKind.RANGED, 50, Dice.of(0, 1, 5), DamageType.PIERCING).rangeFt(60)
                .onHit(new Rider(Set.of(Condition.POISONED), Rider.Until.MINUTE, null,
                        Limits.NONE.withOngoing(new Limits.Ongoing(Dice.of(0, 1, 5), DamageType.POISON, null)), null, false)).build();
        Combatant hero = new Combatant(CombatantSpec.builder(HERO, "Hero", Side.PARTY, 5, AbilityScores.of(10, 30, 10, 10, 10, 10), 12, 40)
                .position(new Cell(5, 5)).attacks(List.of(dart)).build());
        Combatant ogre = new Combatant(CombatantSpec.builder("ogre", "Ogre", Side.ENEMY, 5, AbilityScores.of(10, 1, 10, 10, 10, 10), 1, 12)
                .diesAtZero(true).position(new Cell(8, 5)).build());
        HeroTally tally = new HeroTally(HERO);
        EventLog log = new EventLog();

        Encounter.builder(Grid.open(12, 12), List.of(hero, ogre), new LabeledRandom(1))
                .policyFor(c -> api -> {
                    if (c == hero && ogre.hp() == 12) {
                        api.attack(ogre, dart);
                    }
                }).sink(event -> {
                    tally.accept(event);
                    log.accept(event);
                }).build().run(5);

        assertThat(ogre.dead()).isTrue();
        assertThat(tally.taken()).isEqualTo(12);
        assertThat(log.of(CombatEvent.AbilityUse.class)).extracting(CombatEvent.AbilityUse::damage, CombatEvent.AbilityUse::taken)
                .containsExactly(tuple(5, 5), tuple(5, 2));
    }

    /**
     * Follows the Hit Points of one side, the "enemies", from event to event: what they lose, whoever took it, and never what they
     * regain; and beside it what each of the other side is credited with.
     */
    private static final class Watch implements EventSink {
        private final Map<String, HeroTally> party = new HashMap<>();
        private final List<Combatant> enemies;
        private final int[] left;
        private int lost;
        private int toEachOther;

        Watch(List<Combatant> party, List<Combatant> enemies) {
            party.forEach(c -> this.party.put(c.id(), new HeroTally(c.id())));
            this.enemies = enemies;
            this.left = enemies.stream().mapToInt(c -> c.hp() + c.tempHp()).toArray();
        }

        @Override
        public void accept(CombatEvent event) {
            party.values().forEach(tally -> tally.accept(event));
            if (event instanceof CombatEvent.CaughtFriends own && enemies.stream().anyMatch(c -> c.id().equals(own.source()))) {
                toEachOther += own.taken();
            }
            for (int i = 0; i < left.length; i++) {
                int now = enemies.get(i).hp() + enemies.get(i).tempHp();
                lost += Math.max(0, left[i] - now);
                left[i] = now;
            }
        }

        /** What they lost to the areas of their own side, which nobody is credited with. */
        int toEachOther() {
            return toEachOther;
        }

        double taken() {
            return party.values().stream().mapToDouble(HeroTally::taken).sum();
        }
    }

    private static Watch play(Scenario scenario, Combatant hero, long seed) {
        hero.setPosition(scenario.heroStart());
        return play(scenario.grid(), List.of(hero), scenario.spawnEnemies(), seed);
    }

    private static Watch play(Grid grid, List<Combatant> party, List<Combatant> enemies, long seed) {
        Watch watch = new Watch(party, enemies);
        play(grid, party, enemies, seed, watch);
        return watch;
    }

    private static void play(Grid grid, List<Combatant> party, List<Combatant> enemies, long seed, EventSink sink) {
        List<Combatant> all = new ArrayList<>(party);
        all.addAll(enemies);
        Encounter.builder(grid, all, new LabeledRandom(seed)).policyFor(c -> TacticalPolicy.DEFAULT).sink(sink).build().run(50);
    }

    /**
     * Fights of the libraries with new seeds, every class of hero in turn, alone and in the reference parties: what the
     * party is credited with is what its enemies lost, to the Hit Point, in every fight, but for what they did to each other.
     */
    @ParameterizedTest
    @ValueSource(ints = {3, 5, 11, 17})
    void aPartyIsCreditedWithWhatItsEnemiesLost(int level) {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            MonsterCatalog monsters = MonsterCatalog.load(source);
            MartialCatalog catalog = MartialCatalog.load(source, monsters, level);
            Map<Role, Fillers.Filler> fillers = Fillers.load(source, level);
            int fights = 0;
            TreeSet<String> withLosses = new TreeSet<>();
            // A library with one difficulty has half the scenarios: each is fought twice, so that as many party fights are watched.
            int times = 2 / PartyScenarios.difficulties(level).size();
            for (int i = 0; i < 5; i++) {
                for (ReferenceBuilds.Build b : ReferenceBuilds.ALL) {
                    long seed = Seeds.seedFrom("tally", level, b.name(), i);
                    Scenario scenario = catalog.scenarios().get((int) (seed % catalog.scenarios().size()));
                    Watch solo = play(scenario, Genomes.build(b.genome(), catalog, HERO), seed);
                    assertThat(solo.taken() + solo.toEachOther()).as("%s in %s, seed %d", b.name(), scenario.id(), seed).isEqualTo(solo.lost);
                    if (solo.lost > 0) {
                        withLosses.add(b.name());
                    }
                    fights++;
                }
                PartyTemplate template = PartyTemplate.ALL.get(i % PartyTemplate.ALL.size());
                ReferenceBuilds.Build b = ReferenceBuilds.ALL.get(i);
                for (PartyScenario scenario : PartyScenarios.load(monsters, source.xpByChallengeRating(), template.roles().size(), level)) {
                    for (int time = 0; time < times; time++) {
                        long seed = Seeds.seedFrom("tally-party", level, scenario.id(), i + 5 * time);
                        List<Combatant> party = PartyScenarios.assemble(
                                fillers, template, Genomes.build(b.genome(), catalog, HERO), b.role(), scenario.partyCells());
                        Watch watch = play(scenario.grid(), party, scenario.spawnEnemies(), seed);
                        assertThat(watch.taken() + watch.toEachOther()).as("%s with %s, seed %d", b.name(), scenario.id(), seed).isEqualTo(watch.lost);
                        fights++;
                    }
                }
            }
            // Every reference build alone five times, and every scenario of five party libraries, as often as above.
            MonsterRoster roster = MonsterRoster.load(monsters, source.xpByChallengeRating());
            int partyFights = IntStream.range(0, 5)
                    .map(i -> PartyTemplate.ALL.get(i % PartyTemplate.ALL.size()).roles().size())
                    .map(size -> EncounterRule.partyLibrary(roster, level, size, PartyScenarios.difficulties(level)).size())
                    .sum() * times;
            assertThat(fights).isGreaterThan(5 * ReferenceBuilds.ALL.size()).isEqualTo(5 * ReferenceBuilds.ALL.size() + partyFights);
            assertThat(withLosses).as("heroes that took something away").hasSize(12);
        }
    }

    /**
     * The same the other way round, against the monsters whose effects go on after a hit or a failed save (wounds, poison, auras, stone):
     * what a party loses is what its enemies are credited with, whether it was a blow, the start of a turn or an area on stone. A hero has
     * no Legendary Actions, so that its tally does not know their attacks; they are added here.
     */
    @Test
    void whatAPartyLosesIsTheWorkOfItsEnemies() {
        Map<Integer, List<List<String>>> foes = Map.of(
                5, List.of(List.of("medusa", "ghast"), List.of("vrock", "sea-hag"), List.of("gorgon", "basilisk"), List.of("bearded-devil", "bearded-devil")),
                11, List.of(List.of("medusa", "medusa", "hezrou"), List.of("horned-devil", "vrock"), List.of("adult-brass-dragon", "triceratops"),
                        List.of("adult-silver-dragon", "bearded-devil")),
                17, List.of(List.of("pit-fiend", "horned-devil"), List.of("balor", "hezrou"), List.of("ancient-silver-dragon", "medusa")));
        EventLog all = new EventLog();
        try (SqliteContentSource source = SqliteContentSource.open()) {
            MonsterCatalog monsters = MonsterCatalog.load(source);
            foes.forEach((level, fights) -> {
                Map<Role, Fillers.Filler> fillers = Fillers.load(source, level);
                MartialCatalog catalog = MartialCatalog.load(source, monsters, level);
                PartyScenario map = PartyScenarios.load(monsters, source.xpByChallengeRating(), 4, level).getLast();
                for (List<String> slugs : fights) {
                    for (int i = 0; i < 6; i++) {
                        ReferenceBuilds.Build b = ReferenceBuilds.ALL.get(i);
                        List<Combatant> party = PartyScenarios.assemble(
                                fillers, PartyTemplate.ALL.get(1), Genomes.build(b.genome(), catalog, HERO), b.role(), map.partyCells());
                        List<Combatant> enemies = new ArrayList<>();
                        for (String slug : slugs) {
                            enemies.add(MonsterCompiler.spawn(monsters.require(slug), new MonsterCompiler.Placement(
                                    "enemy-" + enemies.size(), Side.ENEMY, map.enemyCells().get(enemies.size()))));
                        }
                        Watch watch = new Watch(enemies, party);
                        EventLog fight = new EventLog();
                        long seed = Seeds.seedFrom("losses", level, slugs.toString(), i);
                        play(map.grid(), party, enemies, seed, event -> {
                            watch.accept(event);
                            fight.accept(event);
                            all.accept(event);
                        });
                        int legendary = fight.of(CombatEvent.Legendary.class).stream().mapToInt(CombatEvent.Legendary::taken).sum();
                        assertThat(watch.taken() + legendary + watch.toEachOther()).as("%s, seed %d", slugs, seed).isEqualTo(watch.lost);
                    }
                }
            });
        }
        assertThat(all.of(CombatEvent.AbilityUse.class)).as("at the start of a turn")
                .anyMatch(use -> use.cost().equals("none") && use.taken() > 0).anyMatch(use -> use.cost().equals("none") && use.taken() < use.damage());
        assertThat(all.of(CombatEvent.ConditionChange.class)).anyMatch(change -> change.applied() && change.condition() == Condition.PETRIFIED);
    }
}
