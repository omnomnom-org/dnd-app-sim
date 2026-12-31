package org.omnomnom.dnd.sim.domain.content.build;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell.CastingTime;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.FalseLifeFeature;
import org.omnomnom.dnd.sim.domain.content.feature.HellishRebukeFeature;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesChoice;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesOption;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.CoreRules;
import org.omnomnom.dnd.sim.domain.core.DamageType;

/** The spells that a lineage or a legacy brings: those that everybody casts, and those that a hero casts with their own. */
final class SpeciesSpells {

    private static final int HELLISH_REBUKE_LEVEL = 3;
    private static final int FALSE_LIFE_LEVEL = 3;
    private static final int HOLD_PERSON_LEVEL = 5;
    /**
     * The cantrip of the abyssal tiefling. It stands here and not in the catalog of spells, which is what a wizard or a druid may
     * name and what the optimizer picks from: whether they get it is not for this class to say.
     */
    private static final Spell POISON_SPRAY = new Spell(SpellCatalog.POISON_SPRAY_ID, "Poison Spray", 0, CastingTime.ACTION, 30, false,
            SpellKind.AttackDamage.of(Spell.cantripDice(1, 12), DamageType.POISON));

    private SpeciesSpells() {}

    /**
     * Hellish Rebuke of the infernal tiefling and False Life of the chthonic one, which everybody casts who has them.
     *
     * @param handsFull both hands are on something that keeps a Somatic component from being made
     */
    static void traits(
            SpeciesChoice choice, CombatantSpec hero, boolean handsFull, List<FeatureFactory> features, List<ResourceSpec> pools) {
        if (choice.option() == SpeciesOption.INFERNAL && hero.level() >= HELLISH_REBUKE_LEVEL) {
            features.add(FeatureFactory.shared(new HellishRebukeFeature(spellSaveDc(hero), handsFull)));
            pools.add(ResourceSpec.longRest(HellishRebukeFeature.ID, 1));
        }
        if (choice.option() == SpeciesOption.CHTHONIC && hero.level() >= FALSE_LIFE_LEVEL) {
            features.add(FeatureFactory.shared(new FalseLifeFeature()));
            pools.add(ResourceSpec.longRest(FalseLifeFeature.ID, 1));
        }
    }

    /**
     * What the hero casts with what its species adds: a cantrip, if it holds it not already, and Hold Person with one casting
     * without a slot. Only a hero that casts spells for its class casts these; for any other this is what it casts, or null.
     */
    static SpellcastingSpec casting(SpeciesChoice choice, CombatantSpec hero, List<ResourceSpec> pools) {
        SpellcastingSpec own = hero.spellcasting();
        if (own == null || choice.option() == null) {
            return own;
        }
        List<Spell> cantrips = new ArrayList<>(own.cantrips());
        List<Spell> spells = new ArrayList<>(own.spells());
        cantrip(choice).ifPresent(brought -> addIfNew(cantrips, brought));
        if (choice.option() == SpeciesOption.ABYSSAL && hero.level() >= HOLD_PERSON_LEVEL) {
            addIfNew(spells, SpellCatalog.HOLD_PERSON);
            pools.add(ResourceSpec.longRest(SpellCatalog.HOLD_PERSON.id(), 1));
        }
        return new SpellcastingSpec(own.ability(), own.slots(), cantrips, spells, own.shortRestSlots());
    }

    /** The cantrip of a lineage or a legacy that is played; a high elf's is the one that was named for it. */
    private static Optional<Spell> cantrip(SpeciesChoice choice) {
        return switch (choice.picked()) {
            case INFERNAL -> Optional.of(SpellCatalog.FIRE_BOLT);
            case ABYSSAL -> Optional.of(POISON_SPRAY);
            case HIGH_ELF -> choice.cantrip().grade().isPlayed()
                    ? Optional.of(SpellCatalog.byId(choice.cantrip().slug()))
                    : Optional.empty();
            default -> Optional.empty();
        };
    }

    private static void addIfNew(List<Spell> held, Spell brought) {
        if (held.stream().noneMatch(spell -> spell.id().equals(brought.id()))) {
            held.add(brought);
        }
    }

    /**
     * The difficulty of the saves against the spells of a lineage or legacy: by the ability of the hero's class where it
     * casts spells, and else by the best of Intelligence, Wisdom and Charisma, which a species lets its member choose.
     */
    private static int spellSaveDc(CombatantSpec hero) {
        int ability = hero.spellcasting() != null
                ? hero.abilities().modifier(hero.spellcasting().ability())
                : Math.max(hero.abilities().modifier(Ability.CHA),
                        Math.max(hero.abilities().modifier(Ability.INT), hero.abilities().modifier(Ability.WIS)));
        return 8 + CoreRules.proficiencyBonus(hero.level()) + ability;
    }
}
