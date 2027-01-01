package org.omnomnom.dnd.sim.domain.content.monster;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.AttackWhen;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.ExtraDamage;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.content.ContentIds;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics;
import org.omnomnom.dnd.sim.domain.content.MonsterSource;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.ActionRow;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.DamageRow;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterFidelity.Gap;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.core.Size;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/**
 * The monster content compiler: pure translation of seed rows into an engine-ready {@link MonsterTemplate}, which
 * {@link #spawn} turns into a {@link Combatant} on a side and a cell.
 *
 * <p>Beside the structured part of a stat block (AC, HP, abilities, saves, damage defenses, speed, attack actions
 * with multi-type damage) {@link #compile} reads the creature type, the
 * condition immunities and the transcription of the prose ({@link MonsterMechanics}): the Multiattack becomes attack
 * routines, legendary attacks become legendary options, a hit deals the damage the text says it always deals (not
 * the damage it deals only under a condition) and does what else was read of its text ({@link MonsterRiders}), the
 * actions that force a saving throw become save actions ({@link MonsterSaveActions}), its spells attacks, save actions and
 * legendary options ({@link MonsterSpellList}), those that move the monster special moves ({@link MonsterMoves}), and every row it cannot play is listed in the template's {@link MonsterFidelity}.
 */
public final class MonsterCompiler {

    private static final String ACTION_SECTION = "action";
    private static final String RANGED = "ranged";
    private static final String MELEE_OR_RANGED = "melee_or_ranged";

    /**
     * The trait by which a stat block shows its creature to be a demon: the seed has the creature type (Fiend), and no more than that.
     * The dretch, the quasit and the balor are demons too and do not have it.
     */
    static final String DEMONIC_RESTORATION = "Demonic Restoration";

    private MonsterCompiler() {}

    /** The stats of a template that come straight from the structured part of the stat block. */
    private record Statistics(
            AbilityScores abilities,
            Map<Ability, Integer> saveBonuses,
            Map<DamageType, DamageResponse> damageResponses,
            Set<Condition> conditionImmunities,
            int walkFt) {}

    /** Compile a monster with everything the engine can play of it, and a record of what it cannot. */
    public static MonsterTemplate compile(MonsterSource src) {
        MonsterSource.MonsterRow m = src.monster();
        MonsterMechanics mechanics = src.mechanics();
        Statistics stats = statistics(src);
        List<Gap> gaps = new ArrayList<>();

        Map<String, List<AttackProfile>> atWill = new LinkedHashMap<>();
        for (ActionRow a : src.actions()) {
            if (!a.actionSection().equals(ACTION_SECTION) || a.attackKind() == null) {
                continue;
            }
            List<AttackProfile> profiles = attackProfiles(a, src.damage(), mechanics);
            if (profiles.isEmpty() || mechanics.limitedUse().containsKey(a.actionName())) {
                gaps.add(new Gap(MonsterFidelity.SECTION_ACTION, a.actionName()));
            } else {
                atWill.put(a.actionName(), profiles);
            }
        }
        List<AttackProfile> attacks = atWill.values().stream().flatMap(List::stream).toList();
        MonsterSaveActions saves = MonsterSaveActions.compile(src);
        MonsterSpellList spells = MonsterSpellList.compile(mechanics);
        List<SaveAction> onItsTurn = Stream.concat(saves.onItsTurn().stream(), spells.onItsTurn().stream()).toList();

        MonsterTactics tactics = new MonsterTactics(mechanics, atWill, saves, spells);
        List<AttackRoutine> routines = tactics.routines();
        List<LegendaryOption> legendary = tactics.legendaryOptions(stats.walkFt());
        gaps.addAll(tactics.gaps());
        MonsterFeatures features = MonsterFeatures.compile(mechanics, atWill, saves);
        MonsterMoves moves = MonsterMoves.compile(src, atWill);
        gaps.addAll(rowGaps(mechanics, atWill.keySet(), saves, spells, row -> features.plays(row) || moves.plays(row)));
        src.defenses().stream().map(MonsterSource.DefenseRow::defenseNote).filter(Objects::nonNull)
                .forEach(note -> gaps.add(new Gap(MonsterFidelity.SECTION_TRAIT, note)));

        return new MonsterTemplate(
                m.monsterSlug(), m.monsterName(), m.crValue(), m.monsterAc(), m.monsterHpAvg(), stats.abilities(),
                stats.walkFt(), stats.saveBonuses(), stats.damageResponses(), attacks,
                legendary.isEmpty() ? 0 : mechanics.legendaryUses(),
                m.creatureType() == null ? null : m.creatureType().toLowerCase(Locale.ROOT),
                mechanics.rows().stream().anyMatch(row -> row.name().equals(DEMONIC_RESTORATION)),
                stats.conditionImmunities(), routines, legendary, features.factories(),
                MonsterFidelity.of(withoutRepeats(gaps), !attacks.isEmpty() || onItsTurn.stream().anyMatch(SaveAction::dealsDamage)), onItsTurn,
                moves.moves(), spells.onItself(), size(src));
    }

