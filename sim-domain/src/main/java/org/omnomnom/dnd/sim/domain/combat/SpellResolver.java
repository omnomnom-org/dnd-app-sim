package org.omnomnom.dnd.sim.domain.combat;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.AttackParams;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.AttackResult;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.SaveResult;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.GridMath;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/**
 * Resolves a spell cast. Cantrips cost the action only; leveled spells also spend a slot (by default the spell's own
 * level). An attack-damage spell makes a spell attack per ray, at one creature or at several; a save-damage spell makes the target (and, for an area
 * spell, every enemy in radius of its cell) roll a save; the other kinds heal, impose a condition, place a buff or mark a
 * creature.
 */
final class SpellResolver {

    /** What a cast achieved, for the {@code SpellCast} event. */
    private record Outcome(int damage, int healing, int targetsHit) {}

    /** The facts of one cast that every kind's handler needs. */
    private record Cast(Combatant self, Spell spell, Combatant target, List<Combatant> thenAt, int slotLevel, Rng damageStream) {

        String concentrationOwner() {
            return spell.concentration() ? self.id() : null;
        }

        /** The caster's spellcasting modifier, or 0 if it has no spellcasting ability. */
        int spellMod() {
            return self.spellAbility() != null ? self.abilityMod(self.spellAbility()) : 0;
        }
    }

    private final FightContext ctx;
    private final Rolls rolls;
    private final DamageApplier applier;
    private final Riders riders;
    private final Effects effects;

    SpellResolver(FightContext ctx, Rolls rolls, DamageApplier applier, Riders riders, Effects effects) {
        this.ctx = ctx;
        this.rolls = rolls;
        this.applier = applier;
        this.riders = riders;
        this.effects = effects;
    }

    /**
     * Total damage dealt, or empty if the cast is illegal (nothing is spent in that case).
     *
     * @param thenAt whom the rest of the spell's attack rolls go at when the target has dropped
     */
    OptionalInt cast(
            Combatant self, Spell spell, Combatant target, Integer slotLevelArg, TurnResources resources, boolean quickened,
            List<Combatant> thenAt) {
        // Nobody throws a spell at the fallen, as nobody attacks them: only a heal is meant for a creature that is down.
        if (!spell.targetsAllies() && !target.isConscious() || spell.kind() instanceof SpellKind.Mark && target.side() == self.side()) {
            return OptionalInt.empty();
        }
        boolean free = castsWithoutASlot(self, spell, slotLevelArg);
        if (!canSpendAction(self, spell, resources, quickened) || !allowedThisTurn(spell, resources, quickened, free)) {
            return OptionalInt.empty();
        }
        OptionalInt slot = free ? OptionalInt.of(spell.level()) : slotLevelFor(self, spell, slotLevelArg);
        if (slot.isEmpty()) {
            return OptionalInt.empty();
        }
        int slotLevel = slot.getAsInt();

        // Range check against the primary target's cell.
        if (ctx.distanceFt(self, target) > spell.rangeFt()) {
            return OptionalInt.empty();
        }

        Cast cast = new Cast(self, spell, target, thenAt, slotLevel, ctx.rng().stream(self.id() + ":" + spell.id() + ":dmg"));
        if (spell.kind() instanceof SpellKind.Buff buff && recipients(cast, buff).isEmpty()) {
            return OptionalInt.empty(); // nobody to place it on: the cast is not made
        }
        // The cast is legal from here on. A spell that needs concentration ends what the caster sustained before its
        // own effect is placed, so that the new one is not swept away with the old.
        if (spell.concentration()) {
            applier.concentration().beforeAnother(self);
        }
        // A caster that sustained Haste on itself is Incapacitated by its end: the spell it began is spent on nothing.
        Outcome o = Conditions.canAct(self) ? resolveKind(cast) : new Outcome(0, 0, 0);
        spend(cast, resources, quickened, free);
        ctx.log(new CombatEvent.SpellCast(self.id(), spell.name(), slotLevel, o.targetsHit(), o.damage(), o.healing()));
        if (spell.kind() instanceof SpellKind.Mark && o.targetsHit() > 0) {
            ctx.log(new CombatEvent.Marked(self.id(), target.id()));
        }
        // A concentration spell that left nothing behind (everybody saved) leaves its caster not concentrating.
        applier.concentration().settle();
        return OptionalInt.of(o.damage());
    }

