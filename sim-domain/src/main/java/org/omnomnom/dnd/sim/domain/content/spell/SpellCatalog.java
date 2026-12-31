package org.omnomnom.dnd.sim.domain.content.spell;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell.CastingTime;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Tiers;
import org.omnomnom.dnd.sim.domain.core.Size;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;

/**
 * Authored spells, verified against the SRD 5.2.1 text. The numbers are hand-entered (never
 * parsed), per the effect-format spec: cantrips scale by caster level, leveled spells by the slot used. Covers the
 * damage, healing, control and buff families the caster roles exercise. Spells are immutable and shared by all fights.
 */
public final class SpellCatalog {

    // ---- Cantrips ------------------------------------------------------------------------------

    public static final Spell FIRE_BOLT = new Spell("fire-bolt", "Fire Bolt", 0, CastingTime.ACTION, 120, false,
            SpellKind.AttackDamage.of(Spell.cantripDice(1, 10), DamageType.FIRE));

    public static final Spell RAY_OF_FROST = new Spell("ray-of-frost", "Ray of Frost", 0, CastingTime.ACTION, 60, false,
            SpellKind.AttackDamage.of(Spell.cantripDice(1, 8), DamageType.COLD));

    /**
     * Eldritch Blast with the Agonizing Blast invocation: a ranged spell attack firing 1d10 force per beam, with the
     * warlock's spellcasting modifier added to each beam. The beam count rises with character level (1 / 2 / 3 / 4 at
     * levels 1 / 5 / 11 / 17), not slot level, so it is modeled with {@code beams} rather than the upcast-ray path.
     */
    public static final Spell ELDRITCH_BLAST = new Spell("eldritch-blast", "Eldritch Blast", 0, CastingTime.ACTION, 120, false,
            SpellKind.AttackDamage.of((slot, level) -> Dice.of(1, 10), DamageType.FORCE)
                    .withBeams(SpellCatalog::eldritchBeams)
                    .withAddSpellMod(true));

    /** Eldritch Blast as a warlock casts it that has no invocation for it: the dice alone. */
    public static final Spell ELDRITCH_BLAST_WITHOUT_INVOCATION = new Spell("eldritch-blast", "Eldritch Blast", 0, CastingTime.ACTION,
            120, false, SpellKind.AttackDamage.of((slot, level) -> Dice.of(1, 10), DamageType.FORCE)
                    .withBeams(SpellCatalog::eldritchBeams));

    public static final Spell SACRED_FLAME = new Spell("sacred-flame", "Sacred Flame", 0, CastingTime.ACTION, 60, false,
            SpellKind.SaveDamage.of(Ability.DEX, Spell.cantripDice(1, 8), DamageType.RADIANT, SpellKind.OnSuccess.NONE));

    /** Produce Flame (Druid cantrip): a ranged spell attack for 1d8 fire, scaling by level. */
    public static final Spell PRODUCE_FLAME = new Spell("produce-flame", "Produce Flame", 0, CastingTime.ACTION, 60, false,
            SpellKind.AttackDamage.of(Spell.cantripDice(1, 8), DamageType.FIRE));

    /**
     * Starry Wisp (Bard and Druid cantrip). The seed: "Make a ranged spell attack against the target. On a hit, the
     * target takes 1d8 Radiant damage, and until the end of your next turn, it emits Dim Light in a 10-foot radius and
     * can't benefit from the Invisible condition. Cantrip Upgrade. The damage increases by 1d8 when you reach levels 5
     * (2d8), 11 (3d8), and 17 (4d8)." Range 60 feet. The light and the bar on invisibility have nothing to act on here:
     * the arena is lit and no creature is ever Invisible.
     */
    public static final Spell STARRY_WISP = new Spell("starry-wisp", "Starry Wisp", 0, CastingTime.ACTION, 60, false,
            SpellKind.AttackDamage.of(Spell.cantripDice(1, 8), DamageType.RADIANT));

    /**
     * Vicious Mockery (Bard cantrip). The seed: "The target must succeed on a Wisdom saving throw or take 1d6 Psychic damage
     * and have Disadvantage on the next attack roll it makes before the end of its next turn. Cantrip Upgrade. The damage
     * increases by 1d6 when you reach levels 5 (2d6), 11 (3d6), and 17 (4d6)." Range 60 feet.
     */
    public static final Spell VICIOUS_MOCKERY = new Spell("vicious-mockery", "Vicious Mockery", 0, CastingTime.ACTION, 60, false,
            SpellKind.SaveDamage.of(Ability.WIS, Spell.cantripDice(1, 6), DamageType.PSYCHIC, SpellKind.OnSuccess.NONE)
                    .hinderingTheNextAttack());

