package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntBinaryOperator;
import java.util.function.Supplier;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.ConditionChange;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;

/**
 * What damage does to a creature, whatever dealt it, and what losing Hit Points without damage does. All damage of a fight lands here ({@link #land}): what the creature's
 * defenses leave of each component of it, and the Hit Points it costs. Then what follows ({@link #settle}): the Down and
 * Death events, the death saves a creature at 0 Hit Points fails by it, the killer's on-kill features, and what the damage
 * does to the effects on the target, to its concentration and to whoever was concentrating on something that held it; and what
 * hid whoever dealt it is over.
 */
final class DamageApplier {

    private final FightContext ctx;
    private final Rolls rolls;
    private final Concentration concentration;
    private final Effects effects;
    private final HitReactions reactions;
    private final Answers answers;
    private Consumer<Combatant> atDeath = dead -> {};

    DamageApplier(FightContext ctx, Rolls rolls, Concentration concentration, Effects effects) {
        this.ctx = ctx;
        this.rolls = rolls;
        this.concentration = concentration;
        this.effects = effects;
        this.reactions = new HitReactions(ctx, effects);
        this.answers = new Answers(ctx, rolls, this);
    }

    /** What to do last when damage has killed a creature. What that sets off deals damage itself, so it is told afterwards. */
    void atDeath(Consumer<Combatant> what) {
        this.atDeath = what;
    }

    Concentration concentration() {
        return concentration;
    }

    /** {@code attacker} has made an attack roll, which is over for what hid it, whether or not it hits. */
    void rolledAgainstBy(Combatant attacker) {
        concentration.afterADeedOf(attacker);
    }

    /** What those who are hurt do about it afterwards. */
    Answers answers() {
        return answers;
    }

    /** Carry out {@code use}, and then let those answer whom it has hurt. */
    <T> T answered(Supplier<T> use) {
        return answers.after(use);
    }

    /** What the target of an attack roll does about a hit. */
    HitReactions reactions() {
        return reactions;
    }

    /**
     * Damage that has landed on a creature and is to be followed up.
     *
     * @param wasConscious the creature's state before the damage
     * @param dealt the damage after its defenses, whether Temporary Hit Points soaked it up or not
     * @param absorbed the damage it takes nothing of and regains as Hit Points
     * @param stands how it tried to stay up, in the order tried, if this would have brought it to 0 Hit Points and it could
     *     try; none but the last can have worked
     */
    record Landed(boolean wasConscious, DamageOutcome outcome, int dealt, int absorbed, List<Stand> stands) {

        Dealt toDealt() {
            return new Dealt(dealt, outcome.taken());
        }
    }

    /** A try against dropping. A creature that stays up by it has lost all but one of its Hit Points. */
    record Stand(LastStand by, boolean staysUp) {}

    /** What the damage would come to on {@code target}, after its defenses. Nothing lands. */
    static int wouldDeal(Combatant target, Damage damage) {
        int dealt = 0;
        for (Damage.Component component : damage.components()) {
            if (!target.absorbs(component.type())) {
                dealt += DamageMitigation.applyResponse(component.amount(), target.damageResponseFor(component.type()));
            }
        }
        return dealt;
    }

    /** The damage lands and is followed up at once: that of a spell or of a save action. */
    Dealt deal(Combatant source, Combatant target, Damage damage) {
        return followUp(source, target, landWithoutHit(source, target, damage));
    }

    /**
     * Damage that no hit of an attack roll brings lands, of which the target may take less with its Reaction. Nothing is logged
     * and nothing follows yet ({@link #followUp}).
     */
    Landed landWithoutHit(Combatant source, Combatant target, Damage damage) {
        return land(target, damage, (hit, left) -> reactions.lessened(target, source, damage, hit, left));
    }

    /** Follow up damage of a spell or a save action that has landed: nothing follows damage of which nothing was left. */
    Dealt followUp(Combatant source, Combatant target, Landed landed) {
        if (landed.dealt() > 0 || landed.absorbed() > 0) {
            settle(source, target, landed);
        }
        return landed.toDealt();
    }