    /**
     * Action economy: a spell normally uses the action (bonus-action spells use the bonus). Quickened Spell (Sorcerer
     * Metamagic) casts it as a Bonus Action for 2 Sorcery Points instead.
     */
    private static boolean canSpendAction(Combatant self, Spell spell, TurnResources resources, boolean quickened) {
        if (quickened) {
            return resources.bonus && self.resourceCount(ResourceIds.SORCERY) >= ResourceIds.QUICKENED_SPELL_COST;
        }
        return spell.action() == Spell.CastingTime.BONUS ? resources.bonus : resources.action;
    }

    /**
     * What a turn allows of spells beyond the action economy. Neither rule is in the seed, which has the spells and
     * the class features but not the general rules of spellcasting; both are the 2024 rules as remembered.
     *
     * <p><b>One slot a turn</b> (not in the seed): "On a turn, you can expend only one spell slot to cast a spell."
     * A second spell of level 1 or higher in a turn is refused when it would expend a slot; one that a feature makes free
     * ({@link #castsWithoutASlot}) and a cantrip never are.
     *
     * <p><b>Quickened Spell</b> (not in the seed, whose Metamagic feature points to options it does not hold): "When
     * you cast a spell that has a casting time of an action, you can spend 2 Sorcery Points to change the casting
     * time to a Bonus Action for this casting. You can't modify a spell in this way if you've already cast a level 1+
     * spell on the current turn, nor can you cast a level 1+ spell on this turn after modifying a spell in this way."
     * So a levelled spell Quickened and then a cantrip with the action is a legal turn; a levelled spell and then a
     * Quickened cantrip is not, nor a Quickened cantrip and then a levelled spell.
     */
    private static boolean allowedThisTurn(Spell spell, TurnResources resources, boolean quickened, boolean free) {
        boolean levelled = spell.level() > 0;
        if (levelled && (resources.slotSpent && !free || resources.quickened)) {
            return false;
        }
        return !quickened || spell.action() == Spell.CastingTime.ACTION && !resources.levelledSpellCast;
    }

    /**
     * Whether a use of the caster's own pays for the cast in place of a slot: it has one left in the pool whose id is the
     * spell's (the seed, Favored Enemy, of Hunter's Mark: "You can cast it twice without expending a spell slot"). The spell
     * is then cast at its own level; to cast it higher takes a slot.
     */
    private static boolean castsWithoutASlot(Combatant self, Spell spell, Integer requested) {
        return spell.level() > 0 && self.resourceCount(spell.id()) > 0 && (requested == null || requested == spell.level());
    }

    /** The slot level to cast at (0 for a cantrip), or empty if the caster cannot cast at the requested level. */
    private static OptionalInt slotLevelFor(Combatant self, Spell spell, Integer requested) {
        if (spell.level() == 0) {
            return OptionalInt.of(0);
        }
        int slotLevel = requested != null ? requested : spell.level();
        if (slotLevel < spell.level() || self.slotCount(slotLevel) <= 0) {
            return OptionalInt.empty();
        }
        return OptionalInt.of(slotLevel);
    }

    private Outcome resolveKind(Cast c) {
        return switch (c.spell().kind()) {
            case SpellKind.Heal heal -> heal(c, heal);
            case SpellKind.AttackDamage ad -> attackDamage(c, ad);
            case SpellKind.Control ctl -> control(c, ctl);
            case SpellKind.Buff buff -> buff(c, buff);
            case SpellKind.SaveDamage sd -> saveDamage(c, sd);
            case SpellKind.Mark mark -> mark(c);
        };
    }

