package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.ToDoubleFunction;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.combat.AfterCharge;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.AttackWhen;
import org.omnomnom.dnd.sim.domain.combat.ForcedMove;
import org.omnomnom.dnd.sim.domain.combat.HitWhen;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.EffectSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Ending;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.TargetState;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.content.ContentIds;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Replacement;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Routine;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Step;
import org.omnomnom.dnd.sim.domain.content.MonsterSource;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.ActionRow;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.DamageRow;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCompiler;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Picks;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Advantage;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.testsupport.HalfSaves;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/**
 * An audit of every monster in the seeds: put it next to a target that cannot fall, let the service's policy play it,
 * and compare what it does on its turns, and the legendary action it takes, with what its stat block says. The stat
 * block's side is worked out here, from the seed rows and the transcription, without the monster compiler, so a
 * mistake in how the compiler, the policy or the engine puts a turn together shows up as a difference.
 *
 * <p>A turn is the attacks the stat block prints, or an action that forces a saving throw for damage when the monster
 * has one ready that the policy's rule values above those attacks. Where such an action is a part of the Multiattack, or may
 * replace an attack of it, the turn is followed part by part, in the stat block's order. The rule is applied here to the stat
 * block's numbers; what the monster has ready is read from the log of the fight.
 *
 * <p>The turns are audited a second time among three opponents, two of them on one cell, where it shows how many
 * creatures an action catches: everyone on a cell its area covers, but one creature only when it is a single-target
 * action.
 *
 * <p>The opponents are Blinded, so that a monster beside them shoots as well as it strikes and the turn is the best its stat
 * block has. Beside one that sees it a shot is worth less to the policy; that turn is audited by itself.
 *
 * <p>Nobody casts a spell here: every monster is played as it is without its spells ({@link #withoutSpells}), which leaves all
 * that this audit reads of a stat block as it was before monsters cast. What a spell does is held to its text by
 * {@link MonsterSpellCatalogTest}, and where a monster casts it by {@link MonsterSpellsTest}.
 */
class MonsterDamageAuditTest {

    private static final String MONSTER = "monster";
    private static final String ACTION = "action";
    private static final String BONUS_ACTION = "bonus-action";
    private static final String LEGENDARY_ACTION = "legendary-action";
    /** The seed sections whose save actions the engine plays, to the names the transcription gives them. */
    private static final Map<String, String> SAVE_SECTIONS =
            Map.of(ACTION, ACTION, "bonus_action", BONUS_ACTION, "legendary_action", LEGENDARY_ACTION);
    /** The seed's word for an attack that cannot be made in melee. */
    private static final String RANGED = "ranged";
    private static final String AN_ATTACK = "an attack";
    private static final String AT_WILL = "at will";
    private static final String NOTHING = "nothing";
    private static final double TOLERANCE = 1e-9;

    /**
     * How much harder to hit an opponent is than the bonus of the monster's surest attack: that one hits it six times in ten,
     * and any other less often. An easier opponent would hide the save actions, which are then never worth more than the attacks.
     */
    private static final int ABOVE_THE_BONUS = 9;
    /**
     * The chance of a failed saving throw that the policy is told in these fights ({@link HalfSaves}), so that what it chooses does
     * not turn on how likely the opponents are to save: they make every save, or fail every save.
     */
    private static final double ASSUMED_SAVE_FAIL = 0.5;
    /** How many rounds the turn audit plays: enough for a spent Recharge action to come back, usually more than once. */
    private static final int ROUNDS = 12;
    /** A bonus to every saving throw that no DC can beat or, taken off, that no roll can make up for. */
    private static final int BEYOND_ANY_DC = 1000;

    static SqliteContentSource source;
    static List<MonsterSource> sources;
    static Map<String, MonsterTemplate> monsters;

    @BeforeAll
    static void load() {
        source = SqliteContentSource.open();
        sources = source.monsterSources();
        monsters = MonsterCatalog.load(source).all().stream().collect(Collectors.toMap(MonsterTemplate::slug, MonsterDamageAuditTest::withoutSpells));
    }

    private static MonsterTemplate monster(String slug) {
        return Objects.requireNonNull(monsters.get(slug), slug);
    }

    /** The compiled monster with no Speed: with several opponents there may be a cell that it would walk to, to catch more of them. */
    private static MonsterTemplate standingStill(MonsterTemplate t) {
        return new MonsterTemplate(
                t.slug(), t.name(), t.cr(), t.ac(), t.maxHp(), t.abilities(), 0, t.saveBonuses(), t.damageResponses(),
                t.attacks(), t.legendaryActions(), t.creatureType(), t.demon(), t.conditionImmunities(), t.routines(),
                t.legendaryOptions(), t.features(), t.fidelity(), t.saveActions(), t.specialMoves(), t.selfSpells(), t.size());
    }

    /** The compiled monster without what it casts, in its routines, among its own actions and among its legendary options. */
    private static MonsterTemplate withoutSpells(MonsterTemplate t) {
        List<AttackRoutine> routines = t.routines().stream().map(r -> new AttackRoutine(r.slots().stream().map(slot -> new AttackRoutine.Slot(
                slot.options().stream().filter(a -> a.casting() == null).toList(),
                slot.saveActions().stream().filter(a -> a.spell() == null).toList())).toList())).toList();
        List<LegendaryOption> options = t.legendaryOptions().stream()
                .filter(o -> o.onItself() == null && (o.saveAction() == null || o.saveAction().spell() == null)
                        && o.attacks().stream().allMatch(a -> a.casting() == null)).toList();
        return new MonsterTemplate(
                t.slug(), t.name(), t.cr(), t.ac(), t.maxHp(), t.abilities(), t.speedFt(), t.saveBonuses(), t.damageResponses(),
                t.attacks(), options.isEmpty() ? 0 : t.legendaryActions(), t.creatureType(), t.demon(), t.conditionImmunities(), routines,
                options, t.features(), t.fidelity(), t.saveActions().stream().filter(a -> a.spell() == null).toList(), t.specialMoves(), List.of(), t.size());
    }

    @AfterAll
    static void close() {
        source.close();
    }

    // ---- what the stat block says ---------------------------------------------------------------

    /**
     * The at-will attacks of a stat block, by name, against one opponent.
     *
     * @param damage the average damage of a hit
     * @param chance the chance that it hits, with what Advantage or Disadvantage it has
     */
    private record Attacks(Map<String, Double> damage, Map<String, Double> chance) {

        /** The attacks against an opponent of this Armor Class: a 20 always hits, and a 1 never does. */
        static Attacks at(MonsterSource src, int armorClass) {
            Map<String, Double> damage = printedAttacks(src);
            Map<String, Double> chance = new HashMap<>();
            src.actions().stream().filter(a -> a.actionSection().equals(ACTION) && damage.containsKey(a.actionName()))
                    .forEach(a -> chance.put(a.actionName(), Math.clamp(21L - armorClass + a.attackBonus(), 1, 19) / 20.0));
            return new Attacks(damage, chance);
        }

        /** What is expected of the attack; nothing is known of one that the stat block does not print. */
        double worth(String name) {
            return damage.containsKey(name) ? damage.get(name) * chance.get(name) : Double.NaN;
        }

        /** The most that {@code value} gives for any of these attacks; empty when the monster has none of them. */
        OptionalDouble most(List<String> names, ToDoubleFunction<String> value) {
            return names.stream().filter(damage::containsKey).mapToDouble(value).max();
        }

        /** The same where these have Advantage: one of two rolls has to hit. */
        Attacks withAdvantage(Set<String> names) {
            return with(names, p -> p * (2 - p));
        }

        /** Beside an opponent that sees the monster an attack that can only be made at range has Disadvantage: both rolls have to hit. */
        Attacks besideAnEnemy(MonsterSource src) {
            return with(shots(src), p -> p * p);
        }

        /** The attacks but those that can only be made at range. */
        Attacks blades(MonsterSource src) {
            Map<String, Double> blades = new LinkedHashMap<>(damage);
            blades.keySet().removeAll(shots(src));
            return new Attacks(blades, chance);
        }

        private static Set<String> shots(MonsterSource src) {
            return src.actions().stream().filter(a -> a.actionSection().equals(ACTION) && RANGED.equals(a.attackKind()))
                    .map(ActionRow::actionName).collect(Collectors.toSet());
        }

        private Attacks with(Set<String> names, UnaryOperator<Double> bearing) {
            Map<String, Double> now = new HashMap<>(chance);
            names.forEach(name -> now.computeIfPresent(name, (attack, p) -> bearing.apply(p)));
            return new Attacks(damage, now);
        }
    }

    /**
     * One part of a routine.
     *
     * @param damage what it deals at best as an attack that hits; 0 for a part that is never one
     * @param worth what is expected at best of it as an attack
     * @param attacks the attacks it may be made with
     * @param uses the actions of the stat block that it may be instead, played or not
     */
    private record Slot(double damage, double worth, List<String> attacks, List<String> uses) {

        static Slot of(List<String> names, List<String> uses, Attacks attacks) {
            return new Slot(attacks.most(names, attacks.damage()::get).orElse(0), attacks.most(names, attacks::worth).orElse(0), names, uses);
        }

        Slot orInstead(Slot other) {
            return new Slot(Math.max(damage, other.damage), Math.max(worth, other.worth), attacks, Stream.concat(uses.stream(), other.uses.stream()).toList());
        }
    }

    private static boolean hasDice(DamageRow row) {
        return row.damageDiceCount() != null && row.damageDiceCount() != 0
                && row.damageDiceSides() != null && row.damageDiceSides() != 0;
    }

    private static double mean(DamageRow row) {
        if (!hasDice(row)) {
            return row.damageAvg();
        }
        return row.damageDiceCount() * (row.damageDiceSides() + 1) / 2.0 + (row.damageBonus() != null ? row.damageBonus() : 0);
    }