    // ---- Level 1 -------------------------------------------------------------------------------

    public static final Spell GUIDING_BOLT = new Spell("guiding-bolt", "Guiding Bolt", 1, CastingTime.ACTION, 120, false,
            SpellKind.AttackDamage.of(Spell.upcastDice(1, 4, 6), DamageType.RADIANT));

    /** Burning Hands. The seed: "Each creature in a 15-foot Cone makes a Dexterity saving throw". */
    public static final Spell BURNING_HANDS = new Spell("burning-hands", "Burning Hands", 1, CastingTime.ACTION, 15, false,
            SpellKind.SaveDamage.of(Ability.DEX, Spell.upcastDice(1, 3, 6), DamageType.FIRE, SpellKind.OnSuccess.HALF)
                    .over(new Area.Cone(15)));

    /**
     * Hunter's Mark (Ranger). The seed: "Until the spell ends, you deal an extra 1d6 Force damage to the target whenever you
     * hit it with an attack roll." and "If the target drops to 0 Hit Points before this spell ends, you can take a Bonus
     * Action to move the mark to a new creature you can see within range." Bonus Action, 90 feet, concentration. The
     * Advantage on checks to find the target has nothing to act on here.
     */
    public static final Spell HUNTERS_MARK = new Spell(ResourceIds.HUNTERS_MARK, "Hunter's Mark", 1, CastingTime.BONUS, 90, true,
            new SpellKind.Mark(Dice.of(1, 6), DamageType.FORCE, false));

    /**
     * Hex (Warlock). The seed: "Until the spell ends, you deal an extra 1d6 Necrotic damage to the target whenever you hit it
     * with an attack roll." and "If the target drops to 0 Hit Points before this spell ends, you can take a Bonus Action on a
     * later turn to curse a new creature." Bonus Action, 90 feet, concentration. The Disadvantage on ability checks with a
     * chosen ability is not played: the one check there is here is the escape from a grip.
     */
    public static final Spell HEX = new Spell("hex", "Hex", 1, CastingTime.BONUS, 90, true,
            new SpellKind.Mark(Dice.of(1, 6), DamageType.NECROTIC, true));

    // ---- Level 2 -------------------------------------------------------------------------------

    public static final Spell SCORCHING_RAY = new Spell("scorching-ray", "Scorching Ray", 2, CastingTime.ACTION, 120, false,
            SpellKind.AttackDamage.of((slot, level) -> Dice.of(2, 6), DamageType.FIRE).withRays(3).withRaysPerUpcast(1));

    /**
     * Moonbeam (Druid): a concentration beam dealing 2d10 radiant (+1d10 per slot above 2nd) on a failed Con save, half
     * on success. The 2024 spell is a persistent zone; modeled as a single Con-save area hit (no re-trigger on later
     * turns), a documented simplification.
     */
    public static final Spell MOONBEAM = new Spell("moonbeam", "Moonbeam", 2, CastingTime.ACTION, 120, true,
            SpellKind.SaveDamage.of(Ability.CON, Spell.upcastDice(2, 2, 10), DamageType.RADIANT, SpellKind.OnSuccess.HALF)
                    .over(new Area.Sphere(5, 120)));

    /**
     * Mind Spike (Warlock, Sorcerer and Wizard). The seed: "The target makes a Wisdom saving throw, taking 3d8 Psychic
     * damage on a failed save or half as much damage on a successful one. On a failed save, you also always know the
     * target's location until the spell ends ... the target can't become hidden from you, and if it has the Invisible
     * condition, it gains no benefit from that condition against you." and "The damage increases by 1d8 for each spell
     * slot level above 2." Range 120 feet, concentration. What a failed save does beyond damage has nothing to act on
     * here: every creature is in view, none hides and none is ever Invisible.
     */
    public static final Spell MIND_SPIKE = new Spell("mind-spike", "Mind Spike", 2, CastingTime.ACTION, 120, true,
            SpellKind.SaveDamage.of(Ability.WIS, Spell.upcastDice(2, 3, 8), DamageType.PSYCHIC, SpellKind.OnSuccess.HALF));

    // ---- Level 3 -------------------------------------------------------------------------------

    public static final Spell FIREBALL = new Spell("fireball", "Fireball", 3, CastingTime.ACTION, 150, false,
            SpellKind.SaveDamage.of(Ability.DEX, Spell.upcastDice(3, 8, 6), DamageType.FIRE, SpellKind.OnSuccess.HALF)
                    .over(new Area.Sphere(20, 150)));

    // ---- Damage of level 4 to 9 ----------------------------------------------------------------

