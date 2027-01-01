package org.omnomnom.dnd.sim.domain.combat;

/**
 * The ids of the limited-use resource pools the engine itself reads or spends (see {@link ResourceSpec}): Rage uses,
 * Hunter's Mark free casts, the Lay on Hands pool, Focus and Sorcery Points, Wild Shape and Indomitable uses. Content builds the
 * pools with these ids and the encounter, policy and features spend them, so a typo cannot make them disagree.
 */
public final class ResourceIds {

    public static final String RAGE = "rage";

    /**
     * The ranger's casts of Hunter's Mark that expend no slot, and the id of the spell: a use of the pool that has a spell's
     * id pays for the spell in place of a slot ({@link TurnApi#castSpell}). The seed, Favored Enemy: "You can cast it twice
     * without expending a spell slot".
     */
    public static final String HUNTERS_MARK = "hunters-mark";
    public static final String LAY_ON_HANDS = "lay-on-hands";
    public static final String FOCUS = "focus";
    public static final String SORCERY = "sorcery";

    /**
     * The Paladin's one cast of Divine Smite a day that expends no slot. The seed, Paladin's Smite: "you can cast it
     * without expending a spell slot, but you must finish a Long Rest before you can cast it in this way again."
     */
    public static final String FREE_DIVINE_SMITE = "divine-smite";
    public static final String WILD_SHAPE = "wild-shape";

    /** The fighter's failed saves of a day that it can roll again. */
    public static final String INDOMITABLE = "indomitable";

    /** A fighter's uses of Second Wind. */
    public static final String SECOND_WIND = "second-wind";

    /** A fighter's uses of Action Surge. */
    public static final String ACTION_SURGE = "action-surge";

    /**
     * How often the barbarian has used Relentless Rage since its last rest, which sets its DC. The seed limits the uses by nothing
     * else: the pool holds more than a save can be made against ({@link #RELENTLESS_RAGE_USES}).
     */
    public static final String RELENTLESS_RAGE = "relentless-rage";

    /** The DC of the last of so many uses is 105. */
    public static final int RELENTLESS_RAGE_USES = 20;

    /** The one use a day of Arcane Recovery (wizard) or Natural Recovery (druid): expended slots back at a Short Rest. */
    public static final String SLOT_RECOVERY = "slot-recovery";

    /** The one use a day of Sorcerous Restoration (sorcerer): Sorcery Points back at a Short Rest. */
    public static final String SORCEROUS_RESTORATION = "sorcerous-restoration";

    /** The one stand a day of an orc's Relentless Endurance. */
    public static final String RELENTLESS_ENDURANCE = "relentless-endurance";

    /** The goliath's uses a day of the gift of the giants it descends from. */
    public static final String GIANT_ANCESTRY = "giant-ancestry";

    /** A dragonborn's breaths of a day, the Cone's and the Line's alike. */
    public static final String BREATH_WEAPON = "breath-weapon";

    /** An orc's Adrenaline Rushes between Short or Long Rests. */
    public static final String ADRENALINE_RUSH = "adrenaline-rush";

    /** The one Misty Step a day that a high elf casts without a spell slot. */
    public static final String MISTY_STEP = "misty-step";

    /** The Heroic Inspiration a human gains when it finishes a Long Rest. */
    public static final String HEROIC_INSPIRATION = "heroic-inspiration";

    /**
     * How far Lay on Hands reaches. The seed: "As a Bonus Action, you can touch a creature (which could be yourself)".
     * A touch is the 5 feet of an unarmed reach.
     */
    public static final int LAY_ON_HANDS_REACH_FT = 5;

    /** Sorcery Points a Quickened Spell costs (Sorcerer Metamagic). */
    public static final int QUICKENED_SPELL_COST = 2;

    private ResourceIds() {}
}
