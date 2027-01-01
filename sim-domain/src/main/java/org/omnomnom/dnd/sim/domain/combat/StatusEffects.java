package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/**
 * The effects and buffs on one creature, and the conditions they come to. A creature has a condition exactly while an
 * effect on it grants it: the conditions are worked out from the effects and never set beside them. Implicit
 * conditions (unconscious at 0 HP, exhaustion) stay with {@link Combatant}.
 *
 * <p>This is the state alone. During a fight only {@link Effects} changes it, which also logs what it comes to; what
 * waits for an attack roll, which no condition comes of, is used up by the roll ({@link Rolls#attackCircumstances}).
 *
 * <p>Something may keep a condition from the creature for now: a feature of its own, or the aura of an ally that it stands in
 * ({@link Combatant#isImmuneTo}). While that is so the condition does not come upon it, and one that is there already "has no effect":
 * the creature is asked as if it had not got it, nor anything that comes with it. The effect runs on all the same, and is
 * felt again once nothing keeps it off any more. So every question here is about what is felt, but for those that ask
 * what is there ({@link #isThere}).
 */
final class StatusEffects {

    private static final int CELL_FT = 5;

    /** The moment of an effect that was there before the fight's first turn. */
    static final int BEFORE_THE_FIRST_TURN = -1;

    /** Granted by the effects below; kept so that asking costs nothing. */
    private final Set<Condition> conditions = EnumSet.noneOf(Condition.class);
    /** Those of them that an effect gives only as long as another condition of its own is felt ({@link Limits#hangsOn}). */
    private final Set<Condition> hanging = EnumSet.noneOf(Condition.class);
    /** Whether the creature is just being asked if it feels one of those. */
    private boolean asksWhatHangs;
    private Set<Condition> immunities;
    /** Whether something keeps the condition from the creature now, beside its nature: asked each time, for it comes and goes with a step. */
    private final Predicate<Condition> keptOff;
    /** In the order they were applied, which is the order their repeat saves are rolled in (one for all of one name). */
    private final List<ActiveEffect> active = new ArrayList<>();
    private final List<ActiveBuff> buffs = new ArrayList<>();

    /** @param immunities the conditions this creature can never have */
    StatusEffects(Set<Condition> immunities) {
        this(immunities, condition -> false);
    }

    /** @param keptOff whether something keeps the condition from the creature now, beside those immunities */
    StatusEffects(Set<Condition> immunities, Predicate<Condition> keptOff) {
        this.immunities = immunities;
        this.keptOff = keptOff;
    }

    /** One effect in force. */
    static final class ActiveEffect {

        /** What is left of it: a condition can be taken out of it ({@link #reduce}). */
        private EffectSpec spec;
        private final int since;
        private int roundsLeft;

        private ActiveEffect(EffectSpec spec, int since) {
            this.spec = spec;
            this.since = since;
            this.roundsLeft = spec.ending() instanceof Ending.Rounds(int count) ? count : Integer.MAX_VALUE;
        }

        EffectSpec spec() {
            return spec;
        }

        /** The moment of the fight it was applied in ({@link FightContext#moment}). */
        int since() {
            return since;
        }

        /** One of the bearer's turns has ended: whether the effect ends with it. Only {@link Ending.Rounds} counts. */
        boolean runsOut() {
            if (spec.ending() instanceof Ending.Rounds) {
                roundsLeft--;
            }
            return roundsLeft <= 0;
        }
    }

    boolean has(Condition c) {
        return conditions.contains(c) && (!hanging.contains(c) || feelsWhatHangs(c)) && !keptOff.test(c);
    }

    /**
     * Whether an effect gives the condition that is felt: one that hangs on another condition is not while something keeps that off. That
     * may be the aura of the creature itself, which works only while it can act and so asks here again: then the condition stands,
     * for an aura that is out does not come back by itself.
     */
    private boolean feelsWhatHangs(Condition c) {
        if (asksWhatHangs) {
            return true;
        }
        asksWhatHangs = true;
        try {
            return any(e -> e.grants(c));
        } finally {
            asksWhatHangs = false;
        }
    }