    /** The larger of the sizes the stat block names; Medium for rows that name none. */
    private static Size size(MonsterSource src) {
        return src.sizes().stream().max(Comparator.naturalOrder()).orElse(Size.MEDIUM);
    }

    /**
     * The rows the engine does not play: what attacks do on a hit and what save actions do beyond damage, as far as the
     * transcription could not read it, and every other combat row.
     *
     * @param plays whether a row is played as something else than a save action or the spells: a feature or a move
     */
    private static List<Gap> rowGaps(
            MonsterMechanics mechanics, Set<String> atWillAttacks, MonsterSaveActions saves, MonsterSpellList spells,
            Predicate<MonsterMechanics.Row> plays) {
        List<Gap> gaps = new ArrayList<>();
        mechanics.onHit().entrySet().stream()
                .filter(attack -> atWillAttacks.contains(attack.getKey()) && !attack.getValue().unread().isEmpty())
                .map(Map.Entry::getKey)
                .sorted()
                .forEach(attack -> gaps.add(new Gap(MonsterFidelity.SECTION_ON_HIT, attack)));
        gaps.addAll(saves.onFailGaps());
        for (MonsterMechanics.Row row : mechanics.rows()) {
            boolean played = plays.test(row) || saves.plays(row.section(), row.name());
            if (spells.plays(row)) {
                gaps.addAll(spells.gaps());
            } else if (!played && !row.kind().equals(MonsterMechanics.NON_COMBAT)) {
                gaps.add(new Gap(row.section(), row.name()));
            }
        }
        return gaps;
    }

    /**
     * The gaps without repeats: a part of a Multiattack that is also listed as a missing action in its own right is
     * listed once, as the action, and so is a spell of it when the monster casts none. (A part that names a save action the engine
     * plays is a part of the routine, and none of the gaps: {@link MonsterTactics}.)
     */
    private static List<Gap> withoutRepeats(List<Gap> gaps) {
        List<Gap> out = new ArrayList<>();
        for (Gap gap : gaps) {
            boolean alsoAnAction = switch (gap.section()) {
                case MonsterFidelity.SECTION_MULTIATTACK -> gaps.contains(new Gap(MonsterFidelity.SECTION_ACTION, gap.name()));
                case MonsterFidelity.SECTION_SPELL -> gaps.contains(MonsterSpellList.NO_SPELL_AT_ALL);
                default -> false;
            };
            if (!alsoAnAction && !out.contains(gap)) {
                out.add(gap);
            }
        }
        return out;
    }

    /** What one hit of an attack deals: its first damage, whatever else it always adds, and what it deals only sometimes. */
    private record HitDamage(Dice dice, DamageType type, List<ExtraDamage> extra, List<AttackProfile.Conditional> sometimes) {}

