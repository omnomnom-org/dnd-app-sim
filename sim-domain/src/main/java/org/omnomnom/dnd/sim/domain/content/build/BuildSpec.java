package org.omnomnom.dnd.sim.domain.content.build;

import java.util.List;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.BuildProgression;
import org.omnomnom.dnd.sim.domain.content.ClassInfo;
import org.omnomnom.dnd.sim.domain.content.ContentSource;
import org.omnomnom.dnd.sim.domain.content.equipment.ArmorInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/**
 * A resolved single-class martial build, ready for {@link CharacterCompiler}. Create one with {@link #builder}.
 *
 * @param id combatant id; defaults to the class slug when null
 * @param side defaults to the party
 * @param subclass subclass slug (for example {@code champion}); may be null
 * @param weapon the main weapon, which the hero holds between its turns
 * @param secondWeapon the weapon it carries beside that; null for none
 * @param twoHanded wield a versatile weapon in two hands (uses the versatile dice)
 * @param armor null when unarmored
 * @param fightingStyle may be null
 * @param unarmoredDefense may be null
 * @param position defaults to the origin
 * @param progression level-dependent feature values resolved from the class tables
 * @param spellcasting optional slots and spell list for a gish (Paladin, Ranger); may be null
 * @param featGrants what named feats add; {@link FeatGrants#NONE} without
 * @param items what named magic items add; {@link HeroItems#NONE} without
 * @param habits defaults to {@link HeroHabits#STANDARD}
 * @param masteries the names of the weapons whose mastery property the hero uses, whatever its habits; null for the standard
 *     ones where the habits give it Weapon Mastery, and none else ({@link Masteries}). No more than its class has learned at
 *     its level, which is none without Weapon Mastery
 */
public record BuildSpec(
        String id,
        String name,
        Side side,
        ClassInfo classInfo,
        String subclass,
        int level,
        AbilityScores abilities,
        WeaponInfo weapon,
        SecondWeapon secondWeapon,
        boolean twoHanded,
        ArmorInfo armor,
        boolean shield,
        FightingStyle fightingStyle,
        UnarmoredDefense unarmoredDefense,
        Cell position,
        BuildProgression progression,
        SpellcastingSpec spellcasting,
        FeatGrants featGrants,
        HeroItems items,
        HeroHabits habits,
        Set<String> masteries) {

    public BuildSpec {
        masteries = masteries == null ? null : Masteries.within(new ClassLevel(classInfo, subclass, level), masteries);
    }

    /** The hero's levels in its class, which every class feature goes by. */
    public ClassLevel classLevel() {
        return new ClassLevel(classInfo, subclass, level);
    }

    public static Builder builder(String name, ClassInfo classInfo, int level, AbilityScores abilities, WeaponInfo weapon) {
        return new Builder(name, classInfo, level, abilities, weapon);
    }

    public static final class Builder {
        private final String name;
        private final ClassInfo classInfo;
        private final int level;
        private final AbilityScores abilities;
        private final WeaponInfo weapon;
        private String id;
        private Side side = Side.PARTY;
        private String subclass;
        private SecondWeapon secondWeapon;
        private boolean twoHanded;
        private ArmorInfo armor;
        private boolean shield;
        private FightingStyle fightingStyle;
        private UnarmoredDefense unarmoredDefense;
        private Cell position = new Cell(0, 0);
        private BuildProgression progression = BuildProgression.NONE;
        private SpellcastingSpec spellcasting;
        private FeatGrants featGrants = FeatGrants.NONE;
        private HeroItems items = HeroItems.NONE;
        private HeroHabits habits = HeroHabits.STANDARD;
        private Set<String> masteries;

        private Builder(String name, ClassInfo classInfo, int level, AbilityScores abilities, WeaponInfo weapon) {
            this.name = name;
            this.classInfo = classInfo;
            this.level = level;
            this.abilities = abilities;
            this.weapon = weapon;
        }

        public Builder id(String v) { this.id = v; return this; }
        public Builder side(Side v) { this.side = v; return this; }
        public Builder subclass(String v) { this.subclass = v; return this; }
        public Builder secondWeapon(SecondWeapon v) { this.secondWeapon = v; return this; }
        public Builder twoHanded(boolean v) { this.twoHanded = v; return this; }
        public Builder armor(ArmorInfo v) { this.armor = v; return this; }
        public Builder shield(boolean v) { this.shield = v; return this; }
        public Builder fightingStyle(FightingStyle v) { this.fightingStyle = v; return this; }
        public Builder unarmoredDefense(UnarmoredDefense v) { this.unarmoredDefense = v; return this; }
        public Builder position(Cell v) { this.position = v; return this; }
        public Builder progression(BuildProgression v) { this.progression = v; return this; }
        public Builder spellcasting(SpellcastingSpec v) { this.spellcasting = v; return this; }
        public Builder featGrants(FeatGrants v) { this.featGrants = v; return this; }
        public Builder items(HeroItems v) { this.items = v; return this; }
        public Builder habits(HeroHabits v) { this.habits = v; return this; }

        /**
         * The weapons whose mastery property the hero uses, one name for each kind; null for the standard ones. Refuses null, a
         * name that no weapon has and a name given twice.
         */
        public Builder masteries(ContentSource source, List<String> names) {
            this.masteries = names == null ? null : Masteries.named(source, names);
            return this;
        }

        /** The same for names already held against the reference data; an empty list is the standard ones. */
        Builder learned(Set<String> names) {
            this.masteries = names.isEmpty() ? null : names;
            return this;
        }

        public BuildSpec build() {
            return new BuildSpec(id, name, side, classInfo, subclass, level, abilities, weapon, secondWeapon, twoHanded, armor, shield,
                    fightingStyle, unarmoredDefense, position, progression, spellcasting, featGrants,
                    items, habits, masteries);
        }
    }
}
