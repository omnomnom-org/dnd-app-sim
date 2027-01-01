package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.ConditionChange;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Picks;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.GridMath;

/**
 * The effects of one fight: putting one on a creature, and every way one ends. The effects themselves are on their
 * bearers ({@link StatusEffects}); during a fight nothing but this class changes them, so every condition a creature
 * gains or loses is logged here, once, as a {@link ConditionChange}.
 *
 * <p><b>When an effect ends.</b>
 *
 * <ul>
 *   <li>A number of rounds is counted at the end of the bearer's own turns, after the save it repeats there
 *       ({@link #endOfTurnOf}). That count runs on every turn of a creature that is not dead, also of one at 0 Hit Points.
 *   <li>"Until the start (or the end) of" somebody's "next turn": when that creature's place in the order comes round
 *       ({@link #turnStarts}, {@link #turnEnds}), whatever has become of it.
 *   <li>The save of an effect in two stages, made once, at the end of the bearer's next turn: the effect is over, and on a
 *       failure the second stage comes in its place.
 *   <li>Damage, for an effect that damage ends; being woken, being healed by a spell, or a deed of its bearer's own, for one that
 *       ends so; the end of the concentration that holds it; standing up, for lying Prone; an escape, or a grip that breaks ({@link #breakHolds}), for what holds its bearer.
 * </ul>
 *
 * <p>A creature that an effect has sent away goes with whatever else is on it, and all of that runs on. With the end of the effect it is
 * back ({@link #comesBack}).
 */
final class Effects {

    private final FightContext ctx;
    private final Rolls rolls;
    private BiConsumer<Combatant, EffectSpec> toll = (bearer, effect) -> {};

    Effects(FightContext ctx, Rolls rolls) {
        this.ctx = ctx;
        this.rolls = rolls;
    }

    /**
     * What to do when the bearer of an effect fails a repeated save that costs it something ({@link RepeatSave#onFailure}). Damage is
     * dealt elsewhere, by what needs these effects itself.
     */
    void whenARepeatFails(BiConsumer<Combatant, EffectSpec> what) {
        this.toll = what;
    }

    /** Put an effect on {@code bearer}. The same effect come again has its ending afresh. */
    void apply(Combatant bearer, EffectSpec effect) {
        if (!effect.onlyFavoursItsSource() && bearer.effects().takes(effect)) {
            ctx.tookHold(effect.source(), bearer.id());
        }
        for (Condition gained : bearer.effects().apply(effect, ctx.moment())) {
            ctx.log(ConditionChange.gained(bearer.id(), gained, effect.source(), effect.name()));
        }
        breakHolds(); // the bearer may be holding somebody and be Incapacitated now
    }

    /** End those of the effects on {@code bearer} that {@code which} names, for this cause. Returns whether there was any. */
    boolean end(Combatant bearer, Predicate<EffectSpec> which, String cause) {
        boolean any = false;
        for (StatusEffects.ActiveEffect effect : bearer.effects().active()) {
            if (which.test(effect.spec())) {
                end(bearer, effect, cause);
                any = true;
            }
        }
        return any;
    }

    /**
     * These conditions end on {@code bearer}, whatever gave them. Such an effect is over with them, or goes on without them when it
     * gives another condition that does not hang on one of them. Returns whether there was any.
     */
    boolean endConditions(Combatant bearer, Set<Condition> which, String cause) {
        boolean any = false;
        for (StatusEffects.ActiveEffect effect : bearer.effects().active()) {
            Optional<EffectSpec> left = effect.spec().against(which::contains);
            if (left.isEmpty()) {
                end(bearer, effect, cause);
                any = true;
            } else if (!left.get().conditions().equals(effect.spec().conditions())) {
                logLost(bearer, bearer.effects().reduce(effect, left.get()), effect, cause);
                any = true;
            }
        }
        return any;
    }

    private void logLost(Combatant bearer, Set<Condition> lost, StatusEffects.ActiveEffect effect, String cause) {
        lost.forEach(condition -> ctx.log(ConditionChange.lost(bearer.id(), condition, effect.spec().source(), cause)));
    }

    private void end(Combatant bearer, StatusEffects.ActiveEffect effect, String cause) {
        Set<Condition> lost = bearer.effects().end(effect);
        logLost(bearer, lost, effect, cause);
        if (lost.contains(Condition.UNCONSCIOUS) && bearer.isConscious()) {
            liesProne(bearer);
        }
        if (effect.spec().limits().away() && Roster.isHere(bearer)) {
            comesBack(bearer);
        }
    }

