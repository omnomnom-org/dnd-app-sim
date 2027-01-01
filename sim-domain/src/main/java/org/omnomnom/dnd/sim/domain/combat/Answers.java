package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Optional;
import java.util.function.Supplier;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;

/**
 * The Reactions of creatures to damage that opponents have just done them ({@link Feature#strikesBack}).
 *
 * <p>Such a Reaction comes after what it answers: an attack with all it does beyond its damage, a breath or a spell with
 * everybody it catches, and the event that tells of it. So whoever makes one of those makes it {@link #after within this},
 * and those who were hurt answer in the order in which they were. Damage that comes by no such way is answered at once.
 * What is dealt in answer is not answered.
 *
 * <p>From {@link StrikeBack#SHIELD_KEPT_FROM_LEVEL} on, a creature that can still cast a Shield keeps its Reaction for that:
 * whoever strikes back after one hit has nothing to put up against the next.
 */
final class Answers {

    private record Hurt(Combatant who, Combatant by) {}

    private final FightContext ctx;
    private final Rolls rolls;
    private final DamageApplier applier;
    private final Deque<Hurt> waiting = new ArrayDeque<>();
    /** How many uses are under way, one inside another. */
    private int underWay;
    private boolean answering;

    Answers(FightContext ctx, Rolls rolls, DamageApplier applier) {
        this.ctx = ctx;
        this.rolls = rolls;
        this.applier = applier;
    }

    /** {@code who} has taken damage from {@code by}, and what follows the damage is done. */
    void hurt(Combatant who, Combatant by) {
        if (!answering && who.side() != by.side()) {
            waiting.add(new Hurt(who, by));
            if (underWay == 0) {
                answer();
            }
        }
    }

    /** Carry out {@code use}, and then let those answer whom it has hurt. */
    <T> T after(Supplier<T> use) {
        underWay++;
        T made;
        try {
            made = use.get();
        } finally {
            underWay--;
        }
        if (underWay == 0) {
            answer();
        }
        return made;
    }

    /** {@link #after(Supplier)} for a use that gives nothing back. */
    void after(Runnable use) {
        after(() -> {
            use.run();
            return Boolean.TRUE;
        });
    }

    private void answer() {
        answering = true;
        try {
            while (!waiting.isEmpty()) {
                answer(waiting.remove());
            }
        } finally {
            answering = false;
        }
    }

    /**
     * The first way {@code hurt} has of striking back, if it has its Reaction to spare and the other is still there. Nobody strikes
     * back at whoever has charmed them: "You can't attack the charmer or target the charmer with damaging abilities or magical
     * effects."
     */
    private void answer(Hurt hurt) {
        Combatant self = hurt.who();
        Combatant source = hurt.by();
        boolean keptForShield = self.level() >= StrikeBack.SHIELD_KEPT_FROM_LEVEL && HitReactions.hasAWardAtHand(self);
        boolean spare = Conditions.canReact(self) && ctx.reactions().available(self) && !keptForShield;
        if (source.dead() || source.isAway() || self.isCharmedBy(source) || !spare) {
            return;
        }
        int distanceFt = ctx.distanceFt(self, source);
        for (Feature f : self.features()) {
            Optional<StrikeBack> back = f.strikesBack(self, source, distanceFt);
            if (back.isPresent()) {
                strike(self, source, f, back.get());
                return;
            }
        }
    }

    private void strike(Combatant self, Combatant source, Feature feature, StrikeBack back) {
        ctx.reactions().spend(self);
        String label = self.id() + ":" + feature.id() + ":back:" + source.id();
        Damage rolled = Damage.of(back.type(), back.dice().roll(ctx.rng().stream(label)))
                .less(rolls.offDamage(self, back.name()));
        boolean madeItsSave = false;
        if (back.save() != null) {
            SavingThrow asked = SavingThrow.against(back.save(), back.dc()).ofMagic(true)
                    .withDamageAtStake(DamageApplier.wouldDeal(source, rolled));
            boolean saved = rolls.save(label + Rolls.SAVE_SUFFIX, source, asked, label).success();
            madeItsSave = saved;
            rolled = rolled.afterSave(saved, back.halfOnSuccess(), back.halfOnSuccess() && source.evades(back.save()));
        }
        boolean saved = madeItsSave;
        Damage taken = rolled;
        Dealt dealt = ctx.under(self.id(), back.name(), true, () -> {
            if (saved) {
                ctx.saved(self.id(), source.id());
            }
            return applier.deal(self, source, taken);
        });
        ctx.log(new CombatEvent.AbilityUse(
                self.id(), back.name(), CombatEvent.AbilityUse.REACTION, 1, dealt.damage(), dealt.taken()));
    }
}
