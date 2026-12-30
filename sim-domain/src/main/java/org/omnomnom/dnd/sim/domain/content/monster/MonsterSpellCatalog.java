package org.omnomnom.dnd.sim.domain.content.monster;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.ExtraDamage;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.RepeatSave;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SelfSpell;
import org.omnomnom.dnd.sim.domain.combat.SpellMark;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;

/**
 * The spells that monsters are played with: for a level, a DC and an attack bonus, the attack or the save action that the spell
 * amounts to. The entries are written by hand from the texts of the seed, and a test looks every number of them up there. A
 * spell that the heroes have too is worked out from their {@link SpellCatalog}, so no number stands twice.
 *
 * <p>What of a text is not played stands with the entry. A spell that has no entry is not played: it is a gap of the monster that
 * casts it, unless the ledger sets it aside.
 */
public final class MonsterSpellCatalog {

    /** What a spell is played as. Each carries the name of the spell and its {@link SpellMark}. */
    public sealed interface Played {

        /** A spell with an attack roll. */
        record Attack(AttackProfile profile) implements Played {}

        /** A spell that is saved against, at the cost of the action. */
        record Saved(SaveAction action) implements Played {}

        /** A spell that its caster casts on itself. */
        record OnItself(SelfSpell spell) implements Played {}
    }

    /**
     * One monster's way to cast one spell.
     *
     * @param level the level it casts the spell at
     * @param dc its spell save DC
     * @param attackBonus its bonus to spell attacks; null when its stat block has none, and then it casts no spell with an attack roll
     * @param usage how often it can cast the spell
     */
    public record Casting(int level, int dc, Integer attackBonus, SaveAction.Usage usage) {}

    /**
     * One cast of one spell.
     *
     * @param above how many levels above the spell's own it is cast at
     */
    private record Cast(String name, int above, Casting by) {

        SpellMark mark() {
            return SpellMark.at(by.level());
        }

        SpellMark markOfConcentration() {
            return SpellMark.heldAt(by.level());
        }
    }

    /**
     * A spell and how it is played at each level from its own on.
     *
     * @param level the spell's own level
     */
    private record Entry(int level, Function<Cast, Played> play) {}

    private static final Map<String, Entry> ENTRIES = entries();

    private MonsterSpellCatalog() {}

    private static Map<String, Entry> entries() {
        Map<String, Entry> out = new TreeMap<>();
        out.put("Acid Arrow", new Entry(2, MonsterSpellCatalog::acidArrow));
        out.put("Command", new Entry(1, MonsterSpellCatalog::command));
        out.put("Fear", new Entry(3, MonsterSpellCatalog::fear));
        out.put("Flame Strike", new Entry(5, MonsterSpellCatalog::flameStrike));
        out.put("Hold Monster", new Entry(5, MonsterSpellCatalog::holdMonster));
        out.put("Ice Knife", new Entry(1, MonsterSpellCatalog::iceKnife));
        out.put("Ice Storm", new Entry(4, MonsterSpellCatalog::iceStorm));
        out.put("Invisibility", new Entry(2, MonsterSpellCatalog::invisibility));
        out.put("Shatter", new Entry(2, MonsterSpellCatalog::shatter));
        out.put("Vitriolic Sphere", new Entry(4, MonsterSpellCatalog::vitriolicSphere));
        out.put(SpellCatalog.GUIDING_BOLT.name(), new Entry(SpellCatalog.GUIDING_BOLT.level(), MonsterSpellCatalog::guidingBolt));
        out.put(SpellCatalog.SCORCHING_RAY.name(), new Entry(SpellCatalog.SCORCHING_RAY.level(),
                cast -> attackOfHeroes(SpellCatalog.SCORCHING_RAY, cast)));
        out.put(SpellCatalog.FIREBALL.name(), new Entry(SpellCatalog.FIREBALL.level(),
                cast -> saveOfHeroes(SpellCatalog.FIREBALL, cast)));
        out.put(SpellCatalog.MIND_SPIKE.name(), new Entry(SpellCatalog.MIND_SPIKE.level(),
                cast -> saveOfHeroes(SpellCatalog.MIND_SPIKE, cast)));
        return Collections.unmodifiableMap(out);
    }

    /** The names of the spells that are played. */
    public static Set<String> names() {
        return ENTRIES.keySet();
    }