    /**
     * Whether the creature cannot have the condition now: by its nature, since something keeps it off, or since it is Petrified. The seed,
     * Petrified: "Poison Immunity. You have Immunity to the Poisoned condition." What poisoned it before stays: a creature of stone does
     * nothing that it could hinder.
     */
    boolean isImmuneTo(Condition c) {
        return immunities.contains(c) || c == Condition.POISONED && has(Condition.PETRIFIED) || keptOff.test(c);
    }

    /** From now on these are the conditions the creature can never have: it has taken the form of a Beast or left it. */
    void immuneTo(Set<Condition> conditions) {
        immunities = conditions;
    }

    /** The conditions the effects grant that are felt, without the implicit unconscious / exhaustion the facade adds. */
    Set<Condition> baseConditions() {
        if (conditions.isEmpty() || conditions.stream().allMatch(this::has)) {
            return Collections.unmodifiableSet(conditions);
        }
        Set<Condition> felt = copyOf(conditions);
        felt.removeIf(c -> !has(c));
        return felt;
    }

    /** Whether an effect grants the condition, felt or not. */
    boolean isGiven(Condition c) {
        return conditions.contains(c);
    }

    /**
     * Put an effect on the creature, without the conditions it is immune to; an effect of which nothing is left is not
     * applied, nor is a second wound of a kind that a creature has one of. The same effect come again replaces the one that is there and has its ending afresh.
     *
     * @param moment the moment of the fight it is applied in
     * @return the conditions the creature did not have before
     */
    Set<Condition> apply(EffectSpec spec, int moment) {
        Set<Condition> before = copyOf(conditions);
        felt(spec).ifPresent(felt -> {
            active.removeIf(a -> a.spec.isTheSameAs(felt));
            active.add(new ActiveEffect(felt, moment));
            workOutConditions();
        });
        return without(conditions, before);
    }

    /** Whether anything of the effect is left for this creature: after its condition immunities, and with the wound it has already. */
    boolean takes(EffectSpec spec) {
        return felt(spec).isPresent();
    }

    private Optional<EffectSpec> felt(EffectSpec spec) {
        Limits.Ongoing ongoing = spec.limits().ongoing();
        boolean hasTheWound = ongoing != null && ongoing.wound() != null
                && isThere(e -> e.limits().ongoing() != null && ongoing.wound().equals(e.limits().ongoing().wound()));
        return hasTheWound ? Optional.empty() : spec.against(this::isImmuneTo);
    }

    /** The effects in force, in the order they were applied; a copy, so that they can be ended while going through it. */
    List<ActiveEffect> active() {
        return active.isEmpty() ? List.of() : List.copyOf(active);
    }

    /** End one effect. Returns the conditions the creature no longer has: those that no other effect grants. */
    Set<Condition> end(ActiveEffect effect) {
        Set<Condition> before = copyOf(conditions);
        active.remove(effect);
        workOutConditions();
        return without(before, conditions);
    }

    /**
     * An effect goes on with this in the place of what it was: a condition has been taken out of it. Returns the conditions the
     * creature no longer has.
     */
    Set<Condition> reduce(ActiveEffect effect, EffectSpec left) {
        Set<Condition> before = copyOf(conditions);
        effect.spec = left;
        workOutConditions();
        return without(before, conditions);
    }

    /**
     * End what was put on this creature during a fight, and what it sustains by its own concentration ({@code bearerId}
     * is its id). What else it had before its first fight stays.
     */
    void endAllOfTheFight(String bearerId) {
        active.removeIf(effect -> effect.since != BEFORE_THE_FIRST_TURN || bearerId.equals(effect.spec.concentrationOwner()));
        workOutConditions();
    }