    /**
     * Vitriolic Sphere. The seed: "Each creature in that area makes a Dexterity saving throw. On a failed save, a creature takes
     * 10d4 Acid damage and another 5d4 Acid damage at the end of its next turn. On a successful save, a creature takes half the
     * initial damage only." and "The initial damage increases by 2d4 for each spell slot level above 4."
     */
    public static final Spell VITRIOLIC_SPHERE = new Spell("vitriolic-sphere", "Vitriolic Sphere", 4, CastingTime.ACTION, 150, false,
            SpellKind.SaveDamage.of(Ability.DEX, Spell.upcastDice(4, 10, 4, 2), DamageType.ACID, SpellKind.OnSuccess.HALF)
                    .dealingLater(Dice.of(5, 4), DamageType.ACID)
                    .over(new Area.Sphere(20, 150)));

    /**
     * Blight. The seed: "taking 8d8 Necrotic damage on a failed save or half as much damage on a successful one. A Plant creature
     * automatically fails the save." and "The damage increases by 1d8 for each spell slot level above 4." A plant that is no
     * creature is not in the arena.
     */
    public static final Spell BLIGHT = new Spell("blight", "Blight", 4, CastingTime.ACTION, 30, false,
            SpellKind.SaveDamage.of(Ability.CON, Spell.upcastDice(4, 8, 8), DamageType.NECROTIC, SpellKind.OnSuccess.HALF)
                    .failedByEvery("plant"));

    /**
     * Ice Storm. The seed: "Each creature in the Cylinder makes a Dexterity saving throw. A creature takes 2d10 Bludgeoning damage
     * and 4d6 Cold damage on a failed save or half as much damage on a successful one." and "The Bludgeoning damage increases by
     * 1d10 for each spell slot level above 4." The Difficult Terrain the hail leaves is not played.
     */
    public static final Spell ICE_STORM = new Spell("ice-storm", "Ice Storm", 4, CastingTime.ACTION, 300, false,
            SpellKind.SaveDamage.of(Ability.DEX, Spell.upcastDice(4, 2, 10), DamageType.BLUDGEONING, SpellKind.OnSuccess.HALF)
                    .alsoDealing((slot, level) -> Dice.of(4, 6), DamageType.COLD)
                    .over(new Area.Sphere(20, 300)));

    /**
     * Cone of Cold. The seed: "Each creature in a 60-foot Cone originating from you makes a Constitution saving throw, taking 8d8
     * Cold damage on a failed save or half as much damage on a successful one." and "The damage increases by 1d8 for each spell
     * slot level above 5."
     */
    public static final Spell CONE_OF_COLD = new Spell("cone-of-cold", "Cone of Cold", 5, CastingTime.ACTION, 60, false,
            SpellKind.SaveDamage.of(Ability.CON, Spell.upcastDice(5, 8, 8), DamageType.COLD, SpellKind.OnSuccess.HALF)
                    .over(new Area.Cone(60)));

    /**
     * Flame Strike. The seed: "Each creature in a 10-foot-radius, 40-foothigh Cylinder centered on a point within range makes a
     * Dexterity saving throw, taking 5d6 Fire damage and 5d6 Radiant damage on a failed save or half as much damage on a successful
     * one." and "The Fire damage and the Radiant damage increase by 1d6 for each spell slot level above 5."
     */
    public static final Spell FLAME_STRIKE = new Spell("flame-strike", "Flame Strike", 5, CastingTime.ACTION, 60, false,
            SpellKind.SaveDamage.of(Ability.DEX, Spell.upcastDice(5, 5, 6), DamageType.FIRE, SpellKind.OnSuccess.HALF)
                    .alsoDealing(Spell.upcastDice(5, 5, 6), DamageType.RADIANT)
                    .over(new Area.Sphere(10, 60)));

    /**
     * Chain Lightning. The seed: "Three bolts then leap from that target to as many as three other targets of your choice, each of
     * which must be within 30 feet of the first target." and "Each target makes a Dexterity saving throw, taking 10d8 Lightning
     * damage on a failed save or half as much damage on a successful one." and "One additional bolt leaps from the first target to
     * another target for each spell slot level above 6."
     */
    public static final Spell CHAIN_LIGHTNING = new Spell("chain-lightning", "Chain Lightning", 6, CastingTime.ACTION, 150, false,
            SpellKind.SaveDamage.of(Ability.DEX, (slot, level) -> Dice.of(10, 8), DamageType.LIGHTNING, SpellKind.OnSuccess.HALF)
                    .leapingTo(6, 3, 30));