    /**
     * The profiles of one attack action: one for a melee or a ranged attack, two for an attack that can be made either
     * way (in reach, and at range), none when the action has no usable damage.
     */
    private static List<AttackProfile> attackProfiles(ActionRow action, List<DamageRow> damageRows, MonsterMechanics mechanics) {
        HitDamage hit = hitDamage(action, damageRows, mechanics);
        if (hit == null) {
            return List.of();
        }
        List<AttackProfile> out = new ArrayList<>();
        MonsterMechanics.OnHit onHit = mechanics.onHit().get(action.actionName());
        List<MonsterMechanics.Effect> effects = onHit == null ? List.of() : onHit.effects();
        AttackWhen advantageWhen = onHit == null ? null : onHit.advantageWhen();
        if (!action.attackKind().equals(RANGED)) {
            out.add(new AttackProfile(
                    action.actionName(), AttackKind.MELEE, reachFt(action), null, null,
                    action.attackBonus(), hit.dice(), hit.type(), hit.extra(), null, false, MonsterRiders.of(effects, reachFt(action)),
                    advantageWhen, hit.sometimes(), null, null));
        }
        boolean atRange = action.attackKind().equals(RANGED)
                || action.attackKind().equals(MELEE_OR_RANGED) && action.attackRangeFt() != null;
        if (atRange) {
            out.add(new AttackProfile(
                    action.actionName(), AttackKind.RANGED, null, action.attackRangeFt(), action.attackRangeLongFt(),
                    action.attackBonus(), hit.dice(), hit.type(), hit.extra(), null, false, MonsterRiders.of(effects, longestRangeFt(action)),
                    advantageWhen, hit.sometimes(), null, null));
        }
        return out;
    }

    /**
     * The damage of a hit. What it always deals are the seed's damage rows without those dealt only under a condition, plus
     * any plain-number damage the seed leaves out; null when that is nothing. A row whose condition the engine plays is
     * dealt when it holds.
     */
    private static HitDamage hitDamage(ActionRow action, List<DamageRow> damageRows, MonsterMechanics mechanics) {
        List<DamageRow> all = damageRowsOf(action, damageRows);
        List<DamageRow> rows = new ArrayList<>(all);
        List<AttackProfile.Conditional> sometimes = new ArrayList<>();
        for (MonsterMechanics.ConditionalDamage conditional : mechanics.conditionalDamage().getOrDefault(action.actionName(), List.of())) {
            DamageRow row = all.get(conditional.row());
            rows.remove(row);
            if (conditional.when() != null) {
                ExtraDamage damage = new ExtraDamage(damageDice(row), ContentIds.damageTypeById(row.damageTypeID()));
                sometimes.add(new AttackProfile.Conditional(damage, conditional.when(), conditional.instead()));
            }
        }
        MonsterMechanics.FlatDamage flat = mechanics.flatDamage().get(action.actionName());
        if (rows.isEmpty()) {
            return flat == null ? null : new HitDamage(Dice.of(0, 1, flat.amount()), flat.type(), List.of(), sometimes);
        }
        List<ExtraDamage> extra = new ArrayList<>(extraDamage(rows));
        if (flat != null) {
            extra.add(new ExtraDamage(Dice.of(0, 1, flat.amount()), flat.type()));
        }
        return new HitDamage(damageDice(rows.get(0)), ContentIds.damageTypeById(rows.get(0).damageTypeID()), extra, sometimes);
    }

    // ---- the structured part of the stat block ------------------------------------------------

    private static Statistics statistics(MonsterSource src) {
        MonsterSource.MonsterRow m = src.monster();
        AbilityScores abilities = AbilityScores.of(
                m.monsterStr(), m.monsterDex(), m.monsterCon(), m.monsterInt(), m.monsterWis(), m.monsterCha());

        Map<Ability, Integer> saveBonuses = new EnumMap<>(Ability.class);
        for (MonsterSource.SaveRow s : src.saves()) {
            saveBonuses.put(ContentIds.abilityById(s.abilityID()), s.saveBonus());
        }

        Map<DamageType, DamageResponse> responses = new EnumMap<>(DamageType.class);
        Set<Condition> conditionImmunities = EnumSet.noneOf(Condition.class);
        for (MonsterSource.DefenseRow d : src.defenses()) {
            if (d.defenseNote() != null) {
                continue; // it holds only sometimes: a gap, not a defence the engine applies to everything
            }
            DamageResponse response = switch (d.defenseKind()) {
                case "resistance" -> DamageResponse.RESISTANT;
                case "vulnerability" -> DamageResponse.VULNERABLE;
                case "immunity" -> DamageResponse.IMMUNE;
                default -> null;
            };
            if (response != null && d.damageTypeID() != null) {
                responses.put(ContentIds.damageTypeById(d.damageTypeID()), response);
            }
            if (response == DamageResponse.IMMUNE && d.conditionID() != null) {
                conditionImmunities.add(ContentIds.conditionById(d.conditionID()));
            }
        }

        int walk = 30;
        for (MonsterSource.SpeedRow s : src.speeds()) {
            if (s.speedMode().equals("walk")) {
                walk = s.speedFt();
                break;
            }
        }
        return new Statistics(abilities, saveBonuses, responses, conditionImmunities, walk);
    }