    private void workOutConditions() {
        conditions.clear();
        hanging.clear();
        for (ActiveEffect a : active) {
            conditions.addAll(a.spec.conditions());
            if (a.spec.limits().hangsOn() != null) {
                hanging.addAll(a.spec.conditions());
            }
        }
    }

    private static Set<Condition> copyOf(Set<Condition> some) {
        Set<Condition> out = EnumSet.noneOf(Condition.class);
        out.addAll(some);
        return out;
    }

    private static Set<Condition> without(Set<Condition> some, Set<Condition> others) {
        Set<Condition> out = copyOf(some);
        out.removeAll(others);
        return out;
    }

    // ---- what the effects come to --------------------------------------------------------------

    /** Whether {@code of} holds for what is felt of one of the effects. */
    private boolean any(Predicate<EffectSpec> of) {
        if (active.isEmpty()) { // asked of everybody at every step, and mostly there are none: no iterator for those
            return false;
        }
        for (ActiveEffect a : active) {
            if (of.test(a.spec) && isFelt(a.spec, of)) {
                return true;
            }
        }
        return false;
    }

    /** The same of an effect whether anything of it is felt or not. */
    private boolean isThere(Predicate<EffectSpec> of) {
        for (ActiveEffect a : active) {
            if (of.test(a.spec)) {
                return true;
            }
        }
        return false;
    }

    /** Whether what holds for an effect holds as well for what is left of it once the conditions that are kept off are out of it. */
    private boolean isFelt(EffectSpec effect, Predicate<EffectSpec> of) {
        return effect.conditions().isEmpty() || effect.against(keptOff).filter(of).isPresent();
    }

    /** Those of the effects that {@code of} holds for. Mostly there are none, and every step of every walk asks. */
    private List<EffectSpec> all(Predicate<EffectSpec> of) {
        return any(of) ? active.stream().map(ActiveEffect::spec).filter(e -> of.test(e) && isFelt(e, of)).toList() : List.of();
    }

    private static boolean incapacitates(EffectSpec effect) {
        return !Collections.disjoint(effect.conditions(), Conditions.INCAPACITATING);
    }

    /** Whether an effect that damage would end keeps this creature from acting. */
    boolean heldUntilDamaged() {
        return any(e -> e.limits().endsOnDamage() && incapacitates(e));
    }

    /** Whether an effect is on this creature that somebody else can end by waking it. */
    boolean canBeWoken() {
        return any(e -> e.limits().endedBy().contains(Limits.EndedBy.WAKING));
    }

    /** Whether the creature is Petrified by something that nothing of a fight ends: no time, no save. */
    boolean isStoneForGood() {
        return has(Condition.PETRIFIED)
                && any(e -> e.grants(Condition.PETRIFIED) && e.ending().equals(Ending.OPEN) && e.repeatSave() == null);
    }

    /** Whether an effect keeps the creature somewhere else. */
    boolean isAway() {
        return any(e -> e.limits().away());
    }

    /** Whether an effect of the creature of that id makes this one Charmed. */
    boolean charmedBy(String sourceId) {
        return has(Condition.CHARMED) && any(e -> e.grants(Condition.CHARMED) && e.source().equals(sourceId));
    }

    /** The source ids of the effects that stop this creature acting (may repeat). */
    List<String> controlSources() {
        return sourcesOf(StatusEffects::takesTheTurn);
    }

    /** The name of the newest effect of that source which stops this creature acting. */
    Optional<String> takerOfTheTurn(String source) {
        return all(e -> e.source().equals(source) && takesTheTurn(e)).stream().map(EffectSpec::name).reduce((older, newer) -> newer);
    }

    /** Whether the effect costs its bearer its turn: it cannot act, or it does as it was bidden. */
    static boolean takesTheTurn(EffectSpec effect) {
        return incapacitates(effect) || effect.limits().compulsion() == Limits.Compulsion.GROVEL;
    }

    /** Whether an effect takes the creature's turns, or makes it run on them, that would no longer if the condition were out of it. */
    boolean losesItsTurnsBy(Condition c) {
        return isThere(e -> costsTheTurns(e) && e.against(c::equals).filter(StatusEffects::costsTheTurns).isEmpty());
    }