    /**
     * {@code c} is here again, on the cell it left. When somebody is on that it comes to the nearest free one, of several as near
     * the first by row and column, and that is logged as a move that costs it nothing. (The seed, Banish: "it reappears in an
     * unoccupied space of the dragon's choice within 120 feet of the dragon." What the dragon would choose is not played.)
     */
    private void comesBack(Combatant c) {
        Cell left = c.position();
        Cell to = nearestFree(left, c);
        if (!to.equals(left)) {
            c.setPosition(to);
            ctx.log(new CombatEvent.Move(c.id(), left, to, 0, List.of(left, to)));
        }
    }

    /** There is one: no more creatures are in a fight than there are cells to stand on. */
    private Cell nearestFree(Cell from, Combatant c) {
        Cell best = null;
        for (int y = 0; y < ctx.grid().height(); y++) {
            for (int x = 0; x < ctx.grid().width(); x++) {
                Cell cell = new Cell(x, y);
                boolean nearer = best == null || GridMath.stepDistance(from, cell) < GridMath.stepDistance(from, best);
                if (nearer && ctx.grid().isPassable(cell) && ctx.roster().isFree(cell, c)) {
                    best = cell;
                }
            }
        }
        return Objects.requireNonNull(best, "a cell for every creature");
    }

    // ---- lying Prone ---------------------------------------------------------------------------

    /**
     * Restore Hit Points to {@code target}. A creature that comes back from 0 is up and lies Prone. Returns the Hit
     * Points restored.
     *
     * @param healer who gives them, the target itself for what its own features restore
     */
    int heal(Combatant healer, Combatant target, int amount) {
        boolean wasDown = target.isDying();
        int healed = target.heal(amount);
        ctx.healed(healer.id(), target.id(), healed, wasDown);
        afterHealing(target, wasDown);
        return healed;
    }

    /** The same for what a creature has back by itself, which is no use of anything: the watch is told the {@code cause}. */
    int restore(Combatant c, int amount, String cause) {
        boolean wasDown = c.isDying();
        int healed = c.heal(amount);
        ctx.restored(c.id(), cause, healed, wasDown);
        afterHealing(c, wasDown);
        return healed;
    }

    private void afterHealing(Combatant target, boolean wasDown) {
        if (wasDown && target.isConscious()) {
            liesProne(target);
        }
    }

    /** The same for what a spell restores, which also closes what a spell that heals closes (an infernal wound). */
    int healByMagic(Combatant healer, Combatant target, int amount) {
        int healed = heal(healer, target, amount);
        if (healed > 0) {
            end(target, effect -> effect.limits().endedBy().contains(Limits.EndedBy.HEALING), ConditionChange.ENDED);
        }
        return healed;
    }

    /** {@code c} is no longer Unconscious. The seed: "When this condition ends, you remain Prone." */
    void liesProne(Combatant c) {
        apply(c, EffectSpec.of(c.id(), "Unconscious", Ending.OPEN, Condition.PRONE));
    }

    /** Whether the effect is lying Prone and nothing else, for as long as the creature does not stand up. */
    private static boolean isLyingProne(EffectSpec effect) {
        return effect.ending().equals(Ending.OPEN) && effect.conditions().equals(Set.of(Condition.PRONE));
    }

    /** Whether standing up would end the creature's Prone condition: nothing keeps it down beside its lying there. */
    boolean canBeStoodUpFrom(Combatant c) {
        return c.hasCondition(Condition.PRONE)
                && c.effects().active().stream().map(StatusEffects.ActiveEffect::spec)
                        .filter(effect -> effect.grants(Condition.PRONE)).allMatch(Effects::isLyingProne);
    }

    /** The creature stands up. */
    void standUp(Combatant c) {
        end(c, Effects::isLyingProne, ConditionChange.STOOD_UP);
    }

    // ---- holds ---------------------------------------------------------------------------------

    /**
     * End every hold that cannot go on. Asked whenever that may have changed: a creature has moved, has gained an
     * effect or has taken damage. A hold breaks when its holder is dead or Incapacitated or is farther away than it
     * reaches. Not in the seed; the 2024 rules as remembered: "The condition also ends if the grappler has the
     * Incapacitated condition or if the distance between the Grappled target and the grappler exceeds the grapple's
     * range." It ends as well when the creature held is gone, and when it drops to 0 Hit Points: the monster lets go of what no
     * longer fights (an assumption of this simulator).
     */
    void breakHolds() {
        ctx.roster().forEach(bearer -> end(bearer, effect -> isBroken(bearer, effect), ConditionChange.LET_GO));
    }

