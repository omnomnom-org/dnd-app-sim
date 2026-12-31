package org.omnomnom.dnd.sim.domain.content.build;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Coded;

/**
 * The feats of the SRD 5.2.1: what each asks of a hero and what it raises. Which of them the simulator plays in a fight
 * is in {@link ClassKit}. Where the SRD is narrower than the seed's wording, the SRD is followed: two boons name which
 * scores they raise, and Spell Recall asks for the Spellcasting feature. A test holds this list against the seed.
 */
public enum Feat implements Coded {

    /** "When you roll Initiative, you can add your Proficiency Bonus to the roll", and swap it with a willing ally. */
    ALERT("alert", "Alert", Category.ORIGIN),
    /** "You learn two cantrips of your choice from the Cleric, Druid, or Wizard spell list", and a level 1 spell. */
    MAGIC_INITIATE("magic-initiate", "Magic Initiate", Category.ORIGIN, true),
    /** "Once per turn when you hit a target with a weapon, you can roll the weapon's damage dice twice and use either roll." */
    SAVAGE_ATTACKER("savage-attacker", "Savage Attacker", Category.ORIGIN),
    /** "You gain proficiency in any combination of three skills or tools of your choice." */
    SKILLED("skilled", "Skilled", Category.ORIGIN, true),
    /** "Increase one ability score of your choice by 2, or increase two ability scores of your choice by 1", to at most 20. */
    ABILITY_SCORE_IMPROVEMENT("ability-score-improvement", "Ability Score Improvement", Category.GENERAL, true,
            new Raise(2, Raise.ANY, 20), Need.NOTHING),
    /** "Increase your Strength or Dexterity score by 1, to a maximum of 20." Prerequisite: "Strength or Dexterity 13+". */
    GRAPPLER("grappler", "Grappler", Category.GENERAL, false, new Raise(1, List.of(Ability.STR, Ability.DEX), 20),
            Need.STR_OR_DEX_13),
    /** "You gain a +2 bonus to attack rolls you make with Ranged weapons." */
    ARCHERY("archery", "Archery", FightingStyle.ARCHERY),
    /** "While you're wearing Light, Medium, or Heavy armor, you gain a +1 bonus to Armor Class." */
    DEFENSE("defense", "Defense", FightingStyle.DEFENSE),
    /** "You can treat any 1 or 2 on a damage die as a 3", with a Melee weapon held with two hands. */
    GREAT_WEAPON_FIGHTING("great-weapon-fighting", "Great Weapon Fighting", FightingStyle.GREAT_WEAPON),
    /** "You can add your ability modifier to the damage" of the extra attack of a Light weapon. */
    TWO_WEAPON_FIGHTING("two-weapon-fighting", "Two-Weapon Fighting", FightingStyle.TWO_WEAPON),
    /** "Increase one ability score of your choice by 1, to a maximum of 30", and Peerless Aim. */
    BOON_OF_COMBAT_PROWESS("boon-of-combat-prowess", "Boon of Combat Prowess", Raise.BOON, Need.NOTHING),
    /** The same increase, and Blink Steps. */
    BOON_OF_DIMENSIONAL_TRAVEL("boon-of-dimensional-travel", "Boon of Dimensional Travel", Raise.BOON, Need.NOTHING),
    /** The same increase, and Improve Fate. */
    BOON_OF_FATE("boon-of-fate", "Boon of Fate", Raise.BOON, Need.NOTHING),
    /** "Increase your Strength or Dexterity score by 1, to a maximum of 30", and Overcome Defenses. */
    BOON_OF_IRRESISTIBLE_OFFENSE("boon-of-irresistible-offense", "Boon of Irresistible Offense",
            new Raise(1, List.of(Ability.STR, Ability.DEX), 30), Need.NOTHING),
    /** Prerequisite "Level 19+, Spellcasting Feature"; raises "Intelligence, Wisdom, or Charisma", and Free Casting. */
    BOON_OF_SPELL_RECALL("boon-of-spell-recall", "Boon of Spell Recall",
            new Raise(1, List.of(Ability.INT, Ability.WIS, Ability.CHA), 30), Need.SPELLCASTING),
    /** The boons' increase of one score, and Merge with Shadows. */
    BOON_OF_THE_NIGHT_SPIRIT("boon-of-the-night-spirit", "Boon of the Night Spirit", Raise.BOON, Need.NOTHING),
    /** The boons' increase of one score, and Truesight. */
    BOON_OF_TRUESIGHT("boon-of-truesight", "Boon of Truesight", Raise.BOON, Need.NOTHING);

