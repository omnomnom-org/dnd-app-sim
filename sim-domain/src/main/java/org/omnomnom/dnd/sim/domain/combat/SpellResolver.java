package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import java.util.OptionalInt;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.AttackParams;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.AttackResult;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.SaveResult;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.GridMath;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/**
 * Resolves a spell cast. Cantrips cost the action only; leveled spells also spend a slot (by default the spell's own
 * level). An attack-damage spell makes a spell attack per ray; a save-damage spell makes the target (and, for an area
 * spell, every enemy in radius of its cell) roll a save; the other kinds heal, impose a condition or place a buff.
 */
final class SpellResolver {

    /** What a cast achieved, for the {@code SpellCast} event. */
    private record Outcome(int damage, int healing, int targetsHit) {}

    /** The facts of one cast that every kind's handler needs. */
    private record Cast(Combatant self, Spell spell, Combatant target, int slotLevel, int distanceFt, Rng damageStream) {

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

    SpellResolver(FightContext ctx, Rolls rolls, DamageApplier applier) {
        this.ctx = ctx;
        this.rolls = rolls;
        this.applier = applier;
    }

    /** Total damage dealt, or empty if the cast is illegal (nothing is spent in that case). */
    OptionalInt cast(Combatant self, Spell spell, Combatant target, Integer slotLevelArg, TurnResources resources, boolean quickened) {
        if (!canSpendAction(self, spell, resources, quickened) || !allowedThisTurn(spell, resources, quickened)) {
            return OptionalInt.empty();
        }
        OptionalInt slot = slotLevelFor(self, spell, slotLevelArg);
        if (slot.isEmpty()) {
            return OptionalInt.empty();
        }
        int slotLevel = slot.getAsInt();

        // Range check against the primary target's cell.
        int dist = ctx.distanceFt(self, target);
        if (dist > spell.rangeFt()) {
            return OptionalInt.empty();
        }

        Cast cast = new Cast(self, spell, target, slotLevel, dist, ctx.rng().stream(self.id() + ":" + spell.id() + ":dmg"));
        if (spell.kind() instanceof SpellKind.Buff buff && recipients(cast, buff).isEmpty()) {
            return OptionalInt.empty(); // nobody to place it on: the cast is not made
        }
        // The cast is legal from here on. A spell that needs concentration ends what the caster sustained before its
        // own effect is placed, so that the new one is not swept away with the old.
        if (spell.concentration()) {
            applier.concentration().beforeAnother(self);
        }
        Outcome o = resolveKind(cast);
        spend(self, spell, slotLevel, resources, quickened);
        ctx.log(new CombatEvent.SpellCast(self.id(), spell.name(), slotLevel, o.targetsHit(), o.damage(), o.healing()));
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
     * Every spell of level 1 or higher cast here expends a slot, so a second one in a turn is refused; a cantrip
     * never is.
     *
     * <p><b>Quickened Spell</b> (not in the seed, whose Metamagic feature points to options it does not hold): "When
     * you cast a spell that has a casting time of an action, you can spend 2 Sorcery Points to change the casting
     * time to a Bonus Action for this casting. You can't modify a spell in this way if you've already cast a level 1+
     * spell on the current turn, nor can you cast a level 1+ spell on this turn after modifying a spell in this way."
     * So a levelled spell Quickened and then a cantrip with the action is a legal turn; a levelled spell and then a
     * Quickened cantrip is not, nor a Quickened cantrip and then a levelled spell.
     */
    private static boolean allowedThisTurn(Spell spell, TurnResources resources, boolean quickened) {
        boolean levelled = spell.level() > 0;
        if (levelled && (resources.slotSpent || resources.quickened)) {
            return false;
        }
        return !quickened || spell.action() == Spell.CastingTime.ACTION && !resources.levelledSpellCast;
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
        };
    }

