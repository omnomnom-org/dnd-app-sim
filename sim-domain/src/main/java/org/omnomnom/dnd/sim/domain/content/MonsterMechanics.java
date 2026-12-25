package org.omnomnom.dnd.sim.domain.content;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.AfterCharge;
import org.omnomnom.dnd.sim.domain.combat.AttackWhen;
import org.omnomnom.dnd.sim.domain.combat.ForcedMove;
import org.omnomnom.dnd.sim.domain.combat.HitWhen;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.TargetState;
import org.omnomnom.dnd.sim.domain.core.Coded;
import org.omnomnom.dnd.sim.domain.core.Condition;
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
 * @param conditionalDamage attack name to the seed's damage rows that a hit deals only under a condition ("plus 2 (1d4)
 *     Slashing damage if the attack roll had Advantage")
 * @param limitedUse attack name to its usage limit ({@code "Recharge 5-6"}), for attacks that are not at will
 * @param onHit attack name to what a hit does beyond damage (knock Prone, grapple, ...)
 * @param regeneration the Regeneration trait; null for a monster without one
 * @param rows every other row of the stat block: traits, bonus actions, reactions and actions that are not attacks
 * @param saveActions the rows, of any section, that force a saving throw without an attack roll, in the seed's sort
 *     order (which numbers the rows of each section from one, so the sections come interleaved)
 * @param spellcasting the action Spellcasting; null for a monster without one
 */