    /**
     * Disintegrate. The seed: "On a failed save, the target takes 10d6 + 40 Force damage." and "The damage increases by 3d6 for
     * each spell slot level above 6." A success takes nothing. That a creature it drops turns to dust is not played.
     */
    public static final Spell DISINTEGRATE = new Spell("disintegrate", "Disintegrate", 6, CastingTime.ACTION, 60, false,
            SpellKind.SaveDamage.of(Ability.DEX, (slot, level) -> Dice.of(10 + 3 * Math.max(0, slot - 6), 6, 40), DamageType.FORCE,
                    SpellKind.OnSuccess.NONE));

    /**
     * Circle of Death. The seed: "Each creature in that area makes a Constitution saving throw, taking 8d8 Necrotic damage on a
     * failed save or half as much damage on a successful one." in a 60-foot-radius Sphere, and "The damage increases by 2d8 for
     * each spell slot level above 6."
     */
    public static final Spell CIRCLE_OF_DEATH = new Spell("circle-of-death", "Circle of Death", 6, CastingTime.ACTION, 150, false,
            SpellKind.SaveDamage.of(Ability.CON, Spell.upcastDice(6, 8, 8, 2), DamageType.NECROTIC, SpellKind.OnSuccess.HALF)
                    .over(new Area.Sphere(60, 150)));

    /**
     * Harm. The seed: "On a failed save, it takes 14d6 Necrotic damage, and its Hit Point maximum is reduced by an amount equal to
     * the Necrotic damage it took. On a successful save, it takes half as much damage only." The Hit Point maximum is not lowered
     * here.
     */
    public static final Spell HARM = new Spell("harm", "Harm", 6, CastingTime.ACTION, 60, false,
            SpellKind.SaveDamage.of(Ability.CON, (slot, level) -> Dice.of(14, 6), DamageType.NECROTIC, SpellKind.OnSuccess.HALF));

    /**
     * Finger of Death. The seed: "taking 7d8 + 30 Necrotic damage on a failed save or half as much damage on a successful one." No
     * zombie rises here.
     */
    public static final Spell FINGER_OF_DEATH = new Spell("finger-of-death", "Finger of Death", 7, CastingTime.ACTION, 60, false,
            SpellKind.SaveDamage.of(Ability.CON, (slot, level) -> Dice.of(7, 8, 30), DamageType.NECROTIC, SpellKind.OnSuccess.HALF));

    /**
     * Fire Storm. The seed: "Each creature in the area makes a Dexterity saving throw, taking 7d10 Fire damage on a failed save or
     * half as much damage on a successful one." The area is "up to ten 10-foot Cubes" that the caster arranges, played as one
     * sphere with a radius of 15 feet.
     */
    public static final Spell FIRE_STORM = new Spell("fire-storm", "Fire Storm", 7, CastingTime.ACTION, 150, false,
            SpellKind.SaveDamage.of(Ability.DEX, (slot, level) -> Dice.of(7, 10), DamageType.FIRE, SpellKind.OnSuccess.HALF)
                    .over(new Area.Sphere(15, 150)));

    /**
     * Meteor Swarm. The seed: "Each creature in a 40-foot-radius Sphere centered on each of those points makes a Dexterity saving
     * throw. A creature takes 20d6 Fire damage and 20d6 Bludgeoning damage on a failed save or half as much damage on a successful
     * one. A creature in the area of more than one fiery Sphere is affected only once." Range 1 mile. Of the four Spheres one is
     * played.
     */
    public static final Spell METEOR_SWARM = new Spell("meteor-swarm", "Meteor Swarm", 9, CastingTime.ACTION, 5280, false,
            SpellKind.SaveDamage.of(Ability.DEX, (slot, level) -> Dice.of(20, 6), DamageType.FIRE, SpellKind.OnSuccess.HALF)
                    .alsoDealing((slot, level) -> Dice.of(20, 6), DamageType.BLUDGEONING)
                    .over(new Area.Sphere(40, 5280)));

    /**
     * Sunburst. The seed: "Each creature in the Sphere makes a Constitution saving throw. On a failed save, a creature takes 12d6
     * Radiant damage and has the Blinded condition for 1 minute. On a successful save, it takes half as much damage only. A creature
     * Blinded by this spell makes another Constitution saving throw at the end of each of its turns, ending the effect on itself on a
     * success." The sphere has a radius of 60 feet. The darkness it dispels has nothing to act on here: no spell makes any.
     */
    public static final Spell SUNBURST = new Spell("sunburst", "Sunburst", 8, CastingTime.ACTION, 150, false,
            SpellKind.SaveDamage.of(Ability.CON, (slot, level) -> Dice.of(12, 6), DamageType.RADIANT, SpellKind.OnSuccess.HALF)
                    .leaving(SpellKind.Lingering.shakenOff(Condition.BLINDED, 10))
                    .over(new Area.Sphere(60, 150)));