    /** Whether {@link #breakHolds} would end anything now. */
    boolean aHoldIsBroken() {
        return ctx.roster().any(bearer -> bearer.isHeld() && bearer.effects().holds().stream().anyMatch(effect -> !stillHolds(bearer, effect)));
    }

    private boolean isBroken(Combatant bearer, EffectSpec effect) {
        return effect.limits().hold() != null && !stillHolds(bearer, effect);
    }

    /** How many creatures this attack or action of {@code holder} holds. */
    long countHeldBy(Combatant holder, String name) {
        long[] held = {0};
        ctx.roster().forEach(c -> held[0] += c.effects().holds().stream()
                .anyMatch(e -> e.source().equals(holder.id()) && e.name().equals(name)) ? 1 : 0);
        return held[0];
    }

    /** The hold of a spell is never broken here: it ends with the concentration on the spell. */
    private boolean stillHolds(Combatant bearer, EffectSpec effect) {
        Limits.Hold hold = effect.limits().hold();
        return hold.bySpell() || bearer.isConscious() && !bearer.isAway() && ctx.roster().find(effect.source())
                .filter(holder -> !holder.dead() && !Conditions.isIncapacitated(holder))
                .filter(holder -> ctx.distanceFt(holder, bearer) <= hold.reachFt())
                .isPresent();
    }

    /**
     * {@code c} tries to break free of everything that holds it with one check, against the highest of the escape DCs.
     * Not in the seed; the 2024 rules as remembered: "A Grappled creature can use its action to make a Strength
     * (Athletics) or Dexterity (Acrobatics) check against the grapple's escape DC, ending the condition on itself on a
     * success." Returns whether it is free.
     */
    boolean escapes(Combatant c) {
        List<Limits.Hold> holds = c.effects().holds().stream().map(effect -> effect.limits().hold()).toList();
        int dc = holds.stream().mapToInt(Limits.Hold::escapeDc).max().orElseThrow();
        boolean free = rolls.escapes(c, dc, holds.stream().anyMatch(Limits.Hold::escapeAtDisadvantage),
                holds.stream().anyMatch(Limits.Hold::bySpell), holds.stream().anyMatch(hold -> !hold.bySpell()));
        if (free) {
            end(c, effect -> effect.limits().hold() != null, ConditionChange.ESCAPED);
        }
        return free;
    }

    /** Somebody wakes {@code c}: what is on it that ends so is over. */
    void wake(Combatant c) {
        end(c, effect -> effect.limits().endedBy().contains(Limits.EndedBy.WAKING), ConditionChange.WOKEN);
    }

    // ---- turns ---------------------------------------------------------------------------------

    /** The turn of {@code c} has come round, whatever state it is in. Returns whether an effect on anybody ended. */
    boolean turnStarts(Combatant c) {
        ctx.nextTurn(c);
        Ending now = Ending.startOfTurnOf(c.id());
        return endEverywhere(effect -> effect.spec().ending().equals(now));
    }

    /**
     * The turn of {@code c} is over, everything of it included. An effect that lasts to the end of the "next turn" of
     * {@code c} and was applied during this very turn goes on to the end of the one after. What {@code c} may take off itself at the
     * end of its turns comes last, when all else has ended that does ({@link SelfRestoration}). Returns whether an effect on anybody ended.
     */
    boolean turnEnds(Combatant c) {
        int thisTurn = ctx.moment();
        Ending ofItsTurn = Ending.endOfTurnOf(c.id());
        boolean ended = endEverywhere(effect -> effect.spec().ending().equals(Ending.END_OF_THIS_TURN)
                || effect.spec().ending().equals(ofItsTurn) && effect.since() != thisTurn);
        return SelfRestoration.afterTheTurnOf(c, this, ctx) || ended;
    }

    private boolean endEverywhere(Predicate<StatusEffects.ActiveEffect> which) {
        boolean[] any = {false};
        ctx.roster().forEach(bearer -> {
            for (StatusEffects.ActiveEffect effect : bearer.effects().active()) {
                if (which.test(effect)) {
                    end(bearer, effect, ConditionChange.ENDED);
                    any[0] = true;
                }
            }
        });
        return any[0];
    }