    /**
     * Pay for the cast: the action, bonus action or Sorcery Points, the slot or the use that stands for it, and
     * concentration; and note it on the turn.
     */
    private static void spend(Cast c, TurnResources resources, boolean quickened, boolean free) {
        Combatant self = c.self();
        Spell spell = c.spell();
        if (quickened) {
            resources.spendBonus();
            resources.quickened = true;
            self.spendResource(ResourceIds.SORCERY, ResourceIds.QUICKENED_SPELL_COST);
        } else if (spell.action() == Spell.CastingTime.BONUS) {
            resources.spendBonus();
        } else {
            resources.spendAction();
        }
        if (spell.level() > 0) {
            if (free) {
                self.spendResource(spell.id(), 1);
            } else {
                self.spendSlot(c.slotLevel());
                resources.slotSpent = true;
            }
            resources.levelledSpellCast = true;
        }
        if (spell.concentration()) {
            self.setConcentratingOn(spell.id());
        }
    }

    // ---- one handler per kind ------------------------------------------------------------------

    /** Target is an ally; restore HP (reviving if at 0). */
    private Outcome heal(Cast c, SpellKind.Heal heal) {
        int amount = heal.dice().at(c.slotLevel(), c.self().level()).roll(c.damageStream()) + (heal.addSpellMod() ? c.spellMod() : 0);
        return new Outcome(0, effects.heal(c.target(), amount), 1);
    }

    /**
     * One spell attack for each ray. The seed lets them go at several creatures (Eldritch Blast: "You can direct the beams at
     * the same target or at different ones."; Scorching Ray: "You can hurl them at one target within range or at several."):
     * they go at the target until it drops, and the rest at whoever the caster named for them.
     */
    private Outcome attackDamage(Cast c, SpellKind.AttackDamage ad) {
        // Beam count: level-based (Eldritch Blast) or the upcast-ray path.
        int rays = ad.beams() != null
                ? ad.beams().applyAsInt(c.self().level())
                : Spell.raysAt(ad, c.slotLevel(), Math.max(1, c.spell().level()));
        Dice damage = ad.damage().at(c.slotLevel(), c.self().level());
        // Agonizing Blast adds the caster's spell modifier to each beam's damage.
        int perBeamBonus = ad.addSpellMod() ? c.spellMod() : 0;
        int total = 0;
        Set<Combatant> hit = new HashSet<>();
        Optional<Combatant> at = Optional.of(c.target());
        for (int ray = 0; ray < rays && at.isPresent(); ray++) {
            int dealt = fireRay(c, at.get(), ad, damage, perBeamBonus, ray);
            total += dealt;
            if (dealt > 0) {
                hit.add(at.get());
            }
            at = at.filter(Combatant::isConscious).or(() -> nextTarget(c));
        }
        return new Outcome(total, 0, hit.size());
    }

    /** Whom the next ray goes at when the creature the last one went at is down: the first the caster named that it can hit. */
    private Optional<Combatant> nextTarget(Cast c) {
        return c.thenAt().stream()
                .filter(next -> next.isConscious() && next.side() != c.self().side() && ctx.distanceFt(c.self(), next) <= c.spell().rangeFt())
                .findFirst();
    }

    /**
     * One spell attack roll; damage dealt on a hit, else 0. Every spell with an attack roll is a ranged spell attack in the
     * seed, so an enemy beside the caster hinders it; a melee spell attack would have to say so of itself.
     */
    private int fireRay(Cast c, Combatant target, SpellKind.AttackDamage ad, Dice damage, int perBeamBonus, int ray) {
        Combatant self = c.self();
        int buffToHit = rolls.buffAttackBonus(self, c.spell().id() + ":" + target.id() + ":" + ray);
        var atkStream = ctx.rng().stream(self.id() + ":" + c.spell().id() + ":" + target.id() + ":atk:" + ray);
        AttackResult result = AttackResolver.resolveAttack(atkStream, AttackParams.of(
                        self.spellAttackBonus() + buffToHit, target.effectiveAc())
                .withAdvantage(rolls.attackCircumstances(self, target).and(rolls.rangedInCloseCombat(self)).net()));
        if (!result.hit()) {
            return 0;
        }
        int raw = damage.roll(c.damageStream());
        if (result.crit()) {
            raw += damage.withoutBonus().roll(c.damageStream());
        }
        int dealt = mitigated(raw + perBeamBonus, ad.damageType(), target) + markDamage(c, target, result.crit());
        return applier.applySpellDamage(self, target, dealt);
    }