    /**
     * Befuddlement. The seed: "The target makes an Intelligence saving throw. On a failed save, the target takes 10d12 Psychic damage
     * and can't cast spells or take the Magic action. At the end of every 30 days, the target repeats the save ... On a successful
     * save, the target takes half as much damage only." The seed also has the effect ended by Greater Restoration, Heal or Wish. No
     * fight lasts 30 days: the bar is played for 60 rounds, and of the three only Heal is played here, which ends it sooner.
     */
    public static final Spell BEFUDDLEMENT = new Spell("befuddlement", "Befuddlement", 8, CastingTime.ACTION, 150, false,
            SpellKind.SaveDamage.of(Ability.INT, (slot, level) -> Dice.of(10, 12), DamageType.PSYCHIC, SpellKind.OnSuccess.HALF)
                    .leaving(SpellKind.Lingering.noSpells(60)));

    /**
     * Weird. The seed: "Each creature of your choice in a 30-foot-radius Sphere centered on a point within range makes a Wisdom saving
     * throw. On a failed save, a target takes 10d10 Psychic damage and has the Frightened condition for the duration. On a successful
     * save, a target takes half as much damage only. A Frightened target makes a Wisdom saving throw at the end of each of its turns.
     * On a failed save, it takes 5d10 Psychic damage. On a successful save, the spell ends on that target." Range 120 feet,
     * concentration.
     */
    public static final Spell WEIRD = new Spell("weird", "Weird", 9, CastingTime.ACTION, 120, true,
            SpellKind.SaveDamage.of(Ability.WIS, (slot, level) -> Dice.of(10, 10), DamageType.PSYCHIC, SpellKind.OnSuccess.HALF)
                    .choosingWhom()
                    .leaving(SpellKind.Lingering.shakenOff(Condition.FRIGHTENED, 10).hurtingOnAFailedRepeat(Dice.of(5, 10)))
                    .over(new Area.Sphere(30, 120)));

    // ---- Words of power ------------------------------------------------------------------------

    /**
     * Power Word Stun. The seed: "If the target has 150 Hit Points or fewer, it has the Stunned condition. Otherwise, its Speed is 0
     * until the start of your next turn. The Stunned target makes a Constitution saving throw at the end of each of its turns, ending
     * the condition on itself on a success."
     */
    public static final Spell POWER_WORD_STUN = new Spell("power-word-stun", "Power Word Stun", 8, CastingTime.ACTION, 60, false,
            new SpellKind.PowerWord(150, new SpellKind.Word.Stuns(Ability.CON), new SpellKind.Word.Halts()));

    /**
     * Power Word Kill. The seed: "If the target has 100 Hit Points or fewer, it dies. Otherwise, it takes 12d12 Psychic damage."
     */
    public static final Spell POWER_WORD_KILL = new Spell("power-word-kill", "Power Word Kill", 9, CastingTime.ACTION, 60, false,
            new SpellKind.PowerWord(100, new SpellKind.Word.Kills(), new SpellKind.Word.Wounds(Dice.of(12, 12), DamageType.PSYCHIC)));

    /** Those of the spells with an area, up to level 3, that are Evocations by the seed's school: the ones a hero's sheet names. */
    public static final Set<String> EVOCATIONS_WITH_AN_AREA = Set.of(BURNING_HANDS.id(), MOONBEAM.id(), FIREBALL.id());

    /**
     * The Evocations with an area of level 4 and up. An evoker sculpts them as the others, but no sheet names them: the sheets of
     * today's heroes, none of whom has one of these spells, stay as they are.
     */
    public static final Set<String> HIGHER_EVOCATIONS_WITH_AN_AREA = Set.of(VITRIOLIC_SPHERE.id(), ICE_STORM.id(), CONE_OF_COLD.id(),
            FLAME_STRIKE.id(), FIRE_STORM.id(), SUNBURST.id(), METEOR_SWARM.id());

    // ---- Healing -------------------------------------------------------------------------------

    /** How many creatures a mass word or wound heal reaches. */
    private static final int SEVERAL = 6;

    /** More than any creature has, and small enough to add to what it has left. */
    private static final int ALL_HIT_POINTS = 1_000_000;

    public static final Spell CURE_WOUNDS = new Spell("cure-wounds", "Cure Wounds", 1, CastingTime.ACTION, 5, false, // touch
            new SpellKind.Heal(Spell.upcastDice(1, 2, 8, 2), true));

    public static final Spell HEALING_WORD = new Spell("healing-word", "Healing Word", 1, CastingTime.BONUS, 60, false,
            new SpellKind.Heal((slot, level) -> Dice.of(2, 4), true));