    /**
     * The spell as a monster casts it. Empty when the catalogue has no such spell, or the spell has an attack roll and the monster
     * no bonus for it.
     */
    public static Optional<Played> of(String name, Casting casting) {
        Entry entry = ENTRIES.get(name);
        if (entry == null) {
            return Optional.empty();
        }
        int above = casting.level() - entry.level();
        if (above < 0) {
            throw new IllegalArgumentException(name + " is a spell of level " + entry.level() + ", and is not cast at " + casting.level());
        }
        return Optional.ofNullable(entry.play().apply(new Cast(name, above, casting)));
    }

    // ---- spells with an attack roll ------------------------------------------------------------

    /**
     * "On a hit, the target takes 4d4 Acid damage and 2d4 Acid damage at the end of its next turn. On a miss, the arrow splashes the
     * target with acid for half as much of the initial damage only."
     */
    private static Played acidArrow(Cast cast) {
        SpellMark mark = cast.mark().hurtingLater(damage(2 + cast.above(), 4, DamageType.ACID));
        return attack(cast, 90, damage(4 + cast.above(), 4, DamageType.ACID), new AttackProfile.Casting(mark, 1, true, null));
    }

    /**
     * "On a hit, the target takes 1d10 Piercing damage. Hit or miss, the shard then explodes. The target and each creature within 5
     * feet of it must succeed on a Dexterity saving throw or take 2d6 Cold damage."
     */
    private static Played iceKnife(Cast cast) {
        ExtraDamage cold = damage(2 + cast.above(), 6, DamageType.COLD);
        SpellMark mark = cast.mark();
        SaveAction burst = new SaveAction(cast.name(), SaveAction.Cost.ACTION, new Area.Sphere(5, 60), Ability.DEX, cast.by().dc(),
                cold.damage(), cold.type(), List.of(), false, false, cast.by().usage(), List.of(), null, mark);
        return attack(cast, 60, damage(1, 10, DamageType.PIERCING), new AttackProfile.Casting(mark, 1, false, burst));
    }

    /**
     * The heroes' Guiding Bolt, and what theirs has not: "the next attack roll made against it before the end of your next turn has
     * Advantage".
     */
    private static Played guidingBolt(Cast cast) {
        return attackOfHeroes(SpellCatalog.GUIDING_BOLT, cast, new Rider(Set.of(), Rider.Until.END_OF_SOURCE_TURN, null,
                Limits.NONE.withNextAttack(Limits.NextAttack.AGAINST_IT_WITH_ADVANTAGE), null, false));
    }

    private static Played attackOfHeroes(Spell spell, Cast cast, Rider... onHit) {
        SpellKind.AttackDamage kind = (SpellKind.AttackDamage) spell.kind();
        ExtraDamage damage = new ExtraDamage(kind.damage().at(cast.by().level(), 0), kind.damageType());
        int rays = Spell.raysAt(kind, cast.by().level(), spell.level());
        return attack(cast, spell.rangeFt(), damage, new AttackProfile.Casting(cast.mark(), rays), onHit);
    }

    /** Null for a monster that has no bonus to spell attacks. */
    private static Played attack(Cast cast, int rangeFt, ExtraDamage damage, AttackProfile.Casting spell, Rider... onHit) {
        return cast.by().attackBonus() == null ? null : new Played.Attack(
                AttackProfile.builder(cast.name(), AttackKind.RANGED, cast.by().attackBonus(), damage.damage(), damage.type())
                        .rangeFt(rangeFt).onHit(onHit).casting(spell).build());
    }

    // ---- spells that deal damage to whoever fails a save, and half to who succeeds ---------------

    private static Played flameStrike(Cast cast) {
        return hurting(cast, new Area.Sphere(10, 60), Ability.DEX,
                damage(5 + cast.above(), 6, DamageType.FIRE), damage(5 + cast.above(), 6, DamageType.RADIANT));
    }

    /**
     * "Hailstones turn ground in the Cylinder into Difficult Terrain until the end of your next turn" is not played: the ground of a
     * fight does not change.
     */
    private static Played iceStorm(Cast cast) {
        return hurting(cast, new Area.Sphere(20, 300), Ability.DEX,
                damage(2 + cast.above(), 10, DamageType.BLUDGEONING), damage(4, 6, DamageType.COLD));
    }

    /** "A Construct has Disadvantage on the save" has nobody to hold for: monsters cast it at heroes, and no hero is one. */
    private static Played shatter(Cast cast) {
        return hurting(cast, new Area.Sphere(10, 60), Ability.CON, damage(3 + cast.above(), 8, DamageType.THUNDER));
    }