    private static boolean costsTheTurns(EffectSpec effect) {
        return takesTheTurn(effect) || effect.limits().compulsion() == Limits.Compulsion.FLIGHT;
    }

    /** The effects that make the creature do this on its turns, in the order they were applied. */
    List<EffectSpec> compelling(Limits.Compulsion what) {
        return all(e -> e.limits().compulsion() == what);
    }

    /** Whether an effect grants the condition only until its bearer does something: attacks, hurts somebody or casts a spell. */
    boolean lastsUntilADeed(Condition c) {
        return any(e -> e.grants(c) && e.limits().endedBy().contains(Limits.EndedBy.OWN_DEED));
    }

    /** The source ids of the effects that grant the condition (may repeat). */
    List<String> sourcesOf(Condition c) {
        return sourcesOf(e -> e.grants(c));
    }

    private List<String> sourcesOf(Predicate<EffectSpec> of) {
        return all(of).stream().map(EffectSpec::source).toList();
    }

    /**
     * What the effects leave of a Speed of {@code speedFt}: nothing when one of them makes it 0, else half of it,
     * rounded down to a whole cell, when any halves it, less what each slower one takes; never below 0. Of effects of one
     * name, from however many creatures, only the worst counts. Not in the seed; the 2024 rules as remembered: "when two
     * or more game features have the same name, only the effects of one of them, the most potent one, apply while the
     * durations of the effects overlap."
     */
    int slowed(int speedFt) {
        if (active.isEmpty()) {
            return speedFt; // nearly always, and every walk that is looked for asks
        }
        if (any(e -> e.limits().speed().equals(Limits.Speed.ZERO))) {
            return 0;
        }
        int left = any(e -> e.limits().speed().equals(Limits.Speed.HALVED)) ? speedFt / 2 / CELL_FT * CELL_FT : speedFt;
        Map<String, Integer> slower = new HashMap<>();
        for (EffectSpec effect : all(e -> e.limits().speed() instanceof Limits.Speed.Slower)) {
            if (effect.limits().speed() instanceof Limits.Speed.Slower(int ft)) {
                slower.merge(effect.name(), ft, Math::max);
            }
        }
        for (int ft : slower.values()) {
            left -= ft;
        }
        return Math.max(0, left);
    }

    /** The effects that cost the creature something at the start of its turns. */
    Collection<EffectSpec> ongoing() {
        return mostPotent(e -> e.limits().ongoing() == null ? null : e.limits().ongoing().dice());
    }

    /** The effects that take something off its attack rolls and ability checks. */
    Collection<EffectSpec> lesseningAttacksAndChecks() {
        return mostPotent(e -> e.limits().penalties().attacksAndChecks());
    }

    /** The effects that take something off its damage rolls. */
    Collection<EffectSpec> lesseningDamage() {
        return mostPotent(e -> e.limits().penalties().damage());
    }

    /**
     * The effects that have such dice, in the order they were applied: of those of one name, from however many creatures, only
     * the most potent one, as with {@link #slowed}.
     */
    private Collection<EffectSpec> mostPotent(Function<EffectSpec, Dice> dice) {
        if (active.isEmpty()) {
            return List.of(); // nearly always: every attack roll and every damage roll asks, and whoever weighs an attack
        }
        List<EffectSpec> having = all(e -> dice.apply(e) != null);
        if (having.size() < 2) {
            return having;
        }
        Map<String, EffectSpec> byName = new LinkedHashMap<>();
        for (EffectSpec effect : having) {
            byName.merge(effect.name(), effect, (one, other) -> dice.apply(other).mean() > dice.apply(one).mean() ? other : one);
        }
        return byName.values();
    }

