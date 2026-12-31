package org.omnomnom.dnd.sim.domain.content.monster;

import java.util.List;
import org.omnomnom.dnd.sim.domain.core.Coded;

/**
 * How much of a monster's stat block the engine plays, so results against it can be read with the right amount of
 * trust. Every row of the stat block that matters in a fight is either modelled or listed here as a gap.
 *
 * @param gaps the rows the engine does not play: attacks it cannot make, parts of its Multiattack, legendary options
 *     (and the saving throw of one that is played as an attack), what its attacks do on a hit beyond damage, what its
 *     save actions do beyond damage in the transcription's order, then every other row in stat-block order, with the spells it
 *     does not cast in the place of the row that lists them
 */
public record MonsterFidelity(Tier tier, List<Gap> gaps) {

    public MonsterFidelity {
        gaps = List.copyOf(gaps);
    }

    /** How complete the model of a monster is. */
    public enum Tier implements Coded {
        /** Everything in the stat block that matters in a fight is modelled. */
        FULL("full"),
        /** Every action it can take is modelled; what is missing is passive or secondary (traits, reactions, riders). */
        PARTIAL("partial"),
        /** At least one of its actions is missing, or it cannot attack at all: fights understate it. */
        MINIMAL("minimal");

        private final String code;

        Tier(String code) {
            this.code = code;
        }

        @Override
        public String code() {
            return code;
        }
    }

    /**
     * A row of the stat block the engine does not play.
     *
     * @param section where the row sits: one of the {@code SECTION_*} codes
     * @param name the row's name in the stat block
     */
    public record Gap(String section, String name) {}

    /** An action the monster cannot take here (a breath weapon, Spellcasting, an attack without usable data). */
    public static final String SECTION_ACTION = "action";

    /** A part of its Multiattack that is not an attack roll. */
    public static final String SECTION_MULTIATTACK = "multiattack";

    public static final String SECTION_BONUS_ACTION = "bonus-action";
    public static final String SECTION_REACTION = "reaction";
    public static final String SECTION_LEGENDARY_ACTION = "legendary-action";
    public static final String SECTION_TRAIT = "trait";

    /**
     * A spell with a bearing on a fight that the monster lists and never casts here, while it casts others of its list. (One that
     * casts none of them has its action Spellcasting for a gap.)
     */
    public static final String SECTION_SPELL = "spell";

    /** What one of its attacks does on a hit beyond damage and the transcription could not read; what it could is played. */
    public static final String SECTION_ON_HIT = "on-hit";

    /**
     * What the named action that forces a saving throw does on a failed save and the transcription could not read (a push,
     * a curse). The action is played with all that was read; like {@link #SECTION_ON_HIT} this is secondary. Also the saving throw,
     * with whatever it does, of a legendary option that the engine plays as the attack it makes.
     */
    public static final String SECTION_ON_FAIL = "on-fail";

    /**
     * Grade a monster from its gaps and whether the engine plays any way it has of dealing damage on its own turn.
     *
     * @param canAttack whether it has an attack, or an action or bonus action that forces a saving throw for damage. A
     *     legendary option alone does not count: a monster with nothing else does nothing on its own turn
     */
    public static MonsterFidelity of(List<Gap> gaps, boolean canAttack) {
        boolean missingAction = gaps.stream()
                .anyMatch(g -> g.section().equals(SECTION_ACTION) || g.section().equals(SECTION_MULTIATTACK));
        if (!canAttack || missingAction) {
            return new MonsterFidelity(Tier.MINIMAL, gaps);
        }
        return new MonsterFidelity(gaps.isEmpty() ? Tier.FULL : Tier.PARTIAL, gaps);
    }
}