    /**
     * "On a failed save, a creature takes 10d4 Acid damage and another 5d4 Acid damage at the end of its next turn. On a successful
     * save, a creature takes half the initial damage only."
     */
    private static Played vitriolicSphere(Cast cast) {
        Played.Saved now = hurting(cast, new Area.Sphere(20, 150), Ability.DEX, damage(10 + 2 * cast.above(), 4, DamageType.ACID));
        return new Played.Saved(now.action().cast(cast.mark().hurtingLater(damage(5, 4, DamageType.ACID))));
    }

    /**
     * Fireball and Mind Spike. Mind Spike needs concentration by its text, and is played without: what it holds, "you also always know
     * the target's location", has nothing to act on where every creature is in view, and it would keep its caster from a second.
     */
    private static Played saveOfHeroes(Spell spell, Cast cast) {
        SpellKind.SaveDamage kind = (SpellKind.SaveDamage) spell.kind();
        Area area = kind.aoeRadiusFt() == null ? new Area.Single(spell.rangeFt()) : new Area.Sphere(kind.aoeRadiusFt(), spell.rangeFt());
        return hurting(cast, area, kind.save(), new ExtraDamage(kind.damage().at(cast.by().level(), 0), kind.damageType()));
    }

    private static Played.Saved hurting(Cast cast, Area area, Ability save, ExtraDamage damage, ExtraDamage... more) {
        return new Played.Saved(new SaveAction(cast.name(), SaveAction.Cost.ACTION, area, save, cast.by().dc(),
                damage.damage(), damage.type(), List.of(more), true, false, cast.by().usage(), List.of(), null, cast.mark()));
    }

    // ---- spells that do something else to whoever fails a Wisdom save ------------------------------

    /**
     * The word is Grovel: "The target has the Prone condition and then ends its turn", on its next turn. One that cannot be Prone is told
     * to Halt. "One additional creature for each spell slot level above 1."
     */
    private static Played command(Cast cast) {
        Rider grovels = new Rider(
                Set.of(), Rider.Until.END_OF_TARGET_TURN, null, Limits.NONE.compelling(Limits.Compulsion.GROVEL), null, false);
        return compelling(cast, new Area.Single(60, 1 + cast.above()), cast.mark(), grovels);
    }

    /**
     * "Each creature in a 30-foot Cone must succeed on a Wisdom saving throw or drop whatever it is holding and have the Frightened
     * condition for the duration", up to a minute, and it runs. That it drops what it holds is not played. The save of a creature that
     * "ends its turn in a space where it doesn't have line of sight to you" never comes: everybody is in sight here.
     */
    private static Played fear(Cast cast) {
        Rider runs = new Rider(
                Set.of(Condition.FRIGHTENED), Rider.Until.MINUTE, null, Limits.NONE.compelling(Limits.Compulsion.FLIGHT), null, false);
        return compelling(cast, new Area.Cone(30), cast.markOfConcentration(), runs);
    }

    /** "At the end of each of its turns, the target repeats the save, ending the spell on itself on a success." */
    private static Played holdMonster(Cast cast) {
        Rider held = new Rider(Set.of(Condition.PARALYZED), Rider.Until.MINUTE,
                new RepeatSave(Ability.WIS, cast.by().dc(), true), Limits.NONE, null, false);
        return compelling(cast, new Area.Single(90, 1 + cast.above()), cast.markOfConcentration(), held);
    }

    private static Played compelling(Cast cast, Area area, SpellMark mark, Rider onFail) {
        return new Played.Saved(new SaveAction(cast.name(), SaveAction.Cost.ACTION, area, Ability.WIS, cast.by().dc(), null, null, List.of(),
                false, false, cast.by().usage(), List.of(onFail), null, mark));
    }

    // ---- a spell on its caster -------------------------------------------------------------------

    /**
     * "The spell ends early immediately after the target makes an attack roll, deals damage, or casts a spell." The monster is the one it
     * touches: whom else it could make Invisible at a higher level is not played.
     */
    private static Played invisibility(Cast cast) {
        Rider unseen = new Rider(Set.of(Condition.INVISIBLE), Rider.Until.OPEN, null, Limits.NONE.endingOn(Limits.EndedBy.OWN_DEED), null, true);
        return new Played.OnItself(new SelfSpell(cast.name(), cast.markOfConcentration(), unseen));
    }

    private static ExtraDamage damage(int dice, int sides, DamageType type) {
        return new ExtraDamage(Dice.of(dice, sides), type);
    }
}
