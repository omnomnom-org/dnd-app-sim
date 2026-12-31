package org.omnomnom.dnd.sim.domain.combat;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.core.Size;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/**
 * Everything needed to create a {@link Combatant}. Immutable and shareable across runs: features appear as
 * {@link FeatureFactory}s so each combatant builds its own. Create one with {@link #builder}.
 *
 * @param saveBonuses explicit save bonuses (monster stat-block saves), overriding the computed value
 * @param extraAttacks extra weapon attacks granted by Extra Attack
 * @param spellcasting null for non-casters
 * @param legendaryActions legendary actions per round (a boss acting between other creatures' turns)
 * @param creatureType the creature type in lower case ({@code "humanoid"}, {@code "giant"}); null when unknown, in
 *     which case effects limited to a creature type are not held back
 * @param demon whether it is a demon, one of the Fiends that some effects single out
 * @param conditionImmunities conditions this creature can never have
 * @param routines the ways it may spend its Attack action (a monster's Multiattack); empty to repeat the best weapon
 * @param legendaryOptions what it may do with a legendary action; a creature with legendary actions has at least one.
 *     Save actions among them that share a name, with each other or with one of {@code saveActions}, share their
 *     uses, and so must have the same usage limit
 * @param saveActions the actions and bonus actions that force saving throws (a breath weapon, a roar), each under
 *     a name of its own; those that cost a legendary action belong to a {@link LegendaryOption}
 * @param diesAtZero it is dead the moment it drops to 0 Hit Points, as a monster is; false for a creature that lies
 *     dying there and makes death saves, as a hero does
 * @param specialMoves the ways to move that it has beside its walk (a charge, a teleport), each under a name of its own that no
 *     save action of the creature has
 * @param selfSpells the spells that it can cast on itself with its action, as often as it likes
 * @param inPlaceOfAnAttack the save actions that it can use in the place of one attack of its Attack action (a
 *     dragonborn's Breath Weapon), each costing an action; they are no part of {@code saveActions}, which take the whole action
 * @param wornBonuses what the magic it wears adds to its rolls; {@link WornBonuses#NONE} for a creature that wears none
 */
