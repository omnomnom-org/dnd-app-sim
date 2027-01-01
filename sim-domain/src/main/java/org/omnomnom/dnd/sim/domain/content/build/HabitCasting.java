package org.omnomnom.dnd.sim.domain.content.build;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.combat.spell.CastingWays;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;

/** What a hero's habits make of its spellcasting, at the moment it is compiled. */
final class HabitCasting {

    /** The classes whose Holy Symbol may be borne on a Shield, so that the hand with it serves a Material component. */
    private static final Set<String> SYMBOL_ON_SHIELD = Set.of("cleric", "paladin");

    /**
     * What the hero has its hands on. A weapon that takes two hands needs the second only for the attack, and a second
     * weapon is carried and not held, so only a Shield beside a weapon fills both.
     *
     * @param classSlug the hero's class
     * @param weapon its main weapon, which is its Unarmed Strike for a hero without one
     * @param shield whether a Shield is on its arm, its own or a magic one
     */
    record Carried(String classSlug, WeaponInfo weapon, boolean shield) {

        boolean bothHandsFull() {
            return shield && !WeaponInfo.UNARMED_STRIKE.equals(weapon.name());
        }
    }

    private HabitCasting() {}

    /** The very same spellcasting for a hero whose habits change nothing about it. */
    static SpellcastingSpec of(SpellcastingSpec casting, HeroHabits habits, Carried carried) {
        CastingWays ways = new CastingWays(habits.higherSlots(),
                habits.rangerSlots() && casting.spells().contains(SpellCatalog.HUNTERS_MARK),
                habits.freeHands() ? fullHands(casting, carried) : null,
                habits.higherSpells() && casting.spells().contains(SpellCatalog.POWER_WORD_KILL));
        if (ways.equals(CastingWays.NONE)) {
            return casting;
        }
        List<Spell> spells = habits.higherSlots()
                ? casting.spells().stream().map(SpellCatalog::fromHigherSlots).toList()
                : casting.spells();
        return new SpellcastingSpec(casting.ability(), casting.slots(), casting.cantrips(), spells,
                casting.shortRestSlots(), ways);
    }

    /** Null for a hero with a hand free, and for one none of whose spells asks for one. */
    private static CastingWays.FullHands fullHands(SpellcastingSpec casting, Carried carried) {
        if (!carried.bothHandsFull()) {
            return null;
        }
        boolean symbol = SYMBOL_ON_SHIELD.contains(carried.classSlug());
        Set<String> needing = Stream.concat(casting.cantrips().stream(), casting.spells().stream())
                .map(Spell::id)
                .filter(id -> needsAHand(SpellCatalog.hands(id), symbol))
                .collect(Collectors.toSet());
        return needing.isEmpty() ? null : new CastingWays.FullHands(carried.weapon().name(), needing);
    }

    private static boolean needsAHand(SpellCatalog.Hands hands, boolean symbolOnShield) {
        return switch (hands) {
            case NONE -> false;
            case SOMATIC -> true;
            case MATERIAL -> !symbolOnShield;
        };
    }
}
