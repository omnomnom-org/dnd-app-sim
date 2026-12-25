package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.AfterCharge;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.EffectSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Ending;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.MoveOutcome;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.TargetState;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.ConditionChange;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Effect;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.OnHit;
import org.omnomnom.dnd.sim.domain.content.MonsterSource;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCompiler;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.Route;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * An audit of what every monster of the seeds does to its victim beyond damage: each is put next to a creature that
 * cannot fall, makes every attack it has and uses every save action it has, and the log must show after each hit and
 * each failed save exactly the conditions its text gives, and after everything else none.
 *
 * <p>What the text gives is taken from the transcription, without the monster compiler. Which of the conditions the
 * victim has at the moment is kept from the log alone, as a reader of it would: only one it does not have is gained.
 */
class MonsterConditionAuditTest {

    private static final String MONSTER = "monster";
    private static final String VICTIM = "victim";
    private static final Cell MONSTERS_CELL = new Cell(4, 4);
    private static final Cell VICTIMS_CELL = new Cell(5, 4);
    private static final int ROUNDS = 12;
    /** A bonus to every saving throw that no DC can beat or, taken off, that no roll can make up for. */
    private static final int BEYOND_ANY_DC = 1000;

    static SqliteContentSource source;
    static List<MonsterSource> sources;
    static MonsterCatalog catalog;

    @BeforeAll
    static void load() {
        source = SqliteContentSource.open();
        sources = source.monsterSources();
        catalog = MonsterCatalog.load(source);
    }

    @AfterAll
    static void close() {
        source.close();
    }

    /** The monster with these save actions as its own and no legendary actions. */
    private static MonsterTemplate with(MonsterTemplate t, List<SaveAction> saveActions) {
        return new MonsterTemplate(
                t.slug(), t.name(), t.cr(), t.ac(), t.maxHp(), t.abilities(), t.speedFt(), t.saveBonuses(), t.damageResponses(), t.attacks(), 0,
                t.creatureType(), t.conditionImmunities(), MonsterDamageAuditTest.attacksOf(t.routines()), List.of(), t.features(), t.fidelity(), saveActions,
                t.specialMoves());
    }

    /**
     * Every save action the monster has, its legendary ones as actions, so that it can use them on its own turn. A legendary
     * option that uses one of the monster's own actions is that action again.
     */
    private static List<SaveAction> asActions(MonsterTemplate t) {
        List<SaveAction> all = new ArrayList<>(t.saveActions());
        t.legendaryOptions().stream().map(LegendaryOption::saveAction).filter(a -> a != null).forEach(all::add);
        return all.stream().map(a -> a.at(SaveAction.Cost.ACTION)).distinct().toList();
    }

    private static List<CombatEvent> fight(MonsterTemplate t, TurnPolicy monsters, boolean victimSaves) {
        Map<Ability, Integer> saves = new EnumMap<>(Ability.class);
        for (Ability ability : Ability.values()) {
            saves.put(ability, victimSaves ? BEYOND_ANY_DC : -BEYOND_ANY_DC);
        }
        Combatant monster = MonsterCompiler.spawn(t, new MonsterCompiler.Placement(MONSTER, Side.ENEMY, MONSTERS_CELL));
        Combatant victim = new Combatant(CombatantSpec.builder(VICTIM, VICTIM, Side.PARTY, 1, AbilityScores.allTens(), 10, 1_000_000)
                .saveBonuses(saves).position(VICTIMS_CELL).build());
        EventLog log = new EventLog();
        // The victim gets up and tries to get free, so that it can be knocked down and seized again.
        TurnPolicy struggles = api -> {
            api.standUp();
            api.escape();
        };
        Encounter fight = Encounter.builder(Grid.open(10, 10), List.of(monster, victim), new LabeledRandom(3))
                .policyFor(c -> c == monster ? monsters : struggles).sink(log).build();
        fight.rollInitiative();
        for (int round = 0; round < ROUNDS; round++) {
            fight.runRound();
        }
        return log.events();
    }