    /** Mass Healing Word. The seed: "Up to six creatures of your choice that you can see within range regain Hit Points". */
    public static final Spell MASS_HEALING_WORD = new Spell("mass-healing-word", "Mass Healing Word", 3, CastingTime.BONUS, 60, false,
            new SpellKind.Heal(Spell.upcastDice(3, 2, 4), true).toSeveral(SEVERAL, 0));

    /** Mass Cure Wounds: up to six creatures in "a 30-foot-radius Sphere centered on" a point within range. */
    public static final Spell MASS_CURE_WOUNDS = new Spell("mass-cure-wounds", "Mass Cure Wounds", 5, CastingTime.ACTION, 60, false,
            new SpellKind.Heal(Spell.upcastDice(5, 5, 8), true).toSeveral(SEVERAL, 30));

    public static final Spell HEAL = new Spell("heal", "Heal", 6, CastingTime.ACTION, 60, false,
            new SpellKind.Heal((slot, level) -> flat(70 + 10 * Math.max(0, slot - 6)), false)
                    .ending(Condition.BLINDED, Condition.DEAFENED, Condition.POISONED)
                    .liftingSpellBar());

    /**
     * Mass Heal. The seed: "You restore up to 700 Hit Points, divided as you choose among any number of creatures that you can see
     * within range."
     */
    public static final Spell MASS_HEAL = new Spell("mass-heal", "Mass Heal", 9, CastingTime.ACTION, 60, false,
            new SpellKind.Heal((slot, level) -> flat(700), false)
                    .dividedAmongAll()
                    .ending(Condition.BLINDED, Condition.DEAFENED, Condition.POISONED));

    /**
     * Power Word Heal: "The target regains all its Hit Points". The seed also lets a Prone target "use its Reaction to stand up",
     * which is not played.
     */
    public static final Spell POWER_WORD_HEAL = new Spell("power-word-heal", "Power Word Heal", 9, CastingTime.ACTION, 60, false,
            new SpellKind.Heal((slot, level) -> flat(ALL_HIT_POINTS), false)
                    .ending(Condition.CHARMED, Condition.FRIGHTENED, Condition.PARALYZED, Condition.POISONED, Condition.STUNNED));

    private static Dice flat(int hitPoints) {
        return Dice.of(0, 1, hitPoints);
    }

    // ---- Control (save-or-condition) -----------------------------------------------------------

    public static final Spell HOLD_PERSON = new Spell("hold-person", "Hold Person", 2, CastingTime.ACTION, 60, true,
            new SpellKind.Control(Ability.WIS, Condition.PARALYZED, 10, true, null, "humanoid"));

    /**
     * Hypnotic Pattern by its text (the seed): "Each creature in the area who can see the pattern must succeed on a
     * Wisdom saving throw or have the Charmed condition for the duration. While Charmed, the creature has the
     * Incapacitated condition and a Speed of 0. The spell ends for an affected creature if it takes any damage or if
     * someone else uses an action to shake the creature out of its stupor." So there is no repeat save, damage ends
     * it and the Speed is 0. The effect rides on the Charmed condition, so a creature immune to Charmed is unaffected.
     * Nobody shakes anybody awake here, and the 30-foot cube is modelled as a 15-foot radius.
     */
    public static final Spell HYPNOTIC_PATTERN = new Spell("hypnotic-pattern", "Hypnotic Pattern", 3, CastingTime.ACTION, 120, true,
            new SpellKind.Control(Ability.WIS, Condition.INCAPACITATED, 10, false, new Area.Sphere(15, 120), null, Condition.CHARMED)
                    .endingOnDamage()
                    .withSpeedZero());

    /**
     * Hold Monster. The seed: "The target must succeed on a Wisdom saving throw or have the Paralyzed condition for the duration. At
     * the end of each of its turns, the target repeats the save" and "You can target one additional creature for each spell slot level
     * above 5." Range 90 feet, concentration.
     */
    public static final Spell HOLD_MONSTER = new Spell("hold-monster", "Hold Monster", 5, CastingTime.ACTION, 90, true,
            new SpellKind.Control(Ability.WIS, Condition.PARALYZED, 10, true, null, null).oneMoreAbove(5));

    // ---- Buffs ---------------------------------------------------------------------------------

    public static final Spell BLESS = new Spell("bless", "Bless", 1, CastingTime.ACTION, 30, true,
            new SpellKind.Buff("bless", 3, 10, Dice.of(1, 4), Dice.of(1, 4), 0, false));

    /**
     * Haste: +2 AC and an extra attack action, and at its end the lethargy of the seed: "When the spell ends, the target is
     * Incapacitated and has a Speed of 0 until the end of its next turn". Doubled speed and Dex-save advantage are omitted
     * (little effect here).
     */
    public static final Spell HASTE = new Spell("haste", "Haste", 3, CastingTime.ACTION, 30, true,
            new SpellKind.Buff("haste", 1, 10, null, null, 2, true).endingInLethargy());

