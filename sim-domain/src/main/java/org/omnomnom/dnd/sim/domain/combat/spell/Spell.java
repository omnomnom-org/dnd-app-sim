package org.omnomnom.dnd.sim.domain.combat.spell;

import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;

/**
 * A spell the engine can run. Spells are immutable declarative data shared across runs; the encounter executes
 * them.
 *
 * @param level 0 for a cantrip
 * @param rangeFt how far off its target may be; for one with an area, how far that can be aimed
 */
public record Spell(
        String id, String name, int level, CastingTime action, int rangeFt, boolean concentration, SpellKind kind) {

    public enum CastingTime {
        ACTION,
        BONUS,
        /** Cast on whoever's turn when what it answers happens; no policy casts it ({@link SpellKind.Ward}). */
        REACTION
    }

    public Spell {
        if (kind.area() != null && kind.area().aimedReachFt() != rangeFt) {
            throw new IllegalArgumentException(name + " has a range of " + rangeFt + " and an area that is aimed at " + kind.area().aimedReachFt());
        }
    }

    /** What it covers; null for a spell that is cast at a creature. */
    public Area area() {
        return kind.area();
    }

    /** Healing and buffs target allies; everything else targets enemies. */
    public boolean targetsAllies() {
        return kind instanceof SpellKind.Heal || kind instanceof SpellKind.Buff;
    }

    /**
     * Whether the spell is there to take enemies out of the fight and not only to damage them, as a {@link SpellKind.Control}
     * spell is. It is asked by what a kind is not, so that a new kind of this sort counts without being named here. A spell
     * with a save counts if what it leaves holds the creature back ({@link SpellKind.Lingering#holdsBack}), and a word of
     * power if one of its two words does ({@link SpellKind.Word#holdsBack}).
     */
    public boolean stopsEnemies() {
        if (kind instanceof SpellKind.SaveDamage damage) {
            return damage.onFail() != null && damage.onFail().holdsBack();
        }
        if (kind instanceof SpellKind.PowerWord word) {
            return word.holdsBack();
        }
        return !(targetsAllies() || kind instanceof SpellKind.AttackDamage || kind instanceof SpellKind.HurtfulGround
                || kind instanceof SpellKind.Mark || kind instanceof SpellKind.Ward || kind instanceof SpellKind.Strike);
    }

    /** Cantrip dice that gain a die at levels 5, 11 and 17 (Fire Bolt, Sacred Flame, ...). */
    public static DamageScaling cantripDice(int baseCount, int sides) {
        return (slot, level) -> {
            int extra = (level >= 5 ? 1 : 0) + (level >= 11 ? 1 : 0) + (level >= 17 ? 1 : 0);
            return Dice.of(baseCount + extra, sides);
        };
    }

    /** Leveled dice that gain {@code perUpcast} dice per slot level above {@code baseLevel}. */
    public static DamageScaling upcastDice(int baseLevel, int baseCount, int sides, int perUpcast) {
        return (slot, level) ->
                Dice.of(baseCount + Math.max(0, slot - baseLevel) * perUpcast, sides);
    }

    public static DamageScaling upcastDice(int baseLevel, int baseCount, int sides) {
        return upcastDice(baseLevel, baseCount, sides, 1);
    }

    /** Rays fired for an attack-damage spell at a given slot level. */
    public static int raysAt(SpellKind.AttackDamage kind, int slotLevel, int baseLevel) {
        return kind.rays() + (kind.raysPerUpcast() > 0 ? Math.max(0, slotLevel - baseLevel) * kind.raysPerUpcast() : 0);
    }
}
