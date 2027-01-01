package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import java.util.OptionalInt;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.Cast.Outcome;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/**
 * Resolves a spell cast. Cantrips cost the action only; leveled spells also spend a slot (by default the spell's own
 * level). An attack-damage spell makes a spell attack per ray ({@link SpellAttacks}); a save-damage or control spell makes the
 * target (or, for an area spell, everybody in the area about its cell or towards it) roll a save ({@link SpellSaves}); a word of power
 * asks only how many Hit Points the target has ({@link PowerWords}); the other kinds heal, place a buff, mark a creature or change the
 * ground ({@link Grounds}).
 */
final class SpellResolver {

    private final FightContext ctx;
    private final DamageApplier applier;
    private final Effects effects;
    private final SpellAttacks attacks;
    private final SpellSaves saves;
    private final PowerWords words;

    SpellResolver(FightContext ctx, Rolls rolls, DamageApplier applier, Riders riders, Effects effects, LaterDamage later) {
        this.ctx = ctx;
        this.applier = applier;
        this.effects = effects;
        this.attacks = new SpellAttacks(ctx, rolls, applier, riders);
        this.saves = new SpellSaves(ctx, rolls, applier, riders, later);
        this.words = new PowerWords(applier, riders, rolls);
    }

    /** Whom {@code self} catches with an area spell that it aims at {@code aim} ({@link SpellSaves#caught}). */
    Caught caught(Combatant self, Spell spell, Cell aim) {
        return saves.caught(self, spell, aim);
    }

    /** Whom {@code self} could catch with an area spell, wherever they stand ({@link SpellSaves#openTo}). */
    Caught openTo(Combatant self, Spell spell) {
        return saves.openTo(self, spell);
    }

    /**
     * Total damage dealt to opponents, or empty if the cast is illegal (nothing is spent in that case).
     *
     * @param thenAt whom the rest of the spell's attack rolls go at when the target has dropped
     */
    OptionalInt cast(
            Combatant self, Spell spell, Combatant target, Integer slotLevelArg, TurnResources resources, boolean quickened,
            List<Combatant> thenAt) {
        boolean legal = mayBeAimedAt(self, spell, target) && ctx.distanceFt(self, target) <= spell.rangeFt();
        return legal ? castAt(Cast.At.creature(target, thenAt), self, spell, slotLevelArg, resources, quickened) : OptionalInt.empty();
    }

    /**
     * The same for a spell with an area that is aimed at a point. An area is used on somebody: one that would catch no opponent in the
     * fight is not cast.
     */
    OptionalInt castAtAPoint(
            Combatant self, Spell spell, Cell point, Integer slotLevelArg, TurnResources resources, boolean quickened) {
        boolean legal = spell.area() != null && saves.mayBeAimed(self, spell, point) && !caught(self, spell, point).victims().isEmpty();
        return legal ? castAt(Cast.At.point(point), self, spell, slotLevelArg, resources, quickened) : OptionalInt.empty();
    }