    // ---- Lookup and groupings ------------------------------------------------------------------

    /** Damage cantrips available to author-driven caster builds. */
    public static final List<Spell> DAMAGE_CANTRIPS = List.of(FIRE_BOLT, RAY_OF_FROST, SACRED_FLAME);
    public static final List<Spell> DAMAGE_SPELLS = List.of(GUIDING_BOLT, BURNING_HANDS, SCORCHING_RAY, FIREBALL);
    public static final List<Spell> HEALING_SPELLS = List.of(CURE_WOUNDS, HEALING_WORD);
    public static final List<Spell> CONTROL_SPELLS = List.of(HOLD_PERSON, HYPNOTIC_PATTERN);
    public static final List<Spell> BUFF_SPELLS = List.of(BLESS, HASTE);

    /**
     * Shield. The seed: "An imperceptible barrier of magical force protects you. Until the start of your next turn, you have a +5
     * bonus to AC, including against the triggering attack", cast as a "Reaction, which you take when you are hit by an attack
     * roll or targeted by the Magic Missile spell". Nobody here casts Magic Missile.
     */
    public static final Spell SHIELD = new Spell("shield", "Shield", 1, CastingTime.REACTION, 0, false, new SpellKind.Ward(5));

    // ---- The ranger's holds --------------------------------------------------------------------

    /**
     * Ensnaring Strike by its text (the seed): a Bonus Action "immediately after hitting a creature with a weapon", a Strength save
     * that "a Large or larger creature has Advantage on", on a failure Restrained and 1d6 Piercing damage at the start of each of
     * its turns, one d6 more for each slot level above 1. Nobody else's action helps the one held out of it.
     */
    public static final Spell ENSNARING_STRIKE = new Spell("ensnaring-strike", "Ensnaring Strike", 1, CastingTime.BONUS, 0, true,
            new SpellKind.Strike(Ability.STR, Condition.RESTRAINED, 10, Size.LARGE, Spell.upcastDice(1, 1, 6), DamageType.PIERCING));

    private static final Map<String, Spell> BY_ID = new LinkedHashMap<>();

    /**
     * Entangle: the seed's 20-foot square is played as a circle of 10 feet, on this grid a square of 25 feet. It holds whoever stands there when it is cast, and
     * the ground is Difficult Terrain for as long as the spell lasts.
     */
    public static final Spell ENTANGLE = new Spell("entangle", "Entangle", 1, CastingTime.ACTION, 90, true,
            new SpellKind.Control(Ability.STR, Condition.RESTRAINED, 10, false, new Area.Sphere(10, 90), null).holding().roughening());

    /**
     * Spike Growth by its text (the seed): a 20-foot-radius Sphere within 150 feet becomes Difficult Terrain, and a creature that
     * "moves into or within the area" takes "2d4 Piercing damage for every 5 feet it travels", for up to 10 minutes. A higher slot adds
     * nothing. That the thorns are camouflaged is not played: every creature knows where they are.
     */
    public static final Spell SPIKE_GROWTH = new Spell("spike-growth", "Spike Growth", 2, CastingTime.ACTION, 150, true,
            new SpellKind.HurtfulGround(new Area.Sphere(20, 150), Dice.of(2, 4), DamageType.PIERCING, 100));

    static {
        for (Spell s : List.of(FIRE_BOLT, RAY_OF_FROST, ELDRITCH_BLAST, SACRED_FLAME, PRODUCE_FLAME, STARRY_WISP, VICIOUS_MOCKERY, GUIDING_BOLT,
                BURNING_HANDS, HUNTERS_MARK, HEX, SCORCHING_RAY, MOONBEAM, MIND_SPIKE, FIREBALL, VITRIOLIC_SPHERE, BLIGHT, ICE_STORM,
                CONE_OF_COLD, FLAME_STRIKE, CHAIN_LIGHTNING, DISINTEGRATE, CIRCLE_OF_DEATH, HARM, FINGER_OF_DEATH, FIRE_STORM,
                SUNBURST, BEFUDDLEMENT, METEOR_SWARM, WEIRD, POWER_WORD_STUN, POWER_WORD_KILL, CURE_WOUNDS, HEALING_WORD, MASS_HEALING_WORD,
                MASS_CURE_WOUNDS, HEAL, MASS_HEAL, POWER_WORD_HEAL, HOLD_PERSON,
                HYPNOTIC_PATTERN, HOLD_MONSTER, BLESS, HASTE, SHIELD)) {
            BY_ID.put(s.id(), s);
        }
        BY_ID.put(ENSNARING_STRIKE.id(), ENSNARING_STRIKE);
        BY_ID.put(ENTANGLE.id(), ENTANGLE);
        BY_ID.put(SPIKE_GROWTH.id(), SPIKE_GROWTH);
    }

