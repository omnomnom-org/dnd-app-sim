package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.ClassInfo;
import org.omnomnom.dnd.sim.domain.content.ClassTraining;
import org.omnomnom.dnd.sim.domain.content.equipment.ArmorInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponProperty;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;

/** The caster compiler's Armor Class (Mage Armor above all), backup weapon and Speed, on hand-made builds. */
class CasterCompilerTest {

    private static final ClassTraining SIMPLE_WEAPONS = new ClassTraining(Set.of(), Set.of(WeaponInfo.Category.SIMPLE), Set.of());
    private static final ClassInfo WIZARD = new ClassInfo("wizard", 6, List.of(Ability.INT, Ability.WIS), List.of(), SIMPLE_WEAPONS, Map.of());

    private static final WeaponInfo DAGGER = new WeaponInfo("Dagger", WeaponInfo.Category.SIMPLE, AttackKind.MELEE, 1, 4,
            DamageType.PIERCING, EnumSet.of(WeaponProperty.FINESSE), null, null, null, null);
    private static final WeaponInfo RAPIER = new WeaponInfo("Rapier", WeaponInfo.Category.MARTIAL, AttackKind.MELEE, 1, 8,
            DamageType.PIERCING, EnumSet.of(WeaponProperty.FINESSE), null, null, null, null);

    private static final List<SpellcastingSpec.Slot> SLOTS = List.of(new SpellcastingSpec.Slot(1, 4), new SpellcastingSpec.Slot(2, 3));

    /** Dexterity 14 (+2), Charisma 16 (+3), Strength 8. */
    private static CasterBuildSpec.Builder caster() {
        return CasterBuildSpec.builder("T", WIZARD, 5, AbilityScores.of(8, 14, 14, 16, 10, 16), DAGGER, Ability.INT).slots(SLOTS);
    }

    private static int slots(Combatant c, int level) {
        return c.slotCount(level);
    }

    @Test
    void mageArmorGivesThirteenPlusDexterityAndCostsOneLevelOneSlot() {
        Combatant with = CasterCompiler.compile(caster().mageArmor(true).build());
        assertThat(with.ac()).isEqualTo(13 + 2);
        assertThat(slots(with, 1)).isEqualTo(3);
        assertThat(slots(with, 2)).isEqualTo(3);
        Combatant without = CasterCompiler.compile(caster().build());
        assertThat(without.ac()).isEqualTo(10 + 2);
        assertThat(slots(without, 1)).isEqualTo(4);
    }

    @Test
    void aShieldAddsToMageArmor() {
        assertThat(CasterCompiler.compile(caster().mageArmor(true).shield(true).build()).ac()).isEqualTo(13 + 2 + 2);
    }

    @Test
    void aCasterInArmorDoesNotCastMageArmor() {
        ArmorInfo leather = new ArmorInfo("Leather Armor", ArmorInfo.Category.LIGHT, 11, true, null);
        Combatant armored = CasterCompiler.compile(caster().mageArmor(true).armor(leather).build());
        assertThat(armored.ac()).isEqualTo(11 + 2);
        assertThat(slots(armored, 1)).isEqualTo(4);
    }

    /** Draconic Resilience is 10 + Dexterity + Charisma: with Charisma +3 it equals Mage Armor, which is then not cast. */
    @Test
    void mageArmorIsCastOnlyWhenItRaisesArmorClass() {
        Combatant equal = CasterCompiler.compile(caster().mageArmor(true).unarmoredAcAbility(Ability.CHA).build());
        assertThat(equal.ac()).isEqualTo(10 + 2 + 3);
        assertThat(slots(equal, 1)).isEqualTo(4);
        // Charisma 14 (+2): Draconic Resilience gives 14, Mage Armor 15.
        Combatant lower = CasterCompiler.compile(CasterBuildSpec.builder("T", WIZARD, 5, AbilityScores.of(8, 14, 14, 16, 10, 14), DAGGER,
                Ability.INT).slots(SLOTS).mageArmor(true).unarmoredAcAbility(Ability.CHA).build());
        assertThat(lower.ac()).isEqualTo(13 + 2);
        assertThat(slots(lower, 1)).isEqualTo(3);
    }

    @Test
    void withoutALevelOneSlotMageArmorIsNotCast() {
        Combatant none = CasterCompiler.compile(caster().mageArmor(true).slots(List.of(new SpellcastingSpec.Slot(2, 2))).build());
        assertThat(none.ac()).isEqualTo(10 + 2);
        assertThat(slots(none, 2)).isEqualTo(2);
    }

    /** The last level 1 slot goes: the hero is left with none of that level. */
    @Test
    void theLastLevelOneSlotCanBeTheOneSpent() {
        Combatant one = CasterCompiler.compile(caster().mageArmor(true).slots(List.of(new SpellcastingSpec.Slot(1, 1))).build());
        assertThat(one.ac()).isEqualTo(13 + 2);
        assertThat(slots(one, 1)).isZero();
        assertThat(one.availableSlotLevels()).isEmpty();
    }

    /** The slot is spent for the day: a long rest brings back the day's slots, and the spell is cast again. */
    @Test
    void theSlotStaysSpentAfterARest() {
        Combatant wizard = CasterCompiler.compile(caster().mageArmor(true).build());
        wizard.spendSlot(1);
        wizard.shortRest();
        assertThat(slots(wizard, 1)).isEqualTo(2);
        wizard.longRest();
        assertThat(slots(wizard, 1)).isEqualTo(3);
    }

    /** Dexterity 14 (+2) at level 5 (proficiency +3): a dagger is a simple weapon, a rapier is not. */
    @Test
    void theBackupWeaponAddsProficiencyOnlyForAWeaponTheClassIsProficientWith() {
        assertThat(CasterCompiler.backupAttack(caster().build()).attackBonus()).isEqualTo(2 + 3);
        CasterBuildSpec rapier = CasterBuildSpec.builder("T", WIZARD, 5, AbilityScores.of(8, 14, 14, 16, 10, 16), RAPIER, Ability.INT).build();
        assertThat(CasterCompiler.backupAttack(rapier).attackBonus()).isEqualTo(2);
    }

    @Test
    void heavyArmorSlowsACasterThatLacksTheStrength() {
        ArmorInfo chainMail = new ArmorInfo("Chain Mail", ArmorInfo.Category.HEAVY, 16, false, 0, 13, 7_500);
        assertThat(CasterCompiler.compile(caster().armor(chainMail).build()).speedFt()).isEqualTo(20);
        assertThat(CasterCompiler.compile(caster().build()).speedFt()).isEqualTo(30);
    }
}