public record CombatantSpec(
        String id,
        String name,
        Side side,
        int level,
        Size size,
        AbilityScores abilities,
        int ac,
        int maxHp,
        int speedFt,
        Set<Ability> saveProficiencies,
        Map<Ability, Integer> saveBonuses,
        Map<DamageType, DamageResponse> damageResponses,
        Cell position,
        List<AttackProfile> attacks,
        List<FeatureFactory> features,
        int extraAttacks,
        List<ResourceSpec> resources,
        SpellcastingSpec spellcasting,
        int legendaryActions,
        String creatureType,
        boolean demon,
        Set<Condition> conditionImmunities,
        List<AttackRoutine> routines,
        List<LegendaryOption> legendaryOptions,
        List<SaveAction> saveActions,
        boolean diesAtZero,
        List<SpecialMove> specialMoves,
        List<SelfSpell> selfSpells,
        List<SaveAction> inPlaceOfAnAttack,
        WornBonuses wornBonuses) {

    public CombatantSpec {
        // Kept as nothing where it is nothing, so that the golden sheets of creatures that wear no magic do not change.
        wornBonuses = WornBonuses.NONE.equals(wornBonuses) ? null : wornBonuses;
        saveProficiencies = saveProficiencies.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(saveProficiencies));
        saveBonuses = saveBonuses.isEmpty() ? Map.of() : Map.copyOf(new EnumMap<>(saveBonuses));
        damageResponses = damageResponses.isEmpty() ? Map.of() : Map.copyOf(new EnumMap<>(damageResponses));
        attacks = List.copyOf(attacks);
        features = List.copyOf(features);
        resources = List.copyOf(resources);
        conditionImmunities = conditionImmunities.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(conditionImmunities));
        routines = List.copyOf(routines);
        legendaryOptions = List.copyOf(legendaryOptions);
        saveActions = List.copyOf(saveActions);
        specialMoves = List.copyOf(specialMoves);
        selfSpells = List.copyOf(selfSpells);
        inPlaceOfAnAttack = List.copyOf(inPlaceOfAnAttack);
        if (inPlaceOfAnAttack.stream().anyMatch(a -> a.cost() != SaveAction.Cost.ACTION)) {
            throw new IllegalArgumentException("what takes the place of an attack is paid as one, with the action");
        }
        if (legendaryActions > 0 && legendaryOptions.isEmpty()) {
            throw new IllegalArgumentException("a creature with legendary actions needs something to spend them on: a legendary option");
        }
        if (saveActions.stream().anyMatch(a -> a.cost() == SaveAction.Cost.LEGENDARY)) {
            throw new IllegalArgumentException("a save action that costs a legendary action belongs to a legendary option");
        }
        if (saveActions.stream().anyMatch(a -> a.cost() == SaveAction.Cost.NOTHING)) {
            throw new IllegalArgumentException("what happens by itself is a feature's, not a save action to choose");
        }
        if (saveActions.stream().map(SaveAction::name).distinct().count() < saveActions.size()) {
            throw new IllegalArgumentException("two save actions of one creature cannot have the same name");
        }
        requireItsOwnActions(routines, saveActions);
        requireNamesOfTheirOwn(specialMoves, limits(saveActions, legendaryOptions).keySet());
    }

    /** The uses of a move are counted by its name, among those of the save actions. */
    private static void requireNamesOfTheirOwn(List<SpecialMove> moves, Set<String> taken) {
        Set<String> names = new HashSet<>(taken);
        if (!moves.stream().map(SpecialMove::name).allMatch(names::add)) {
            throw new IllegalArgumentException("a special move has a name of its own among the moves and save actions of a creature");
        }
    }

    /** What a routine uses in place of an attack is one of the creature's own save actions that cost an action. */
    private static void requireItsOwnActions(List<AttackRoutine> routines, List<SaveAction> own) {
        boolean itsOwn = routines.stream().flatMap(r -> r.slots().stream()).flatMap(s -> s.saveActions().stream())
                .allMatch(action -> action.cost() == SaveAction.Cost.ACTION && own.contains(action));
        if (!itsOwn) {
            throw new IllegalArgumentException("a routine uses the creature's own save actions, those that cost an action");
        }
    }

    /**
     * Save actions of one name are one action as far as their uses go, whether the creature's own or a legendary
     * option's, so they cannot be limited differently: the limit of each name.
     */
    private static Map<String, SaveAction.Usage> limits(List<SaveAction> own, List<LegendaryOption> options) {
        Map<String, SaveAction.Usage> limits = new HashMap<>();
        own.forEach(action -> limits.put(action.name(), action.usage()));
        for (LegendaryOption option : options) {
            SaveAction action = option.saveAction();
            SaveAction.Usage known = action == null ? null : limits.putIfAbsent(action.name(), action.usage());
            if (known != null && !known.equals(action.usage())) {
                throw new IllegalArgumentException(
                        "save actions of one name on one creature must have the same usage limit: " + action.name());
            }
        }
        return limits;
    }

    @Override
    public WornBonuses wornBonuses() {
        return wornBonuses == null ? WornBonuses.NONE : wornBonuses;
    }

    public static Builder builder(String id, String name, Side side, int level, AbilityScores abilities, int ac, int maxHp) {
        return new Builder(id, name, side, level, abilities, ac, maxHp);
    }

    public Builder toBuilder() {
        Builder b = new Builder(id, name, side, level, abilities, ac, maxHp);
        b.size = size;
        b.speedFt = speedFt;
        b.saveProficiencies = saveProficiencies;
        b.saveBonuses = saveBonuses;
        b.damageResponses = damageResponses;
        b.position = position;
        b.attacks = attacks;
        b.features = features;
        b.extraAttacks = extraAttacks;
        b.resources = resources;
        b.spellcasting = spellcasting;
        b.legendaryActions = legendaryActions;
        b.creatureType = creatureType;
        b.demon = demon;
        b.conditionImmunities = conditionImmunities;
        b.routines = routines;
        b.legendaryOptions = legendaryOptions;
        b.saveActions = saveActions;
        b.diesAtZero = diesAtZero;
        b.specialMoves = specialMoves;
        b.selfSpells = selfSpells;
        b.inPlaceOfAnAttack = inPlaceOfAnAttack;
        b.wornBonuses = wornBonuses();
        return b;
    }

    public static final class Builder {
        private String id;
        private String name;
        private Side side;
        private int level;
        private AbilityScores abilities;
        private int ac;
        private int maxHp;
        private Size size = Size.MEDIUM;
        private int speedFt = 30;
        private Set<Ability> saveProficiencies = Set.of();
        private Map<Ability, Integer> saveBonuses = Map.of();
        private Map<DamageType, DamageResponse> damageResponses = Map.of();
        private Cell position = new Cell(0, 0);
        private List<AttackProfile> attacks = List.of();
        private List<FeatureFactory> features = List.of();
        private int extraAttacks;
        private List<ResourceSpec> resources = List.of();
        private SpellcastingSpec spellcasting;
        private int legendaryActions;
        private String creatureType;
        private boolean demon;
        private Set<Condition> conditionImmunities = Set.of();
        private List<AttackRoutine> routines = List.of();
        private List<LegendaryOption> legendaryOptions = List.of();
        private List<SaveAction> saveActions = List.of();
        private boolean diesAtZero;
        private List<SpecialMove> specialMoves = List.of();
        private List<SelfSpell> selfSpells = List.of();
        private List<SaveAction> inPlaceOfAnAttack = List.of();
        private WornBonuses wornBonuses = WornBonuses.NONE;

        private Builder(String id, String name, Side side, int level, AbilityScores abilities, int ac, int maxHp) {
            this.id = id;
            this.name = name;
            this.side = side;
            this.level = level;
            this.abilities = abilities;
            this.ac = ac;
            this.maxHp = maxHp;
        }

        public Builder name(String v) {
            this.name = v;
            return this;
        }

        public Builder side(Side v) {
            this.side = v;
            return this;
        }

        public Builder level(int v) {
            this.level = v;
            return this;
        }

        public Builder abilities(AbilityScores v) {
            this.abilities = v;
            return this;
        }

        public Builder ac(int v) {
            this.ac = v;
            return this;
        }

        public Builder maxHp(int v) {
            this.maxHp = v;
            return this;
        }

        public Builder size(Size v) {
            this.size = v;
            return this;
        }

        public Builder speedFt(int v) {
            this.speedFt = v;
            return this;
        }

        public Builder saveProficiencies(Set<Ability> v) {
            this.saveProficiencies = v;
            return this;
        }

        public Builder saveBonuses(Map<Ability, Integer> v) {
            this.saveBonuses = v;
            return this;
        }

        public Builder damageResponses(Map<DamageType, DamageResponse> v) {
            this.damageResponses = v;
            return this;
        }

        public Builder position(Cell v) {
            this.position = v;
            return this;
        }

        public Builder attacks(List<AttackProfile> v) {
            this.attacks = v;
            return this;
        }

        public Builder features(List<FeatureFactory> v) {
            this.features = v;
            return this;
        }

        public Builder extraAttacks(int v) {
            this.extraAttacks = v;
            return this;
        }

        public Builder resources(List<ResourceSpec> v) {
            this.resources = v;
            return this;
        }

        public Builder spellcasting(SpellcastingSpec v) {
            this.spellcasting = v;
            return this;
        }

        public Builder legendaryActions(int v) {
            this.legendaryActions = v;
            return this;
        }

        public Builder creatureType(String v) {
            this.creatureType = v;
            return this;
        }

        public Builder demon(boolean v) {
            this.demon = v;
            return this;
        }

        public Builder conditionImmunities(Set<Condition> v) {
            this.conditionImmunities = v;
            return this;
        }

        public Builder routines(List<AttackRoutine> v) {
            this.routines = v;
            return this;
        }

        public Builder legendaryOptions(List<LegendaryOption> v) {
            this.legendaryOptions = v;
            return this;
        }

        public Builder saveActions(List<SaveAction> v) {
            this.saveActions = v;
            return this;
        }

        public Builder diesAtZero(boolean v) {
            this.diesAtZero = v;
            return this;
        }

        public Builder specialMoves(List<SpecialMove> v) {
            this.specialMoves = v;
            return this;
        }

        public Builder selfSpells(List<SelfSpell> v) {
            this.selfSpells = v;
            return this;
        }

        public Builder inPlaceOfAnAttack(List<SaveAction> v) {
            this.inPlaceOfAnAttack = v;
            return this;
        }

        public Builder wornBonuses(WornBonuses v) {
            this.wornBonuses = v;
            return this;
        }

        public CombatantSpec build() {
            return new CombatantSpec(
                    id, name, side, level, size, abilities, ac, maxHp, speedFt, saveProficiencies, saveBonuses,
                    damageResponses, position, attacks, features, extraAttacks, resources, spellcasting,
                    legendaryActions, creatureType, demon, conditionImmunities, routines, legendaryOptions, saveActions, diesAtZero,
                    specialMoves, selfSpells, inPlaceOfAnAttack, wornBonuses);
        }
    }
}