    /** The damage rows of an action that it always deals: all but those at the conditional positions. */
    private static List<DamageRow> alwaysDealt(MonsterSource src, ActionRow action, List<Integer> conditional) {
        List<DamageRow> rows = src.damage().stream()
                .filter(d -> d.monsterActionID() == action.monsterActionID())
                .sorted(Comparator.comparingInt(DamageRow::damageIndex))
                .toList();
        List<DamageRow> out = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            if (!conditional.contains(i)) {
                out.add(rows.get(i));
            }
        }
        return out;
    }

    private static double total(List<DamageRow> rows) {
        return rows.stream().map(MonsterDamageAuditTest::mean).reduce(0.0, Double::sum);
    }

    /** Average damage of a hit with each at-will attack: the dice it always rolls plus any plain number. */
    private static Map<String, Double> printedAttacks(MonsterSource src) {
        MonsterMechanics m = src.mechanics();
        Map<String, Double> out = new LinkedHashMap<>();
        for (ActionRow a : src.actions()) {
            boolean atWill = a.actionSection().equals(ACTION) && a.attackKind() != null && !m.limitedUse().containsKey(a.actionName());
            if (!atWill) {
                continue;
            }
            List<Integer> sometimes = m.conditionalDamage().getOrDefault(a.actionName(), List.of()).stream()
                    .map(MonsterMechanics.ConditionalDamage::row).toList();
            List<DamageRow> dealt = alwaysDealt(src, a, sometimes);
            double total = total(dealt);
            int terms = dealt.size();
            if (m.flatDamage().containsKey(a.actionName())) {
                total += m.flatDamage().get(a.actionName()).amount();
                terms++;
            }
            if (terms > 0) {
                out.put(a.actionName(), total);
            }
        }
        return out;
    }

    /** The parts with one in place of the last {@code count}, which deal no more than the others in the one stat block that says so. */
    private static List<Slot> oneForSeveral(List<Slot> slots, Replacement swap, Attacks attacks) {
        List<Slot> parts = new ArrayList<>(slots.subList(0, slots.size() - swap.count()));
        parts.add(Slot.of(swap.attacks(), swap.abilities(), attacks));
        return parts;
    }

    /** The parts of one Multiattack alternative, after the swaps of single attacks the stat block allows, each at its best. */
    private static List<Slot> slots(Routine routine, List<Replacement> replacements, Attacks attacks) {
        List<Slot> slots = new ArrayList<>();
        for (Step step : routine.steps()) {
            slots.addAll(Collections.nCopies(step.count(), Slot.of(step.attacks(), step.abilities(), attacks)));
        }
        for (Replacement swap : replacements.stream().filter(swap -> swap.count() <= 1).toList()) {
            Slot with = Slot.of(swap.attacks(), swap.abilities(), attacks);
            // The monster gives up the attacks that deal the least (or the one the stat block names).
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < slots.size(); i++) {
                if (swap.target() == null ? slots.get(i).damage() > 0 : slots.get(i).attacks().contains(swap.target())) {
                    order.add(i);
                }
            }
            // Of equals the last: it strikes first and asks for the save when it is done.
            order.sort(Comparator.comparingDouble((Integer i) -> slots.get(i).damage()).thenComparing(Comparator.reverseOrder()));
            int count = swap.target() != null || swap.count() == 0 ? order.size() : Math.min(swap.count(), order.size());
            order.subList(0, count).forEach(i -> slots.set(i, slots.get(i).orInstead(with)));
        }
        return slots;
    }

    /** The ways the monster may spend its Attack action: each Multiattack alternative, and one attack with the strongest of them. */
    private static List<List<Slot>> printedRoutines(MonsterSource src, Attacks attacks) {
        List<List<Slot>> routines = new ArrayList<>();
        for (Routine routine : src.mechanics().routines().stream().filter(routine -> routine.condition() == null).toList()) {
            List<Slot> slots = slots(routine, src.mechanics().replacements(), attacks);
            routines.add(slots);
            src.mechanics().replacements().stream().filter(swap -> swap.count() > 1).forEach(swap -> routines.add(oneForSeveral(slots, swap, attacks)));
        }
        List<String> any = List.copyOf(attacks.damage().keySet());
        routines.add(List.of(Slot.of(any, List.of(), attacks)));
        return routines;
    }

    /** The most that is expected of a turn's attacks: the best Multiattack alternative, or the best single attack. */
    private static double printedTurn(MonsterSource src, Attacks attacks) {
        return printedRoutines(src, attacks).stream()
                .mapToDouble(routine -> routine.stream().mapToDouble(Slot::worth).sum()).max().orElseThrow();
    }

    /**
     * What the stat block prints for an action that forces a saving throw for damage.
     *
     * @param transcribed what the transcription of its prose says: the section, the area, what a success does
     * @param row its seed row: the ability, the DC and how often it can be used
     * @param dealt the seed's damage rows that a failed save always deals
     * @param described everything the engine needs of it, in the words of {@link SaveWords}
     */
    private record PrintedSave(MonsterMechanics.SaveAction transcribed, ActionRow row, List<DamageRow> dealt, String described) {

        /** The stat-block section, as the transcription names it. */
        String section() {
            return transcribed.section();
        }

        /** The average damage to one creature that fails its save. */
        double damage() {
            return total(dealt);
        }

        /**
         * What the policy's rule expects one creature in the area to take: the average damage, weighted by the assumed
         * chance of a failed save, a successful one taking half of it or none.
         */
        double expected() {
            return expected(damage());
        }

        private double expected(double onFailure) {
            return onFailure * (ASSUMED_SAVE_FAIL + (1 - ASSUMED_SAVE_FAIL) * (transcribed.halfOnSuccess() ? 0.5 : 0));
        }

        /** The same of the monster itself, by the damage it is immune, resistant or vulnerable to. */
        double expectedToItself(MonsterSource src) {
            return expected(dealt.stream().mapToDouble(component -> mean(component) * shareTaken(src, component.damageTypeID())).sum());
        }

        private static double shareTaken(MonsterSource src, Integer type) {
            return src.defenses().stream().filter(d -> d.damageTypeID() != null && d.damageTypeID().equals(type)).mapToDouble(d -> switch (d.defenseKind()) {
                case "immunity" -> 0;
                case "resistance" -> 0.5;
                case "vulnerability" -> 2;
                default -> 1;
            }).min().orElse(1);
        }

        /** Whether the area can be put on a creature in the next cell: every shape of 5 ft or more can. */
        boolean reachesTheNextCell() {
            boolean aimedFromAfar = transcribed.shape() == MonsterMechanics.Shape.SPHERE || transcribed.shape() == MonsterMechanics.Shape.SINGLE;
            return (aimedFromAfar ? transcribed.rangeFt() : transcribed.sizeFt()) >= 5;
        }

        /**
         * The least and the most one creature can take from a use: every component at its lowest and at its highest
         * roll; after a successful save each component halved and rounded down, or nothing at all.
         */
        int[] bounds(boolean saved) {
            int least = 0;
            int most = 0;
            for (DamageRow component : dealt) {
                boolean hasDice = hasDice(component);
                int bonus = component.damageBonus() != null ? component.damageBonus() : 0;
                int low = hasDice ? component.damageDiceCount() + bonus : component.damageAvg();
                int high = hasDice ? component.damageDiceCount() * component.damageDiceSides() + bonus : component.damageAvg();
                least += saved ? low / 2 : low;
                most += saved ? high / 2 : high;
            }
            return saved && !transcribed.halfOnSuccess() ? new int[] {0, 0} : new int[] {least, most};
        }
    }

    /**
     * A save action in words, so that the stat block's side (seed rows and transcription) and the compiled side can be
     * compared and a difference read.
     *
     * @param damage each component a failed save deals, in order
     * @param success what a successful save does
     */
    private record SaveWords(
            String section, Ability ability, int dc, List<String> damage, String area, String usage, String success, List<String> onFail) {

        String describe() {
            return section + ", DC " + dc + " " + ability + ", " + (damage.isEmpty() ? "no damage" : String.join(" plus ", damage)) + ", " + area
                    + ", " + usage + ", " + success + ", on a failure " + onFail;
        }
    }

    /** What a hit or a failed save does beyond damage, as the transcription has it, for a row that reaches this far. */
    private static List<String> printedEffects(List<MonsterMechanics.Effect> effects, int reachFt) {
        return effects.stream().map(e -> printedEffect(e, reachFt)).toList();
    }

    private static String printedEffect(MonsterMechanics.Effect e, int reachFt) {
        Limits.Hold hold = e.grip() == null ? null : new Limits.Hold(
                e.grip().escapeDc(), e.grip().escapeAtDisadvantage(), reachFt, e.grip().limbs(), e.grip().sparedFrom());
        String then = e.then() == null ? "" : " and then " + printedEffect(e.then(), reachFt);
        return effect(e.conditions(), e.until(), e.repeats() || e.then() != null, e.save(), e.onAttacker(), e.limits(), hold) + then + after(e.after()) + moves(e.move());
    }

    /** The same as it was compiled. */
    private static List<String> compiledEffects(List<Rider> riders) {
        return riders.stream().map(MonsterDamageAuditTest::compiledEffect).toList();
    }

    private static String compiledEffect(Rider r) {
        String then = r.then() == null ? "" : " and then " + compiledEffect(r.then());
        return effect(r.conditions(), r.until(), r.repeatSave() != null, r.save(), r.onAttacker(), r.limits().withHold(null), r.limits().hold()) + then
                + after(r.charge()) + moves(r.move());
    }

    private static String moves(ForcedMove move) {
        return move == null ? "" : " moved " + move.ft() + " ft " + move.way();
    }

    private static String after(AfterCharge charge) {
        return charge == null ? "" : " after " + charge.feet() + " ft straight toward it";
    }

    /** How far an attack carries: its reach, or its long range, or its range when it has no other. */
    private static int reachFt(AttackProfile attack) {
        if (attack.kind() == AttackKind.MELEE) {
            return attack.reachFtOrDefault();
        }
        return attack.rangeLongFt() != null ? attack.rangeLongFt() : Objects.requireNonNullElse(attack.rangeFt(), AttackProfile.DEFAULT_REACH_FT);
    }

    private static String effect(
            Set<Condition> conditions, Rider.Until until, boolean repeats, Rider.Save save, boolean onAttacker, Limits limits, Limits.Hold hold) {
        return conditions + " " + until + (repeats ? " repeating the save" : "") + " after " + save + (onAttacker ? " on itself" : "") + " " + limits + " " + hold;
    }

    private static String component(int count, int sides, int bonus, DamageType type) {
        return (count == 0 ? "a flat " + bonus : count + "d" + sides + "+" + bonus) + " " + type;
    }

    private static String success(boolean half, boolean immune, boolean oncePerRound) {
        return (half ? "half" : "nothing") + " on a success" + (immune ? ", then immune" : "") + (oncePerRound ? ", once a round" : "");
    }

    /** One damage row of the seed as the dice it stores, or as a flat amount when it stores none. */
    private static String printedComponent(DamageRow row) {
        DamageType type = ContentIds.damageTypeById(row.damageTypeID());
        return hasDice(row)
                ? component(row.damageDiceCount(), row.damageDiceSides(), row.damageBonus() != null ? row.damageBonus() : 0, type)
                : component(0, 1, row.damageAvg(), type);
    }

    /** The area the transcription describes. */
    private static String printedArea(MonsterMechanics.SaveAction save) {
        return asking(save.targetNeeds()) + switch (save.shape()) {
            case CONE -> cone(save.sizeFt());
            case LINE -> line(save.sizeFt(), save.widthFt());
            case EMANATION -> emanation(save.sizeFt());
            case SPHERE -> sphere(save.sizeFt(), save.rangeFt());
            case SINGLE -> single(save.rangeFt());
        };
    }

    private static String asking(TargetState needs) {
        return needs == null ? "" : "of those " + needs.code() + ", ";
    }

    private static String cone(int lengthFt) {
        return lengthFt + " ft cone";
    }

    private static String line(int lengthFt, int widthFt) {
        return lengthFt + " by " + widthFt + " ft line";
    }

    private static String emanation(int radiusFt) {
        return radiusFt + " ft emanation";
    }

    private static String sphere(int radiusFt, int rangeFt) {
        return radiusFt + " ft sphere within " + rangeFt + " ft";
    }

    private static String single(int rangeFt) {
        return "one creature within " + rangeFt + " ft";
    }

    /** How often the seed's columns let the action be used. */
    private static String printedUsage(ActionRow row) {
        if (row.rechargeMin() != null) {
            return recharge(row.rechargeMin());
        }
        return row.usesPerDay() != null ? perDay(row.usesPerDay()) : AT_WILL;
    }

    private static String recharge(int min) {
        return "Recharge on " + min + " or more";
    }

    private static String perDay(int uses) {
        return uses + " a day";
    }

    /** A compiled save action in the same words. */
    private static String compiledSave(String section, SaveAction a, boolean oncePerRound) {
        List<String> damage = new ArrayList<>();
        if (a.dealsDamage()) {
            damage.add(component(a.damage().count(), a.damage().sides(), a.damage().bonus(), a.damageType()));
        }
        a.extraDamage().forEach(e -> damage.add(component(e.damage().count(), e.damage().sides(), e.damage().bonus(), e.type())));
        String area = asking(a.targetNeeds()) + switch (a.area()) {
            case Area.Cone cone -> cone(cone.lengthFt());
            case Area.Line line -> line(line.lengthFt(), line.widthFt());
            case Area.Emanation emanation -> emanation(emanation.radiusFt());
            case Area.Sphere sphere -> sphere(sphere.radiusFt(), sphere.rangeFt());
            case Area.Single single -> single(single.rangeFt());
        };
        String usage = switch (a.usage()) {
            case SaveAction.Usage.Recharge recharge -> recharge(recharge.min());
            case SaveAction.Usage.PerDay perDay -> perDay(perDay.uses());
            case SaveAction.Usage.AtWill atWill -> AT_WILL;
            case SaveAction.Usage.Pool pool -> throw new IllegalStateException("no stat block draws on a pool: " + pool);
        };
        return new SaveWords(section, a.save(), a.dc(), damage, area, usage,
                success(a.halfOnSuccess(), a.immuneOnSuccess(), oncePerRound), compiledEffects(a.onFail())).describe();
    }

    /**
     * The actions, bonus actions and legendary actions that force a saving throw and that the transcription can place,
     * by name: each has a shape, nothing about it is unsupported, the seed row has the ability and the DC, and a failed
     * save always deals some of its damage or does something else that was read.
     */
    private static Map<String, PrintedSave> printedSaves(MonsterSource src) {
        Map<String, PrintedSave> out = new LinkedHashMap<>();
        for (MonsterMechanics.SaveAction save : src.mechanics().saveActions()) {
            Optional<ActionRow> row = src.actions().stream()
                    .filter(a -> save.section().equals(SAVE_SECTIONS.get(a.actionSection())) && a.actionName().equals(save.name()))
                    .findFirst();
            boolean placed = save.unsupported() == null && save.shape() != null;
            if (!placed || row.isEmpty() || row.get().saveDc() == null || row.get().saveAbilityID() == null) {
                continue;
            }
            List<DamageRow> dealt = alwaysDealt(src, row.get(), save.conditionalDamage());
            if (!dealt.isEmpty() || !save.onFail().isEmpty()) {
                // Only a legendary option can be limited to once a round.
                boolean oncePerRound = save.oncePerRound() && save.section().equals(LEGENDARY_ACTION);
                SaveWords words = new SaveWords(save.section(), ContentIds.abilityById(row.get().saveAbilityID()), row.get().saveDc(),
                        dealt.stream().map(MonsterDamageAuditTest::printedComponent).toList(), printedArea(save), printedUsage(row.get()),
                        success(save.halfOnSuccess(), save.immuneOnSuccess(), oncePerRound),
                        printedEffects(save.onFail(), save.shape() == MonsterMechanics.Shape.SPHERE ? save.sizeFt() + save.rangeFt() : Math.max(save.sizeFt(), save.rangeFt())));
                out.put(save.name(), new PrintedSave(save, row.get(), dealt, words.describe()));
            }
        }
        return out;
    }

    /** The same action as a legendary option that uses it by name, in words. */
    private static String describedAsLegendary(PrintedSave save, boolean oncePerRound) {
        String printed = save.described();
        String itsAction = save.section() + ", ";
        String success = success(save.transcribed().halfOnSuccess(), save.transcribed().immuneOnSuccess(), false);
        String once = success(save.transcribed().halfOnSuccess(), save.transcribed().immuneOnSuccess(), oncePerRound);
        return LEGENDARY_ACTION + ", " + printed.substring(itsAction.length()).replace(success, once);
    }

    /**
     * What a legendary action is best spent on against one creature standing next to the monster: an attack
     * ({@code saveAction} is null) or the save action of that name, and the damage expected of it, which makes it the best.
     */
    private record LegendaryChoice(String saveAction, double expected) {

        /** The choice in the words used for what the engine logged. */
        String describe() {
            return saveAction == null ? AN_ATTACK : savingThrows(saveAction, 1);
        }
    }

    private static String savingThrows(String saveAction, int creatures) {
        return saveAction + " against " + creatures + " creature(s)";
    }

    /**
     * The legendary option worth the most against one creature in reach, the first of equals in stat-block order: an
     * option that makes an attack is worth its strongest attack, one that forces a saving throw what that is expected to take,
     * and so is one that uses an action by name which does. The creature does nothing that could be denied it. Empty when no
     * option is any of them, or none is expected to do any damage.
     */
    private static Optional<LegendaryChoice> printedLegendaryChoice(MonsterSource src, Attacks attacks) {
        Map<String, PrintedSave> saves = printedSaves(src);
        LegendaryChoice best = null;
        for (MonsterMechanics.LegendaryOption option : src.mechanics().legendaryOptions()) {
            OptionalDouble attack = attacks.most(option.attacks(), attacks::worth);
            LegendaryChoice choice = null;
            if (attack.isPresent()) {
                choice = new LegendaryChoice(null, attack.getAsDouble());
            } else if (option.attacks().isEmpty() && saves.containsKey(option.name())
                    && saves.get(option.name()).section().equals(LEGENDARY_ACTION)) {
                choice = new LegendaryChoice(option.name(), saves.get(option.name()).expected());
            } else if (option.use() != null && saves.containsKey(option.use())) {
                choice = new LegendaryChoice(option.use(), saves.get(option.use()).expected());
            }
            if (choice != null && choice.expected() > (best == null ? 0 : best.expected())) {
                best = choice;
            }
        }
        return Optional.ofNullable(best);
    }

    // ---- who the monster fights -----------------------------------------------------------------

    /** Where the monster stands in every audited fight. */
    private static final Cell MONSTERS_CELL = new Cell(4, 4);

    /**
     * The opponents of an audited fight: where they stand and, from the transcription alone, how many of them a save
     * action catches when the monster aims it as well as it can from its own cell at one of theirs.
     */
    private enum Opponents {
        /** One, in the next cell to the east. */
        ONE(List.of(new Cell(5, 4))) {
            @Override
            int caughtAtBest(MonsterMechanics.SaveAction save) {
                return 1;
            }

            /** A sphere need not be centred on the one opponent: centred beyond it, the monster is left out. */
            @Override
            boolean isAmongThem(MonsterMechanics.SaveAction save) {
                return false;
            }
        },
        /**
         * Three, each on a cell of its own, as in any fight: two in a row to the east, 5 ft and 10 ft away, and one
         * 10 ft to the north. The monster stands next to the first and has no Speed here ({@link #standingStill}). A single-target action
         * affects one creature. A cone or a line aimed east covers the row as far as it is long, so both of the pair
         * when it is 10 ft or longer; the third stands at a right angle to that aim, and aimed at the third it catches
         * the third alone. An emanation reaches the first at 5 ft and the other two at 10 ft. A sphere centred on the
         * first's cell reaches the second, the next cell, whatever its radius, and the third when its radius is 10 ft
         * or more: that cell is one step west and two steps north of its centre.
         */
        TWO_IN_A_ROW_AND_A_THIRD(List.of(new Cell(5, 4), new Cell(6, 4), new Cell(4, 2))) {
            @Override
            int caughtAtBest(MonsterMechanics.SaveAction save) {
                boolean tenFeetOrMore = save.sizeFt() >= 10;
                return switch (save.shape()) {
                    case SINGLE -> 1;
                    case CONE, LINE -> tenFeetOrMore ? 2 : 1;
                    case EMANATION -> tenFeetOrMore ? 3 : 1;
                    case SPHERE -> tenFeetOrMore ? 3 : 2;
                };
            }

            /** Centred on the second in the row a sphere of 5 ft leaves the monster out. */
            @Override
            boolean isAmongThem(MonsterMechanics.SaveAction save) {
                return save.shape() == MonsterMechanics.Shape.SPHERE && save.sizeFt() >= 10;
            }
        };

        private final List<Cell> cells;

        Opponents(List<Cell> cells) {
            this.cells = cells;
        }

        abstract int caughtAtBest(MonsterMechanics.SaveAction save);

        /** Whether the monster stands in its own area when it catches as many as it can. */
        abstract boolean isAmongThem(MonsterMechanics.SaveAction save);

        /**
         * Where the audited fights take place: open ground with a wall behind each opponent, or another opponent, so that a push
         * leaves it where it stands. (How far one goes in the open is in {@code MonsterConditionAuditTest}.)
         */
        Grid ground() {
            Grid.Builder ground = Grid.builder(10, 10);
            for (Cell cell : cells) {
                Cell behind = new Cell(cell.x() + Integer.signum(cell.x() - MONSTERS_CELL.x()), cell.y() + Integer.signum(cell.y() - MONSTERS_CELL.y()));
                if (!cells.contains(behind)) {
                    ground.wall(behind);
                }
            }
            return ground.build();
        }
    }

    // ---- what the engine plays -----------------------------------------------------------------

    /**
     * What the monster did in the round.
     *
     * @param onItsTurn the weapons of the attacks it made on its own turn
     * @param legendary what it spent each legendary action on, in order: an attack (the log does not say with which
     *     weapon) or a save action and how many creatures had to save
     */
    private record Played(List<String> onItsTurn, List<String> legendary, boolean holdsItsTarget) {}

    /**
     * What is expected of the attacks of a turn, as the stat block and the policy's rule give them.
     *
     * @param usual the strongest attacks the monster can make in a turn
     * @param lostOnATargetHeld what of that a lone target is spared while the monster holds it: the attack that the text
     *     says cannot be aimed at it ("can't be targeted by the tyrannosaurus's Tail"); nothing for every other monster
     * @param takingHold what a turn deals with which the monster takes hold: that of an attack that holds, where another
     *     has "Advantage if the target is Grappled by" the monster; the usual for a monster without the two
     * @param whileHolding what the strongest attacks are worth at a target the monster holds, against which some have Advantage;
     *     the usual for a monster without such an attack
     * @param attacks what each attack is worth at a target it does not hold
     * @param atOneHeld and at one that it holds
     * @param quickHold the save action that holds and costs a Bonus Action, where the monster gains by it; null for every other
     */
    private record AttackTurn(double usual, double lostOnATargetHeld, double takingHold, double whileHolding, Attacks attacks, Attacks atOneHeld,
            String quickHold) {

        static AttackTurn of(MonsterSource src, Attacks attacks) {
            Map<String, MonsterMechanics.OnHit> onHit = src.mechanics().onHit();
            double lost = onHit.values().stream().flatMap(h -> h.effects().stream())
                    .filter(e -> e.grip() != null && e.grip().sparedFrom() != null)
                    .mapToDouble(e -> attacks.worth(e.grip().sparedFrom())).sum();
            double usual = printedTurn(src, attacks);
            Set<String> gainers = onHit.entrySet().stream().filter(h -> h.getValue().advantageWhen() == AttackWhen.TARGET_HELD)
                    .map(Map.Entry::getKey).collect(Collectors.toSet());
            boolean gains = !gainers.isEmpty();
            // The two that have both attacks have no Multiattack: their turn is one attack.
            OptionalDouble hold = onHit.entrySet().stream()
                    .filter(h -> gains && h.getValue().advantageWhen() == null && h.getValue().effects().stream().anyMatch(e -> e.grip() != null))
                    .mapToDouble(h -> attacks.worth(h.getKey())).findFirst();
            Attacks atOneHeld = attacks.withAdvantage(gainers);
            String quick = src.mechanics().saveActions().stream()
                    .filter(save -> gains && save.section().equals(BONUS_ACTION) && save.onFail().stream().anyMatch(e -> e.grip() != null))
                    .map(MonsterMechanics.SaveAction::name).findFirst().orElse(null);
            return new AttackTurn(usual, lost, hold.orElse(usual), printedTurn(src, atOneHeld), attacks, atOneHeld, quick);
        }

        /** Of a turn whose attacks began with nobody held by the monster, or with a target it holds, and that ended so. */
        double of(boolean heldBefore, boolean holdsAfter, Opponents opponents) {
            double begun = heldBefore ? whileHolding : takingHold;
            return begun - (holdsAfter && opponents == Opponents.ONE ? lostOnATargetHeld : 0);
        }

        /** What is expected of the attack in such a turn: more with Advantage against the target it holds. */
        double worth(String weapon, boolean holds) {
            return (holds ? atOneHeld : attacks).worth(weapon);
        }
    }

    private static boolean seizes(CombatEvent event) {
        return event instanceof CombatEvent.ConditionChange change && change.applied() && change.condition() == Condition.GRAPPLED;
    }

    /**
     * The log of a fight between the monster and opponents that cannot fall and do nothing.
     *
     * @param armorClass the opponents' Armor Class
     * @param targetSaveBonuses the opponents' saving-throw bonuses; where empty they save with an ability score of 10
     * @param seeing whether the opponents see; if not, they are Blinded throughout
     */
    private static List<CombatEvent> fight(MonsterTemplate template, Opponents opponents, int armorClass, Map<Ability, Integer> targetSaveBonuses,
            boolean seeing, long seed, int rounds) {
        Combatant monster = MonsterCompiler.spawn(opponents == Opponents.ONE ? template : standingStill(template),
                new MonsterCompiler.Placement(MONSTER, Side.ENEMY, MONSTERS_CELL));
        List<Combatant> all = new ArrayList<>(List.of(monster));
        for (Cell cell : opponents.cells) {
            Combatant opponent = target(all.size() == 1 ? "target" : "target-" + all.size(), cell, armorClass, targetSaveBonuses);
            if (!seeing) {
                opponent.addCondition(Condition.BLINDED);
            }
            all.add(opponent);
        }
        return playedBy(opponents.ground(), all, seed, rounds, HalfSaves.told(TacticalPolicy.DEFAULT));
    }

    /** An opponent that is easy to hit, that no damage of these fights fells and nothing turns to stone, which would end the fight as well. */
    private static Combatant target(String id, Cell cell, Map<Ability, Integer> saveBonuses) {
        return target(id, cell, 10, saveBonuses);
    }

    private static Combatant target(String id, Cell cell, int armorClass, Map<Ability, Integer> saveBonuses) {
        return new Combatant(CombatantSpec.builder(id, "Target", Side.PARTY, 1, AbilityScores.of(10, 10, 10, 10, 10, 10), armorClass, 1_000_000)
                .saveBonuses(saveBonuses)
                .conditionImmunities(Set.of(Condition.PETRIFIED))
                .position(cell)
                .build());
    }

    /**
     * The log of a fight in which the first creature plays by {@code policy} and nobody else does anything; without what an effect
     * costs a creature at the start of its turns, which is no deed of the monster's ({@link MonsterConditionAuditTest} audits it).
     */
    private static List<CombatEvent> playedBy(List<Combatant> all, long seed, int rounds, TurnPolicy policy) {
        return playedBy(Grid.open(10, 10), all, seed, rounds, policy);
    }

    private static List<CombatEvent> playedBy(Grid ground, List<Combatant> all, long seed, int rounds, TurnPolicy policy) {
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(ground, all, new LabeledRandom(seed))
                .policyFor(c -> c == all.get(0) ? policy : TurnPolicy.IDLE)
                .sink(log)
                .build();
        e.rollInitiative();
        for (int round = 0; round < rounds; round++) {
            e.runRound();
        }
        return log.events().stream().filter(event -> !(event instanceof CombatEvent.AbilityUse use && use.cost().equals(CombatEvent.AbilityUse.NO_COST))).toList();
    }

    /** The Armor Class that {@link #ABOVE_THE_BONUS} gives the opponents of a creature with these attack bonuses. */
    private static int armorClassAgainst(IntStream attackBonuses) {
        return attackBonuses.max().orElse(0) + ABOVE_THE_BONUS;
    }

    private static int armorClassAgainst(MonsterSource src) {
        return ABOVE_THE_BONUS + surestBonus(src);
    }

    private static int surestBonus(MonsterSource src) {
        return src.actions().stream().filter(a -> a.actionSection().equals(ACTION) && a.attackBonus() != null).mapToInt(ActionRow::attackBonus).max().orElse(0);
    }

    private static Played play(MonsterTemplate template, int armorClass, boolean seeing) {
        List<String> onItsTurn = new ArrayList<>();
        List<String> legendary = new ArrayList<>();
        boolean itsTurn = false;
        boolean holds = false;
        for (CombatEvent event : fight(template, Opponents.ONE, armorClass, Map.of(), seeing, 7, 1)) {
            holds |= seizes(event);
            if (event instanceof CombatEvent.Turn turn) {
                itsTurn = turn.id().equals(MONSTER);
            } else if (itsTurn && event instanceof CombatEvent.Attack attack && attack.attacker().equals(MONSTER)) {
                onItsTurn.add(attack.weapon());
            } else if (event instanceof CombatEvent.Legendary attack && attack.source().equals(MONSTER)) {
                legendary.add(AN_ATTACK);
            } else if (event instanceof CombatEvent.AbilityUse use && use.source().equals(MONSTER)
                    && use.cost().equals(SaveAction.Cost.LEGENDARY.code())) {
                legendary.add(savingThrows(use.ability(), use.targets()));
            }
        }
        return new Played(onItsTurn, legendary, holds);
    }

    /** The same saving-throw bonus for every ability. */
    private static Map<Ability, Integer> everySave(int bonus) {
        Map<Ability, Integer> out = new EnumMap<>(Ability.class);
        for (Ability ability : Ability.values()) {
            out.put(ability, bonus);
        }
        return out;
    }

    /** The compiled monster without its own save actions: what it is on a turn on which none of them is ready. */
    private static MonsterTemplate withoutSaveActions(MonsterTemplate t) {
        return new MonsterTemplate(
                t.slug(), t.name(), t.cr(), t.ac(), t.maxHp(), t.abilities(), t.speedFt(), t.saveBonuses(), t.damageResponses(),
                t.attacks(), t.legendaryActions(), t.creatureType(), t.demon(), t.conditionImmunities(), attacksOf(t.routines()),
                t.legendaryOptions(), t.features(), t.fidelity(), List.of(), t.specialMoves(), List.of(), t.size());
    }

    /** The routines without what they use in place of an attack; one that is nothing else is none. */
    static List<AttackRoutine> attacksOf(List<AttackRoutine> routines) {
        return routines.stream()
                .map(r -> r.slots().stream().map(AttackRoutine.Slot::options).filter(options -> !options.isEmpty()).map(AttackRoutine.Slot::new).toList())
                .filter(slots -> !slots.isEmpty()).map(AttackRoutine::new).toList();
    }

    // ---- the turns of a fight --------------------------------------------------------------------

    /**
     * Follows one monster through the log of a fight among opponents that stand still and finds the first of its turns
     * that is not the turn its stat block and the policy's rule give it.
     *
     * <p>The rule, for a monster whose opponents have plenty of Hit Points left: a save action is expected to deal
     * {@link PrintedSave#expected} to each opponent it catches at best ({@link Opponents#caughtAtBest}), less what it does to the monster
     * itself if that stands in it. Of the save
     * actions that cost an action and are ready, take the one expected to deal the most, the first of equals in
     * stat-block order; use it if that is strictly more than the attacks of the turn are expected to deal (the damage
     * of each times the chance that it hits), and make those attacks if not. Then use the bonus-action save action
     * expected to deal the most, if one is ready. An action the opponents have become immune to is worth nothing and
     * is not used.
     *
     * <p>A monster with an attack that has Advantage against whom it holds takes hold first, with another attack or with a save
     * action that costs a Bonus Action; that one comes before its attacks, and the attack then counts for more.
     *
     * <p>A monster whose Multiattack has such an action in it goes through the parts of its best routine in order. A
     * part is the action when that is ready and expected to deal strictly more than the attack it would else be, and that
     * attack if not; a part that is no attack is passed over when its action is not used. What a part is, is asked when its turn
     * comes: the aboleth's tentacle takes hold of whose memories it then consumes.
     *
     * <p>What is ready is kept from the log alone. A use spends a Recharge action until a {@code recharge} event says
     * it is back, and counts against a number of uses a day. The opponents either fail every save or make every save,
     * so they are known to be immune to an action that grants immunity on a success from that action's first use.
     */
    private static final class TurnAudit {

        private final MonsterSource src;
        private final Attacks attacks;
        private final AttackTurn attackTurn;
        /** The ways to spend the Attack action, when a save action is a part of one; empty for every other monster. */
        private final List<List<Slot>> routines;
        private final Map<String, PrintedSave> saves;
        private final Opponents opponents;
        private final boolean targetSaves;
        /** How often each save action has been used, by name. */
        private final Map<String, Integer> uses = new HashMap<>();
        /** The Recharge actions that have been used and are not back yet. */
        private final Set<String> spent = new HashSet<>();
        /** The Recharge actions rolled for since the monster's last turn. */
        private final Set<String> rolled = new HashSet<>();
        /** The actions the target has become immune to. */
        private final Set<String> immune = new HashSet<>();
        /** The opponents the log says the monster holds, and those it says lie Prone. */
        private final Map<TargetState, Set<String>> inState = Map.of(TargetState.HELD_BY_SELF, new HashSet<>(), TargetState.PRONE, new HashSet<>());
        private String difference;
        private int turns;
        private boolean openedWithASaveAction;
        private int turnsOnASaveAction;
        private int turnsOfAttacks;
        private int turnsWaitingForOne;
        private int usesAfterARecharge;
        private int bonusActionUses;
        private int singleTargetUses;
        private int turnsOnASingleTarget;
        private int usesInARoutine;
        /** What the attacks of the turn that is being read have counted for so far. */
        private double dealt;

        /**
         * @param attacks the attacks the stat block prints, against these opponents
         * @param opponents who the monster fights
         * @param targetSaves whether the opponents make every save (true) or fail every save (false)
         */
        TurnAudit(MonsterSource src, Attacks attacks, Opponents opponents, boolean targetSaves) {
            this.src = src;
            this.attacks = attacks;
            this.attackTurn = AttackTurn.of(src, attacks);
            this.saves = printedSaves(src);
            this.opponents = opponents;
            this.targetSaves = targetSaves;
            List<List<Slot>> printed = printedRoutines(src, attacks);
            this.routines = printed.stream().flatMap(List::stream).flatMap(slot -> slot.uses().stream()).anyMatch(saves::containsKey)
                    ? printed : List.of();
        }

        /** Read the log from start to end; stops at the first difference. */
        TurnAudit follow(List<CombatEvent> events) {
            int i = 0;
            while (i < events.size() && difference == null) {
                CombatEvent event = events.get(i++);
                observe(event);
                if (event instanceof CombatEvent.Recharge roll && roll.id().equals(MONSTER)) {
                    rechargeRoll(roll);
                } else if (event instanceof CombatEvent.AbilityUse use && use.source().equals(MONSTER)) {
                    // Outside its own turn: a legendary action.
                    note(use);
                } else if (event instanceof CombatEvent.Turn turn && turn.id().equals(MONSTER)) {
                    int end = i;
                    while (end < events.size() && !(events.get(end) instanceof CombatEvent.Turn) && !(events.get(end) instanceof CombatEvent.Round)) {
                        end++;
                    }
                    ownTurn(turn.round(), events.subList(i, end));
                    i = end;
                }
            }
            return this;
        }

        /** Keep up with whom the monster holds and who lies Prone. */
        private void observe(CombatEvent event) {
            if (event instanceof CombatEvent.ConditionChange change && !change.target().equals(MONSTER)) {
                Set<String> those = switch (change.condition()) {
                    case GRAPPLED -> inState.get(TargetState.HELD_BY_SELF);
                    case PRONE -> inState.get(TargetState.PRONE);
                    default -> new HashSet<>();
                };
                if (change.applied()) {
                    those.add(change.target());
                } else {
                    those.remove(change.target());
                }
            }
        }

        private boolean holds() {
            return !inState.get(TargetState.HELD_BY_SELF).isEmpty();
        }

        /** How many opponents the action catches now, aimed as well as it can be: of those in the state it asks for. */
        private int caughtAtBest(PrintedSave save) {
            int anybody = opponents.caughtAtBest(save.transcribed());
            return switch (save.transcribed().targetNeeds()) {
                case null -> anybody;
                // These opponents make every save, or none and stay under it.
                case NOT_UNDER_IT -> targetSaves || !uses.containsKey(save.row().actionName()) ? anybody : 0;
                case ENEMY, NOT_UNDEAD, NOT_A_DEMON -> anybody;
                case TargetState needs -> Math.min(anybody, inState.get(needs).size());
            };
        }

        private void differs(String what) {
            if (difference == null) {
                difference = what;
            }
        }

        private boolean ready(String name) {
            Integer aDay = saves.get(name).row().usesPerDay();
            return !spent.contains(name) && (aDay == null || uses.getOrDefault(name, 0) < aDay);
        }

        /**
         * The ready save action of that section expected to deal the most to the opponents it catches, the first of
         * equals, if it is expected to deal strictly more than {@code otherwise}. They take nothing from one they are
         * immune to.
         */
        private Optional<String> best(String section, double otherwise) {
            return bestOf(saves.keySet().stream().filter(name -> saves.get(name).section().equals(section)).toList(), otherwise);
        }

        private Optional<String> bestOf(List<String> names, double otherwise) {
            String best = null;
            double most = otherwise;
            for (String name : names) {
                double value = worthNow(name);
                if (value > most) {
                    best = name;
                    most = value;
                }
            }
            return Optional.ofNullable(best);
        }

        /** What an action is expected to deal now; 0 for one that is not ready, is of no use or is not played. */
        private double worthNow(String name) {
            PrintedSave save = saves.get(name);
            if (save == null || !ready(name) || immune.contains(name)) {
                return 0;
            }
            boolean catchesItself = opponents.isAmongThem(save.transcribed()) && save.transcribed().targetNeeds() != TargetState.ENEMY;
            return save.expected() * caughtAtBest(save) - (catchesItself ? save.expectedToItself(src) : 0);
        }

        private double worthNow(List<Slot> routine) {
            return routine.stream()
                    .mapToDouble(part -> Math.max(part.worth(), part.uses().stream().mapToDouble(this::worthNow).max().orElse(0)))
                    .sum();
        }

        /** A roll at the start of a turn: only for a spent Recharge action, once, and back on its minimum or more. */
        private void rechargeRoll(CombatEvent.Recharge roll) {
            PrintedSave save = saves.get(roll.ability());
            boolean due = save != null && save.row().rechargeMin() != null && spent.contains(roll.ability()) && rolled.add(roll.ability());
            if (!due) {
                differs("rolled to get back " + roll.ability() + ", which was not a spent Recharge action due a roll");
            } else if (roll.recharged() != (roll.d6() >= save.row().rechargeMin())) {
                differs("a " + roll.d6() + " " + (roll.recharged() ? "brought" : "did not bring") + " back " + roll.ability()
                        + ", which the stat block gives back on " + save.row().rechargeMin() + " or more");
            } else if (roll.recharged()) {
                spent.remove(roll.ability());
            }
        }

        /**
         * A use, on its own turn or as a legendary action: of something ready, on as many creatures as its area
         * catches at best, for damage within the dice. The damage is rolled once and shared, so the creatures caught
         * take the same.
         */
        private void note(CombatEvent.AbilityUse use) {
            String name = use.ability();
            PrintedSave save = saves.get(name);
            if (save == null) {
                differs("used " + name + ", which its stat block does not print as a save action the engine can play");
                return;
            }
            int caught = caughtAtBest(save);
            int[] bounds = save.bounds(targetSaves);
            if (!ready(name) || immune.contains(name)) {
                differs("used " + name + " when the log says it was spent, used up, or of no use against an immune target");
            } else if (use.targets() != caught || caught == 0) {
                differs(name + " caught " + use.targets() + " creature(s); its " + save.transcribed().shape() + " catches " + caught + " at best");
            } else if (use.damage() % caught != 0 || use.damage() < caught * bounds[0] || use.damage() > caught * bounds[1]) {
                differs(name + " dealt " + use.damage() + " to " + caught + " creature(s); its dice give " + bounds[0] + " to "
                        + bounds[1] + " to each one that " + (targetSaves ? "saves" : "fails"));
            }
            singleTargetUses += save.transcribed().shape() == MonsterMechanics.Shape.SINGLE ? 1 : 0;
            usesAfterARecharge += uses.containsKey(name) && save.row().rechargeMin() != null ? 1 : 0;
            uses.merge(name, 1, Integer::sum);
            if (save.row().rechargeMin() != null) {
                spent.add(name);
            }
            if (targetSaves && save.transcribed().immuneOnSuccess()) {
                immune.add(name);
            }
        }

        /** One of the monster's own turns: what the rule gives it against what the log says it did. */
        private void ownTurn(int round, List<CombatEvent> events) {
            turns++;
            if (!rolled.containsAll(spent)) {
                differs("round " + round + ": no roll at the start of its turn for a spent Recharge action among " + spent);
            }
            rolled.clear();
            boolean waiting = saves.entrySet().stream()
                    .anyMatch(s -> s.getValue().section().equals(ACTION) && !ready(s.getKey()) && !isPartOfARoutine(s.getKey()));
            if (!routines.isEmpty()) {
                turnOfParts(round, events, waiting);
                return;
            }
            // What the rule gives it, from what is ready as the turn starts.
            boolean heldBefore = holds();
            Optional<String> action = best(ACTION, heldBefore ? attackTurn.whileHolding() : attackTurn.usual());
            // A hold that its attacks gain by comes before them, whatever it costs.
            Optional<String> hold = Optional.ofNullable(attackTurn.quickHold()).filter(name -> !heldBefore && action.isEmpty() && ready(name));
            // What it did. Any other bonus action comes last, and what is best then depends on whom the action knocked down.
            int itsBonusAction = 0;
            while (itsBonusAction < events.size() && !(events.get(itsBonusAction) instanceof CombatEvent.AbilityUse use && costsABonusAction(use))) {
                itsBonusAction++;
            }
            List<String> weapons = new ArrayList<>();
            List<String> used = new ArrayList<>();
            dealt = 0;
            events.subList(0, itsBonusAction).forEach(event -> did(event, weapons, used));
            Optional<String> bonus = hold.or(() -> best(BONUS_ACTION, 0));
            int before = weapons.size() + used.size();
            events.subList(itsBonusAction, events.size()).forEach(event -> did(event, weapons, used));
            boolean actedAfterIt = itsBonusAction < events.size() && weapons.size() + used.size() > before + 1;
            boolean inOrder = hold.isPresent() ? before == 0 : !actedAfterIt;

            List<String> expected = new ArrayList<>();
            action.ifPresent(name -> expected.add(paidWith(name, SaveAction.Cost.ACTION.code())));
            bonus.ifPresent(name -> expected.add(paidWith(name, SaveAction.Cost.BONUS_ACTION.code())));
            // The target does nothing, so what holds it once holds it for good.
            boolean heldWhenItAttacked = heldBefore || hold.isPresent() && holds();
            double expectedOfAttacks = action.isPresent() ? 0 : attackTurn.of(heldWhenItAttacked, holds(), opponents);
            boolean same = used.equals(expected) && Math.abs(dealt - expectedOfAttacks) <= TOLERANCE && inOrder;
            if (!same) {
                differs("round " + round + ": stat block and rule " + expected + " and attacks for " + expectedOfAttacks
                        + ", played " + used + " and attacks for " + dealt + " " + weapons
                        + (inOrder ? "" : ", its bonus action not in its place"));
            }
            action.ifPresent(this::wentTo);
            turnsOfAttacks += action.isEmpty() && !attacks.damage().isEmpty() ? 1 : 0;
            turnsWaitingForOne += action.isEmpty() && waiting ? 1 : 0;
            bonusActionUses += bonus.isPresent() ? 1 : 0;
        }

        /**
         * The turn of a monster with a save action in its Multiattack: one of its actions alone, if that is worth more than the
         * whole routine, or else the parts of the routine one after the other. None of these monsters has a bonus action.
         */
        private void turnOfParts(int round, List<CombatEvent> events, boolean waiting) {
            List<Slot> routine = Picks.firstMax(routines, this::worthNow).orElseThrow();
            Optional<String> alone = best(ACTION, worthNow(routine));
            List<Slot> toCome = alone.isPresent() ? List.of(new Slot(0, 0, List.of(), List.of(alone.get()))) : routine;
            List<String> played = new ArrayList<>();
            List<String> expected = new ArrayList<>();
            int part = 0;
            for (CombatEvent event : events) {
                Optional<String> deed = deed(event);
                if (deed.isPresent()) {
                    String next = "nothing more";
                    while (part < toCome.size() && next.equals("nothing more")) {
                        next = expected(toCome.get(part++)).orElse(next);
                    }
                    expected.add(next);
                    played.add(deed.get());
                }
                did(event, new ArrayList<>(), new ArrayList<>());
            }
            toCome.subList(part, toCome.size()).stream().map(this::expected).flatMap(Optional::stream).forEach(expected::add);
            if (!played.equals(expected)) {
                differs("round " + round + ": stat block and rule " + expected + ", played " + played);
            }
            alone.ifPresent(this::wentTo);
            turnsOfAttacks += played.stream().anyMatch(deed -> deed.startsWith(AN_ATTACK)) ? 1 : 0;
            turnsWaitingForOne += alone.isEmpty() && waiting ? 1 : 0;
            usesInARoutine += alone.isPresent() ? 0 : (int) played.stream().filter(saves::containsKey).count();
        }

        private boolean isPartOfARoutine(String action) {
            return routines.stream().flatMap(List::stream).anyMatch(part -> part.uses().contains(action));
        }

        /** The turn went to one save action alone. */
        private void wentTo(String action) {
            openedWithASaveAction |= turns == 1;
            turnsOnASaveAction++;
            turnsOnASingleTarget += saves.get(action).transcribed().shape() == MonsterMechanics.Shape.SINGLE ? 1 : 0;
        }

        /** What a part of a routine is now: the action it uses, an attack for so much, or nothing. */
        private Optional<String> expected(Slot part) {
            return bestOf(part.uses(), part.worth())
                    .or(() -> part.worth() > 0 ? Optional.of(anAttackFor(part.worth())) : Optional.empty());
        }

        /** In the same words, what the monster did in an event of its turn; empty for an event that is no deed of its. */
        private Optional<String> deed(CombatEvent event) {
            return switch (event) {
                case CombatEvent.Attack attack when attack.attacker().equals(MONSTER) ->
                        Optional.of(anAttackFor(attacks.worth(attack.weapon())));
                case CombatEvent.AbilityUse use when use.source().equals(MONSTER) -> Optional.of(use.ability());
                default -> Optional.empty();
            };
        }

        private static String anAttackFor(double damage) {
            return AN_ATTACK + " for " + damage;
        }

        /** Take in one event of its turn: an attack by its weapon, a save action by its name and cost. */
        private void did(CombatEvent event, List<String> weapons, List<String> used) {
            if (event instanceof CombatEvent.Attack attack && attack.attacker().equals(MONSTER)) {
                weapons.add(attack.weapon());
                dealt += attackTurn.worth(attack.weapon(), holds());
            } else if (event instanceof CombatEvent.AbilityUse use && use.source().equals(MONSTER)) {
                note(use);
                used.add(paidWith(use.ability(), use.cost()));
            }
            observe(event);
        }

        private static boolean costsABonusAction(CombatEvent.AbilityUse use) {
            return use.source().equals(MONSTER) && use.cost().equals(SaveAction.Cost.BONUS_ACTION.code());
        }

        private static String paidWith(String name, String cost) {
            return name + " (" + cost + ")";
        }
    }

    // ---- the audit -----------------------------------------------------------------------------

    @Test
    void everyMonsterMakesTheAttacksItsStatBlockGivesIt() {
        List<String> differences = new ArrayList<>();
        int audited = 0;
        for (MonsterSource src : sources) {
            int armorClass = armorClassAgainst(src);
            Attacks attacks = Attacks.at(src, armorClass);
            if (attacks.damage().isEmpty()) {
                continue;
            }
            audited++;
            // A monster with a save action ready may use that instead (see the next test); what its attacks are is
            // seen when it has none. For a monster that has none anyway this is the monster as the service plays it.
            Played played = play(withoutSaveActions(monster(src.monster().monsterSlug())), armorClass, false);
            double printed = AttackTurn.of(src, attacks).of(false, played.holdsItsTarget(), Opponents.ONE);
            double dealt = played.onItsTurn().stream().mapToDouble(attacks::worth).sum();
            if (Math.abs(dealt - printed) > TOLERANCE) {
                differences.add(src.monster().monsterSlug() + ": stat block " + printed + ", played " + dealt + " " + played.onItsTurn());
            }
        }
        assertThat(audited).isEqualTo(338);
        assertThat(differences).as("monsters whose turn in the engine is not the turn their stat block prints").isEmpty();
    }

    /**
     * What the turn audit saw over all the monsters, to check that it saw what it is there to check.
     *
     * @param withASaveActionOfTheirOwn monsters with a save action that costs an action or a bonus action
     * @param openingWithASaveAction monsters whose first turn went to a save action alone
     * @param neverUsingTheirs monsters with a save action of their own that used none: their attacks are worth more
     * @param makingTheirAttacks monsters that made the attacks their stat block prints on at least one turn
     * @param turnsWaitingForOne turns of attacks made while a save action that takes a whole turn was spent
     * @param usesAfterARecharge uses of a Recharge action that a {@code recharge} event had brought back
     * @param singleTargetUses uses of a single-target save action, on its own turn or as a legendary action
     * @param turnsOnASingleTarget turns that went to such an action alone
     * @param usingOneInARoutine monsters that used a save action as a part of their Multiattack
     */
    private record Seen(int audited, int withASaveActionOfTheirOwn, int openingWithASaveAction, int neverUsingTheirs, int makingTheirAttacks,
            int turnsOnASaveAction, int turnsWaitingForOne, int usesAfterARecharge, int bonusActionUses, int singleTargetUses,
            int turnsOnASingleTarget, int usingOneInARoutine) {

        Seen plus(TurnAudit audit, boolean hasOneOfItsOwn) {
            return new Seen(
                    audited + 1,
                    withASaveActionOfTheirOwn + (hasOneOfItsOwn ? 1 : 0),
                    openingWithASaveAction + (audit.openedWithASaveAction ? 1 : 0),
                    neverUsingTheirs + (hasOneOfItsOwn && audit.turnsOnASaveAction + audit.bonusActionUses + audit.usesInARoutine == 0 ? 1 : 0),
                    makingTheirAttacks + (audit.turnsOfAttacks > 0 ? 1 : 0),
                    turnsOnASaveAction + audit.turnsOnASaveAction,
                    turnsWaitingForOne + audit.turnsWaitingForOne,
                    usesAfterARecharge + audit.usesAfterARecharge,
                    bonusActionUses + audit.bonusActionUses,
                    singleTargetUses + audit.singleTargetUses,
                    turnsOnASingleTarget + audit.turnsOnASingleTarget,
                    usingOneInARoutine + (audit.usesInARoutine > 0 ? 1 : 0));
        }
    }

    /**
     * Play every monster that has an attack or a save action of its own for {@link #ROUNDS} rounds and require each of
     * its turns to be the one its stat block and the policy's rule give it. Returns what was seen on the way.
     *
     * @param opponents who each monster fights
     * @param aboveTheBonus their Armor Class, counted from the monster's best attack bonus
     * @param targetSaves whether the opponents make every save or fail every save
     * @param seeing whether they see the monster, and so hinder its shots
     */
    private static Seen auditTurns(Opponents opponents, int aboveTheBonus, boolean targetSaves, boolean seeing, List<String> differences) {
        Seen seen = new Seen(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        Map<Ability, Integer> targetSaveBonuses = everySave(targetSaves ? BEYOND_ANY_DC : -BEYOND_ANY_DC);
        for (int i = 0; i < sources.size(); i++) {
            MonsterSource src = sources.get(i);
            int armorClass = surestBonus(src) + aboveTheBonus;
            Attacks inTheOpen = Attacks.at(src, armorClass);
            Attacks attacks = seeing ? inTheOpen.besideAnEnemy(src) : inTheOpen;
            boolean hasOneOfItsOwn = printedSaves(src).values().stream().anyMatch(s -> !s.section().equals(LEGENDARY_ACTION));
            if (attacks.damage().isEmpty() && !hasOneOfItsOwn) {
                continue;
            }
            // Each monster fights with a seed of its own, so that the Recharge rolls differ between monsters whose
            // actions have the same name.
            List<CombatEvent> log = fight(monster(src.monster().monsterSlug()), opponents, armorClass, targetSaveBonuses, seeing, i, ROUNDS);
            TurnAudit audit = new TurnAudit(src, attacks, opponents, targetSaves).follow(log);
            if (audit.difference != null) {
                differences.add(src.monster().monsterSlug() + " against " + opponents + (targetSaves ? " that save: " : " that fail: ") + audit.difference);
            } else if (audit.turns != ROUNDS) {
                differences.add(src.monster().monsterSlug() + ": took " + audit.turns + " turns in " + ROUNDS + " rounds");
            }
            seen = seen.plus(audit, hasOneOfItsOwn);
        }
        return seen;
    }

    @Test
    void everySaveActionReachesACreatureInTheNextCell() {
        // The turn audit puts the target in the next cell and takes it that every save action can be put on it there.
        for (MonsterSource src : sources) {
            assertThat(printedSaves(src).values()).as(src.monster().monsterSlug()).allMatch(PrintedSave::reachesTheNextCell);
        }
    }

    @Test
    void amongSeveralOpponentsAnAreaCatchesEveryoneItCoversAndASingleTargetActionOne() {
        // Three opponents that fail every save, two of them in a row. Every turn is still the one the rule gives,
        // an action now being worth what it is expected to deal to all it catches; every use, legendary actions
        // included, catches as many as its shape can from where the monster stands, a single-target action one.
        List<String> differences = new ArrayList<>();
        Seen seen = auditTurns(Opponents.TWO_IN_A_ROW_AND_A_THIRD, ABOVE_THE_BONUS, false, false, differences);
        assertThat(differences).as("monsters with a turn or a use that is not what their stat block and the rule give them").isEmpty();
        assertThat(seen.audited()).isEqualTo(338);
        // With two or three opponents to catch, 54 of the 94 monsters with a save action of their own open with it (43
        // do against one), 12 use one as a part of their Multiattack, the behir among both, and 27 never use theirs: nine
        // whose only one is a single-target action for damage, four whose area is still worth less than their attacks, eleven
        // whose only one deals no damage, and three that trample a Prone creature, which nobody here is. These opponents do
        // nothing, so they are no threat, and to hinder them is worth nothing. The bugbear stalker's Quick Grapple deals no
        // damage either, and is used for the Advantage that its Morningstar then has.
        assertThat(seen.openingWithASaveAction()).isEqualTo(54);
        assertThat(seen.usingOneInARoutine()).isEqualTo(12);
        assertThat(seen.neverUsingTheirs()).isEqualTo(27);
        // Single-target actions were used, as legendary actions and in Multiattacks, each on one creature; no turn went to
        // one alone (see the next test).
        assertThat(seen.singleTargetUses()).isPositive();
        assertThat(seen.turnsOnASingleTarget()).isZero();
    }

    @Test
    void noSingleTargetActionOfAMonstersOwnIsWorthMoreThanItsAttacks() {
        // By the stat blocks' own numbers. So no monster spends its whole action on one, whoever shares the target's cell:
        // the audits above require the attacks on such a turn, and the action only where it is a part of the Multiattack.
        // A bonus action takes nothing from the attacks (three trample).
        List<String> worthLess = new ArrayList<>();
        List<String> worthMore = new ArrayList<>();
        for (MonsterSource src : sources) {
            double attackTurn = printedTurn(src, Attacks.at(src, armorClassAgainst(src)));
            printedSaves(src).forEach((name, save) -> {
                if (save.section().equals(ACTION) && save.transcribed().shape() == MonsterMechanics.Shape.SINGLE) {
                    (save.expected() > attackTurn ? worthMore : worthLess).add(src.monster().monsterSlug() + " / " + name);
                }
            });
        }
        // 25 of the 110 actions; six of them (the lion's Roar, the glares of the mummies and the quasit, the chuul's
        // tentacles, the pirate's panache) deal no damage at all. Four are for a creature the monster holds.
        assertThat(worthMore).isEmpty();
        assertThat(worthLess).hasSize(25);
    }

    /**
     * Against one opponent that hits hard and fails every save, so that to hinder it is worth more than any attack: what each
     * monster with a save action in its Multiattack does on its first two turns, by the names in its stat block. The action is
     * used in its place among the attacks on the turn it is ready and, where it takes the place of an attack, that attack is
     * made on the turn it is not, or has nothing more to do to an opponent that is Frightened, held or Prone already.
     */
    @Test
    void aMultiattackUsesItsSaveActionWhenItIsReadyAndTheAttackItReplacesWhenNot() {
        Map<String, List<String>> turns = new TreeMap<>();
        monsters.values().stream()
                .filter(t -> t.routines().stream().flatMap(r -> r.slots().stream()).anyMatch(slot -> !slot.saveActions().isEmpty()))
                .forEach(t -> turns.put(t.slug(), firstTurnsAgainstADangerousOpponent(t)));

        String swords = "Withering Sword, Withering Sword, Withering Sword, [Entangling Rope (Requires Magic Rope)]";
        String blades = "Pact Blade, Pact Blade, Pact Blade, Pact Blade, Pact Blade, Pact Blade, [Constrict]";
        String rends = "Rend, Rend, Rend";
        assertThat(turns).hasSize(37)
                // A part of its own, at will: every turn, after the attacks.
                .containsEntry("aboleth", twice("Tentacle, Tentacle, [Consume Memories]"))
                .containsEntry("chain-devil", twice("Chain, Chain, [Conjure Infernal Chain]"))
                .containsEntry("erinyes", twice(swords))
                .containsEntry("giant-constrictor-snake", twice("Bite, [Constrict]"))
                .containsEntry("glabrezu", twice("Pincer, Pincer, [Pummel]"))
                .containsEntry("marilith", twice(blades))
                .containsEntry("mummy-lord", twice("Rotting Fist, [Dreadful Glare]"))
                // What it flings only lies Prone, from which it stands up again, and lightning deals more.
                .containsEntry("kraken", twice("Tentacle, Tentacle, [Lightning Strike]"))
                // A part of its own that does nothing more to an opponent it has frightened or paralyzed.
                .containsEntry("chuul", List.of("Pincer, Pincer, [Paralyzing Tentacles]", "Pincer, Pincer"))
                .containsEntry("doppelganger", List.of("Slam, Slam, [Unsettling Visage]", "Slam, Slam"))
                .containsEntry("mummy", List.of("Rotting Fist, Rotting Fist, [Dreadful Glare]", "Rotting Fist, Rotting Fist"))
                .containsEntry("lamia", List.of("Claw, [Corrupting Touch]", "Claw, Claw"))
                // In place of an attack: the one the text names, or else the last.
                .containsEntry("chimera", twice("Ram, Bite, [Fire Breath]"))
                // Not where what it adds is only that the opponent lies Prone: a third spear then deals more.
                .containsEntry("gladiator", twice("Spear, Spear, Spear"))
                .containsEntry("guardian-naga", twice("[Poisonous Spittle], [Poisonous Spittle]"))
                .containsEntry("lion", twice("Rend, [Roar]"))
                .containsEntry("salamander", List.of("Flame Spear, [Constrict]", "Flame Spear, Flame Spear"))
                // One that takes the whole action comes first where it is worth more than the routine.
                .containsEntry("behir", List.of("Bite, [Constrict]", "[Lightning Breath]"))
                .containsEntry("adult-copper-dragon", List.of("[Acid Breath]", rends))
                .containsEntry("young-copper-dragon", List.of("[Acid Breath]", rends))
                // Never worth the attack it would take the place of: it only slows, or deals less and does what is not read.
                .containsEntry("ancient-copper-dragon", twice(rends))
                // A breath that puts to sleep or paralyzes: against the one the claws wake it is of use again.
                .containsEntry("ancient-brass-dragon", twice("Rend, Rend, [Sleep Breath]"))
                .containsEntry("adult-brass-dragon", twice("Rend, Rend, [Sleep Breath]"))
                .containsEntry("ancient-silver-dragon", List.of("Rend, Rend, [Paralyzing Breath]", "[Cold Breath]"))
                .containsEntry("adult-silver-dragon", List.of("Rend, Rend, [Paralyzing Breath]", "[Cold Breath]"))
                .containsEntry("young-silver-dragon", List.of("Rend, Rend, [Paralyzing Breath]", "[Cold Breath]"))
                // A breath that weakens it, after the attacks; then it is under it.
                .containsEntry("ancient-gold-dragon", List.of("Rend, Rend, [Weakening Breath]", "[Fire Breath]"))
                .containsEntry("adult-gold-dragon", List.of("Rend, Rend, [Weakening Breath]", "[Fire Breath]"))
                .containsEntry("young-gold-dragon", List.of("Rend, Rend, [Weakening Breath]", "[Fire Breath]"))
                // A breath that pushes away and knocks down takes nothing from the next turn: the one that deals damage is used.
                .containsEntry("ancient-bronze-dragon", twice("[Lightning Breath]"))
                .containsEntry("adult-bronze-dragon", twice("[Lightning Breath]"))
                .containsEntry("young-bronze-dragon", twice("[Lightning Breath]"))
                // "It can replace two attacks with a use of Sleep Breath."
                .containsEntry("young-brass-dragon", List.of("Rend, [Sleep Breath]", "[Fire Breath]"))
                .containsEntry("horned-devil", twice("Searing Fork, Searing Fork, Searing Fork"))
                // To charm an opponent is worth nothing to the policy.
                .containsEntry("pirate", twice("Dagger, Dagger"))
                .containsEntry("wight", twice("Necrotic Sword, Necrotic Sword"))
                .containsEntry("planetar", twice("Radiant Sword, Radiant Sword, Radiant Sword"));
    }

    private static List<String> twice(String turn) {
        return List.of(turn, turn);
    }

    /** What the monster does on its own first two turns, in order: its attacks by name, its save actions in brackets. */
    private static List<String> firstTurnsAgainstADangerousOpponent(MonsterTemplate t) {
        AttackProfile doom = AttackProfile.builder("Doom", AttackKind.MELEE, 0, Dice.of(0, 1, 1000), DamageType.FORCE).build();
        Combatant monster = MonsterCompiler.spawn(t, new MonsterCompiler.Placement(MONSTER, Side.ENEMY, MONSTERS_CELL));
        int armorClass = armorClassAgainst(t.attacks().stream().mapToInt(AttackProfile::attackBonus));
        Combatant dangerous = new Combatant(target("target", new Cell(5, 4), armorClass, everySave(-BEYOND_ANY_DC)).spec().toBuilder().attacks(List.of(doom)).build());
        List<List<String>> turns = new ArrayList<>();
        // With this seed every attack hits that has to take hold of the opponent for the action after it.
        for (CombatEvent event : playedBy(List.of(monster, dangerous), 13, 2, HalfSaves.told(TacticalPolicy.DEFAULT))) {
            switch (event) {
                case CombatEvent.Round round -> turns.add(new ArrayList<>());
                case CombatEvent.Attack attack -> turns.getLast().add(attack.weapon());
                case CombatEvent.AbilityUse use when use.cost().equals(SaveAction.Cost.ACTION.code()) -> turns.getLast().add("[" + use.ability() + "]");
                default -> { /* no deed of its own turn */ }
            }
        }
        return turns.stream().map(turn -> String.join(", ", turn)).toList();
    }

    /** "One creature within 5 feet that has the Prone condition": on one that lies there it follows the gores, every turn. */
    @Test
    void whatTramplesAProneCreatureDoesSoAfterItsAttacks() {
        for (String slug : List.of("elephant", "gorgon", "mammoth")) {
            Combatant monster = MonsterCompiler.spawn(monster(slug), new MonsterCompiler.Placement(MONSTER, Side.ENEMY, MONSTERS_CELL));
            Combatant prone = target("target", new Cell(5, 4), everySave(-BEYOND_ANY_DC));
            prone.addCondition(Condition.PRONE);
            List<String> deeds = new ArrayList<>();
            for (CombatEvent event : playedBy(List.of(monster, prone), 7, 2, HalfSaves.told(TacticalPolicy.DEFAULT))) {
                if (event instanceof CombatEvent.Attack attack) {
                    deeds.add(attack.weapon());
                } else if (event instanceof CombatEvent.AbilityUse use) {
                    deeds.add(use.ability() + " (" + use.cost() + ")");
                }
            }
            List<String> turn = slug.equals("gorgon") ? List.of("Gore", "Trample (bonus-action)") : List.of("Gore", "Gore", "Trample (bonus-action)");
            assertThat(deeds).as(slug).isEqualTo(Stream.concat(turn.stream(), turn.stream()).toList());
        }
    }

    @Test
    void everyTurnIsTheOneItsStatBlockAndThePolicysRuleGiveIt() {
        List<String> differences = new ArrayList<>();
        Seen failing = auditTurns(Opponents.ONE, ABOVE_THE_BONUS, false, false, differences);
        Seen saving = auditTurns(Opponents.ONE, ABOVE_THE_BONUS, true, false, differences);
        assertThat(differences).as("monsters with a turn that is not the one their stat block and the policy's rule give them").isEmpty();

        for (Seen seen : List.of(failing, saving)) {
            // No monster has a save action of its own and no attack. 94 monsters have one (113 save actions: the behir, the
            // gorgon, the kraken and the brass, copper, gold and silver dragons have two). Next to one target 43 open with theirs, 11
            // use one as a part of their Multiattack, the behir among both, 39 never use theirs, their attacks being worth more
            // by the rule or nobody lying Prone, and the nalfeshnee and the bugbear stalker use their one as a bonus action.
            assertThat(seen.audited()).isEqualTo(338);
            assertThat(seen.withASaveActionOfTheirOwn()).isEqualTo(94);
            assertThat(seen.openingWithASaveAction()).isEqualTo(43);
            assertThat(seen.usingOneInARoutine()).isEqualTo(11);
            assertThat(seen.neverUsingTheirs()).isEqualTo(39);
            // Every monster but one was also seen making the attacks its stat block prints, as the service plays it: all 43
            // have a limit on their save action, and attack while it is spent. The guardian naga may spit in place of
            // each of its bites, at will, and that is worth more.
            assertThat(seen.makingTheirAttacks()).isEqualTo(337);
            // The limits were at work: the 43 spent more turns attacking for want of their save action than using
            // it, and most of the uses were of a Recharge action that had come back. One of them, the ankheg, leaves its
            // spray unused while it holds the target: its Bite has Advantage then and is worth more.
            assertThat(seen.turnsOnASaveAction() + seen.turnsWaitingForOne()).isBetween(42 * ROUNDS, 43 * ROUNDS - 1);
            assertThat(seen.turnsWaitingForOne()).isGreaterThan(seen.turnsOnASaveAction());
            assertThat(seen.usesAfterARecharge()).isGreaterThan(100);
        }
        // Two bonus actions. The nalfeshnee's Horror Nimbus (Recharge 5-6, immune after a success) comes back for a target
        // that keeps failing, and is of no more use against one that has saved. The bugbear stalker's Quick Grapple holds the
        // one that fails for good, and is tried on every turn at the one that saves.
        assertThat(failing.bonusActionUses()).isGreaterThan(2);
        assertThat(saving.bonusActionUses()).isEqualTo(1 + ROUNDS);
    }

    /** The same against opponents whom the surest attack hits 19 times in 20, and 6 times: which turn is best is not the same there. */
    @ParameterizedTest
    @ValueSource(ints = {2, 15})
    void everyTurnIsTheOneTheRuleGivesAgainstOthersThatAreEasierAndHarderToHit(int aboveTheBonus) {
        List<String> differences = new ArrayList<>();
        Seen seeing = auditTurns(Opponents.ONE, aboveTheBonus, false, true, differences);
        Seen several = auditTurns(Opponents.TWO_IN_A_ROW_AND_A_THIRD, aboveTheBonus, false, false, differences);
        assertThat(differences).as("monsters with a turn that is not the one their stat block and the policy's rule give them").isEmpty();
        assertThat(List.of(seeing.audited(), several.audited())).containsOnly(338);
    }

    /**
     * Beside an opponent that sees it a monster makes the attacks that are worth most there, a shot having to hit with
     * two rolls, and uses a save action that beats those.
     */
    @Test
    void besideAnOpponentThatSeesItAMonsterMakesTheAttacksThatAreWorthMostThere() {
        List<String> differences = new ArrayList<>();
        Seen seen = auditTurns(Opponents.ONE, ABOVE_THE_BONUS, false, true, differences);
        assertThat(differences).as("monsters with a turn that is not the one their stat block and the policy's rule give them").isEmpty();
        assertThat(seen.audited()).isEqualTo(338);

        // 14 monsters shoot in their best turn when nobody hinders it, and every one of them has blades that are worth more here.
        List<String> shootAtBest = new ArrayList<>();
        List<String> shootHereToo = new ArrayList<>();
        for (MonsterSource src : sources) {
            Attacks attacks = Attacks.at(src, armorClassAgainst(src));
            double here = printedTurn(src, attacks.besideAnEnemy(src));
            if (here < printedTurn(src, attacks)) {
                shootAtBest.add(src.monster().monsterSlug());
                if (printedTurn(src, attacks.blades(src)) < here) {
                    shootHereToo.add(src.monster().monsterSlug());
                }
            }
        }
        assertThat(shootAtBest).hasSize(14);
        assertThat(shootHereToo).isEmpty();
    }

    @Test
    void everyAttackDealsWhatItsStatBlockPrints() {
        List<String> differences = new ArrayList<>();
        for (MonsterSource src : sources) {
            Map<String, Double> printed = printedAttacks(src);
            MonsterTemplate t = monster(src.monster().monsterSlug());
            Map<String, Double> compiled = new LinkedHashMap<>();
            t.attacks().forEach(a -> compiled.merge(a.name(), a.averageDamage(), Math::max));
            if (!compiled.equals(printed)) {
                differences.add(t.slug() + ": stat block " + printed + ", compiled " + compiled);
            }
        }
        assertThat(differences).isEmpty();
    }

    /**
     * "plus 2 (1d4) Slashing damage if the attack roll had Advantage", "or 6 (1d4 + 4) Piercing damage if the swarm is
     * Bloodied": what an attack deals under its condition is what it always deals and the row of the condition, or that row
     * in place of its first.
     */
    @Test
    void everyAttackDealsWhatItsStatBlockPrintsForItsConditions() {
        Map<String, List<Double>> printed = new TreeMap<>();
        Map<String, List<Double>> compiled = new TreeMap<>();
        for (MonsterSource src : sources) {
            String slug = src.monster().monsterSlug();
            for (AttackProfile attack : monster(slug).attacks()) {
                for (AttackProfile.Conditional now : attack.conditionalDamage()) {
                    double more = now.damage().damage().mean() - (now.instead() ? attack.damage().mean() : 0);
                    compiled.put(slug + " / " + attack.name() + " " + words(now.when()), List.of(attack.averageDamage(), attack.averageDamage() + more));
                }
            }
            // The minotaur's Gore has a Recharge, which no attack of the engine has: it is not made at all.
            for (ActionRow a : src.actions().stream().filter(a -> !src.mechanics().limitedUse().containsKey(a.actionName())).toList()) {
                List<DamageRow> rows = src.damage().stream().filter(d -> d.monsterActionID() == a.monsterActionID())
                        .sorted(Comparator.comparingInt(DamageRow::damageIndex)).toList();
                MonsterMechanics.FlatDamage flat = src.mechanics().flatDamage().get(a.actionName());
                double always = total(alwaysDealt(src, a, src.mechanics().conditionalDamage().getOrDefault(a.actionName(), List.of()).stream()
                        .map(MonsterMechanics.ConditionalDamage::row).toList())) + (flat == null ? 0 : flat.amount());
                for (MonsterMechanics.ConditionalDamage now : src.mechanics().conditionalDamage().getOrDefault(a.actionName(), List.of())) {
                    if (now.when() != null) {
                        // What takes the place of the damage before it takes that of the first row, or of the plain number.
                        double replaced = now.row() == 0 ? always : mean(rows.get(0));
                        double more = mean(rows.get(now.row())) - (now.instead() ? replaced : 0);
                        printed.put(slug + " / " + a.actionName() + " " + words(now.when()), List.of(always, always + more));
                    }
                }
            }
        }
        assertThat(compiled).isEqualTo(printed).hasSize(27)
                .containsEntry("goat / Ram AfterCharge[feet=20]", List.of(1.0, 2.5))
                .containsEntry("goblin-warrior / Scimitar advantage", List.of(5.5, 8.0))
                .containsEntry("mimic / Bite target-held", List.of(12.0, 16.5));
    }

    private static String words(HitWhen when) {
        return when instanceof AttackWhen known ? known.code() : when.toString();
    }

    /** Played, with a target on its feet and with one that lies Prone: only against the second the scimitar deals the 1d4. */
    @Test
    void aGoblinDealsMoreOnlyWhenItsRollHasAdvantage() {
        List<Integer> standing = hitsOfTheScimitar(false);
        List<Integer> prone = hitsOfTheScimitar(true);
        assertThat(standing).hasSizeGreaterThan(50).allMatch(damage -> damage >= 3 && damage <= 8).contains(3, 8);
        assertThat(prone).hasSizeGreaterThan(50).allMatch(damage -> damage >= 4 && damage <= 12).contains(12);
    }

    /** The damage of the first scimitar hits of a goblin, one a fight, that were no critical hits. */
    private static List<Integer> hitsOfTheScimitar(boolean targetProne) {
        MonsterTemplate goblin = monster("goblin-warrior");
        AttackProfile scimitar = goblin.attacks().stream().filter(a -> a.name().equals("Scimitar")).findFirst().orElseThrow();
        List<Integer> dealt = new ArrayList<>();
        for (int seed = 0; seed < 200; seed++) {
            Combatant target = target("target", new Cell(5, 4), Map.of());
            if (targetProne) {
                target.applyEffect(EffectSpec.of("somebody", "Trip", Ending.OPEN, Condition.PRONE));
            }
            Combatant monster = MonsterCompiler.spawn(goblin, new MonsterCompiler.Placement(MONSTER, Side.ENEMY, MONSTERS_CELL));
            playedBy(List.of(monster, target), seed, 1, api -> api.attack(target, scimitar)).stream()
                    .filter(event -> event instanceof CombatEvent.Attack attack && attack.hit() && !attack.crit())
                    .map(event -> ((CombatEvent.Attack) event).damage()).forEach(dealt::add);
        }
        return dealt;
    }

    /**
     * "Pack Tactics. The wolf has Advantage on an attack roll against a creature if at least one of the wolf's allies is within
     * 5 feet of the creature": with an ally beside the target the first d20 of each monster with the trait is the higher of
     * the first two of its stream, and without one, or with one that is down, it is the first.
     */
    @Test
    void aPackFightsWithAdvantageBesideAnAllyThatStands() {
        List<MonsterTemplate> packs = monsters.values().stream()
                .filter(t -> t.features().stream().anyMatch(f -> f.create().id().equals("pack-tactics"))).toList();
        assertThat(packs).hasSize(20);
        int bettered = 0;
        for (MonsterTemplate pack : packs.stream().map(MonsterDamageAuditTest::withoutSaveActions).toList()) {
            for (int seed = 0; seed < 10; seed++) {
                CombatEvent.Attack alone = firstAttackBeside(pack, seed, null);
                Rng stream = new LabeledRandom(seed).stream(MONSTER + ":" + alone.weapon() + ":target");
                int first = Dice.rollD20(stream, Advantage.NORMAL);
                int second = Dice.rollD20(stream, Advantage.NORMAL);
                assertThat(alone.d20()).as(pack.slug()).isEqualTo(first);
                assertThat(firstAttackBeside(pack, seed, 0).d20()).as(pack.slug() + " beside one that is down").isEqualTo(first);
                assertThat(firstAttackBeside(pack, seed, 10).d20()).as(pack.slug() + " beside an ally").isEqualTo(Math.max(first, second));
                bettered += second > first ? 1 : 0;
            }
        }
        assertThat(bettered).isGreaterThan(50);
    }

    /** The first attack of the monster on a target; an ally of the monster with those Hit Points stands on its far side, or none. */
    private static CombatEvent.Attack firstAttackBeside(MonsterTemplate template, long seed, Integer allysHp) {
        Combatant monster = MonsterCompiler.spawn(template, new MonsterCompiler.Placement(MONSTER, Side.ENEMY, MONSTERS_CELL));
        List<Combatant> all = new ArrayList<>(List.of(monster, target("target", new Cell(5, 4), Map.of())));
        if (allysHp != null) {
            Combatant ally = new Combatant(CombatantSpec.builder("ally", "Ally", Side.ENEMY, 1, AbilityScores.allTens(), 10, 10)
                    .position(new Cell(6, 4)).build());
            ally.takeDamage(10 - allysHp, false);
            ally.stabilize(); // so that no death save brings it back to its feet
            all.add(ally);
        }
        return playedBy(all, seed, 1, HalfSaves.told(TacticalPolicy.DEFAULT)).stream()
                .filter(CombatEvent.Attack.class::isInstance).map(CombatEvent.Attack.class::cast).findFirst().orElseThrow();
    }

    @Test
    void everyAttackDoesWhatElseItsStatBlockPrintsInEveryWayItCanBeMade() {
        List<String> differences = new ArrayList<>();
        int withEffects = 0;
        for (MonsterSource src : sources) {
            for (AttackProfile attack : monster(src.monster().monsterSlug()).attacks()) {
                MonsterMechanics.OnHit text = src.mechanics().onHit().get(attack.name());
                List<String> printed = text == null ? List.of() : printedEffects(text.effects(), reachFt(attack));
                List<String> compiled = compiledEffects(attack.onHit());
                withEffects += printed.isEmpty() ? 0 : 1;
                if (!compiled.equals(printed)) {
                    differences.add(src.monster().monsterSlug() + " / " + attack.name() + ": stat block " + printed + ", compiled " + compiled);
                }
            }
        }
        assertThat(differences).isEmpty();
        assertThat(withEffects).isEqualTo(97);
    }

    @Test
    void everySaveActionIsWhatItsStatBlockPrints() {
        List<String> differences = new ArrayList<>();
        int audited = 0;
        for (MonsterSource src : sources) {
            MonsterTemplate t = monster(src.monster().monsterSlug());
            // The stat block's side: the ability, the DC, the dice and their types and the usage limit from the seed
            // rows; the area, what a success does and the once-a-round limit from the transcription.
            Map<String, String> printed = new TreeMap<>();
            Map<String, PrintedSave> saves = printedSaves(src);
            saves.forEach((name, save) -> printed.put(name, save.described()));
            src.mechanics().legendaryOptions().stream().filter(option -> saves.containsKey(option.use()))
                    .forEach(option -> printed.put(option.name(), describedAsLegendary(saves.get(option.use()), option.oncePerRound())));
            Map<String, String> compiled = new TreeMap<>();
            for (SaveAction a : t.saveActions()) {
                String section = a.cost() == SaveAction.Cost.ACTION ? ACTION : BONUS_ACTION;
                compiled.put(a.name(), compiledSave(section, a, false));
            }
            t.legendaryOptions().stream().filter(o -> o.saveAction() != null)
                    .forEach(o -> compiled.put(o.name(), compiledSave(LEGENDARY_ACTION, o.saveAction(), o.oncePerRound())));
            audited += printed.size();
            if (!compiled.equals(printed)) {
                differences.add(t.slug() + ": stat block " + printed + ", compiled " + compiled);
            }
            // Its own save actions come in the stat block's order: the first of equally good ones is the one it uses.
            List<String> printedOrder = saves.entrySet().stream()
                    .filter(save -> !save.getValue().section().equals(LEGENDARY_ACTION))
                    .map(Map.Entry::getKey)
                    .toList();
            List<String> compiledOrder = t.saveActions().stream().map(SaveAction::name).toList();
            if (!compiledOrder.equals(printedOrder)) {
                differences.add(t.slug() + ": stat block order " + printedOrder + ", compiled " + compiledOrder);
            }
        }
        // 110 actions, 8 bonus actions, 18 legendary actions and two legendary options that use an action by name.
        assertThat(audited).isEqualTo(138);
        assertThat(differences).isEmpty();
    }

    @Test
    void aLegendaryCreatureInReachSpendsOneLegendaryActionOnTheOptionWorthMost() {
        List<String> differences = new ArrayList<>();
        int withLegendaryActions = 0;
        int attackers = 0;
        int savers = 0;
        for (MonsterSource src : sources) {
            Optional<LegendaryChoice> printed = printedLegendaryChoice(src, Attacks.at(src, armorClassAgainst(src)).besideAnEnemy(src));
            withLegendaryActions += src.mechanics().legendaryOptions().isEmpty() ? 0 : 1;
            attackers += printed.filter(choice -> choice.saveAction() == null).isPresent() ? 1 : 0;
            savers += printed.filter(choice -> choice.saveAction() != null).isPresent() ? 1 : 0;
            // One other creature acts in the round, so the monster gets one legendary action: after that creature's
            // turn. An attack is logged as a Legendary event, a save action as an AbilityUse that cost a legendary
            // action.
            String expected = printed.map(LegendaryChoice::describe).orElse(NOTHING);
            List<String> spent = play(monster(src.monster().monsterSlug()), armorClassAgainst(src), true).legendary();
            String played = spent.isEmpty() ? NOTHING : String.join(", ", spent);
            if (!played.equals(expected)) {
                differences.add(src.monster().monsterSlug() + ": stat block " + expected + ", played " + played);
            }
        }
        // 32 stat blocks have legendary actions. In 30 of them an option is an attack or forces a saving throw that is
        // played: next to a lone target 23 are best off attacking and 6 using the save action (the adult and ancient
        // black and brass dragons; the kraken, whose Storm Bolt uses its Lightning Strike; and the lich, which has no option that
        // is an attack). The solar has none either, and keeps its legendary action: its Blinding Gaze deals no damage, and takes
        // nothing from a creature that does nothing.
        assertThat(withLegendaryActions).isEqualTo(32);
        assertThat(attackers).isEqualTo(23);
        assertThat(savers).isEqualTo(6);
        assertThat(differences).as("monsters whose legendary action in the engine is not the best one their stat block offers").isEmpty();
    }
}
