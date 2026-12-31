package org.omnomnom.dnd.sim.domain.content.monster;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.ExtraDamage;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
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
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/**
 * The monster content compiler: pure translation of seed rows into an engine-ready {@link MonsterTemplate}, which
 * {@link #spawn} turns into a {@link Combatant} on a side and a cell.
 *
 * <p>{@link #compile(MonsterSource)} is what the service uses. Beside the structured part of a stat block (AC, HP,
 * abilities, saves, damage defenses, speed, attack actions with multi-type damage) it reads the creature type, the
 * condition immunities and the transcription of the prose ({@link MonsterMechanics}): the Multiattack becomes attack
 * routines, legendary attacks become legendary options, a hit deals the damage the text says it always deals (not
 * the damage it deals only under a condition), the actions that force a saving throw for damage become save actions
 * ({@link MonsterSaveActions}), and every row it cannot play is listed in the template's {@link MonsterFidelity}.
 *
 * <p>{@link #compileLegacy} reproduces the TypeScript reference engine instead: structured rows only (every damage row
 * of an attack dealt on every hit), a melee-or-ranged attack used in melee alone, and Multiattack and legendary
 * actions from hand-authored overrides. It exists so the
 * parity tests against that engine keep their meaning, and it goes when they do.
 */
public final class MonsterCompiler {

    private static final String ACTION_SECTION = "action";
    private static final String RANGED = "ranged";
    private static final String MELEE_OR_RANGED = "melee_or_ranged";

    private MonsterCompiler() {}

    /** The stats every template has, whichever way its attacks are compiled. */
    private record Statistics(
            AbilityScores abilities,
            Map<Ability, Integer> saveBonuses,
            Map<DamageType, DamageResponse> damageResponses,
            Set<Condition> conditionImmunities,
            int walkFt) {}

    // ---- the service's compiler ----------------------------------------------------------------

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
        List<SaveAction> onItsTurn = saves.onItsTurn();

        MonsterTactics tactics = new MonsterTactics(mechanics, atWill, saves);
        List<AttackRoutine> routines = tactics.routines();
        List<LegendaryOption> legendary = tactics.legendaryOptions(stats.walkFt());
        gaps.addAll(tactics.gaps());
        gaps.addAll(rowGaps(mechanics, atWill.keySet(), saves));