    /**
     * {@code target} loses Hit Points without taking damage: nothing that reduces damage or that damage sets off has a part in it,
     * and dropping to 0 is dropping. What it lost is all that it was dealt.
     */
    Dealt drain(Combatant source, Combatant target, int amount) {
        boolean wasConscious = target.isConscious();
        List<Stand> stands = wasConscious && amount >= target.hp() ? standsOf(target, amount, Set.of(), false) : List.of();
        DamageOutcome outcome = target.loseHitPoints(staysUp(stands) ? target.hp() - 1 : amount);
        settle(source, target, new Landed(wasConscious, outcome, 0, 0, stands));
        return new Dealt(outcome.hpLost(), outcome.hpLost());
    }

    /** {@code target} dies outright, of no damage, so nothing that keeps a creature up against damage is asked. */
    Dealt kill(Combatant source, Combatant target) {
        boolean wasConscious = target.isConscious();
        DamageOutcome outcome = target.kill();
        settle(source, target, new Landed(wasConscious, outcome, 0, 0, List.of()));
        return new Dealt(outcome.hpLost(), outcome.hpLost());
    }

    /**
     * The damage lands: each component is reduced by the target's response to its type, its features hear of what is left,
     * and it loses that many Hit Points at once. A component it absorbs does nothing here. Nothing is logged: a weapon
     * attack logs its own event first, and then has the damage followed up.
     */
    Landed land(Combatant target, Damage damage) {
        return land(target, damage, (hit, left) -> 0);
    }

    /** The same for the damage of an attack roll that hit, of which the target may take less with its Reaction. */
    Landed landHit(Combatant attacker, Combatant target, Damage damage) {
        return land(target, damage, (hit, left) -> reactions.blunted(target, attacker, damage, hit, left));
    }

    /**
     * @param reaction what the target takes off the damage before its defenses: it is given what its defenses do not stop
     *     altogether, and what they would leave of the whole
     */
    private Landed land(Combatant target, Damage damage, IntBinaryOperator reaction) {
        int absorbed = 0;
        int afterDefenses = 0;
        Map<DamageType, Integer> taken = new EnumMap<>(DamageType.class);
        // What the defenses do not stop altogether, which is what a Reaction can take something off.
        List<Damage.Component> felt = new ArrayList<>();
        for (Damage.Component component : damage.components()) {
            DamageType type = component.type();
            if (target.absorbs(type)) {
                absorbed += component.amount();
                continue;
            }
            DamageResponse response = target.damageResponseFor(type);
            if (response != DamageResponse.IMMUNE) {
                felt.add(component);
            }
            int amount = DamageMitigation.applyResponse(component.amount(), response);
            afterDefenses += amount;
            if (amount > 0) {
                taken.merge(type, amount, Integer::sum);
            }
        }
        int off = reaction.applyAsInt(felt.stream().mapToInt(Damage.Component::amount).sum(), afterDefenses);
        int dealt = off == 0 ? afterDefenses : afterDefenses(target, felt, off);
        if (dealt > 0) {
            taken.forEach(target::noteDamage);
        }
        boolean wasConscious = target.isConscious();
        int left = target.hp() + target.tempHp();
        List<Stand> stands = wasConscious && dealt >= left ? standsOf(target, dealt, taken.keySet(), damage.critical()) : List.of();
        int lost = staysUp(stands) ? left - 1 : dealt;
        return new Landed(wasConscious, target.takeDamage(lost, damage.critical()), dealt, absorbed, stands);
    }

    /**
     * What the defenses leave of the damage once {@code off} points are off it, taken from the components in their order.
     *
     * @param felt the components that the defenses do not stop altogether
     */
    private static int afterDefenses(Combatant target, List<Damage.Component> felt, int off) {
        int toTake = off;
        int sum = 0;
        for (Damage.Component component : felt) {
            int taken = Math.min(toTake, component.amount());
            toTake -= taken;
            sum += DamageMitigation.applyResponse(component.amount() - taken, target.damageResponseFor(component.type()));
        }
        return sum;
    }

