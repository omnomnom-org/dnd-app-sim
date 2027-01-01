package org.omnomnom.dnd.sim.domain.content;

import java.util.List;
import org.omnomnom.dnd.sim.domain.core.Size;

/**
 * All seed rows for one monster, as gathered by a {@link ContentSource}, with the transcription of what its prose
 * says. The row records mirror the seed tables the monster compiler reads; nullable columns are boxed.
 *
 * @param sizes the sizes the stat block names, two for a monster that is "Medium or Small"
 * @param mechanics what the stat block's prose says about how the monster fights; {@link MonsterMechanics#NONE} when
 *     nothing was transcribed
 */
public record MonsterSource(
        MonsterRow monster,
        List<ActionRow> actions,
        List<DamageRow> damage,
        List<SaveRow> saves,
        List<DefenseRow> defenses,
        List<SpeedRow> speeds,
        List<Size> sizes,
        MonsterMechanics mechanics) {

    public MonsterSource {
        actions = List.copyOf(actions);
        damage = List.copyOf(damage);
        saves = List.copyOf(saves);
        defenses = List.copyOf(defenses);
        speeds = List.copyOf(speeds);
        sizes = List.copyOf(sizes);
    }

    /** Rows that name no size. */
    public MonsterSource(
            MonsterRow monster,
            List<ActionRow> actions,
            List<DamageRow> damage,
            List<SaveRow> saves,
            List<DefenseRow> defenses,
            List<SpeedRow> speeds,
            MonsterMechanics mechanics) {
        this(monster, actions, damage, saves, defenses, speeds, List.of(), mechanics);
    }

    public MonsterSource(
            MonsterRow monster,
            List<ActionRow> actions,
            List<DamageRow> damage,
            List<SaveRow> saves,
            List<DefenseRow> defenses,
            List<SpeedRow> speeds) {
        this(monster, actions, damage, saves, defenses, speeds, List.of(), MonsterMechanics.NONE);
    }

    public MonsterSource(MonsterRow monster, List<ActionRow> actions, List<DamageRow> damage) {
        this(monster, actions, damage, List.of(), List.of(), List.of());
    }

    /** These rows with a different transcription of the prose. */
    public MonsterSource withMechanics(MonsterMechanics v) {
        return new MonsterSource(monster, actions, damage, saves, defenses, speeds, sizes, v);
    }

    /** @param creatureType the creature type as the seeds name it ({@code "Humanoid"}); null when not known */
    public record MonsterRow(
            String monsterSlug,
            String monsterName,
            int monsterAc,
            int monsterHpAvg,
            int monsterStr,
            int monsterDex,
            int monsterCon,
            int monsterInt,
            int monsterWis,
            int monsterCha,
            double crValue,
            String creatureType) {

        public MonsterRow(
                String monsterSlug,
                String monsterName,
                int monsterAc,
                int monsterHpAvg,
                int monsterStr,
                int monsterDex,
                int monsterCon,
                int monsterInt,
                int monsterWis,
                int monsterCha,
                double crValue) {
            this(monsterSlug, monsterName, monsterAc, monsterHpAvg, monsterStr, monsterDex, monsterCon, monsterInt,
                    monsterWis, monsterCha, crValue, null);
        }
    }

    /**
     * {@code attackKind} is {@code melee}, {@code ranged}, {@code melee_or_ranged}, or null for a non-attack.
     *
     * @param saveAbilityID the ability of the saving throw the action forces; null when it forces none
     * @param saveDc the DC of that saving throw; null when it forces none
     * @param rechargeMin the lowest d6 roll that recharges the action (5 for "Recharge 5-6"); null when it has no Recharge
     * @param usesPerDay how often the action can be used in a day; null when it is not limited that way
     */
    public record ActionRow(
            int monsterActionID,
            String actionSection,
            String actionName,
            String attackKind,
            Integer attackBonus,
            Integer attackReachFt,
            Integer attackRangeFt,
            Integer attackRangeLongFt,
            Integer saveAbilityID,
            Integer saveDc,
            Integer rechargeMin,
            Integer usesPerDay) {

        /** A row that forces no saving throw and can be used at will. */
        public ActionRow(
                int monsterActionID,
                String actionSection,
                String actionName,
                String attackKind,
                Integer attackBonus,
                Integer attackReachFt,
                Integer attackRangeFt,
                Integer attackRangeLongFt) {
            this(monsterActionID, actionSection, actionName, attackKind, attackBonus, attackReachFt, attackRangeFt,
                    attackRangeLongFt, null, null, null, null);
        }
    }

    public record DamageRow(
            int monsterActionID,
            int damageIndex,
            Integer damageDiceCount,
            Integer damageDiceSides,
            Integer damageBonus,
            int damageAvg,
            int damageTypeID) {}

    public record SaveRow(int abilityID, int saveBonus) {}

    /**
     * {@code defenseKind} is {@code resistance}, {@code vulnerability} or {@code immunity}.
     *
     * @param defenseNote what the row says beyond a type or a condition, or in place of one ("piercing damage from
     *     weapons wielded by creatures under the effect of a bless spell"); null for a row that says it all
     */
    public record DefenseRow(String defenseKind, Integer damageTypeID, Integer conditionID, String defenseNote) {

        /** A row without a note: it holds whatever deals the damage or brings the condition. */
        public DefenseRow(String defenseKind, Integer damageTypeID, Integer conditionID) {
            this(defenseKind, damageTypeID, conditionID, null);
        }
    }

    public record SpeedRow(String speedMode, int speedFt) {}
}
