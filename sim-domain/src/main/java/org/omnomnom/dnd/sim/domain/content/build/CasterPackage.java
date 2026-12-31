package org.omnomnom.dnd.sim.domain.content.build;

import java.util.List;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.core.Ability;

/**
 * A caster's fixed spell and gear package (spell selection is not evolved). Features are factories, so every hero built
 * from the package gets its own feature instances. The package names no armor: a caster wears what {@link ArmorChoice}
 * gives a hero of its class, scores and level.
 *
 * @param spells the spells its slots pay for
 * @param freeCasts the spells it casts without a slot, apart from those
 * @param extraHp Draconic Resilience: +1 per level
 * @param unarmoredAcAbility Draconic Resilience: 10 + Dex + this ability when unarmored; may be null
 * @param shortRestSlots Pact Magic: slots recharge on a short rest (Warlock)
 * @param mageArmor the class has Mage Armor on its spell list, so a hero that wears no armor casts it before the
 *     first fight when it raises its Armor Class
 */
public record CasterPackage(
        Ability spellAbility,
        List<Spell> cantrips,
        List<Spell> spells,
        WeaponInfo weapon,
        boolean shield,
        List<SpellcastingSpec.Slot> slots,
        List<ResourceSpec> resources,
        List<FreeCast> freeCasts,
        List<FeatureFactory> features,
        int extraHp,
        Ability unarmoredAcAbility,
        boolean shortRestSlots,
        boolean mageArmor) {

    /** The same package with the spells a person chose. */
    CasterPackage with(SpellRules.Played chosen) {
        return new CasterPackage(spellAbility, chosen.cantrips(), chosen.spells(), weapon, shield, slots, resources,
                chosen.freeCasts(), features, extraHp, unarmoredAcAbility, shortRestSlots, chosen.mageArmor());
    }

    /** Every levelled spell it casts, whether a slot pays for it or a use of its own. */
    List<Spell> everySpell() {
        return Stream.concat(spells.stream(), freeCasts.stream().map(FreeCast::spell)).distinct().toList();
    }

    /** Every pool it begins with. */
    List<ResourceSpec> everyResource() {
        return Stream.concat(resources.stream(), freeCasts.stream().map(FreeCast::use)).toList();
    }
}