    /** The damage rows of one action, in damage-index order. */
    static List<DamageRow> damageRowsOf(ActionRow action, List<DamageRow> damageRows) {
        return damageRows.stream()
                .filter(d -> d.monsterActionID() == action.monsterActionID())
                .sorted(Comparator.comparingInt(DamageRow::damageIndex))
                .toList();
    }

    /** The damage rows after the first, as extra damage of their own types. */
    static List<ExtraDamage> extraDamage(List<DamageRow> rows) {
        return rows.subList(1, rows.size()).stream()
                .map(r -> new ExtraDamage(damageDice(r), ContentIds.damageTypeById(r.damageTypeID())))
                .toList();
    }

    /** A damage row to a Dice term: the dice if present, else a flat average carried in the bonus. */
    static Dice damageDice(DamageRow row) {
        if (row.damageDiceCount() != null && row.damageDiceCount() != 0
                && row.damageDiceSides() != null && row.damageDiceSides() != 0) {
            return Dice.of(row.damageDiceCount(), row.damageDiceSides(), row.damageBonus() != null ? row.damageBonus() : 0);
        }
        return Dice.of(0, 1, row.damageAvg()); // flat damage via bonus
    }

    /** The reach of a melee attack: the stated one, else the standard 5 ft. */
    private static int reachFt(ActionRow action) {
        return action.attackReachFt() != null ? action.attackReachFt() : AttackProfile.DEFAULT_REACH_FT;
    }

    /** How far a ranged attack carries: its long range, else its range. */
    private static int longestRangeFt(ActionRow action) {
        if (action.attackRangeLongFt() != null) {
            return action.attackRangeLongFt();
        }
        return action.attackRangeFt() != null ? action.attackRangeFt() : AttackProfile.DEFAULT_REACH_FT;
    }

    // ---- placement -----------------------------------------------------------------------------

    /** Where a spawned monster goes. */
    public record Placement(String id, Side side, Cell position) {}

    /**
     * Place a compiled monster on the board as a fresh {@link Combatant}. A monster making N attacks a turn gets N-1
     * extra attacks; which attack each one is comes from its routines. It is dead at 0 Hit Points, whatever its stat block
     * says of rising again (the troll): a hero does not know to burn a troll that lies there.
     */
    public static Combatant spawn(MonsterTemplate template, Placement placement) {
        return new Combatant(statBlock(template, placement));
    }

    /**
     * What a creature of this kind is made from. It is also the stat block a druid fights with in the form of the Beast
     * (Wild Shape), so that a form has the numbers the monster has.
     */
    public static CombatantSpec statBlock(MonsterTemplate template, Placement placement) {
        int extraAttacks = Math.max(0, template.longestRoutine() - 1);
        return CombatantSpec.builder(
                        placement.id(), template.name(), placement.side(),
                        1, // monsters have no character level; proficiency comes from save overrides
                        template.abilities(), template.ac(), template.maxHp())
                .size(template.size())
                .speedFt(template.speedFt())
                .saveBonuses(template.saveBonuses())
                .damageResponses(template.damageResponses())
                .attacks(template.attacks())
                .extraAttacks(extraAttacks)
                .legendaryActions(template.legendaryActions())
                .creatureType(template.creatureType())
                .demon(template.demon())
                .conditionImmunities(template.conditionImmunities())
                .routines(template.routines())
                .legendaryOptions(template.legendaryOptions())
                .saveActions(template.saveActions())
                .specialMoves(template.specialMoves())
                .selfSpells(template.selfSpells())
                .features(template.features())
                .diesAtZero(true)
                .position(placement.position())
                .build();
    }
}
