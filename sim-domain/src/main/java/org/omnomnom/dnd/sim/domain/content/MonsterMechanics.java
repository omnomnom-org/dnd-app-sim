package org.omnomnom.dnd.sim.domain.content;

import java.util.List;
import java.util.Map;
import org.omnomnom.dnd.sim.domain.core.DamageType;

/**
 * What the prose of one stat block says about how the monster fights. The seed tables hold each action as one row;
 * how often it attacks, with what, and what its legendary actions do are sentences. Those sentences are transcribed
 * ahead of time into this structure (never parsed while the service runs), and the monster compiler decides which
 * parts of it the engine can play. Actions, attacks and legendary options are referred to by their stat-block names.
 *
 * @param routines the alternatives a Multiattack offers ("makes three Rend attacks", or "... or it makes two Rock
 *     attacks"); empty for a monster without Multiattack
 * @param replacements the swaps a Multiattack allows ("It can replace one attack with a Tail attack")
 * @param legendaryUses legendary actions per round; 0 for a monster without legendary actions
 * @param legendaryOptions what a legendary action may be spent on
 * @param flatDamage attack name to damage a hit always deals that is a plain number with no dice, which the seed
 *     tables leave out ("Hit: 1 Piercing damage")
 * @param conditionalDamage attack name to the positions (in damage-index order) of the seed's damage rows that a hit
 *     deals only under a condition ("plus 2 (1d4) Slashing damage if the attack roll had Advantage")
 * @param limitedUse attack name to its usage limit ({@code "Recharge 5-6"}), for attacks that are not at will
 * @param riders attack name to what a hit does beyond damage (knock Prone, grapple, ...), as short labels
 * @param regeneration the Regeneration trait; null for a monster without one
 * @param rows every other row of the stat block: traits, bonus actions, reactions and actions that are not attacks
 */
public record MonsterMechanics(
        List<Routine> routines,
        List<Replacement> replacements,
        int legendaryUses,
        List<LegendaryOption> legendaryOptions,
        Map<String, FlatDamage> flatDamage,
        Map<String, List<Integer>> conditionalDamage,
        Map<String, String> limitedUse,
        Map<String, List<String>> riders,
        Regeneration regeneration,
        List<Row> rows) {

    /** A stat block with nothing transcribed: no Multiattack, no legendary actions, nothing noted. */
    public static final MonsterMechanics NONE =
            new MonsterMechanics(List.of(), List.of(), 0, List.of(), Map.of(), Map.of(), Map.of(), Map.of(), List.of());

    /** The {@link Row#kind()} of a row that has no bearing on a fight in this simulator. */
    public static final String NON_COMBAT = "non-combat";

    /** The {@link Row#kind()} of the Regeneration trait, which {@link #regeneration()} transcribes. */
    public static final String REGENERATION = "regeneration";

    /** A stat block without a trait the engine plays. */
    public MonsterMechanics(
            List<Routine> routines,
            List<Replacement> replacements,
            int legendaryUses,
            List<LegendaryOption> legendaryOptions,
            Map<String, FlatDamage> flatDamage,
            Map<String, List<Integer>> conditionalDamage,
            Map<String, String> limitedUse,
            Map<String, List<String>> riders,
            List<Row> rows) {
        this(routines, replacements, legendaryUses, legendaryOptions, flatDamage, conditionalDamage, limitedUse, riders, null, rows);
    }

    public MonsterMechanics {
        routines = List.copyOf(routines);
        replacements = List.copyOf(replacements);
        legendaryOptions = List.copyOf(legendaryOptions);
        flatDamage = Map.copyOf(flatDamage);
        conditionalDamage = Map.copyOf(conditionalDamage);
        limitedUse = Map.copyOf(limitedUse);
        riders = Map.copyOf(riders);
        rows = List.copyOf(rows);
    }

    /**
     * One alternative of a Multiattack, as the steps it lists in order.
     *
     * @param condition what must hold to use this alternative ("if it used Shape-Shift this turn"); null when free
     */
    public record Routine(List<Step> steps, String condition) {
        public Routine {
            steps = List.copyOf(steps);
        }
    }

    /**
     * One step of a routine: either {@code count} attacks, each made with any of the named {@code attacks}, or
     * {@code count} uses of one of the named {@code abilities} (an action that is not an attack roll, or a spell).
     */
    public record Step(int count, List<String> attacks, List<String> abilities) {
        public Step {
            attacks = List.copyOf(attacks);
            abilities = List.copyOf(abilities);
        }
    }

    /**
     * A swap a Multiattack allows.
     *
     * @param count how many attacks may be swapped; 0 for any number
     * @param target the attack that may be swapped ("the Bite attack"); null when any attack may be
     * @param attacks the attacks that may be made in their place
     * @param abilities the abilities or spells that may be used in their place
     */
    public record Replacement(int count, String target, List<String> attacks, List<String> abilities) {
        public Replacement {
            attacks = List.copyOf(attacks);
            abilities = List.copyOf(abilities);
        }
    }

    /**
     * One thing a legendary action may be spent on.
     *
     * @param attacks the attacks it makes one of; empty when the option is not an attack
     * @param halfSpeedMove the creature may first move up to half its Speed
     * @param moveFt a move of a stated distance before the attack (a teleport), in feet; 0 for none
     * @param provokes whether the move provokes opportunity attacks
     */
    public record LegendaryOption(String name, List<String> attacks, boolean halfSpeedMove, int moveFt, boolean provokes) {
        public LegendaryOption {
            attacks = List.copyOf(attacks);
        }
    }

    /**
     * Regeneration: Hit Points regained at the start of each of the creature's turns.
     *
     * @param stoppedBy the damage types that stop it for the creature's next turn (a troll's Acid and Fire); empty for
     *     a creature nothing stops
     */
    public record Regeneration(int amount, List<DamageType> stoppedBy) {
        public Regeneration {
            stoppedBy = List.copyOf(stoppedBy);
        }
    }

    /** Damage that is a plain number ("Hit: 1 Piercing damage"). */
    public record FlatDamage(int amount, DamageType type) {}

    /**
     * A row of the stat block that is not an attack, Multiattack or a legendary option.
     *
     * @param section {@code trait}, {@code action}, {@code bonus-action} or {@code reaction}
     * @param kind what sort of mechanic it is; {@link #NON_COMBAT} when it has no bearing on a fight here
     */
    public record Row(String section, String name, String kind) {}
}
