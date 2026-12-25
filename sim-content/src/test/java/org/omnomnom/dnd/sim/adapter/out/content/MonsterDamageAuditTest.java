package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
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
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.ai.TacticsWeights;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackWhen;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.EffectSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Ending;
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
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Advantage;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/**
 * An audit of every monster in the seeds: put it next to a target that cannot fall, let the service's policy play it,
 * and compare what it does on its turns, and the legendary action it takes, with what its stat block says. The stat
 * block's side is worked out here, from the seed rows and the transcription, without the monster compiler, so a
 * mistake in how the compiler, the policy or the engine puts a turn together shows up as a difference.
 *
 * <p>A turn is the attacks the stat block prints, or an action that forces a saving throw for damage when the monster
 * has one ready that the policy's rule values above those attacks. The rule is applied here to the stat block's
 * numbers; what the monster has ready is read from the log of the fight.
 *
 * <p>The turns are audited a second time among three opponents, two of them on one cell, where it shows how many
 * creatures an action catches: everyone on a cell its area covers, but one creature only when it is a single-target
 * action.
 *
 * <p>The opponents are Blinded, so that a monster beside them shoots as well as it strikes and the turn is the best its stat
 * block has. Beside one that sees it a shot is worth less to the policy; that turn is audited by itself.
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

    /** The chance of a hit the policy assumes when it estimates what a turn of attacks will do. */
    private static final double ASSUMED_HIT = TacticsWeights.DEFAULT.assumedHitChance();
    /**
     * The chance of a failed saving throw the policy assumes when it values a save action. The policy keeps the figure
     * to itself ({@code TacticalPolicy.ASSUMED_SAVE_FAIL} is not public), so it is repeated here.
     */
    private static final double ASSUMED_SAVE_FAIL = 0.5;
    /** How many rounds the turn audit plays: enough for a spent Recharge action to come back, usually more than once. */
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

    // ---- what the stat block says ---------------------------------------------------------------

    /** One attack of a routine: what it deals at best, and the attacks it may be made with. */
    private record Slot(double damage, List<String> attacks) {}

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

    /**
     * What each of the attacks is worth beside an opponent that sees the monster, by the policy's rule: one that can only be made at
     * range would have Disadvantage, and counts for its damage times the assumed chance of a hit.
     */
    private static Map<String, Double> worthBesideAnEnemy(MonsterSource src, Map<String, Double> attacks) {
        Map<String, Double> out = new LinkedHashMap<>(attacks);
        src.actions().stream().filter(a -> a.actionSection().equals(ACTION) && RANGED.equals(a.attackKind()))
                .forEach(a -> out.computeIfPresent(a.actionName(), (name, damage) -> damage * ASSUMED_HIT));
        return out;
    }

    /** The attacks but those that can only be made at range. */
    private static Map<String, Double> blades(MonsterSource src, Map<String, Double> attacks) {
        Map<String, Double> out = new LinkedHashMap<>(attacks);
        src.actions().stream().filter(a -> a.actionSection().equals(ACTION) && RANGED.equals(a.attackKind())).forEach(a -> out.remove(a.actionName()));
        return out;
    }

    private static OptionalDouble strongest(List<String> names, Map<String, Double> attacks) {
        return names.stream().filter(attacks::containsKey).mapToDouble(attacks::get).max();
    }

    /** The slots of one Multiattack alternative, after the swaps the stat block allows, each at its best. */
    private static List<Slot> slots(Routine routine, List<Replacement> replacements, Map<String, Double> attacks) {
        List<Slot> slots = new ArrayList<>();
        for (Step step : routine.steps()) {
            OptionalDouble best = strongest(step.attacks(), attacks);
            for (int i = 0; best.isPresent() && i < step.count(); i++) {
                slots.add(new Slot(best.getAsDouble(), step.attacks()));
            }
        }
        for (Replacement swap : replacements) {
            OptionalDouble with = strongest(swap.attacks(), attacks);
            if (with.isEmpty()) {
                continue;
            }
            // The monster gives up the attacks that deal the least (or the one the stat block names).
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < slots.size(); i++) {
                if (swap.target() == null || slots.get(i).attacks().contains(swap.target())) {
                    order.add(i);
                }
            }
            order.sort(Comparator.comparingDouble(i -> slots.get(i).damage()));
            int count = swap.target() != null || swap.count() == 0 ? order.size() : Math.min(swap.count(), order.size());
            for (int i : order.subList(0, count)) {
                slots.set(i, new Slot(Math.max(slots.get(i).damage(), with.getAsDouble()), slots.get(i).attacks()));
            }
        }
        return slots;
    }

    /** The most a turn's attacks deal if all of them hit: the best Multiattack alternative, or the best single attack. */
    private static double printedTurn(MonsterSource src, Map<String, Double> attacks) {
        double best = attacks.values().stream().mapToDouble(Double::doubleValue).max().orElse(0);
        for (Routine routine : src.mechanics().routines()) {
            if (routine.condition() == null) {
                double total = slots(routine, src.mechanics().replacements(), attacks).stream().mapToDouble(Slot::damage).sum();
                best = Math.max(best, total);
            }
        }
        return best;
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
            return damage() * (ASSUMED_SAVE_FAIL + (1 - ASSUMED_SAVE_FAIL) * (transcribed.halfOnSuccess() ? 0.5 : 0));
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
        return effects.stream().map(e -> effect(e.conditions(), e.until(), e.repeats(), e.save(), e.onAttacker(), e.limits(),
                e.grip() == null ? null : new Limits.Hold(
                        e.grip().escapeDc(), e.grip().escapeAtDisadvantage(), reachFt, e.grip().limbs(), e.grip().sparedFrom()))).toList();
    }

    /** The same as it was compiled. */
    private static List<String> compiledEffects(List<Rider> riders) {
        return riders.stream().map(r -> effect(
                r.conditions(), r.until(), r.repeatSave() != null, r.save(), r.onAttacker(), r.limits().withHold(null), r.limits().hold())).toList();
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

    /**
     * What a legendary action is best spent on against one creature standing next to the monster: an attack
     * ({@code saveAction} is null) or the save action of that name, and the average damage that makes it the best.
     */
    private record LegendaryChoice(String saveAction, double damage) {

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
     * option that makes an attack is worth its strongest attack, one that forces a saving throw for damage what a
     * failed save takes. Empty when no option is either.
     */
    private static Optional<LegendaryChoice> printedLegendaryChoice(MonsterSource src, Map<String, Double> attacks) {
        Map<String, PrintedSave> saves = printedSaves(src);
        LegendaryChoice best = null;
        for (MonsterMechanics.LegendaryOption option : src.mechanics().legendaryOptions()) {
            OptionalDouble attack = strongest(option.attacks(), attacks);
            LegendaryChoice choice = null;
            if (attack.isPresent()) {
                choice = new LegendaryChoice(null, attack.getAsDouble());
            } else if (option.attacks().isEmpty() && saves.containsKey(option.name())
                    && saves.get(option.name()).section().equals(LEGENDARY_ACTION)) {
                choice = new LegendaryChoice(option.name(), saves.get(option.name()).damage());
            }
            if (choice != null && (best == null || choice.damage() > best.damage())) {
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
        },
        /**
         * Three, each on a cell of its own, as in any fight: two in a row to the east, 5 ft and 10 ft away, and one
         * 10 ft to the north. The monster stands next to the first and never needs to move. A single-target action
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
        };

        private final List<Cell> cells;

        Opponents(List<Cell> cells) {
            this.cells = cells;
        }

        abstract int caughtAtBest(MonsterMechanics.SaveAction save);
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
     * What the attacks of a turn deal if all of them hit, as the stat block and the policy's rule give them.
     *
     * @param usual the strongest attacks the monster can make in a turn
     * @param lostOnATargetHeld what of that a lone target is spared while the monster holds it: the attack that the text
     *     says cannot be aimed at it ("can't be targeted by the tyrannosaurus's Tail"); nothing for every other monster
     * @param takingHold what a turn deals with which the monster takes hold: that of an attack that holds, where another
     *     has "Advantage if the target is Grappled by" the monster; the usual for a monster without the two
     */
    private record AttackTurn(double usual, double lostOnATargetHeld, double takingHold) {

        static AttackTurn of(MonsterSource src, Map<String, Double> attacks) {
            Map<String, MonsterMechanics.OnHit> onHit = src.mechanics().onHit();
            double lost = onHit.values().stream().flatMap(h -> h.effects().stream())
                    .filter(e -> e.grip() != null && e.grip().sparedFrom() != null)
                    .mapToDouble(e -> attacks.get(e.grip().sparedFrom())).sum();
            double usual = printedTurn(src, attacks);
            boolean gains = onHit.values().stream().anyMatch(h -> h.advantageWhen() == AttackWhen.TARGET_HELD);
            // The two that have both attacks have no Multiattack: their turn is one attack.
            OptionalDouble hold = onHit.entrySet().stream()
                    .filter(h -> gains && h.getValue().advantageWhen() == null && h.getValue().effects().stream().anyMatch(e -> e.grip() != null))
                    .mapToDouble(h -> attacks.get(h.getKey())).findFirst();
            return new AttackTurn(usual, lost, hold.orElse(usual));
        }

        /** Of a turn that began with nobody held by the monster, or with a target it holds, and that ended so. */
        double of(boolean heldBefore, boolean holdsAfter, Opponents opponents) {
            double begun = heldBefore ? usual : takingHold;
            return begun - (holdsAfter && opponents == Opponents.ONE ? lostOnATargetHeld : 0);
        }
    }

    private static boolean seizes(CombatEvent event) {
        return event instanceof CombatEvent.ConditionChange change && change.applied() && change.condition() == Condition.GRAPPLED;
    }

    /**
     * The log of a fight between the monster and opponents that cannot fall and do nothing.
     *
     * @param targetSaveBonuses the opponents' saving-throw bonuses; where empty they save with an ability score of 10
     * @param seeing whether the opponents see; if not, they are Blinded throughout
     */
    private static List<CombatEvent> fight(MonsterTemplate template, Opponents opponents, Map<Ability, Integer> targetSaveBonuses,
            boolean seeing, long seed, int rounds) {
        Combatant monster = MonsterCompiler.spawn(template, new MonsterCompiler.Placement(MONSTER, Side.ENEMY, MONSTERS_CELL));
        List<Combatant> all = new ArrayList<>(List.of(monster));
        for (Cell cell : opponents.cells) {
            Combatant opponent = target(all.size() == 1 ? "target" : "target-" + all.size(), cell, targetSaveBonuses);
            if (!seeing) {
                opponent.addCondition(Condition.BLINDED);
            }
            all.add(opponent);
        }
        return playedBy(all, seed, rounds, TacticalPolicy.DEFAULT);
    }

    private static Combatant target(String id, Cell cell, Map<Ability, Integer> saveBonuses) {
        return new Combatant(CombatantSpec.builder(id, "Target", Side.PARTY, 1, AbilityScores.of(10, 10, 10, 10, 10, 10), 10, 1_000_000)
                .saveBonuses(saveBonuses)
                .position(cell)
                .build());
    }

    /** The log of a fight in which the first creature plays by {@code policy} and nobody else does anything. */
    private static List<CombatEvent> playedBy(List<Combatant> all, long seed, int rounds, TurnPolicy policy) {
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(Grid.open(10, 10), all, new LabeledRandom(seed))
                .policyFor(c -> c == all.get(0) ? policy : TurnPolicy.IDLE)
                .sink(log)
                .build();
        e.rollInitiative();
        for (int round = 0; round < rounds; round++) {
            e.runRound();
        }
        return log.events();
    }

    private static Played play(MonsterTemplate template, boolean seeing) {
        List<String> onItsTurn = new ArrayList<>();
        List<String> legendary = new ArrayList<>();
        boolean itsTurn = false;
        boolean holds = false;
        for (CombatEvent event : fight(template, Opponents.ONE, Map.of(), seeing, 7, 1)) {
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
                t.attacks(), t.legendaryActions(), t.creatureType(), t.conditionImmunities(), t.routines(),
                t.legendaryOptions(), t.features(), t.fidelity(), List.of());
    }

    // ---- the turns of a fight --------------------------------------------------------------------

    /**
     * Follows one monster through the log of a fight among opponents that stand still and finds the first of its turns
     * that is not the turn its stat block and the policy's rule give it.
     *
     * <p>The rule, for a monster whose opponents have plenty of Hit Points left: a save action is expected to deal
     * {@link PrintedSave#expected} to each opponent it catches at best ({@link Opponents#caughtAtBest}). Of the save
     * actions that cost an action and are ready, take the one expected to deal the most, the first of equals in
     * stat-block order; use it if that is strictly more than the attacks of the turn are expected to deal (all of
     * them, times the assumed chance of a hit), and make those attacks if not. Then use the bonus-action save action
     * expected to deal the most, if one is ready. An action the opponents have become immune to is worth nothing and
     * is not used.
     *
     * <p>What is ready is kept from the log alone. A use spends a Recharge action until a {@code recharge} event says
     * it is back, and counts against a number of uses a day. The opponents either fail every save or make every save,
     * so they are known to be immune to an action that grants immunity on a success from that action's first use.
     */
    private static final class TurnAudit {

        private final Map<String, Double> attacks;
        private final AttackTurn attackTurn;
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

        /**
         * @param attacks the average damage of each attack the stat block prints
         * @param attackTurn what the attacks of one turn deal if all of them hit
         * @param saves the save actions the stat block prints, in its order
         * @param opponents who the monster fights
         * @param targetSaves whether the opponents make every save (true) or fail every save (false)
         */
        TurnAudit(
                Map<String, Double> attacks, AttackTurn attackTurn, Map<String, PrintedSave> saves, Opponents opponents, boolean targetSaves) {
            this.attacks = attacks;
            this.attackTurn = attackTurn;
            this.saves = saves;
            this.opponents = opponents;
            this.targetSaves = targetSaves;
        }

        /** How often the monster used a save action of that section and shape. */
        int usesOf(String section, MonsterMechanics.Shape shape) {
            return saves.entrySet().stream()
                    .filter(save -> save.getValue().section().equals(section) && save.getValue().transcribed().shape() == shape)
                    .mapToInt(save -> uses.getOrDefault(save.getKey(), 0))
                    .sum();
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
            TargetState needs = save.transcribed().targetNeeds();
            return needs == null ? anybody : Math.min(anybody, inState.get(needs).size());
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
            String best = null;
            double most = otherwise;
            for (Map.Entry<String, PrintedSave> save : saves.entrySet()) {
                int caught = caughtAtBest(save.getValue());
                double value = immune.contains(save.getKey()) ? 0 : save.getValue().expected() * caught;
                if (save.getValue().section().equals(section) && ready(save.getKey()) && value > most) {
                    best = save.getKey();
                    most = value;
                }
            }
            return Optional.ofNullable(best);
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
            boolean waiting = saves.entrySet().stream().anyMatch(s -> s.getValue().section().equals(ACTION) && !ready(s.getKey()));
            // What the rule gives it, from what is ready as the turn starts.
            Optional<String> action = best(ACTION, attackTurn.usual() * ASSUMED_HIT);
            // What it did. Its bonus action comes last, and what is best then depends on whom the action knocked down.
            boolean heldBefore = holds();
            int itsBonusAction = 0;
            while (itsBonusAction < events.size() && !(events.get(itsBonusAction) instanceof CombatEvent.AbilityUse use && costsABonusAction(use))) {
                itsBonusAction++;
            }
            List<String> weapons = new ArrayList<>();
            List<String> used = new ArrayList<>();
            events.subList(0, itsBonusAction).forEach(event -> did(event, weapons, used));
            Optional<String> bonus = best(BONUS_ACTION, 0);
            int before = weapons.size() + used.size();
            events.subList(itsBonusAction, events.size()).forEach(event -> did(event, weapons, used));
            boolean actedAfterIt = itsBonusAction < events.size() && weapons.size() + used.size() > before + 1;

            List<String> expected = new ArrayList<>();
            action.ifPresent(name -> expected.add(paidWith(name, SaveAction.Cost.ACTION.code())));
            bonus.ifPresent(name -> expected.add(paidWith(name, SaveAction.Cost.BONUS_ACTION.code())));
            // The target does nothing, so what holds it once holds it for good.
            double expectedOfAttacks = action.isPresent() ? 0 : attackTurn.of(heldBefore, holds(), opponents);
            double dealt = weapons.stream().mapToDouble(weapon -> attacks.getOrDefault(weapon, Double.NaN)).sum();
            boolean same = used.equals(expected) && Math.abs(dealt - expectedOfAttacks) <= TOLERANCE && !actedAfterIt;
            if (!same) {
                differs("round " + round + ": stat block and rule " + expected + " and attacks for " + expectedOfAttacks
                        + ", played " + used + " and attacks for " + dealt + " " + weapons
                        + (actedAfterIt ? ", some of it after its bonus action" : ""));
            }
            openedWithASaveAction |= turns == 1 && action.isPresent();
            turnsOnASaveAction += action.isPresent() ? 1 : 0;
            turnsOfAttacks += action.isEmpty() && !attacks.isEmpty() ? 1 : 0;
            turnsWaitingForOne += action.isEmpty() && waiting ? 1 : 0;
            bonusActionUses += bonus.isPresent() ? 1 : 0;
        }

        /** Take in one event of its turn: an attack by its weapon, a save action by its name and cost. */
        private void did(CombatEvent event, List<String> weapons, List<String> used) {
            observe(event);
            if (event instanceof CombatEvent.Attack attack && attack.attacker().equals(MONSTER)) {
                weapons.add(attack.weapon());
            } else if (event instanceof CombatEvent.AbilityUse use && use.source().equals(MONSTER)) {
                note(use);
                used.add(paidWith(use.ability(), use.cost()));
            }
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
            Map<String, Double> attacks = printedAttacks(src);
            if (attacks.isEmpty()) {
                continue;
            }
            audited++;
            // A monster with a save action ready may use that instead (see the next test); what its attacks are is
            // seen when it has none. For a monster that has none anyway this is the monster as the service plays it.
            Played played = play(withoutSaveActions(catalog.require(src.monster().monsterSlug())), false);
            double printed = AttackTurn.of(src, attacks).of(false, played.holdsItsTarget(), Opponents.ONE);
            double dealt = played.onItsTurn().stream().mapToDouble(attacks::get).sum();
            if (Math.abs(dealt - printed) > TOLERANCE) {
                differences.add(src.monster().monsterSlug() + ": stat block " + printed + ", played " + dealt + " " + played.onItsTurn());
            }
        }
        assertThat(audited).isEqualTo(337);
        assertThat(differences).as("monsters whose turn in the engine is not the turn their stat block prints").isEmpty();
    }

    /**
     * What the turn audit saw over all the monsters, to check that it saw what it is there to check.
     *
     * @param withASaveActionOfTheirOwn monsters with a save action that costs an action or a bonus action
     * @param openingWithASaveAction monsters whose first turn went to a save action
     * @param neverUsingTheirs monsters with a save action of their own that used none: their attacks are worth more
     * @param makingTheirAttacks monsters that made the attacks their stat block prints on at least one turn
     * @param turnsWaitingForOne turns of attacks made while a save action that costs an action was spent
     * @param usesAfterARecharge uses of a Recharge action that a {@code recharge} event had brought back
     * @param singleTargetUses uses of a single-target save action, on its own turn or as a legendary action
     * @param singleTargetUsesOnItsTurn those of them that cost an action or a bonus action
     */
    private record Seen(int audited, int withASaveActionOfTheirOwn, int openingWithASaveAction, int neverUsingTheirs, int makingTheirAttacks,
            int turnsOnASaveAction, int turnsWaitingForOne, int usesAfterARecharge, int bonusActionUses, int singleTargetUses,
            int singleTargetUsesOnItsTurn) {

        Seen plus(TurnAudit audit, boolean hasOneOfItsOwn) {
            return new Seen(
                    audited + 1,
                    withASaveActionOfTheirOwn + (hasOneOfItsOwn ? 1 : 0),
                    openingWithASaveAction + (audit.openedWithASaveAction ? 1 : 0),
                    neverUsingTheirs + (hasOneOfItsOwn && audit.turnsOnASaveAction + audit.bonusActionUses == 0 ? 1 : 0),
                    makingTheirAttacks + (audit.turnsOfAttacks > 0 ? 1 : 0),
                    turnsOnASaveAction + audit.turnsOnASaveAction,
                    turnsWaitingForOne + audit.turnsWaitingForOne,
                    usesAfterARecharge + audit.usesAfterARecharge,
                    bonusActionUses + audit.bonusActionUses,
                    singleTargetUses + audit.singleTargetUses,
                    singleTargetUsesOnItsTurn + audit.usesOf(ACTION, MonsterMechanics.Shape.SINGLE)
                            + audit.usesOf(BONUS_ACTION, MonsterMechanics.Shape.SINGLE));
        }
    }

    /**
     * Play every monster that has an attack or a save action of its own for {@link #ROUNDS} rounds and require each of
     * its turns to be the one its stat block and the policy's rule give it. Returns what was seen on the way.
     *
     * @param opponents who each monster fights
     * @param targetSaves whether the opponents make every save or fail every save
     * @param seeing whether they see the monster, and so hinder its shots
     */
    private static Seen auditTurns(Opponents opponents, boolean targetSaves, boolean seeing, List<String> differences) {
        Seen seen = new Seen(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        Map<Ability, Integer> targetSaveBonuses = everySave(targetSaves ? BEYOND_ANY_DC : -BEYOND_ANY_DC);
        for (int i = 0; i < sources.size(); i++) {
            MonsterSource src = sources.get(i);
            Map<String, Double> attacks = seeing ? worthBesideAnEnemy(src, printedAttacks(src)) : printedAttacks(src);
            Map<String, PrintedSave> saves = printedSaves(src);
            boolean hasOneOfItsOwn = saves.values().stream().anyMatch(s -> !s.section().equals(LEGENDARY_ACTION));
            if (attacks.isEmpty() && !hasOneOfItsOwn) {
                continue;
            }
            // Each monster fights with a seed of its own, so that the Recharge rolls differ between monsters whose
            // actions have the same name.
            List<CombatEvent> log = fight(catalog.require(src.monster().monsterSlug()), opponents, targetSaveBonuses, seeing, i, ROUNDS);
            TurnAudit audit = new TurnAudit(attacks, AttackTurn.of(src, attacks), saves, opponents, targetSaves).follow(log);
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
        Seen seen = auditTurns(Opponents.TWO_IN_A_ROW_AND_A_THIRD, false, false, differences);
        assertThat(differences).as("monsters with a turn or a use that is not what their stat block and the rule give them").isEmpty();
        assertThat(seen.audited()).isEqualTo(337);
        // With two or three opponents to catch, 55 of the 91 monsters with a save action of their own open with it (43
        // do against one), and 35 never use theirs: 18 whose only one is a single-target action for damage, five whose
        // area is still worth less than their attacks, nine whose only one deals no damage, and three that trample a Prone
        // creature, which nobody here is. These opponents do
        // nothing, so they are no threat, and to hinder them is worth nothing.
        assertThat(seen.openingWithASaveAction()).isEqualTo(55);
        assertThat(seen.neverUsingTheirs()).isEqualTo(35);
        // Single-target actions were used, as legendary actions, each on one creature of the two on the cell; none
        // was used on a monster's own turn (see the next test).
        assertThat(seen.singleTargetUses()).isPositive();
        assertThat(seen.singleTargetUsesOnItsTurn()).isZero();
    }

    @Test
    void noSingleTargetActionOfAMonstersOwnIsWorthMoreThanItsAttacks() {
        // By the stat blocks' own numbers. So no monster spends its action on one, whoever shares the target's cell:
        // the audits above require the attacks on such a turn. A bonus action takes nothing from the attacks (three trample).
        List<String> worthLess = new ArrayList<>();
        List<String> worthMore = new ArrayList<>();
        for (MonsterSource src : sources) {
            double attackTurn = printedTurn(src, printedAttacks(src));
            printedSaves(src).forEach((name, save) -> {
                if (save.section().equals(ACTION) && save.transcribed().shape() == MonsterMechanics.Shape.SINGLE) {
                    (save.expected() > attackTurn * ASSUMED_HIT ? worthMore : worthLess).add(src.monster().monsterSlug() + " / " + name);
                }
            });
        }
        // 24 of the 91 actions; five of them (the lion's Roar, the glares of the mummies and the quasit, the chuul's
        // tentacles) deal no damage at all. Four are for a creature the monster holds.
        assertThat(worthMore).isEmpty();
        assertThat(worthLess).hasSize(24);
    }

    /** "One creature within 5 feet that has the Prone condition": on one that lies there it follows the gores, every turn. */
    @Test
    void whatTramplesAProneCreatureDoesSoAfterItsAttacks() {
        for (String slug : List.of("elephant", "gorgon", "mammoth")) {
            Combatant monster = MonsterCompiler.spawn(catalog.require(slug), new MonsterCompiler.Placement(MONSTER, Side.ENEMY, MONSTERS_CELL));
            Combatant prone = target("target", new Cell(5, 4), everySave(-BEYOND_ANY_DC));
            prone.addCondition(Condition.PRONE);
            List<String> deeds = new ArrayList<>();
            for (CombatEvent event : playedBy(List.of(monster, prone), 7, 2, TacticalPolicy.DEFAULT)) {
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
        Seen failing = auditTurns(Opponents.ONE, false, false, differences);
        Seen saving = auditTurns(Opponents.ONE, true, false, differences);
        assertThat(differences).as("monsters with a turn that is not the one their stat block and the policy's rule give them").isEmpty();

        for (Seen seen : List.of(failing, saving)) {
            // No monster has a save action of its own and no attack. 91 monsters have one (97 save actions: the behir, the
            // kraken and the four copper dragons have two). Next to one target 43 open with theirs, 47 never use theirs, their
            // attacks being worth more by the rule or nobody lying Prone, and the nalfeshnee uses its one as a bonus action.
            assertThat(seen.audited()).isEqualTo(337);
            assertThat(seen.withASaveActionOfTheirOwn()).isEqualTo(91);
            assertThat(seen.openingWithASaveAction()).isEqualTo(43);
            assertThat(seen.neverUsingTheirs()).isEqualTo(47);
            // Every monster was also seen making the attacks its stat block prints, as the service plays it: all 43
            // have a limit on their save action, and attack while it is spent.
            assertThat(seen.makingTheirAttacks()).isEqualTo(337);
            // The limits were at work: the 43 spent more turns attacking for want of their save action than using
            // it, and most of the uses were of a Recharge action that had come back.
            assertThat(seen.turnsOnASaveAction() + seen.turnsWaitingForOne()).isEqualTo(43 * ROUNDS);
            assertThat(seen.turnsWaitingForOne()).isGreaterThan(seen.turnsOnASaveAction());
            assertThat(seen.usesAfterARecharge()).isGreaterThan(100);
        }
        // The one bonus action (the nalfeshnee's Horror Nimbus, Recharge 5-6, immune after a success): it comes back
        // for a target that keeps failing, and is of no more use against one that has saved.
        assertThat(failing.bonusActionUses()).isGreaterThan(1);
        assertThat(saving.bonusActionUses()).isEqualTo(1);
    }

    /**
     * Beside an opponent that sees it a monster makes the attacks that are worth most there, a shot counting for 0.6 of its damage,
     * and uses a save action that beats those.
     */
    @Test
    void besideAnOpponentThatSeesItAMonsterMakesTheAttacksThatAreWorthMostThere() {
        List<String> differences = new ArrayList<>();
        Seen seen = auditTurns(Opponents.ONE, false, true, differences);
        assertThat(differences).as("monsters with a turn that is not the one their stat block and the policy's rule give them").isEmpty();
        assertThat(seen.audited()).isEqualTo(337);

        // 20 monsters shoot in their best turn when nobody hinders it, and every one of them has blades that are worth more here.
        List<String> shootAtBest = new ArrayList<>();
        List<String> shootHereToo = new ArrayList<>();
        for (MonsterSource src : sources) {
            Map<String, Double> attacks = printedAttacks(src);
            double here = printedTurn(src, worthBesideAnEnemy(src, attacks));
            if (here < printedTurn(src, attacks)) {
                shootAtBest.add(src.monster().monsterSlug());
                if (printedTurn(src, blades(src, attacks)) < here) {
                    shootHereToo.add(src.monster().monsterSlug());
                }
            }
        }
        assertThat(shootAtBest).hasSize(20);
        assertThat(shootHereToo).isEmpty();
    }

    @Test
    void everyAttackDealsWhatItsStatBlockPrints() {
        List<String> differences = new ArrayList<>();
        for (MonsterSource src : sources) {
            Map<String, Double> printed = printedAttacks(src);
            MonsterTemplate t = catalog.require(src.monster().monsterSlug());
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
            for (AttackProfile attack : catalog.require(slug).attacks()) {
                for (AttackProfile.Conditional now : attack.conditionalDamage()) {
                    double more = now.damage().damage().mean() - (now.instead() ? attack.damage().mean() : 0);
                    compiled.put(slug + " / " + attack.name() + " " + now.when().code(), List.of(attack.averageDamage(), attack.averageDamage() + more));
                }
            }
            for (ActionRow a : src.actions()) {
                List<DamageRow> rows = src.damage().stream().filter(d -> d.monsterActionID() == a.monsterActionID())
                        .sorted(Comparator.comparingInt(DamageRow::damageIndex)).toList();
                for (MonsterMechanics.ConditionalDamage now : src.mechanics().conditionalDamage().getOrDefault(a.actionName(), List.of())) {
                    if (now.when() != null) {
                        double always = total(alwaysDealt(src, a, List.of(now.row())));
                        double more = mean(rows.get(now.row())) - (now.instead() ? mean(rows.get(0)) : 0);
                        printed.put(slug + " / " + a.actionName() + " " + now.when().code(), List.of(always, always + more));
                    }
                }
            }
        }
        assertThat(compiled).isEqualTo(printed).hasSize(14)
                .containsEntry("goblin-warrior / Scimitar advantage", List.of(5.5, 8.0))
                .containsEntry("mimic / Bite target-held", List.of(12.0, 16.5));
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
        MonsterTemplate goblin = catalog.require("goblin-warrior");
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
        List<MonsterTemplate> packs = catalog.all().stream()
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
        return playedBy(all, seed, 1, TacticalPolicy.DEFAULT).stream()
                .filter(CombatEvent.Attack.class::isInstance).map(CombatEvent.Attack.class::cast).findFirst().orElseThrow();
    }

    @Test
    void everyAttackDoesWhatElseItsStatBlockPrintsInEveryWayItCanBeMade() {
        List<String> differences = new ArrayList<>();
        int withEffects = 0;
        for (MonsterSource src : sources) {
            for (AttackProfile attack : catalog.require(src.monster().monsterSlug()).attacks()) {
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
        assertThat(withEffects).isEqualTo(71);
    }

    @Test
    void everySaveActionIsWhatItsStatBlockPrints() {
        List<String> differences = new ArrayList<>();
        int audited = 0;
        for (MonsterSource src : sources) {
            MonsterTemplate t = catalog.require(src.monster().monsterSlug());
            // The stat block's side: the ability, the DC, the dice and their types and the usage limit from the seed
            // rows; the area, what a success does and the once-a-round limit from the transcription.
            Map<String, String> printed = new TreeMap<>();
            printedSaves(src).forEach((name, save) -> printed.put(name, save.described()));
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
            List<String> printedOrder = printedSaves(src).entrySet().stream()
                    .filter(save -> !save.getValue().section().equals(LEGENDARY_ACTION))
                    .map(Map.Entry::getKey)
                    .toList();
            List<String> compiledOrder = t.saveActions().stream().map(SaveAction::name).toList();
            if (!compiledOrder.equals(printedOrder)) {
                differences.add(t.slug() + ": stat block order " + printedOrder + ", compiled " + compiledOrder);
            }
        }
        // 91 actions, 6 bonus actions and 18 legendary actions.
        assertThat(audited).isEqualTo(115);
        assertThat(differences).isEmpty();
    }

    @Test
    void aLegendaryCreatureInReachSpendsOneLegendaryActionOnTheOptionWorthMost() {
        List<String> differences = new ArrayList<>();
        int withLegendaryActions = 0;
        int attackers = 0;
        int savers = 0;
        for (MonsterSource src : sources) {
            Map<String, Double> attacks = printedAttacks(src);
            Optional<LegendaryChoice> printed = printedLegendaryChoice(src, attacks);
            withLegendaryActions += src.mechanics().legendaryOptions().isEmpty() ? 0 : 1;
            attackers += printed.filter(choice -> choice.saveAction() == null).isPresent() ? 1 : 0;
            savers += printed.filter(choice -> choice.saveAction() != null).isPresent() ? 1 : 0;
            // One other creature acts in the round, so the monster gets one legendary action: after that creature's
            // turn. An attack is logged as a Legendary event, a save action as an AbilityUse that cost a legendary
            // action.
            String expected = printed.map(LegendaryChoice::describe).orElse(NOTHING);
            List<String> spent = play(catalog.require(src.monster().monsterSlug()), true).legendary();
            String played = spent.isEmpty() ? NOTHING : String.join(", ", spent);
            if (!played.equals(expected)) {
                differences.add(src.monster().monsterSlug() + ": stat block " + expected + ", played " + played);
            }
        }
        // 32 stat blocks have legendary actions. In 29 of them an option is an attack or forces a saving throw that is
        // played: next to a lone target 21 are best off attacking and 8 using the save action (the adult and ancient
        // black, brass and copper dragons; and the lich and the solar, which have no option that is an attack: the
        // solar's Blinding Gaze deals no damage, and is used for want of anything better).
        assertThat(withLegendaryActions).isEqualTo(32);
        assertThat(attackers).isEqualTo(21);
        assertThat(savers).isEqualTo(8);
        assertThat(differences).as("monsters whose legendary action in the engine is not the best one their stat block offers").isEmpty();
    }
}