    private OptionalInt castAt(
            Cast.At at, Combatant self, Spell spell, Integer slotLevelArg, TurnResources resources, boolean quickened) {
        if (!self.canCastSpells()) {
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

        Cast cast = new Cast(self, spell, at, slotLevel, ctx.rng().stream(self.id() + ":" + spell.id() + ":dmg"));
        if (spell.kind() instanceof SpellKind.Buff buff && recipients(cast, buff).isEmpty()) {
            return OptionalInt.empty(); // nobody to place it on: the cast is not made
        }
        if (!spell.targetsAllies()) {
            ctx.aimedAtFoes(self.id());
        }
        // The cast is legal from here on. A spell that needs concentration ends what the caster sustained before its
        // own effect is placed, so that the new one is not swept away with the old.
        if (spell.concentration()) {
            applier.concentration().beforeAnother(self);
        }
        // A caster that sustained Haste on itself is Incapacitated by its end: the spell it began is spent on nothing.
        Outcome o = Conditions.canAct(self)
                ? ctx.under(self.id(), spell.name(), false, () -> resolveKind(cast))
                : Outcome.NOTHING;
        spend(cast, resources, quickened, free);
        ctx.log(new CombatEvent.SpellCast(
                self.id(), spell.name(), slotLevel, o.targetsHit(), o.damage(), o.taken(), o.healing()));
        if (spell.kind() instanceof SpellKind.Mark && o.targetsHit() > 0) {
            ctx.log(new CombatEvent.Marked(self.id(), cast.target().id()));
        }
        // A concentration spell that left nothing behind (everybody saved) leaves its caster not concentrating.
        applier.concentration().settle();
        return OptionalInt.of(o.damage());
    }

    /**
     * Nobody throws a spell at the fallen, as nobody attacks them: only a heal is meant for a creature that is down. Nor does
     * anybody mark a friend, or aim a spell at whoever has charmed it, or at one that is not here.
     */
    private static boolean mayBeAimedAt(Combatant self, Spell spell, Combatant target) {
        boolean marksAFriend = spell.kind() instanceof SpellKind.Mark && target.side() == self.side();
        return (spell.targetsAllies() ? !target.isAway() : target.isInTheFight()) && !marksAFriend && !self.isCharmedBy(target);
    }

    /**
     * Action economy: a spell normally uses the action (bonus-action spells use the bonus). Quickened Spell (Sorcerer
     * Metamagic) casts it as a Bonus Action for 2 Sorcery Points instead.
     */
    private static boolean canSpendAction(Combatant self, Spell spell, TurnResources resources, boolean quickened) {
        if (quickened) {
            return resources.bonus && self.resourceCount(ResourceIds.SORCERY) >= ResourceIds.QUICKENED_SPELL_COST;
        }
        return switch (spell.action()) {
            case ACTION -> resources.allowsMagicAction();
            case BONUS -> resources.bonus;
            case REACTION -> false; // that is cast when what it answers happens (HitReactions)
        };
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
            case SpellKind.Heal heal -> Healing.resolve(c, heal, ctx, effects);
            case SpellKind.AttackDamage ad -> attacks.make(c, ad);
            case SpellKind.Control ctl -> control(c, ctl);
            case SpellKind.HurtfulGround ground -> hurtfulGround(c, ground);
            case SpellKind.Buff buff -> buff(c, buff);
            case SpellKind.SaveDamage sd -> saves.saveDamage(c, sd);
            case SpellKind.PowerWord word -> words.speak(c, word);
            case SpellKind.Mark mark -> mark(c);
            case SpellKind.Ward ward -> throw new IllegalStateException("a ward is no action of a turn: " + c.spell().name());
            case SpellKind.Strike strike -> throw new IllegalStateException("a strike comes with a hit: " + c.spell().name());
        };
    }

    /**
     * Pay for the cast: the action, bonus action or Sorcery Points, the slot or the use that stands for it, and
     * concentration; and note it on the turn.
     */
    private static void spend(Cast c, TurnResources resources, boolean quickened, boolean free) {
        resources.strikes();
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
        if (self.handsAreFullFor(spell)) {
            self.stowWeapon();
        }
        if (spell.concentration()) {
            self.setConcentratingOn(spell.id());
        }
    }

    // ---- one handler per kind ------------------------------------------------------------------

    /** The ground of a hold that roughens it is laid first, for the plants sprout before anybody saves against them. */
    private Outcome control(Cast c, SpellKind.Control ctl) {
        if (ctl.roughens()) {
            sprout(c, ctl.rounds());
        }
        return saves.control(c, ctl);
    }

    /** It takes nobody at once: those counted stand in it. */
    private Outcome hurtfulGround(Cast c, SpellKind.HurtfulGround spikes) {
        int standing = caught(c.self(), c.spell(), c.at().cell()).victims().size();
        sprout(c, spikes.rounds());
        return Outcome.on(standing);
    }

    /** Change the ground of the spell's area, for this many rounds at most. */
    private void sprout(Cast c, int rounds) {
        ctx.grounds().sprout(c.self().id(), c.spell(), c.at().cell(), ctx.round() + rounds);
    }

    /** The target is the creature the caster has marked now; what that does is in {@link Marks}. */
    private static Outcome mark(Cast c) {
        c.self().setMarkedTarget(c.target().id());
        return Outcome.on(1);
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
            ctx.aimed(c.self().id(), ally.id());
            ctx.log(new CombatEvent.BuffApplied(c.self().id(), buff.buffId(), ally.id()));
        }
        return Outcome.on(chosen.size());
    }

    /** Whom a buff is placed on: the chosen target first, then the others of the caster's side in range, in roster order. */
    private List<Combatant> recipients(Cast c, SpellKind.Buff buff) {
        List<Combatant> inRange = ctx.roster().consciousSide(c.self()).stream()
                .filter(ally -> ctx.distanceFt(c.self(), ally) <= c.spell().rangeFt())
                .toList();
        return Stream.concat(
                        inRange.stream().filter(ally -> ally == c.target()), inRange.stream().filter(ally -> ally != c.target()))
                .limit(buff.targetsAt(c.slotLevel()))
                .toList();
    }
}