    /**
     * The rows of the spells that a higher slot gives more dice or more creatures, and whose row above counts neither: Healing
     * Word ("+2d4 per slot level above 1"), Bless ("one more creature for each slot level above 1") and Hold Person ("one more
     * Humanoid for each slot level above 2").
     */
    private static final Map<String, Spell> BY_SLOT = bySlot();

    private static Map<String, Spell> bySlot() {
        return Stream.of(
                        withKind(HEALING_WORD, new SpellKind.Heal(Spell.upcastDice(1, 2, 4, 2), true)),
                        withKind(BLESS, ((SpellKind.Buff) BLESS.kind()).coveringOneMoreAbove(1)),
                        withKind(HOLD_PERSON, ((SpellKind.Control) HOLD_PERSON.kind()).oneMoreAbove(2)))
                .collect(Collectors.toUnmodifiableMap(Spell::id, Function.identity()));
    }

    private static Spell withKind(Spell spell, SpellKind kind) {
        return new Spell(spell.id(), spell.name(), spell.level(), spell.action(), spell.rangeFt(), spell.concentration(), kind);
    }

    /** What of a spell asks for a hand: nothing, its Somatic component, or a Material one that has to be got at. */
    public enum Hands {
        NONE,
        SOMATIC,
        MATERIAL
    }

    /** The spells with a Material component, whatever else they have. */
    private static final Set<String> MATERIAL = ids(BEFUDDLEMENT, BLESS, CHAIN_LIGHTNING, CIRCLE_OF_DEATH, CONE_OF_COLD, DISINTEGRATE,
            FIREBALL, FLAME_STRIKE, HASTE, HEX, HOLD_MONSTER, HOLD_PERSON, HYPNOTIC_PATTERN, ICE_STORM, MOONBEAM, SPIKE_GROWTH, SUNBURST,
            VITRIOLIC_SPHERE);

    /** The cantrip of an abyssal tiefling, which is in no list of this catalog but asks for a hand like any other. */
    public static final String POISON_SPRAY_ID = "poison-spray";

    /** The spells with a Somatic component and no Material one. */
    private static final Set<String> SOMATIC = withPoisonSpray(ids(BLIGHT, BURNING_HANDS, CURE_WOUNDS, ELDRITCH_BLAST, ENTANGLE, FINGER_OF_DEATH,
            FIRE_BOLT, FIRE_STORM, GUIDING_BOLT, HARM, HEAL, MASS_CURE_WOUNDS, MASS_HEAL, METEOR_SWARM, MIND_SPIKE, PRODUCE_FLAME,
            RAY_OF_FROST, SACRED_FLAME, SCORCHING_RAY, SHIELD, STARRY_WISP, WEIRD));

    private static Set<String> withPoisonSpray(Set<String> somatic) {
        return Stream.concat(somatic.stream(), Stream.of(POISON_SPRAY_ID)).collect(Collectors.toUnmodifiableSet());
    }

    private static Set<String> ids(Spell... spells) {
        return Stream.of(spells).map(Spell::id).collect(Collectors.toUnmodifiableSet());
    }

    private SpellCatalog() {}

    /** What of the spell with this id asks for a hand, by the seed's columns; nothing for a spell that is not listed here. */
    public static Hands hands(String spellId) {
        if (MATERIAL.contains(spellId)) {
            return Hands.MATERIAL;
        }
        return SOMATIC.contains(spellId) ? Hands.SOMATIC : Hands.NONE;
    }

    /** The spell as a hero casts it that gets more from a higher slot; the very same where its row does already. */
    public static Spell fromHigherSlots(Spell spell) {
        return BY_SLOT.getOrDefault(spell.id(), spell);
    }

    /** Eldritch Blast beams by character level: 1, then 2 / 3 / 4 from levels 5 / 11 / 17. */
    private static int eldritchBeams(int level) {
        return Tiers.pick(level, 1, Tiers.from(5, 2), Tiers.from(11, 3), Tiers.from(17, 4));
    }

    /** Every catalog spell, keyed by id, in declaration order. */
    public static Map<String, Spell> all() {
        return java.util.Collections.unmodifiableMap(BY_ID);
    }

    public static Spell byId(String id) {
        Spell s = BY_ID.get(id);
        if (s == null) {
            throw new IllegalArgumentException("unknown spell: " + id);
        }
        return s;
    }
}