        return new MonsterTemplate(
                m.monsterSlug(), m.monsterName(), m.crValue(), m.monsterAc(), m.monsterHpAvg(), stats.abilities(),
                stats.walkFt(), stats.saveBonuses(), stats.damageResponses(), attacks, List.of(),
                legendary.isEmpty() ? 0 : mechanics.legendaryUses(),
                m.creatureType() == null ? null : m.creatureType().toLowerCase(Locale.ROOT),
                stats.conditionImmunities(), routines, legendary, traits(mechanics),
                MonsterFidelity.of(withoutRepeats(gaps), !attacks.isEmpty() || !onItsTurn.isEmpty()), onItsTurn);
    }

    /** The traits the engine plays. */
    private static List<FeatureFactory> traits(MonsterMechanics mechanics) {
        MonsterMechanics.Regeneration regeneration = mechanics.regeneration();
        if (regeneration == null) {
            return List.of();
        }
        return List.of(() -> new RegenerationFeature(regeneration.amount(), regeneration.stoppedBy()));
    }

    /**
     * The rows the engine does not play: what attacks do on a hit beyond damage, what save actions do beyond damage,
     * and every other combat row.
     */
    private static List<Gap> rowGaps(MonsterMechanics mechanics, Set<String> atWillAttacks, MonsterSaveActions saves) {
        List<Gap> gaps = new ArrayList<>();
        mechanics.riders().keySet().stream()
                .filter(atWillAttacks::contains)
                .sorted()
                .forEach(attack -> gaps.add(new Gap(MonsterFidelity.SECTION_ON_HIT, attack)));
        gaps.addAll(saves.riderGaps());
        for (MonsterMechanics.Row row : mechanics.rows()) {
            boolean played = row.kind().equals(MonsterMechanics.REGENERATION) && mechanics.regeneration() != null
                    || saves.plays(row.section(), row.name());
            if (!played && !row.kind().equals(MonsterMechanics.NON_COMBAT)) {
                gaps.add(new Gap(row.section(), row.name()));
            }
        }
        return gaps;
    }

    /**
     * The gaps without repeats: a part of a Multiattack that is also listed as a missing action in its own right is
     * listed once, as the action. A part that names an action the engine does play on its own (a save action) is not a
     * repeat: it stays listed as a part of the Multiattack, where the engine does not play it.
     */
    private static List<Gap> withoutRepeats(List<Gap> gaps) {
        List<Gap> out = new ArrayList<>();
        for (Gap gap : gaps) {
            boolean alsoAnAction = gap.section().equals(MonsterFidelity.SECTION_MULTIATTACK)
                    && gaps.contains(new Gap(MonsterFidelity.SECTION_ACTION, gap.name()));
            if (!alsoAnAction && !out.contains(gap)) {
                out.add(gap);
            }
        }
        return out;
    }

    /** What one hit of an attack deals: its first damage, and whatever else it always adds. */
    private record HitDamage(Dice dice, DamageType type, List<ExtraDamage> extra) {}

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
        if (!action.attackKind().equals(RANGED)) {
            out.add(new AttackProfile(
                    action.actionName(), AttackKind.MELEE, reachFt(action, AttackKind.MELEE), null, null,
                    action.attackBonus(), hit.dice(), hit.type(), hit.extra(), null, false));
        }
        boolean atRange = action.attackKind().equals(RANGED)
                || action.attackKind().equals(MELEE_OR_RANGED) && action.attackRangeFt() != null;
        if (atRange) {
            out.add(new AttackProfile(
                    action.actionName(), AttackKind.RANGED, null, action.attackRangeFt(), action.attackRangeLongFt(),
                    action.attackBonus(), hit.dice(), hit.type(), hit.extra(), null, false));
        }
        return out;
    }

    /**
     * The damage a hit always deals: the seed's damage rows without those dealt only under a condition, plus any
     * plain-number damage the seed leaves out. Null when that is nothing.
     */
    private static HitDamage hitDamage(ActionRow action, List<DamageRow> damageRows, MonsterMechanics mechanics) {
        List<DamageRow> all = damageRowsOf(action, damageRows);
        List<Integer> conditional = mechanics.conditionalDamage().getOrDefault(action.actionName(), List.of());
        List<DamageRow> rows = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            if (!conditional.contains(i)) {
                rows.add(all.get(i));
            }
        }
        MonsterMechanics.FlatDamage flat = mechanics.flatDamage().get(action.actionName());
        if (rows.isEmpty()) {
            return flat == null ? null : new HitDamage(Dice.of(0, 1, flat.amount()), flat.type(), List.of());
        }
        List<ExtraDamage> extra = new ArrayList<>(extraDamage(rows));
        if (flat != null) {
            extra.add(new ExtraDamage(Dice.of(0, 1, flat.amount()), flat.type()));
        }
        return new HitDamage(damageDice(rows.get(0)), ContentIds.damageTypeById(rows.get(0).damageTypeID()), extra);
    }

    // ---- the reference engine's compiler -------------------------------------------------------

    /** Compile a monster as the TypeScript reference engine does, with no Multiattack or legendary actions. */
    public static MonsterTemplate compileLegacy(MonsterSource src) {
        return compileLegacy(src, MonsterOverrides.NONE);
    }

    /**
     * Compile a monster as the TypeScript reference engine does: the structured rows plus hand-authored overrides for
     * Multiattack counts and legendary actions. Nothing is read from the prose, the creature type or the condition
     * immunities, and the template is not graded.
     */
    public static MonsterTemplate compileLegacy(MonsterSource src, MonsterOverrides overrides) {
        MonsterSource.MonsterRow m = src.monster();
        Statistics stats = statistics(src);
        List<AttackProfile> attacks = new ArrayList<>();
        for (ActionRow a : src.actions()) {
            if (!a.actionSection().equals(ACTION_SECTION)) {
                continue;
            }
            AttackProfile profile = legacyAttack(a, src.damage());
            if (profile != null) {
                attacks.add(profile);
            }
        }
        return new MonsterTemplate(
                m.monsterSlug(), m.monsterName(), m.crValue(), m.monsterAc(), m.monsterHpAvg(), stats.abilities(),
                stats.walkFt(), stats.saveBonuses(), stats.damageResponses(), attacks, overrides.multiattack(),
                overrides.legendaryActions(), null, Set.of(), List.of(), List.of(), List.of(), null);
    }

    private static AttackProfile legacyAttack(ActionRow action, List<DamageRow> damageRows) {
        if (action.attackKind() == null || action.attackBonus() == null) {
            return null;
        }
        List<DamageRow> rows = damageRowsOf(action, damageRows);
        if (rows.isEmpty()) {
            return null;
        }
        // melee_or_ranged is modeled as melee (its in-melee use); the range is still recorded.
        AttackKind kind = action.attackKind().equals(RANGED) ? AttackKind.RANGED : AttackKind.MELEE;
        return new AttackProfile(
                action.actionName(), kind, reachFt(action, kind), action.attackRangeFt(), action.attackRangeLongFt(),
                action.attackBonus(), damageDice(rows.get(0)), ContentIds.damageTypeById(rows.get(0).damageTypeID()),
                extraDamage(rows), null, false);
    }

    // ---- shared translation --------------------------------------------------------------------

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

    /** The stated reach, else the standard 5 ft for a melee attack; ranged attacks have none. */
    private static Integer reachFt(ActionRow action, AttackKind kind) {
        if (action.attackReachFt() != null) {
            return action.attackReachFt();
        }
        return kind == AttackKind.MELEE ? 5 : null;
    }

    // ---- placement -----------------------------------------------------------------------------

    /** Where a spawned monster goes. */
    public record Placement(String id, Side side, Cell position) {}

    /**
     * Place a compiled monster on the board as a fresh {@link Combatant}. A monster making N attacks a turn gets N-1
     * extra attacks; which attack each one is comes from its routines, or, for a legacy template, is simply its
     * strongest attack repeated.
     */
    public static Combatant spawn(MonsterTemplate template, Placement placement) {
        int extraAttacks = Math.max(0, template.attacksPerTurn() - 1);
        return new Combatant(CombatantSpec.builder(
                        placement.id(), template.name(), placement.side(),
                        1, // monsters have no character level; proficiency comes from save overrides
                        template.abilities(), template.ac(), template.maxHp())
                .speedFt(template.speedFt())
                .saveBonuses(template.saveBonuses())
                .damageResponses(template.damageResponses())
                .attacks(template.attacks())
                .extraAttacks(extraAttacks)
                .legendaryActions(template.legendaryActions())
                .creatureType(template.creatureType())
                .conditionImmunities(template.conditionImmunities())
                .routines(template.routines())
                .legendaryOptions(template.legendaryOptions())
                .saveActions(template.saveActions())
                .features(template.features())
                .position(placement.position())
                .build());
    }
}