    /** The kinds of feat, and the level from which each may be taken. */
    public enum Category implements Coded {
        ORIGIN("origin", 1),
        GENERAL("general", 4),
        FIGHTING_STYLE("fighting_style", 1),
        EPIC_BOON("epic_boon", 19);

        private final String code;
        private final int minLevel;

        Category(String code, int minLevel) {
            this.code = code;
            this.minLevel = minLevel;
        }

        @Override
        public String code() {
            return code;
        }
    }

    /** What a feat asks for beside the level of its category. */
    public enum Need {
        NOTHING,
        STR_OR_DEX_13,
        FIGHTING_STYLE,
        SPELLCASTING
    }

    /**
     * What a feat adds to ability scores.
     *
     * @param points how many points of 1 are given, 0 for a feat that raises nothing
     * @param of the abilities they may go to
     * @param maximum no score goes above this by the feat
     */
    public record Raise(int points, List<Ability> of, int maximum) {

        static final List<Ability> ANY = List.of(Ability.values());
        static final Raise NONE = new Raise(0, List.of(), 0);
        static final Raise BOON = new Raise(1, ANY, 30);

        public Raise {
            of = List.copyOf(of);
        }
    }

    private final String code;
    private final String title;
    private final Category category;
    private final boolean repeatable;
    private final Raise raise;
    private final Need need;
    private final FightingStyle style;

    Feat(String code, String title, Category category) {
        this(code, title, category, false, Raise.NONE, Need.NOTHING);
    }

    Feat(String code, String title, Category category, boolean repeatable) {
        this(code, title, category, repeatable, Raise.NONE, Need.NOTHING);
    }

    /** An epic boon. */
    Feat(String code, String title, Raise raise, Need need) {
        this(code, title, Category.EPIC_BOON, false, raise, need);
    }

    Feat(String code, String title, Category category, boolean repeatable, Raise raise, Need need) {
        this.code = code;
        this.title = title;
        this.category = category;
        this.repeatable = repeatable;
        this.raise = raise;
        this.need = need;
        this.style = null;
    }

    /** A Fighting Style feat. */
    Feat(String code, String title, FightingStyle style) {
        this.code = code;
        this.title = title;
        this.category = Category.FIGHTING_STYLE;
        this.repeatable = false;
        this.raise = Raise.NONE;
        this.need = Need.FIGHTING_STYLE;
        this.style = style;
    }

    /** The seed's slug. */
    @Override
    public String code() {
        return code;
    }

    /** The name a person reads. */
    public String title() {
        return title;
    }

    public Category category() {
        return category;
    }

    public int minLevel() {
        return category.minLevel;
    }

    public boolean repeatable() {
        return repeatable;
    }

    public Raise raise() {
        return raise;
    }

    public Need need() {
        return need;
    }

    /** The Fighting Style the feat is; empty for a feat that is none. */
    public Optional<FightingStyle> style() {
        return Optional.ofNullable(style);
    }

    public static Optional<Feat> bySlug(String slug) {
        return Arrays.stream(values()).filter(feat -> feat.code.equals(slug)).findFirst();
    }

    /** Whether the feat lets whoever has it cast a spell. */
    boolean givesASpell() {
        return this == MAGIC_INITIATE;
    }
}