    /** How much the effects take off the creature's Armor Class: of those of one name only the worst counts, as with {@link #slowed}. */
    int acPenalty() {
        List<EffectSpec> having = all(e -> e.limits().penalties().ac() > 0);
        if (having.isEmpty()) {
            return 0;
        }
        Map<String, Integer> lower = new HashMap<>();
        for (EffectSpec effect : having) {
            lower.merge(effect.name(), effect.limits().penalties().ac(), Math::max);
        }
        return lower.values().stream().mapToInt(Integer::intValue).sum();
    }

    /** Whether an effect gives the saves to keep its concentration Disadvantage. */
    boolean hindersConcentration() {
        return any(e -> e.limits().penalties().concentration());
    }

    /** Whether an effect gives the creature's D20 Tests with Strength Disadvantage. */
    boolean hindersStrength() {
        return any(e -> e.limits().penalties().strength());
    }

    /** Whether something is on the creature that the creature of that id has put there with what it knows by that name. */
    boolean isUnder(String sourceId, String name) {
        return isThere(e -> e.source().equals(sourceId) && e.name().equals(name));
    }

    /** Whether something that goes by that name is on the creature, whoever has put it there. */
    boolean isUnderAny(String name) {
        return isThere(e -> e.name().equals(name));
    }

    /** Whether an effect takes the creature's Reactions. */
    boolean takesReactions() {
        return any(e -> e.limits().noReactions());
    }

    /** Whether an effect keeps the creature from casting spells. */
    boolean barsSpells() {
        return any(e -> e.limits().noSpells());
    }

    /** Whether an effect keeps the creature from regaining Hit Points. */
    boolean keepsFromHealing() {
        return any(e -> e.limits().noHealing());
    }

    /** Whether an effect leaves the creature one of its action and its Bonus Action on a turn, not both. */
    boolean leavesActionOrBonus() {
        return any(e -> e.limits().actionOrBonus());
    }

    /** The effects that hold the creature. */
    List<EffectSpec> holds() {
        return all(e -> e.limits().hold() != null);
    }

    /** Whether the creature of that id holds this one. */
    boolean heldBy(String sourceId) {
        return any(e -> e.limits().hold() != null && e.source().equals(sourceId));
    }

    /** Whether {@code sourceId} holds the creature in a way that keeps it from aiming the attack of that name at it. */
    boolean sparesFrom(String sourceId, String attackName) {
        return any(e -> e.limits().hold() != null && e.source().equals(sourceId) && attackName.equals(e.limits().hold().sparedFrom()));
    }

    /** What waits for the next attack roll this creature makes. The roll is being made: it is used up. */
    Circumstances takeForOwnAttack() {
        Circumstances own = Circumstances.advantageIf(waits(Limits.NextAttack.OWN_WITH_ADVANTAGE))
                .and(Circumstances.disadvantageIf(waits(Limits.NextAttack.OWN_WITH_DISADVANTAGE)));
        active.removeIf(a -> a.spec.limits().nextAttack() == Limits.NextAttack.OWN_WITH_ADVANTAGE
                || a.spec.limits().nextAttack() == Limits.NextAttack.OWN_WITH_DISADVANTAGE);
        return own;
    }

    /**
     * What waits for the next attack roll against this creature, and for the next one that {@code attackerId} makes against it. That one
     * is making the roll: it is used up.
     */
    Circumstances takeForAttackBy(String attackerId) {
        boolean waits = active.removeIf(a -> switch (a.spec.limits().nextAttack()) {
            case AGAINST_IT_WITH_ADVANTAGE -> true;
            case FROM_ITS_SOURCE_WITH_ADVANTAGE -> a.spec.source().equals(attackerId);
            case NOTHING, OWN_WITH_ADVANTAGE, OWN_WITH_DISADVANTAGE -> false;
        });
        return Circumstances.advantageIf(waits);
    }

    private boolean waits(Limits.NextAttack what) {
        return any(e -> e.limits().nextAttack() == what);
    }

