package org.omnomnom.dnd.sim.domain.combat;

/**
 * The habits of a hero that came with rules version 26. A hero is built with them or without; a creature that is no
 * hero has none. Only the compiler of a hero reads them: the engine and the policy play what the combatant carries.
 *
 * <p>Every hero has all of them ({@link #STANDARD}). {@link #RULES_25} builds a hero as rules version 25 did, which tests and
 * measurements compare with. What each habit gives a hero is in {@code docs/hero-play.md}.
 *
 * @param higherSlots a levelled spell does more from a higher slot where the book says so, and the hero picks the slot by
 *     what is needed
 * @param rangerSlots a ranger has the spell slots of its class table
 * @param freeHands a spell with a Somatic or a Material component needs a free hand
 * @param circleSpells a druid has the spells of its circle's land
 * @param weaponMastery a hero of a class that has Weapon Mastery uses the property of the weapons it has learned
 * @param secondWind a fighter has the uses of its Second Wind
 * @param actionSurge a fighter has the uses of its Action Surge
 * @param higherSpells the standard lists hold the spells beyond the few short ones, up to level 9, each from the level that
 *     gives a slot for it, and a warlock has a standard Mystic Arcanum; whoever has Power Word Kill speaks it at a creature
 *     that it cannot kill only when no other spell of a level is worth casting
 */
public record HeroHabits(
        boolean higherSlots,
        boolean rangerSlots,
        boolean freeHands,
        boolean circleSpells,
        boolean weaponMastery,
        boolean secondWind,
        boolean actionSurge,
        boolean higherSpells) {

    /** None of them. */
    public static final HeroHabits RULES_25 = new HeroHabits(false, false, false, false, false, false, false, false);

    /** All of them. */
    public static final HeroHabits RULES_26 = new HeroHabits(true, true, true, true, true, true, true, true);

    /** What every hero is built with, unless a test or a measurement builds it with others. */
    public static final HeroHabits STANDARD = RULES_26;
}