    /** What the caster's mark on the target adds to a spell attack that hit it: its dice, twice on a critical hit; else 0. */
    private static int markDamage(Cast c, Combatant target, boolean crit) {
        ExtraDamage mark = Marks.extraDamage(c.self(), target).orElse(null);
        if (mark == null) {
            return 0;
        }
        int raw = mark.damage().roll(c.damageStream()) + (crit ? mark.damage().withoutBonus().roll(c.damageStream()) : 0);
        return mitigated(raw, mark.type(), target);
    }

    /** Damage of a type as the target takes it, which its features are told of. */
    private static int mitigated(int raw, DamageType type, Combatant target) {
        int dealt = DamageMitigation.applyResponse(raw, target.damageResponseFor(type));
        target.noteDamage(type, dealt);
        return dealt;
    }

    /** The target is the creature the caster has marked now; what that does is in {@link Marks}. */
    private static Outcome mark(Cast c) {
        c.self().setMarkedTarget(c.target().id());
        return new Outcome(0, 0, 1);
    }

    /**
     * Save-or-condition: each target saves; on a failure the condition is applied for a duration. By the spell, the
     * creature repeats the save each turn to shake it off (Hold Person), or the effect ends when it takes damage and
     * holds its Speed at 0 meanwhile (Hypnotic Pattern). A target the effect cannot take hold of (the wrong creature type, or immune to the
     * condition) is left alone without a save; the cast is still spent, as the rules have it.
     */
    private Outcome control(Cast c, SpellKind.Control ctl) {
        List<Combatant> victims = victims(c, ctl.aoeRadiusFt(), c.target().position()).stream()
                .filter(v -> Conditions.isSusceptibleTo(v, ctl))
                .toList();
        int dc = c.self().spellSaveDc();
        int affected = 0;
        for (Combatant v : victims) {
            if (!savesAgainst(c, v, ctl.save(), dc).success()) {
                riders.onFailedSpellSave(v, c.self(), c.spell(), ctl);
                affected++;
            }
        }
        return new Outcome(0, 0, affected);
    }

    /**
     * Place a beneficial effect on up to maxTargets conscious creatures of the caster's side within range, the caster
     * among them: the chosen target first, then the others in roster order. The caster counts as one of them (the
     * seed's Bless: "You bless up to three creatures within range"; its Haste: "Choose a willing creature that you can
     * see within range"). The effect refreshes rather than stacks. A buff with no valid recipient is not cast at all
     * ({@link #cast}), so it consumes neither slot nor action.
     */
    private Outcome buff(Cast c, SpellKind.Buff buff) {
        List<Combatant> chosen = recipients(c, buff);
        for (Combatant ally : chosen) {
            ally.applyBuff(new BuffSpec(
                    buff.buffId(),
                    c.self().id(),
                    buff.rounds(),
                    buff.attackBonusDice(),
                    buff.saveBonusDice(),
                    buff.acBonus(),
                    buff.extraAttackAction(),
                    c.concentrationOwner(),
                    buff.endsInLethargy()));
            ctx.log(new CombatEvent.BuffApplied(c.self().id(), buff.buffId(), ally.id()));
        }
        return new Outcome(0, 0, chosen.size());
    }

    /** Whom a buff is placed on: the chosen target first, then the others of the caster's side in range, in roster order. */
    private List<Combatant> recipients(Cast c, SpellKind.Buff buff) {
        List<Combatant> inRange = ctx.roster().consciousSide(c.self()).stream()
                .filter(ally -> ctx.distanceFt(c.self(), ally) <= c.spell().rangeFt())
                .toList();
        return Stream.concat(
                        inRange.stream().filter(ally -> ally == c.target()), inRange.stream().filter(ally -> ally != c.target()))
                .limit(buff.maxTargets())
                .toList();
    }

