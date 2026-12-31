package org.omnomnom.dnd.sim.domain.content.build;

import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.ClassInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponProperty;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.CoreRules;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/**
 * Caster build compiler: turns a resolved caster build into a {@link Combatant} with spellcasting, a backup weapon and
 * the slot table from the seeds. Spell selection is fixed by the caller (not evolved).
 */
public final class CasterCompiler {

    private CasterCompiler() {}

    /** AC from armor (with its Dex cap), or unarmored with Mage Armor when the caster casts it, plus a shield. */
    static int casterAc(CasterBuildSpec spec) {
        int dexMod = spec.abilities().modifier(Ability.DEX);
        int ac;
        if (spec.armor() != null) {
            ac = spec.armor().baseAc() + spec.armor().dexBonus(dexMod);
        } else if (castsMageArmor(spec)) {
            ac = MageArmor.armorClass(dexMod);
        } else {
            ac = unarmoredAc(spec);
        }
        return ac + (spec.shield() ? 2 : 0) + spec.items().protection().armorClass(spec.armor() != null, spec.shield());
    }

    /** Armor Class without armor and without Mage Armor: 10 + Dex, plus the ability Draconic Resilience adds. */
    private static int unarmoredAc(CasterBuildSpec spec) {
        int ac = 10 + spec.abilities().modifier(Ability.DEX);
        return spec.unarmoredAcAbility() == null ? ac : ac + spec.abilities().modifier(spec.unarmoredAcAbility());
    }

    /**
     * Whether the caster starts the day by casting Mage Armor: it has the spell, wears no armor, has a level 1 slot,
     * and the spell gives a higher Armor Class than it has without (a sorcerer whose Draconic Resilience is at least as
     * good keeps its slot).
     */
    static boolean castsMageArmor(CasterBuildSpec spec) {
        return spec.mageArmor()
                && spec.armor() == null
                && MageArmor.canBeCastWith(spec.slots())
                && MageArmor.armorClass(spec.abilities().modifier(Ability.DEX)) > unarmoredAc(spec);
    }

    /** A backup weapon attack (the caster rarely uses it, but may); the proficiency bonus needs proficiency with the weapon. */
    static AttackProfile backupAttack(CasterBuildSpec spec) {
        WeaponInfo w = spec.weapon();
        Ability ability;
        if (w.has(WeaponProperty.FINESSE)) {
            ability = spec.abilities().modifier(Ability.STR) >= spec.abilities().modifier(Ability.DEX) ? Ability.STR : Ability.DEX;
        } else {
            ability = w.range() == AttackKind.RANGED ? Ability.DEX : Ability.STR;
        }
        int abilityMod = spec.abilities().modifier(ability);
        int magic = spec.items().weapons().main();
        return new AttackProfile(
                w.name(), w.range(),
                w.range() == AttackKind.MELEE ? 5 : null,
                w.range() == AttackKind.RANGED ? w.rangeNormalFt() : null,
                null,
                magic + abilityMod + (spec.classInfo().training().isProficientWith(w) ? CoreRules.proficiencyBonus(spec.level()) : 0),
                Dice.of(w.diceCount(), w.diceSides(), abilityMod + magic),
                w.damageType(), List.of(), null, false, List.of(), null, List.of(),
                new AttackProfile.Wielding(ability, AttackProfile.Hold.IN_HAND, null, magic), null);
    }

    /** Compile a caster build into a {@link Combatant} with spellcasting. */
    public static Combatant compile(CasterBuildSpec spec) {
        int conMod = spec.abilities().modifier(Ability.CON);
        List<SpellcastingSpec.Slot> slots = castsMageArmor(spec) ? MageArmor.slotsAfterCasting(spec.slots()) : spec.slots();
        return new Combatant(CombatantSpec.builder(
                        spec.id() != null ? spec.id() : spec.classInfo().slug(),
                        spec.name(), spec.side(), spec.level(), spec.abilities(), casterAc(spec),
                        CharacterCompiler.maxHitPoints(spec.classInfo().hitDieSides(), spec.level(), conMod) + spec.extraHp())
                .saveProficiencies(ClassInfo.saveSet(spec.classInfo()))
                .attacks(List.of(backupAttack(spec)))
                .resources(spec.resources())
                .features(spec.features())
                .wornBonuses(spec.items().worn())
                .spellcasting(HabitCasting.of(
                        new SpellcastingSpec(spec.spellAbility(), slots, spec.cantrips(), spec.spells(), spec.shortRestSlots()),
                        spec.habits(),
                        new HabitCasting.Carried(spec.classInfo().slug(), spec.weapon(), spec.shield())))
                .speedFt(CharacterCompiler.speedFt(spec.armor(), spec.abilities()))
                .position(spec.position())
                .build());
    }
}