public record MonsterMechanics(
        List<Routine> routines,
        List<Replacement> replacements,
        int legendaryUses,
        List<LegendaryOption> legendaryOptions,
        Map<String, FlatDamage> flatDamage,
        Map<String, List<ConditionalDamage>> conditionalDamage,
        Map<String, String> limitedUse,
        Map<String, OnHit> onHit,
        Regeneration regeneration,
        List<Row> rows,
        List<SaveAction> saveActions,
        Spellcasting spellcasting) {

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
            Map<String, List<ConditionalDamage>> conditionalDamage,
            Map<String, String> limitedUse,
            Map<String, OnHit> onHit,
            List<Row> rows) {
        this(routines, replacements, legendaryUses, legendaryOptions, flatDamage, conditionalDamage, limitedUse, onHit, null, rows);
    }

    /** A stat block with no action that forces a saving throw. */
    public MonsterMechanics(
            List<Routine> routines,
            List<Replacement> replacements,
            int legendaryUses,
            List<LegendaryOption> legendaryOptions,
            Map<String, FlatDamage> flatDamage,
            Map<String, List<ConditionalDamage>> conditionalDamage,
            Map<String, String> limitedUse,
            Map<String, OnHit> onHit,
            Regeneration regeneration,
            List<Row> rows) {
        this(routines, replacements, legendaryUses, legendaryOptions, flatDamage, conditionalDamage, limitedUse, onHit,
                regeneration, rows, List.of(), null);
    }

    public MonsterMechanics {
        routines = List.copyOf(routines);
        replacements = List.copyOf(replacements);
        legendaryOptions = List.copyOf(legendaryOptions);
        flatDamage = Map.copyOf(flatDamage);
        conditionalDamage = Map.copyOf(conditionalDamage);
        limitedUse = Map.copyOf(limitedUse);
        onHit = Map.copyOf(onHit);
        rows = List.copyOf(rows);
        saveActions = List.copyOf(saveActions);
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
     * {@code count} uses of one of the named {@code abilities} (an action that is not an attack roll) or {@code spells}, which it casts.
     */
    public record Step(int count, List<String> attacks, List<String> abilities, List<Spell> spells) {
        public Step {
            attacks = List.copyOf(attacks);
            abilities = List.copyOf(abilities);
            spells = List.copyOf(spells);
        }

        /** A step that casts nothing. */
        public Step(int count, List<String> attacks, List<String> abilities) {
            this(count, attacks, abilities, List.of());
        }
    }

    /**
     * A swap a Multiattack allows.
     *
     * @param count how many attacks may be swapped, each for one of what is named; 0 for any number. More than one are swapped
     *     together for a single one of it ("It can replace two attacks with a use of Sleep Breath")
     * @param target the attack that may be swapped ("the Bite attack"); null when any attack may be
     * @param attacks the attacks that may be made in their place
     * @param abilities the abilities that may be used in their place
     * @param spells the spells that may be cast in their place
     */
    public record Replacement(int count, String target, List<String> attacks, List<String> abilities, List<Spell> spells) {
        public Replacement {
            attacks = List.copyOf(attacks);
            abilities = List.copyOf(abilities);
            spells = List.copyOf(spells);
        }

        /** A swap for something that is no spell. */
        public Replacement(int count, String target, List<String> attacks, List<String> abilities) {
            this(count, target, attacks, abilities, List.of());
        }
    }

    /**
     * A spell that a row names ("Guiding Bolt (level 2 version)").
     *
     * @param level the level it is cast at: the one the row names, else the spell's own; 0 for a cantrip
     */
    public record Spell(String name, int level) {}

    /**
     * The action Spellcasting: what the monster casts with it and how well.
     *
     * @param dc the spell save DC; null for a monster whose text has none, as no spell of its list asks for a save
     * @param attackBonus the bonus to hit with a spell attack; null for a monster that makes none
     * @param spells the spells of its list that have a bearing on a fight, those it can cast most often first
     * @param setAside the names of the others
     */
    public record Spellcasting(Integer dc, Integer attackBonus, List<ListedSpell> spells, List<String> setAside) {
        public Spellcasting {
            spells = List.copyOf(spells);
            setAside = List.copyOf(setAside);
        }
    }

    /**
     * A spell of a monster's list.
     *
     * @param usesPerDay how often a day it can cast it; null for a spell at will
     */
    public record ListedSpell(Spell spell, Integer usesPerDay) {}

    /**
     * The spell that a legendary option casts.
     *
     * @param onItself the monster casts it on itself
     * @param dc the save DC that the option prints of its own; null where it casts as the action Spellcasting does
     * @param thenFlies it can also fly up to half its Fly Speed
     */
    public record SpellOption(Spell spell, boolean onItself, Integer dc, boolean thenFlies) {}

    /**
     * One thing a legendary action may be spent on.
     *
     * @param attacks the attacks it makes one of; empty when the option is not an attack
     * @param halfSpeedMove the creature may first move up to half its Speed
     * @param moveFt a move of a stated distance before the attack (a teleport), in feet; 0 for none
     * @param provokes whether the move provokes opportunity attacks
     * @param use the action of the stat block that the option uses ("The kraken uses Lightning Strike"); null when it names none
     * @param oncePerRound an option that uses an action or casts a spell cannot be taken again until the start of the creature's next turn
     * @param cast the spell it casts; null when it casts none
     */
    public record LegendaryOption(
            String name, List<String> attacks, boolean halfSpeedMove, int moveFt, boolean provokes, String use, boolean oncePerRound,
            SpellOption cast) {
        public LegendaryOption {
            attacks = List.copyOf(attacks);
        }

        /** An option that casts nothing. */
        public LegendaryOption(
                String name, List<String> attacks, boolean halfSpeedMove, int moveFt, boolean provokes, String use, boolean oncePerRound) {
            this(name, attacks, halfSpeedMove, moveFt, provokes, use, oncePerRound, null);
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

    /**
     * What an attack does on a hit beyond the damage it always deals.
     *
     * @param effects what was read of it, in the order of the text; the engine plays it, whatever else is there
     * @param unread what was not read, as short labels ("forced-movement"); the engine does not play it
     * @param advantageWhen when the attack rolls with Advantage by its own text; null for one that never does
     */
    public record OnHit(List<Effect> effects, List<String> unread, AttackWhen advantageWhen) {
        public OnHit {
            effects = List.copyOf(effects);
            unread = List.copyOf(unread);
        }

        /** What an attack that never has Advantage of its own does on a hit. */
        public OnHit(List<Effect> effects, List<String> unread) {
            this(effects, unread, null);
        }
    }

    /**
     * Damage that a hit deals only under a condition.
     *
     * @param row the position of the seed's damage row, in damage-index order
     * @param when the condition; null for one the engine does not play, whose damage is never dealt
     * @param instead the row takes the place of the attack's first damage ("or 13 damage if"); false when it is added
     */
    public record ConditionalDamage(int row, HitWhen when, boolean instead) {}

    /**
     * One effect of a hit or of a failed save, as the text of the stat block has it.
     *
     * @param conditions the conditions it gives
     * @param until when it ends if nothing else ends it before
     * @param save the saving throw a hit asks for first; null when the hit alone does it, and for a failed save
     * @param repeats its bearer repeats the save at the end of each of its turns, and a success ends it
     * @param grip the hold it is; null for one that holds nobody
     * @param limits what else it does to its bearer; without the grip
     * @param onAttacker it comes to the attacker itself ("the pirate has Advantage on the next attack roll it makes")
     * @param then its second stage: its bearer repeats the save once, at the end of its next turn, and what a failure then
     *     brings in the place of this ("Second Failure"); null for an effect that has none
     * @param after the charge that a hit has to follow on; null for an effect that every hit has, and for a failed save
     * @param move how the creature is pushed or pulled first; null for an effect that leaves it where it is
     */
    public record Effect(
            Set<Condition> conditions, Rider.Until until, Rider.Save save, boolean repeats, Grip grip, Limits limits,
            boolean onAttacker, Effect then, AfterCharge after, ForcedMove move) {

        /** What does all it does at once. */
        public Effect(
                Set<Condition> conditions, Rider.Until until, Rider.Save save, boolean repeats, Grip grip, Limits limits,
                boolean onAttacker) {
            this(conditions, until, save, repeats, grip, limits, onAttacker, null, null, null);
        }

        /** The same, as the first of two stages. */
        public Effect followedBy(Effect second) {
            return new Effect(conditions, until, save, repeats, grip, limits, onAttacker, second, after, move);
        }

        /** The same, on a hit that follows on this charge. */
        public Effect after(AfterCharge charge) {
            return new Effect(conditions, until, save, repeats, grip, limits, onAttacker, then, charge, move);
        }

        /** The same, once the creature has been pushed or pulled. */
        public Effect moving(ForcedMove first) {
            return new Effect(conditions, until, save, repeats, grip, limits, onAttacker, then, after, first);
        }
    }

    /**
     * How an effect holds a creature ("escape DC 14, from one of two pincers").
     *
     * @param limbs how many creatures the attack or action can hold at a time; 1 when the text names no number
     * @param sparedFrom an attack that cannot be aimed at the creature held; null for none
     */
    public record Grip(int escapeDc, int limbs, boolean escapeAtDisadvantage, String sparedFrom) {}

    /** Damage that is a plain number ("Hit: 1 Piercing damage"). */
    public record FlatDamage(int amount, DamageType type) {}

    /**
     * A row of the stat block that is not an attack, Multiattack or a legendary option.
     *
     * @param section {@code trait}, {@code action}, {@code bonus-action} or {@code reaction}
     * @param kind what sort of mechanic it is; {@link #NON_COMBAT} when it has no bearing on a fight here
     * @param trait what the transcription recognized the row as; null for a row it did not
     */
    public record Row(String section, String name, String kind, Trait trait) {

        /** A row that is none of the traits the transcription knows. */
        public Row(String section, String name, String kind) {
            this(section, name, kind, null);
        }
    }

    /** A trait, a reaction or a {@link Move} the transcription recognized by its name and its whole text. */
    public sealed interface Trait {

        /** Those of which the name says it all; the code is the {@link Row#kind()} in the mechanics file. */
        enum Plain implements Trait, Coded {
            PACK_TACTICS("pack-tactics"),
            /** "While Bloodied, the boar has Advantage on attack rolls." */
            BLOODIED_FURY("bloodied-fury"),
            /** "The boar has Advantage on melee attack rolls while it is Bloodied." */
            BLOODIED_MELEE_FURY("bloodied-melee-fury"),
            /** "While Bloodied, the berserker has Advantage on attack rolls and saving throws." */
            BLOODIED_FRENZY("bloodied-frenzy"),
            BLOOD_FRENZY("blood-frenzy"),
            MAGIC_RESISTANCE("magic-resistance"),
            GREATER_MAGIC_RESISTANCE("greater-magic-resistance"),
            BLURRED_FORM("blurred-form"),
            AGILE("agile"),
            UNDEAD_FORTITUDE("undead-fortitude");

            private final String code;

            Plain(String code) {
                this.code = code;
            }

            @Override
            public String code() {
                return code;
            }
        }

        /** @param uses how many failed saves a day it can turn into successes */
        record LegendaryResistance(int uses) implements Trait {}

        /** Damage of that type does the creature no harm and gives it as many Hit Points back. */
        record Absorption(DamageType type) implements Trait {}

        /**
         * Parry, or Riposte.
         *
         * @param counter the attack it makes at whom it made miss; null for none
         */
        record Parry(int acBonus, String counter) implements Trait {}

        /**
         * "At the end of each of the balor's turns, each creature in a 5-foot Emanation originating from the balor takes 13 (3d8)
         * Fire damage." The damage is the seed's.
         *
         * @param when when it is there, while the monster is up
         * @param unread what else the text says, as short labels; the engine does not play it, and the row stays a gap
         */
        record DamageAura(int radiusFt, Aura when, List<String> unread) implements Trait {
            public DamageAura {
                unread = List.copyOf(unread);
            }
        }
    }

    /** An action or Bonus Action that moves the creature, recognized the same way. How often it can be used is the seed's to say. */
    public sealed interface Move extends Trait {

        /**
         * "The troll moves up to half its Speed straight toward an enemy it can see."
         *
         * @param halfSpeed half its Speed; else all of it
         */
        record Charge(boolean halfSpeed) implements Move {}

        /**
         * "Immediately after dealing damage to a creature that is already Bloodied, the gnoll moves up to half its Speed, and
         * it makes one Rend attack."
         */
        record Rampage(String attack) implements Move {}

        /** "The dog teleports up to 40 feet to an unoccupied space it can see." */
        record Teleport(int rangeFt) implements Move {}
    }

    /**
     * What the prose of an action that forces a saving throw (and is not an attack roll) says beyond the seed's columns.
     *
     * @param section the stat-block section, in the gap vocabulary: "action", "bonus-action", "legendary-action",
     *     "trait" or "reaction"
     * @param name the row's name in the stat block
     * @param shape where it lands; null when it is none of the five shapes
     * @param sizeFt cone length, line length, emanation radius or sphere radius; 0 for SINGLE and when shape is null
     * @param widthFt line width; 0 otherwise
     * @param rangeFt how far away the point (SPHERE) or the creature (SINGLE) may be; 0 otherwise
     * @param halfOnSuccess a successful save halves the damage (false: a success takes none)
     * @param conditionalDamage positions (damage-index order) of the seed's damage rows that an ordinary failed save
     *     does not deal (a second failure, damage at the start of later turns, damage only against some targets)
     * @param oncePerRound the text says the creature "can't take this action again until the start of its next turn"
     * @param immuneOnSuccess the text says a target that succeeds is immune to this action afterwards (for 24 hours)
     * @param onFail what a failed save does beyond damage, as far as it was read, in the order of the text
     * @param unread what else the action does beyond dealing its damage, on a failure or a success, as short labels; the
     *     two facts above are components of their own and are never among them
     * @param unsupported why the engine cannot play this action from the transcription, or null when it can
     * @param onDeath it is no action at all: it happens at the moment the creature dies ("The mephit explodes when it dies")
     * @param targetNeeds the state the text asks of a target ("one creature Grappled by the chuul"); null for none
     * @param aura it is no action at all: a creature that starts its turn in the area saves ("any creature that starts its turn in a
     *     5-foot Emanation originating from the ghast"), at the times this says; null for anything else
     */
    public record SaveAction(String section, String name, Shape shape, int sizeFt, int widthFt, int rangeFt,
            boolean halfOnSuccess, List<Integer> conditionalDamage, boolean oncePerRound, boolean immuneOnSuccess,
            List<Effect> onFail, List<String> unread, String unsupported, boolean onDeath, TargetState targetNeeds, Aura aura) {

        public SaveAction {
            conditionalDamage = List.copyOf(conditionalDamage);
            onFail = List.copyOf(onFail);
            unread = List.copyOf(unread);
        }
    }

    /** When the aura around a monster is there, while the monster is up. */
    public enum Aura implements Coded {
        ALWAYS("always"),
        /** "The pit fiend emanates an aura ... while it doesn't have the Incapacitated condition." */
        UNLESS_INCAPACITATED("unless-incapacitated");

        private final String code;

        Aura(String code) {
            this.code = code;
        }

        @Override
        public String code() {
            return code;
        }
    }

    /** Where a save action lands. A cylinder is transcribed as a sphere of its radius. */
    public enum Shape { CONE, LINE, EMANATION, SPHERE, SINGLE }
}