    private Outcome saveDamage(Cast c, SpellKind.SaveDamage sd) {
        Cell origin = sd.selfOrigin() ? c.self().position() : c.target().position();
        List<Combatant> victims = victims(c, sd.aoeRadiusFt(), origin);
        // Who lies in the area is settled before anybody is hurt: a creature this spell drops is not hit twice.
        List<Combatant> fallen = fallenIn(c, sd.aoeRadiusFt(), origin);
        Dice damage = sd.damage().at(c.slotLevel(), c.self().level());
        int dc = c.self().spellSaveDc();
        // Area damage is rolled once and shared (2024 rule).
        int rolled = damage.roll(c.damageStream());
        int total = 0;
        int hit = 0;
        for (Combatant v : victims) {
            boolean saved = savesAgainst(c, v, sd.save(), dc).success();
            int dealt = damageAfterSave(sd, v, rolled, saved);
            if (dealt > 0) {
                v.noteDamage(sd.damageType(), dealt);
                total += applier.applySpellDamage(c.self(), v, dealt);
                hit++;
            }
            if (sd.hindersNextAttack() && !saved && v.isConscious()) {
                riders.hinderNextAttack(v, c.self(), c.spell());
            }
        }
        for (Combatant v : fallen) {
            hurtTheFallen(c, sd, v, rolled, dc);
        }
        return new Outcome(total, 0, hit);
    }

    /** What a creature takes of the rolled damage: all, half or none by its save, then by its response to the type. */
    private static int damageAfterSave(SpellKind.SaveDamage sd, Combatant victim, int rolled, boolean saved) {
        int amount = rolled;
        if (saved) {
            amount = sd.onSuccess() == SpellKind.OnSuccess.HALF ? rolled / 2 : 0;
        }
        return DamageMitigation.applyResponse(amount, victim.damageResponseFor(sd.damageType()));
    }

    /**
     * An area also catches the opponents that lie in it at 0 Hit Points. Such a creature is Unconscious and saves like
     * one ({@link Rolls#save}): it fails a Strength or Dexterity save without rolling. The damage is a failed death
     * save, or death when it equals the creature's Hit Point maximum. It removes no Hit Points, so it is not part of
     * the cast's damage and the creature is not one of its targets.
     */
    private void hurtTheFallen(Cast c, SpellKind.SaveDamage sd, Combatant victim, int rolled, int dc) {
        int dealt = damageAfterSave(sd, victim, rolled, savesAgainst(c, victim, sd.save(), dc).success());
        if (dealt > 0) {
            victim.noteDamage(sd.damageType(), dealt);
            applier.applySpellDamage(c.self(), victim, dealt);
        }
    }

    /** The opponents at 0 Hit Points, not dead, within an area spell's radius of {@code origin}; none for a spell without an area. */
    private List<Combatant> fallenIn(Cast c, Integer aoeRadiusFt, Cell origin) {
        if (aoeRadiusFt == null) {
            return List.of();
        }
        return ctx.roster().fallenOpponents(c.self()).stream()
                .filter(v -> GridMath.distanceFt(origin, v.position(), ctx.grid().cellFt()) <= aoeRadiusFt)
                .toList();
    }

    /** The primary target alone, or for an area spell every enemy within the radius of {@code origin}. */
    private List<Combatant> victims(Cast c, Integer aoeRadiusFt, Cell origin) {
        return aoeRadiusFt != null ? ctx.roster().consciousOpponentsWithin(c.self(), origin, aoeRadiusFt) : List.of(c.target());
    }

    private SaveResult savesAgainst(Cast c, Combatant victim, Ability ability, int dc) {
        String label = c.self().id() + ":" + c.spell().id() + ":" + victim.id() + Rolls.SAVE_SUFFIX;
        return rolls.save(label, victim, ability, c.spell().id() + ":" + c.self().id(), dc);
    }
}
