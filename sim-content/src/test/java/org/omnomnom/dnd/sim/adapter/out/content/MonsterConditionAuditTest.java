package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiPredicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.AfterCharge;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.EffectSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Ending;
import org.omnomnom.dnd.sim.domain.combat.ForcedMove;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.MoveOutcome;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.TargetState;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.ConditionChange;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Effect;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.OnHit;
import org.omnomnom.dnd.sim.domain.content.MonsterSource;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCompiler;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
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
    /** How many cells there are in a row, and a Speed with which one gets up and walks from one end to the other. */
    private static final int WIDTH = 10;
    private static final int A_LONG_WAY = 1000;
    /** A bonus to every saving throw that no DC can beat or, taken off, that no roll can make up for. */
    private static final int BEYOND_ANY_DC = 1000;

    /** What a use costs that is no deed of the monster's: what an effect takes at the start of its bearer's turns. */
    private static final String NO_COST = CombatEvent.AbilityUse.NO_COST;
    private static final Map<String, List<MonsterMechanicsGenerator.Row>> SEED = MonsterMechanicsGenerator.readStatBlocks();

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
     * option that uses one of the monster's own actions is that action again. Without its spells: what they do has its text in the
     * seed's spells, and is read there ({@link MonsterSpellCatalogTest}).
     */
    private static List<SaveAction> asActions(MonsterTemplate t) {
        List<SaveAction> all = new ArrayList<>(t.saveActions());
        t.legendaryOptions().stream().map(LegendaryOption::saveAction).filter(a -> a != null).forEach(all::add);
        return all.stream().filter(a -> a.spell() == null).map(a -> a.at(SaveAction.Cost.ACTION)).distinct().toList();
    }

    private static List<CombatEvent> fight(MonsterTemplate t, TurnPolicy monsters, boolean victimSaves) {
        Map<Ability, Integer> saves = new EnumMap<>(Ability.class);
        for (Ability ability : Ability.values()) {
            saves.put(ability, victimSaves ? BEYOND_ANY_DC : -BEYOND_ANY_DC);
        }
        Combatant monster = MonsterCompiler.spawn(t, new MonsterCompiler.Placement(MONSTER, Side.ENEMY, MONSTERS_CELL));
        Combatant victim = new Combatant(CombatantSpec.builder(VICTIM, VICTIM, Side.PARTY, 1, AbilityScores.allTens(), 10, 1_000_000)
                .saveBonuses(saves).speedFt(A_LONG_WAY).position(VICTIMS_CELL).build());
        EventLog log = new EventLog();
        // The victim gets up, tries to get free and comes back, so that it can be knocked down, seized and pushed again.
        TurnPolicy struggles = api -> {
            api.standUp();
            api.escape();
            int x = api.self().position().x();
            if (x > VICTIMS_CELL.x()) {
                api.move(new Route(IntStream.rangeClosed(0, x - VICTIMS_CELL.x()).mapToObj(step -> new Cell(x - step, VICTIMS_CELL.y())).toList()));
            }
        };
        Encounter fight = Encounter.builder(Grid.open(WIDTH, 10), List.of(monster, victim), new LabeledRandom(3))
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
        /** What the victim has when it fails the save against an aura of the monster's, by the name of that. */
        private final Map<String, List<Effect>> auras = new HashMap<>();
        private final List<String> differences;
        private final Set<Condition> has = EnumSet.noneOf(Condition.class);
        /** The attacks and actions that hold the victim now. */
        private final Set<String> holding = new HashSet<>();
        /** What comes over the victim when an effect it has is over because it failed the save of it again, by what gave it. */
        private final Map<String, Effect> secondStages = new HashMap<>();
        /** The column the victim stands in; it never leaves the row it shares with the monster. */
        private int column = VICTIMS_CELL.x();
        int gained;
        int moved;
        int withoutEffect;

        Reading(MonsterSource src, List<String> differences) {
            this.slug = src.monster().monsterSlug();
            src.mechanics().saveActions().stream().filter(s -> s.aura() != null).forEach(s -> auras.put(s.name(), s.onFail()));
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

        /** Where these effects take the victim: straight along the row, to the edge or beside the monster at the farthest. */
        private int columnAfter(List<Effect> effects, boolean victimSaves) {
            int to = column;
            for (Effect effect : effects) {
                if (effect.move() != null && !(effect.save() != null && victimSaves)) {
                    int cells = effect.move().ft() / 5;
                    to = effect.move().way() == ForcedMove.Way.AWAY
                            ? Math.min(WIDTH - 1, to + cells)
                            : Math.max(MONSTERS_CELL.x() + 1, to - cells);
                }
            }
            return to;
        }

        /** The victim has been pushed or pulled, in one move that costs it nothing, as far as {@code to}; or not at all. */
        private int followMove(List<CombatEvent> events, int next, int to) {
            CombatEvent event = next < events.size() ? events.get(next) : null;
            boolean movedNow = event instanceof CombatEvent.Move move && move.id().equals(VICTIM) && move.costFt() == 0
                    && move.from().equals(new Cell(column, VICTIMS_CELL.y())) && move.to().equals(new Cell(to, VICTIMS_CELL.y()));
            if (movedNow != (to != column)) {
                differences.add(slug + ": the text takes the victim from column " + column + " to " + to + ", the log shows " + event);
            }
            column = to;
            moved += movedNow ? 1 : 0;
            return movedNow ? next + 1 : next;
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
                List<Effect> effects = List.of();
                if (event instanceof CombatEvent.Move(var who, var from, var to, var costFt, var path) && who.equals(VICTIM)) {
                    column = to.x();
                } else if (event instanceof CombatEvent.Attack attack && attack.attacker().equals(MONSTER) && attack.hit()) {
                    effects = onHit.getOrDefault(attack.weapon(), List.of());
                    due = expected(attack.weapon(), effects, victimSaves);
                } else if (event instanceof CombatEvent.AbilityUse use && use.source().equals(MONSTER)) {
                    effects = victimSaves ? List.of() : (use.cost().equals(NO_COST) ? auras : onFail).getOrDefault(use.ability(), List.of());
                    due = expected(use.ability(), effects, false);
                } else if (event instanceof ConditionChange change && !change.applied()) {
                    has.remove(change.condition());
                    if (change.cause().equals(ConditionChange.ESCAPED)) {
                        holding.clear();
                    }
                    due = secondStageAfter(change);
                }
                i = followMove(events, i + 1, columnAfter(effects, victimSaves)) - 1;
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
        int moved = 0;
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
                Reading reading = new Reading(src, differences);
                reading.follow(fight(with(t, List.of()), everyAttack(t), victimSaves), onHit, Map.of(), victimSaves);
                gained += reading.gained;
                moved += reading.moved;
            }
            attacksWithEffects += (int) onHit.values().stream().filter(e -> e.stream().anyMatch(x -> !x.conditions().isEmpty())).count();
            monsters++;
        }
        assertThat(differences).isEmpty();
        assertThat(monsters).isEqualTo(337);
        // The attacks that give a condition, and enough of them seen to come off.
        assertThat(attacksWithEffects).isEqualTo(68);
        assertThat(gained).isGreaterThan(500);
        // Three attacks push: the fire giant's, the satyr's and the tough boss's. A creature beside the monster is not pulled.
        assertThat(moved).isGreaterThan(30);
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
                    assertThat(tooShort).as(t.slug()).isNotEmpty().noneMatch(ConditionChange.class::isInstance);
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

    /** "The target loses 5 (1d10) Hit Points", "the target takes 21 (6d6) Poison damage", each "at the start of each of its turns". */
    private static final Pattern EACH_TURN = Pattern.compile("(?:takes|loses) \\d+ \\((\\d+)d(\\d+)(?: \\+ \\d+)?\\) (Hit Points|[A-Z][a-z]+ damage) at the start of each of its turns");

    /** What the monster can do with the row of that name: its attack, or its save action. */
    private static List<Rider> riders(MonsterTemplate t, String name) {
        return Stream.concat(
                t.attacks().stream().filter(a -> a.name().equals(name)).flatMap(a -> a.onHit().stream()),
                t.saveActions().stream().filter(a -> a.name().equals(name)).flatMap(a -> a.onFail().stream())).toList();
    }

    /** What the log says one of the monster's rows cost the victim at the start of its turns, when it fails every save. */
    private static List<Integer> costs(MonsterTemplate t, String name) {
        List<SaveAction> uses = t.saveActions().stream().filter(a -> a.name().equals(name)).toList();
        TurnPolicy policy = uses.isEmpty() ? everyAttack(t) : api -> api.useSaveAction(uses.getFirst(), VICTIMS_CELL);
        return fight(with(t, uses), policy, false).stream()
                .flatMap(e -> e instanceof CombatEvent.AbilityUse use && use.cost().equals(NO_COST) && use.ability().equals(name) ? Stream.of(use) : Stream.empty())
                .map(CombatEvent.AbilityUse::damage).toList();
    }

    /** The text of the seed against what the engine takes: whether it is damage, with which dice, and on how many turns. */
    @Test
    void whatATextTakesAtTheStartOfEachTurnIsTaken() {
        List<String> taken = new ArrayList<>();
        List<String> notPlayed = new ArrayList<>();
        for (MonsterSource src : sources) {
            MonsterTemplate t = catalog.require(src.monster().monsterSlug());
            for (MonsterMechanicsGenerator.Row row : SEED.get(t.slug())) {
                Matcher text = EACH_TURN.matcher(row.text());
                if (!text.find()) {
                    continue;
                }
                String where = t.slug() + " / " + row.name();
                List<Limits.Ongoing> played = riders(t, row.name()).stream().map(r -> r.limits().ongoing()).filter(Objects::nonNull).toList();
                if (played.isEmpty()) {
                    notPlayed.add(where);
                    continue;
                }
                int dice = Integer.parseInt(text.group(1));
                int sides = Integer.parseInt(text.group(2));
                String type = played.getFirst().type() == null ? "Hit Points" : played.getFirst().type().code() + " damage";
                assertThat(type).as(where).isEqualToIgnoringCase(text.group(3));
                assertThat(played).as(where).isNotEmpty().allSatisfy(ongoing -> assertThat(ongoing.dice()).isEqualTo(Dice.of(dice, sides)));
                assertThat(costs(t, row.name())).as(where).hasSizeBetween(ROUNDS - 2, ROUNDS).allMatch(cost -> cost >= dice && cost <= dice * sides);
                taken.add(where);
            }
        }
        assertThat(taken).containsExactly("bearded-devil / Infernal Glaive", "horned-devil / Infernal Tail", "pit-fiend / Bite", "vrock / Spores");
        // A rug that smothers, a mound that engulfs and a kraken that swallows; the djinni's whirlwind says it in other words.
        assertThat(notPlayed).containsExactly("animated-rug-of-smothering / Smother", "kraken / Swallow", "shambling-mound / Engulf");
    }

    /** "Any creature that starts its turn in a 5-foot Emanation originating from the ghast": every turn, or until it succeeds once. */
    @Test
    void anAuraAsksEveryTurnThatStartsInItAndNoMoreOnceTheTextSaysSo() {
        List<String> asking = new ArrayList<>();
        for (MonsterSource src : sources) {
            List<MonsterMechanics.SaveAction> auras = src.mechanics().saveActions().stream().filter(s -> s.aura() != null).toList();
            MonsterTemplate t = with(catalog.require(src.monster().monsterSlug()), List.of());
            for (MonsterMechanics.SaveAction aura : auras) {
                asking.add(t.slug() + " / " + aura.name());
                for (boolean victimSaves : new boolean[] {false, true}) {
                    long asked = fight(t, TurnPolicy.IDLE, victimSaves).stream()
                            .filter(e -> e.equals(new CombatEvent.AbilityUse(MONSTER, aura.name(), NO_COST, 1, 0, 0))).count();
                    assertThat(asked).as(t.slug()).isEqualTo(victimSaves && aura.immuneOnSuccess() ? 1 : ROUNDS);
                }
            }
        }
        assertThat(asking).containsExactly("ghast / Stench", "hezrou / Stench", "pit-fiend / Fear Aura", "sea-hag / Vile Appearance");
    }

    /** What the text of the seed says burns around the monster at the end of its turns. */
    private static final Pattern AT_THE_END_OF_ITS_TURNS = Pattern.compile(
            "At the end of each of the [a-z' -]+ turns, .* in a (\\d+)-foot Emanation .* takes \\d+ \\((\\d+)d(\\d+)\\) ([A-Z][a-z]+) damage");

    /** The text of the seed against what the log says, for one who stands at the edge of the aura and one a step farther off. */
    @Test
    void whatBurnsAroundAMonsterBurnsAtTheEndOfEveryTurnOfIt() {
        List<String> burning = new ArrayList<>();
        for (MonsterSource src : sources) {
            MonsterTemplate t = with(catalog.require(src.monster().monsterSlug()), List.of());
            for (MonsterMechanicsGenerator.Row row : SEED.get(t.slug())) {
                Matcher text = AT_THE_END_OF_ITS_TURNS.matcher(row.text());
                if (row.section().equals("trait") && text.find()) {
                    int cells = Integer.parseInt(text.group(1)) / 5;
                    int dice = Integer.parseInt(text.group(2));
                    int sides = Integer.parseInt(text.group(3));
                    burning.add(t.slug() + " / " + row.name());
                    assertThat(burns(t, row.name(), cells, null)).as(t.slug()).hasSize(ROUNDS).allMatch(damage -> damage >= dice && damage <= dice * sides);
                    assertThat(burns(t, row.name(), cells + 1, null)).as(t.slug()).isEmpty();
                    DamageType type = DamageType.fromCode(text.group(4).toLowerCase(Locale.ROOT));
                    assertThat(burns(t, row.name(), cells, type)).as(t.slug()).isNotEmpty().containsOnly(0);
                }
            }
        }
        assertThat(burning).containsExactly(
                "azer-sentinel / Fire Aura", "balor / Fire Aura", "fire-elemental / Fire Aura", "remorhaz / Heat Aura", "salamander / Fire Aura");
    }

    /** What each turn of an idle monster costs one that stands so many cells away, and is immune to that type. */
    private static List<Integer> burns(MonsterTemplate t, String name, int cells, DamageType immuneTo) {
        Combatant monster = MonsterCompiler.spawn(t, new MonsterCompiler.Placement(MONSTER, Side.ENEMY, MONSTERS_CELL));
        Combatant victim = new Combatant(CombatantSpec.builder(VICTIM, VICTIM, Side.PARTY, 1, AbilityScores.allTens(), 10, 1_000_000)
                .damageResponses(immuneTo == null ? Map.of() : Map.of(immuneTo, DamageResponse.IMMUNE))
                .position(new Cell(MONSTERS_CELL.x() + cells, MONSTERS_CELL.y())).build());
        EventLog log = new EventLog();
        Encounter.builder(Grid.open(WIDTH, 10), List.of(monster, victim), new LabeledRandom(3)).sink(log).build().run(ROUNDS);
        return log.of(CombatEvent.AbilityUse.class).stream().filter(use -> use.ability().equals(name) && use.cost().equals(NO_COST))
                .map(CombatEvent.AbilityUse::damage).toList();
    }

    /** The victim stands as far off as the attack or the action reaches; how far one use takes it, and whether it then lies Prone. */
    private static String pulled(MonsterTemplate t, int reachFt, BiPredicate<TurnApi, Combatant> use) {
        for (int seed = 1; seed < 100; seed++) {
            Combatant monster = MonsterCompiler.spawn(t, new MonsterCompiler.Placement(MONSTER, Side.ENEMY, new Cell(0, 4)));
            Combatant victim = new Combatant(CombatantSpec.builder(VICTIM, VICTIM, Side.PARTY, 1, AbilityScores.allTens(), 5, 1_000_000)
                    .position(new Cell(reachFt / 5, 4)).build());
            boolean[] used = {false};
            Encounter fight = Encounter.builder(Grid.open(40, 10), List.of(monster, victim), new LabeledRandom(seed))
                    .policyFor(c -> c == monster ? api -> used[0] = use.test(api, victim) : TurnPolicy.IDLE).build();
            fight.rollInitiative();
            fight.runRound();
            int feet = reachFt - 5 * victim.position().x();
            if (used[0] && feet > 0) {
                return feet + " ft" + (victim.hasCondition(Condition.PRONE) ? ", Prone" : "");
            }
        }
        throw new AssertionError(t.slug() + " never pulled anybody");
    }

    /** The merrow's harpoon can be thrust as well as thrown: at a creature beside it, which goes nowhere. */
    @Test
    void whatPullsBringsItsVictimAsFarAsTheTextSays() {
        Map<String, String> pulls = new TreeMap<>();
        for (MonsterTemplate t : catalog.all()) {
            for (AttackProfile attack : t.attacks().stream().filter(a -> a.onHit().stream().anyMatch(MonsterConditionAuditTest::pulls)).toList()) {
                int reachFt = attack.kind() == AttackKind.MELEE ? attack.reachFtOrDefault() : attack.rangeFt();
                if (reachFt > 5) {
                    pulls.put(t.slug() + " / " + attack.name() + " from " + reachFt + " ft",
                            pulled(with(t, List.of()), reachFt, (api, victim) -> api.attack(victim, attack).orElse(0) > 0));
                }
            }
            for (SaveAction action : t.saveActions()) {
                if (action.onFail().stream().anyMatch(MonsterConditionAuditTest::pulls)) {
                    int reachFt = action.area().aimedReachFt();
                    pulls.put(t.slug() + " / " + action.name() + " from " + reachFt + " ft",
                            pulled(with(t, List.of(action)), reachFt, (api, victim) -> api.useSaveAction(action, victim.position()).isPresent()));
                }
            }
        }
        assertThat(pulls).containsOnly(
                Map.entry("balor / Flame Whip from 30 ft", "25 ft, Prone"),
                Map.entry("chain-devil / Conjure Infernal Chain from 60 ft", "30 ft"),
                Map.entry("merrow / Harpoon from 20 ft", "15 ft"),
                Map.entry("shambling-mound / Charged Tendril from 10 ft", "5 ft"));
    }

    private static boolean pulls(Rider rider) {
        return rider.move() != null && rider.move().way() == ForcedMove.Way.TOWARD;
    }

    @Test
    void everyFailedSaveIsFollowedByTheConditionsTheTextGivesAndASuccessByNone() {
        List<String> differences = new ArrayList<>();
        int actions = 0;
        int gainedByFailing = 0;
        Set<String> push = new TreeSet<>();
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
                    assertThat(log.stream().filter(e -> e instanceof CombatEvent.AbilityUse(var who, var what, var cost, var targets, var damage, var taken)
                            && who.equals(MONSTER) && what.equals(action.name()))).as(t.slug() + " / " + action.name()).isNotEmpty();
                    Reading reading = new Reading(src, differences);
                    reading.follow(log, Map.of(), onFail, victimSaves);
                    if (victimSaves) {
                        assertThat(reading.gained).as(t.slug() + " / " + action.name()).isZero();
                    } else {
                        gainedByFailing += reading.gained;
                    }
                    if (reading.moved > 0) {
                        push.add(t.slug() + " / " + action.name());
                    }
                }
                actions++;
            }
        }
        assertThat(differences).isEmpty();
        assertThat(actions).isEqualTo(136);
        assertThat(gainedByFailing).isGreaterThan(100);
        assertThat(push).containsExactly("adult-bronze-dragon / Repulsion Breath", "adult-silver-dragon / Cold Gale",
                "ancient-bronze-dragon / Repulsion Breath", "ancient-silver-dragon / Cold Gale", "bronze-dragon-wyrmling / Repulsion Breath",
                "young-bronze-dragon / Repulsion Breath");
    }
}