    /** Whether an effect or a buff on this creature is sustained by {@code casterId}'s concentration. */
    boolean sustainedBy(String casterId) {
        for (ActiveBuff b : buffs) {
            if (casterId.equals(b.spec.concentrationOwner())) {
                return true;
            }
        }
        return isThere(e -> casterId.equals(e.concentrationOwner()));
    }

    // ---- buffs ---------------------------------------------------------------------------------

    /** Apply (or refresh) a beneficial buff for a duration. Re-applying the same buff refreshes it (2024 rule). */
    void applyBuff(BuffSpec spec) {
        ActiveBuff buff = new ActiveBuff(spec);
        for (int i = 0; i < buffs.size(); i++) {
            if (buffs.get(i).spec.id().equals(spec.id())) {
                buffs.set(i, buff);
                return;
            }
        }
        buffs.add(buff);
    }

    boolean hasBuff(String id) {
        for (ActiveBuff b : buffs) {
            if (b.spec.id().equals(id)) {
                return true;
            }
        }
        return false;
    }

    /** Dice (with their source) to add to each attack roll, from active buffs. */
    List<BuffBonus> buffAttackBonuses() {
        return buffs.isEmpty() ? List.of() : buffs.stream()
                .map(b -> b.spec)
                .filter(b -> b.attackBonusDice() != null)
                .map(b -> new BuffBonus(b.attackBonusDice(), b.id(), b.source()))
                .toList();
    }

    /** Dice (with their source) to add to each saving throw, from active buffs. */
    List<BuffBonus> buffSaveBonuses() {
        return buffs.isEmpty() ? List.of() : buffs.stream()
                .map(b -> b.spec)
                .filter(b -> b.saveBonusDice() != null)
                .map(b -> new BuffBonus(b.saveBonusDice(), b.id(), b.source()))
                .toList();
    }

    /** What the buffs and the effects on the creature add to its Armor Class. */
    int acBonus() {
        if (active.isEmpty() && buffs.isEmpty()) { // whoever weighs an attack asks for the Armor Class: no iterators for nothing
            return 0;
        }
        int sum = 0;
        for (ActiveEffect a : active) {
            sum += a.spec.acBonus();
        }
        for (ActiveBuff b : buffs) {
            sum += b.spec.acBonus();
        }
        return sum;
    }

    /** Whether a buff grants an extra action usable for a single weapon attack. */
    boolean hasExtraAttackAction() {
        for (ActiveBuff b : buffs) {
            if (b.spec.extraAttackAction()) {
                return true;
            }
        }
        return false;
    }

    /** The caster ids of buffs currently active on this creature (for attribution). */
    List<String> buffSources() {
        return buffs.stream().map(b -> b.spec.source()).toList();
    }

    /** The caster id that granted a specific active buff, or null if not present. */
    String buffSourceFor(String id) {
        for (ActiveBuff b : buffs) {
            if (b.spec.id().equals(id)) {
                return b.spec.source();
            }
        }
        return null;
    }

    /** End-of-turn decrement of buff durations; returns the buffs that ended. */
    List<BuffSpec> tickBuffs() {
        List<BuffSpec> ended = new ArrayList<>();
        for (ActiveBuff b : new ArrayList<>(buffs)) {
            b.roundsLeft -= 1;
            if (b.roundsLeft <= 0) {
                buffs.remove(b);
                ended.add(b.spec);
            }
        }
        return ended;
    }

    /** End all buffs sustained by {@code casterId}'s concentration; returns them. */
    List<BuffSpec> endConcentrationBuffs(String casterId) {
        if (buffs.isEmpty()) {
            return List.of();
        }
        List<BuffSpec> ended = buffs.stream().map(b -> b.spec).filter(b -> casterId.equals(b.concentrationOwner())).toList();
        buffs.removeIf(b -> casterId.equals(b.spec.concentrationOwner()));
        return ended;
    }

    private static final class ActiveBuff {
        final BuffSpec spec;
        int roundsLeft;

        ActiveBuff(BuffSpec spec) {
            this.spec = spec;
            this.roundsLeft = spec.rounds();
        }
    }
}
