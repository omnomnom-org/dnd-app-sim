package org.omnomnom.dnd.sim.domain.content.build;

import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;

/**
 * How much of a feat the simulator plays, and what a person reads of it. The list of feats and the answer about a hero
 * both ask here, so the list never promises more than an answer does: where the hero's gear decides, the list's text
 * names the condition, and only that condition makes an answer say less.
 *
 * @param text whole sentences that begin with the feat's name
 */
public record FeatPlay(SpellGrade grade, String text) {

    private static final String NOTHING_FOR = ": does nothing for a hero ";
    private static final String BOON_TEXT = ": only the +1 to a score is played, not its power.";
    private static final String TAKEN_FROM_THE_SHEET = " The increase is taken to be in the scores you gave.";

    /**
     * What a built hero holds, as far as the effect of a feat depends on it.
     *
     * @param weapon the main weapon
     * @param twoHanded a versatile weapon is held in two hands
     * @param armored the hero wears armor
     */
    public record Held(WeaponInfo weapon, boolean twoHanded, boolean armored) {}

    /** What is said of a feat before any hero is built. */
    public static FeatPlay listed(Feat feat) {
        return switch (feat) {
            case ALERT -> full("Alert: the Proficiency Bonus counts for Initiative, and the hero trades places with the ally who has"
                    + " the better opening, if there is one, unless you choose otherwise.");
            case MAGIC_INITIATE -> new FeatPlay(SpellGrade.NOT_PLAYED, "Magic Initiate: its cantrips and its spell are not cast yet.");
            case SAVAGE_ATTACKER -> full("Savage Attacker: the first hit with a weapon in a turn rolls its dice twice and keeps the"
                    + " better roll; Unarmed Strikes, which are nearly all a monk attacks with, and a Beast's attacks do not count.");
            case SKILLED -> new FeatPlay(SpellGrade.NO_EFFECT, "Skilled: skills are not used in a fight.");
            case ABILITY_SCORE_IMPROVEMENT -> full("Ability Score Improvement: two points for ability scores.");
            case GRAPPLER -> partial("Grappler: only the +1 to Strength or Dexterity is played, not the grabbing.");
            case ARCHERY -> full("Archery: +2 to hit while the hero's main weapon is a Ranged weapon.");
            case DEFENSE -> full("Defense: +1 to Armor Class while the hero wears armor.");
            case GREAT_WEAPON_FIGHTING -> full("Great Weapon Fighting: a 1 or 2 on a damage die counts as 3 while the hero's main"
                    + " weapon is a Melee weapon held in two hands.");
            case TWO_WEAPON_FIGHTING -> new FeatPlay(SpellGrade.NOT_PLAYED,
                    "Two-Weapon Fighting: fighting with two weapons is not played yet.");
            case BOON_OF_COMBAT_PROWESS, BOON_OF_DIMENSIONAL_TRAVEL, BOON_OF_FATE, BOON_OF_IRRESISTIBLE_OFFENSE,
                    BOON_OF_SPELL_RECALL, BOON_OF_THE_NIGHT_SPIRIT, BOON_OF_TRUESIGHT -> partial(feat.title() + BOON_TEXT);
        };
    }

    /**
     * What is said of a feat a hero has.
     *
     * @param swaps whether an Alert hero trades places
     * @param sheet whether the hero's scores are those of a sheet the person gave
     */
    public static FeatPlay of(Feat feat, Held held, boolean swaps, boolean sheet) {
        FeatPlay listed = listed(feat);
        if (feat == Feat.ALERT) {
            return full("Alert: the Proficiency Bonus counts for Initiative, and the hero " + (swaps
                    ? "trades places with the ally who has the better opening, if there is one."
                    : "never trades places, as you chose."));
        }
        boolean helps = feat.style()
                .filter(style -> style != FightingStyle.TWO_WEAPON)
                .map(style -> style.doesSomethingFor(held.weapon(), held.twoHanded(), held.armored()))
                .orElse(true);
        if (!helps) {
            return new FeatPlay(SpellGrade.NO_EFFECT, feat.title() + NOTHING_FOR + missing(feat));
        }
        return sheet && feat.raise().points() > 0 ? new FeatPlay(listed.grade, listed.text + TAKEN_FROM_THE_SHEET) : listed;
    }

    private static String missing(Feat feat) {
        return switch (feat) {
            case ARCHERY -> "whose main weapon is not a Ranged weapon.";
            case DEFENSE -> "without armor.";
            default -> "without a Melee weapon held in two hands.";
        };
    }

    private static FeatPlay full(String text) {
        return new FeatPlay(SpellGrade.FULL, text);
    }

    private static FeatPlay partial(String text) {
        return new FeatPlay(SpellGrade.PARTIAL, text);
    }
}