    /** Pay for the cast: the action, bonus action or Sorcery Points, the slot, and concentration; and note it on the turn. */
    private static void spend(Combatant self, Spell spell, int slotLevel, TurnResources resources, boolean quickened) {
        if (quickened) {
            resources.bonus = false;
            resources.quickened = true;
            self.spendResource(ResourceIds.SORCERY, ResourceIds.QUICKENED_SPELL_COST);
        } else if (spell.action() == Spell.CastingTime.BONUS) {
            resources.bonus = false;
        } else {
            resources.action = false;
        }
        if (spell.level() > 0) {
            self.spendSlot(slotLevel);
            resources.slotSpent = true;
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
        return new Outcome(0, c.target().heal(amount), 1);
    }

    private Outcome attackDamage(Cast c, SpellKind.AttackDamage ad) {
        // Beam count: level-based (Eldritch Blast) or the upcast-ray path.
        int rays = ad.beams() != null
                ? ad.beams().applyAsInt(c.self().level())
                : Spell.raysAt(ad, c.slotLevel(), Math.max(1, c.spell().level()));
        Dice damage = ad.damage().at(c.slotLevel(), c.self().level());
        // Agonizing Blast adds the caster's spell modifier to each beam's damage.
        int perBeamBonus = ad.addSpellMod() ? c.spellMod() : 0;
        int total = 0;
        for (int ray = 0; ray < rays && c.target().isConscious(); ray++) {
            total += fireRay(c, ad, damage, perBeamBonus, ray);
        }
        return new Outcome(total, 0, total > 0 ? 1 : 0);
    }

    /** One spell attack roll; damage dealt on a hit, else 0. */
    private int fireRay(Cast c, SpellKind.AttackDamage ad, Dice damage, int perBeamBonus, int ray) {
        Combatant self = c.self();
        Combatant target = c.target();
        int buffToHit = rolls.buffAttackBonus(self, c.spell().id() + ":" + target.id() + ":" + ray);
        var atkStream = ctx.rng().stream(self.id() + ":" + c.spell().id() + ":" + target.id() + ":atk:" + ray);
        AttackResult result = AttackResolver.resolveAttack(atkStream, AttackParams.of(
                        self.spellAttackBonus() + buffToHit, target.effectiveAc())
                .withAdvantage(Conditions.attackAdvantage(self, target, c.distanceFt() <= 5)));
        if (!result.hit()) {
            return 0;
        }
        int raw = damage.roll(c.damageStream());
        if (result.crit()) {
            raw += damage.withoutBonus().roll(c.damageStream());
        }
        raw += perBeamBonus;
        int dealt = DamageMitigation.applyResponse(raw, target.damageResponseFor(ad.damageType()));
        target.noteDamage(ad.damageType(), dealt);
        return applier.applySpellDamage(self, target, dealt);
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
                v.applyTimedCondition(new TimedConditionSpec(
                        ctl.condition(),
                        c.self().id(),
                        ctl.rounds(),
                        ctl.repeatSaveEndsEffect() ? new RepeatSave(ctl.save(), dc, true) : null,
                        c.concentrationOwner(),
                        ctl.endsOnDamage(),
                        ctl.speedZero()));
                applier.concentration().afterItCannotAct(v);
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
                    c.concentrationOwner()));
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
            int dealt = damageAfterSave(sd, v, rolled, savesAgainst(c, v, sd.save(), dc).success());
            if (dealt > 0) {
                v.noteDamage(sd.damageType(), dealt);
                total += applier.applySpellDamage(c.self(), v, dealt);
                hit++;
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
     * An area also catches the opponents that lie in it at 0 Hit Points. Such a creature fails a Strength or Dexterity
     * save without rolling (the seed's Unconscious: "You automatically fail Strength and Dexterity saving throws") and
     * rolls any other save; the damage is a failed death save, or death when it equals the creature's Hit Point
     * maximum. It removes no Hit Points, so it is not part of the cast's damage and the creature is not one of its
     * targets.
     */
    private void hurtTheFallen(Cast c, SpellKind.SaveDamage sd, Combatant victim, int rolled, int dc) {
        boolean saved = !Conditions.autoFailsSave(victim, sd.save()) && savesAgainst(c, victim, sd.save(), dc).success();
        int dealt = damageAfterSave(sd, victim, rolled, saved);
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