    /** What the log of one monster's fight says against what its text gives, and how much there was to see. */
    private static final class Reading {
        private final String slug;
        private final List<String> differences;
        private final Set<Condition> has = EnumSet.noneOf(Condition.class);
        /** The attacks and actions that hold the victim now. */
        private final Set<String> holding = new HashSet<>();
        /** What comes over the victim when an effect it has is over because it failed the save of it again, by what gave it. */
        private final Map<String, Effect> secondStages = new HashMap<>();
        int gained;
        int withoutEffect;

        Reading(String slug, List<String> differences) {
            this.slug = slug;
            this.differences = differences;
        }

        /** What the victim should gain of these effects: the conditions it lacks, a grip only if this one holds it not. */
        private List<ConditionChange> expected(String name, List<Effect> effects, boolean victimSaves) {
            List<ConditionChange> out = new ArrayList<>();
            Set<Condition> now = EnumSet.copyOf(has.isEmpty() ? EnumSet.noneOf(Condition.class) : has);
            for (Effect effect : effects) {
                boolean kept = effect.save() != null && victimSaves || effect.grip() != null && !holding.add(name);
                if (!kept) {
                    if (effect.then() != null) {
                        secondStages.put(name, effect.then());
                    }
                    EnumSet<Condition> given = EnumSet.noneOf(Condition.class);
                    given.addAll(effect.conditions());
                    given.stream().filter(now::add).forEach(c -> out.add(ConditionChange.gained(VICTIM, c, MONSTER, name)));
                }
            }
            return out;
        }

        /** The first stage of an effect in two is over, and not by a success: the second comes, with the name of the first. */
        private List<ConditionChange> secondStageAfter(ConditionChange lost) {
            if (!lost.cause().equals(ConditionChange.ENDED) || secondStages.size() != 1) {
                return List.of();
            }
            Map.Entry<String, Effect> stage = secondStages.entrySet().iterator().next();
            secondStages.clear();
            return expected(stage.getKey(), List.of(stage.getValue()), false);
        }

        void follow(List<CombatEvent> events, Map<String, List<Effect>> onHit, Map<String, List<Effect>> onFail, boolean victimSaves) {
            for (int i = 0; i < events.size(); i++) {
                CombatEvent event = events.get(i);
                List<ConditionChange> due = List.of();
                if (event instanceof CombatEvent.Attack attack && attack.attacker().equals(MONSTER) && attack.hit()) {
                    due = expected(attack.weapon(), onHit.getOrDefault(attack.weapon(), List.of()), victimSaves);
                } else if (event instanceof CombatEvent.AbilityUse use && use.source().equals(MONSTER)) {
                    due = victimSaves ? List.of() : expected(use.ability(), onFail.getOrDefault(use.ability(), List.of()), false);
                } else if (event instanceof ConditionChange change && !change.applied()) {
                    has.remove(change.condition());
                    if (change.cause().equals(ConditionChange.ESCAPED)) {
                        holding.clear();
                    }
                    due = secondStageAfter(change);
                }
                List<ConditionChange> seen = new ArrayList<>();
                while (i + 1 < events.size() && events.get(i + 1) instanceof ConditionChange change && change.applied()) {
                    seen.add(change);
                    has.add(change.condition());
                    i++;
                }
                if (!seen.equals(due)) {
                    differences.add(slug + ": after " + event + " the text gives " + due + ", the log shows " + seen);
                }
                gained += seen.size();
                withoutEffect += seen.isEmpty() ? 1 : 0;
            }
        }
    }

    /** The victim lies Prone, or in the monster's grip, when the action asks for that. */
    private static void putInTheStateFor(SaveAction action, Combatant victim) {
        if (action.targetNeeds() == TargetState.PRONE) {
            victim.addCondition(Condition.PRONE);
        } else if (action.targetNeeds() == TargetState.HELD_BY_SELF) {
            victim.applyEffect(EffectSpec.of(MONSTER, "a grip", Ending.OPEN, Condition.GRAPPLED)
                    .limiting(Limits.NONE.withHold(new Limits.Hold(BEYOND_ANY_DC, false, 5, 1, null))));
        }
    }