    /**
     * The end of a turn of {@code c}, for the effects on {@code c}, one after the other in the order they were applied:
     * it repeats the save of an effect that has one, a save like any other ({@link Rolls#save}), and one more of the
     * rounds an effect lasts is over. Effects of one name, from however many creatures, share one save
     * ({@link #repeatsOneSaveFor}).
     *
     * @param turn names the turn in the random stream the saves are rolled from, which all the saves of the turn share
     */
    void endOfTurnOf(Combatant c, String turn) {
        List<StatusEffects.ActiveEffect> active = c.effects().active();
        Set<String> asked = new HashSet<>();
        List<EffectSpec> toPay = new ArrayList<>();
        for (StatusEffects.ActiveEffect effect : active) {
            if (isSavedAgainstNow(effect) && asked.add(effect.spec().name())) {
                repeatsOneSaveFor(c, turn, active.stream()
                        .filter(other -> isSavedAgainstNow(other) && other.spec().name().equals(effect.spec().name())).toList())
                        .ifPresent(toPay::add);
            }
            if (effect.runsOut()) {
                end(c, effect, ConditionChange.ENDED);
            }
        }
        // Only when every save of the turn is made: what this costs may drop the creature and end effects on it.
        toPay.forEach(effect -> toll.accept(c, effect));
    }

    /**
     * Whether the save of an effect is repeated at the end of the turn that is going on: that of a first stage once, "at the end
     * of its next turn", which is not the end of a turn it came in.
     */
    private boolean isSavedAgainstNow(StatusEffects.ActiveEffect effect) {
        RepeatSave save = effect.spec().repeatSave();
        return save != null && (save.then() == null || effect.since() != ctx.moment());
    }

    /**
     * The bearer repeats one save for these effects of one name, against the highest of their DCs, and it counts for all of them: a
     * success ends them; with a failure those in their first stage are over, and one second stage comes in their place, that of
     * the highest DC among them. It has nothing to repeat in this turn. Not in the seed; the 2024 rules as remembered: "when two
     * or more game features have the same name, only the effects of one of them, the most potent one, apply while the
     * durations of the effects overlap."
     *
     * @return the effect whose failed save costs the bearer something; empty when nothing is to be paid
     */
    private Optional<EffectSpec> repeatsOneSaveFor(Combatant bearer, String turn, List<StatusEffects.ActiveEffect> ofOneName) {
        EffectSpec hardest = hardest(ofOneName).orElseThrow();
        RepeatSave save = hardest.repeatSave();
        String buffTag = "repeat:" + hardest.name() + ":" + hardest.source();
        SavingThrow again = SavingThrow.against(save.ability(), save.dc()).ofMagic(save.magical())
                .withAtStake(ofOneName.stream().flatMap(effect -> atStake(effect.spec()).stream()), bearer)
                .withDamageAtStake(costOfAFailure(bearer, save));
        if (rolls.save(turn, bearer, again, buffTag).success()) {
            ofOneName.stream().filter(effect -> effect.spec().repeatSave().endsOnSuccess())
                    .forEach(effect -> end(bearer, effect, ConditionChange.SAVED));
            return Optional.empty();
        }
        List<StatusEffects.ActiveEffect> firstStages = ofOneName.stream().filter(effect -> effect.spec().repeatSave().then() != null).toList();
        firstStages.forEach(effect -> end(bearer, effect, ConditionChange.ENDED));
        hardest(firstStages).ifPresent(effect -> apply(bearer, effect.repeatSave().then()));
        return save.onFailure() == null ? Optional.empty() : Optional.of(hardest);
    }

    /** How much the bearer may expect to take if it fails the save. */
    private static int costOfAFailure(Combatant bearer, RepeatSave save) {
        RepeatSave.Toll cost = save.onFailure();
        return cost == null ? 0 : DamageApplier.wouldDeal(bearer, Damage.of(cost.type(), (int) cost.dice().mean()));
    }

    /**
     * What a failure of the save that an effect repeats leaves its bearer with: its second stage, the first being over either way, or
     * the effect itself when a success would end it. So nobody spends more on the repeated save than on the first, which was about the
     * same.
     */
    private static Optional<Burden> atStake(EffectSpec effect) {
        RepeatSave save = effect.repeatSave();
        if (save.then() != null) {
            return Optional.of(save.then().burden());
        }
        return save.endsOnSuccess() ? Optional.of(effect.burden()) : Optional.empty();
    }

    /** The effect with the highest DC, the first of equal ones. */
    private static Optional<EffectSpec> hardest(List<StatusEffects.ActiveEffect> some) {
        return Picks.firstMax(some, effect -> effect.spec().repeatSave().dc()).map(StatusEffects.ActiveEffect::spec);
    }
}