    /**
     * How a creature that this would bring to 0 Hit Points tries to stay up: by its features in their order, until one of
     * them works. A feature that asks for no save rolls nothing.
     */
    private List<Stand> standsOf(Combatant target, int dealt, Set<DamageType> types, boolean critical) {
        List<Stand> stands = new ArrayList<>();
        for (Feature f : target.features()) {
            Optional<LastStand> by = f.saveAgainstDropping(target, dealt, types, critical);
            if (by.isPresent()) {
                boolean up = !by.get().needsSave() || saves(target, f.id(), by.get().dc());
                stands.add(new Stand(by.get(), up));
                if (up) {
                    return stands;
                }
            }
        }
        return stands;
    }

    private boolean saves(Combatant target, String featureId, int dc) {
        String label = target.id() + ":" + featureId;
        return rolls.save(label + Rolls.SAVE_SUFFIX, target, SavingThrow.against(Ability.CON, dc), label).success();
    }

    private static boolean staysUp(List<Stand> stands) {
        return stands.stream().anyMatch(Stand::staysUp);
    }

    /**
     * What the log says of a save against dropping, and the Hit Points that a creature has by it: from the one it has kept they rise
     * to that. It does not regain them, so nothing that keeps it from healing is in the way.
     */
    private void standUp(Combatant target, Stand stand) {
        if (stand.by().name() != null) {
            ctx.log(CombatEvent.AbilityUse.harmless(target.id(), stand.by().name(), CombatEvent.AbilityUse.NO_COST));
        }
        int rise = stand.staysUp() ? stand.by().hitPoints() - target.hp() : 0;
        if (rise > 0) {
            target.setHp(stand.by().hitPoints());
            ctx.restored(target.id(), stand.by().shown(), rise, false);
            ctx.log(new CombatEvent.Heal(target.id(), target.id(), rise));
        }
    }

    /**
     * Follow up damage that has landed: log how the target stood against dropping, Down, each death save failed because of it, and Death;
     * notify the source's features of a kill, if that was an opponent; end what damage ends on the target; and settle the target's
     * concentration. A creature that dropped or died stops concentrating at once and rolls nothing; one that still
     * stands makes its save. One that still stands also regains what it absorbed: the damage it did take comes first. Last
     * comes what happens when the target dies.
     */
    void settle(Combatant source, Combatant target, Landed landed) {
        DamageOutcome outcome = landed.outcome();
        int dealt = landed.dealt();
        ctx.hurt(source.id(), target.id(), outcome.hpLost(), landed.wasConscious() && outcome.dropped(), outcome.died());
        landed.stands().forEach(stand -> standUp(target, stand));
        if (landed.absorbed() > 0 && target.isConscious()) {
            regain(target, landed.absorbed());
        }
        if (landed.wasConscious() && outcome.dropped()) {
            ctx.log(new CombatEvent.Down(target.id()));
            fireOnKill(source, target);
        }
        for (int failure = 0; failure < outcome.deathSaveFailures(); failure++) {
            ctx.log(CombatEvent.DeathSave.failedByDamage(target.id()));
        }
        if (outcome.died()) {
            ctx.log(new CombatEvent.Death(target.id()));
        }
        // Damage wakes a creature from whatever damage ends (Hypnotic Pattern), before its own concentration is asked.
        boolean freed = dealt > 0 && effects.end(target, effect -> effect.limits().endsOnDamage(), ConditionChange.DAMAGE);
        effects.breakHolds(); // a creature that dropped or died neither holds nor is held
        concentration.afterItCannotAct(target);
        concentration.saveAgainstDamage(target, dealt);
        if (dealt > 0 && source != target) {
            concentration.afterADeedOf(source);
        }
        if (freed || outcome.died()) {
            concentration.settle();
        }
        if (outcome.died()) {
            atDeath.accept(target);
        }
        if (dealt > 0) {
            answers.hurt(target, source);
        }
    }

    private void regain(Combatant target, int amount) {
        int healed = effects.restore(target, amount, "Absorption");
        if (healed > 0) {
            ctx.log(new CombatEvent.Heal(target.id(), target.id(), healed));
        }
    }

    /** Notify the killer's features that it dropped {@code victim}, an opponent (Warlock Dark One's Blessing: "an enemy"). */
    private void fireOnKill(Combatant killer, Combatant victim) {
        if (killer.side() == victim.side()) {
            return;
        }
        for (Feature f : killer.features()) {
            f.onKill(killer, victim);
        }
    }
}