    /** Attacks with each of its attacks in turn, a different one first each round, as often as it may. */
    private static TurnPolicy everyAttack(MonsterTemplate t) {
        int[] next = {0};
        List<AttackProfile> attacks = t.attacks();
        return api -> {
            int most = Math.max(1, t.routines().stream().map(AttackRoutine::slots).mapToInt(List::size).max().orElse(1));
            for (int i = 0; i < Math.max(most, attacks.size()); i++) {
                Combatant victim = api.enemies().get(0);
                api.attack(victim, attacks.get(next[0]++ % attacks.size()));
            }
        };
    }

    @Test
    void everyHitIsFollowedByTheConditionsItsTextGivesAndNoOther() {
        List<String> differences = new ArrayList<>();
        int monsters = 0;
        int attacksWithEffects = 0;
        int gained = 0;
        for (MonsterSource src : sources) {
            MonsterTemplate t = catalog.require(src.monster().monsterSlug());
            if (t.attacks().isEmpty()) {
                continue;
            }
            Map<String, List<Effect>> onHit = new HashMap<>();
            for (AttackProfile attack : t.attacks()) {
                OnHit text = src.mechanics().onHit().get(attack.name());
                // The monster stands beside its victim throughout: nothing here comes after a charge (see the test of those).
                onHit.put(attack.name(), text == null ? List.of() : text.effects().stream().filter(e -> e.after() == null).toList());
            }
            for (boolean victimSaves : new boolean[] {false, true}) {
                Reading reading = new Reading(t.slug(), differences);
                reading.follow(fight(with(t, List.of()), everyAttack(t), victimSaves), onHit, Map.of(), victimSaves);
                gained += reading.gained;
            }
            attacksWithEffects += (int) onHit.values().stream().filter(e -> e.stream().anyMatch(x -> !x.conditions().isEmpty())).count();
            monsters++;
        }
        assertThat(differences).isEmpty();
        assertThat(monsters).isEqualTo(337);
        // The attacks that give a condition, and enough of them seen to come off.
        assertThat(attacksWithEffects).isEqualTo(66);
        assertThat(gained).isGreaterThan(500);
    }

    /**
     * The monster with that attack walks this far straight toward its victim and makes it; what the first hit does. (With the seeds
     * from 6 on, the 1d4 that the charging goat deals in place of its 1 damage does not come up 1.)
     */
    private static List<CombatEvent> firstHitAfter(MonsterTemplate t, AttackProfile attack, int walkFt) {
        for (int seed = 6; seed < 100; seed++) {
            Combatant victim = new Combatant(CombatantSpec.builder(VICTIM, VICTIM, Side.PARTY, 1, AbilityScores.allTens(), 10, 1_000_000)
                    .position(new Cell(12, 4)).build());
            int from = 12 - (attack.reachFtOrDefault() + walkFt) / 5;
            Combatant monster = MonsterCompiler.spawn(t, new MonsterCompiler.Placement(MONSTER, Side.ENEMY, new Cell(from, 4)));
            EventLog log = new EventLog();
            TurnPolicy charges = api -> {
                List<Cell> straight = IntStream.rangeClosed(0, walkFt / 5).mapToObj(step -> new Cell(from + step, 4)).toList();
                assertThat(api.move(new Route(straight))).isEqualTo(MoveOutcome.ARRIVED);
                api.attack(victim, attack);
            };
            Encounter fight = Encounter.builder(Grid.open(14, 10), List.of(monster, victim), new LabeledRandom(seed))
                    .policyFor(c -> c == monster ? charges : TurnPolicy.IDLE).sink(log).build();
            fight.rollInitiative();
            fight.runRound();
            boolean hit = log.of(CombatEvent.Attack.class).stream().anyMatch(a -> a.hit() && !a.crit());
            if (hit) {
                return log.events();
            }
        }
        throw new AssertionError(t.slug() + " never hit with " + attack.name());
    }

    private static int damage(List<CombatEvent> events) {
        return events.stream().filter(CombatEvent.Attack.class::isInstance).mapToInt(e -> ((CombatEvent.Attack) e).damage()).findFirst().orElseThrow();
    }

    /**
     * "If ... the boar moved 20+ feet straight toward it immediately before the hit": every attack that asks for a charge, made
     * after one of its length and after one a step shorter. The two fights roll alike, so that the difference is the charge's.
     */
    @Test
    void aChargeOfItsFullLengthDoesWhatTheTextSaysAndAShorterOneDoesNot() {
        List<String> knockDown = new ArrayList<>();
        List<String> hurtMore = new ArrayList<>();
        List<String> tooSlow = new ArrayList<>();
        for (MonsterSource src : sources) {
            MonsterTemplate t = with(catalog.require(src.monster().monsterSlug()), List.of());
            for (AttackProfile attack : t.attacks()) {
                OptionalInt feet = Stream.concat(
                                attack.onHit().stream().map(Rider::charge).filter(Objects::nonNull),
                                attack.conditionalDamage().stream().map(AttackProfile.Conditional::when).filter(AfterCharge.class::isInstance).map(AfterCharge.class::cast))
                        .mapToInt(AfterCharge::feet).max();
                if (feet.isPresent() && t.speedFt() < feet.getAsInt()) {
                    tooSlow.add(t.slug());
                } else if (feet.isPresent()) {
                    List<CombatEvent> full = firstHitAfter(t, attack, feet.getAsInt());
                    List<CombatEvent> tooShort = firstHitAfter(t, attack, feet.getAsInt() - 5);
                    assertThat(tooShort).as(t.slug()).noneMatch(ConditionChange.class::isInstance);
                    if (full.contains(ConditionChange.gained(VICTIM, Condition.PRONE, MONSTER, attack.name()))) {
                        knockDown.add(t.slug());
                    }
                    if (damage(full) > damage(tooShort)) {
                        hurtMore.add(t.slug());
                    }
                }
            }
        }
        assertThat(knockDown).containsExactly("boar", "elephant", "elk", "giant-boar", "giant-elk", "giant-goat", "gorgon", "mammoth", "minotaur-skeleton",
                "rhinoceros", "triceratops", "warhorse", "warhorse-skeleton", "wereboar-boar", "wereboar-hybrid");
        assertThat(hurtMore).containsExactly("boar", "elk", "giant-boar", "giant-elk", "giant-goat", "goat", "minotaur-skeleton",
                "rhinoceros", "triceratops", "warhorse", "wereboar-boar", "wereboar-hybrid");
        assertThat(tooSlow).as("it swims 40 ft and walks 5").containsExactly("giant-seahorse");
    }

    @Test
    void everyFailedSaveIsFollowedByTheConditionsTheTextGivesAndASuccessByNone() {
        List<String> differences = new ArrayList<>();
        int actions = 0;
        int gainedByFailing = 0;
        for (MonsterSource src : sources) {
            MonsterTemplate t = catalog.require(src.monster().monsterSlug());
            for (SaveAction action : asActions(t)) {
                Map<String, List<Effect>> onFail = Map.of(action.name(), src.mechanics().saveActions().stream()
                        .filter(s -> s.name().equals(action.name())).findFirst().orElseThrow().onFail());
                TurnPolicy uses = api -> {
                    putInTheStateFor(action, api.enemies().get(0));
                    api.useSaveAction(action, VICTIMS_CELL);
                };
                for (boolean victimSaves : new boolean[] {false, true}) {
                    List<CombatEvent> log = fight(with(t, List.of(action)), uses, victimSaves);
                    assertThat(log.stream().filter(e -> e instanceof CombatEvent.AbilityUse(var who, var what, var cost, var targets, var damage)
                            && who.equals(MONSTER) && what.equals(action.name()))).as(t.slug() + " / " + action.name()).isNotEmpty();
                    Reading reading = new Reading(t.slug(), differences);
                    reading.follow(log, Map.of(), onFail, victimSaves);
                    if (victimSaves) {
                        assertThat(reading.gained).as(t.slug() + " / " + action.name()).isZero();
                    } else {
                        gainedByFailing += reading.gained;
                    }
                }
                actions++;
            }
        }
        assertThat(differences).isEmpty();
        assertThat(actions).isEqualTo(127);
        assertThat(gainedByFailing).isGreaterThan(100);
    }
}
