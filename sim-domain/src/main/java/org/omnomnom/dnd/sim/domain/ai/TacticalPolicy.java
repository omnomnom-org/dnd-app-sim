package org.omnomnom.dnd.sim.domain.ai;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.DoubleSupplier;
import java.util.function.IntPredicate;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;
import java.util.function.ToIntFunction;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.Aim;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Conditions;
import org.omnomnom.dnd.sim.domain.combat.DamageOnTop;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.Healing;
import org.omnomnom.dnd.sim.domain.combat.Outlook;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SelfSpell;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.TurnResources;
import org.omnomnom.dnd.sim.domain.combat.WeaponKnowledge;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Picks;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.GridMath;

/**
 * The shared tactical AI: one decision-maker every build under test uses, so comparisons are fair (a bad per-build
 * AI would make a good build look bad). It is a utility-based action chooser: score candidate targets, pick the
 * best, move into range with the build's best weapon or spell, and use every attack the turn allows. Before all of
 * that a creature that lies Prone stands up; after it, one that is held and could do nothing tries to break free.
 * Healing, buffing, Lay on Hands, Steady Aim, marks (Hunter's Mark, Hex) and Quickened cantrips are handled by their own
 * steps, a monster's actions that force saving throws (a breath weapon, a roar) by {@link SaveActionTactics}, and the forms a
 * druid takes by {@link WildShapeTactics}.
 *
 * <p>A policy is a pure function of the {@link TurnApi}, so one instance can safely drive any number of concurrent
 * fights. It began as a port of {@code sim/src/ai/policy.ts}; ties resolve to the first candidate, exactly as
 * JavaScript's {@code reduce} and stable {@code sort} do there. How it moves is its own, and is in
 * {@link MovementTactics}: a creature walks round walls, other creatures and reaches, takes an opportunity attack only
 * when it can afford it, attacks an opponent it can get at, and Dashes when its action would otherwise go unused and
 * the Dash does not deliver it to its opponents.
 */
public final class TacticalPolicy {

    /** The chance to hit where nobody in particular is attacked. At a creature the policy knows it ({@link Footing}). */
    static final double ASSUMED_HIT = 0.6;
    /**
     * The chance that a saving throw is failed where nobody in particular makes it; {@link SaveActionTactics} weighs what there is to
     * fear of a save action with it too. Of a creature that is there the policy asks ({@link Outlook#chanceToFail}).
     */
    static final double ASSUMED_SAVE_FAIL = 0.5;
    /** Expected-damage penalty per slot level, so cantrips and weapons win when close. */
    static final double SLOT_PENALTY = 1.5;
    /**
     * What an attack is worth to a creature with nothing to attack with: less than nothing, so that it still casts a
     * spell that falls just short of the price of its slot. A damage spell that can hurt nobody it would catch is worth no
     * more than that, so it is not cast at a golem that would feed on it.
     */
    private static final double NO_ATTACK = -1;
    /**
     * What ground that hurts is taken to do to an enemy in melee that stands in it: well short of a roll a square, for it walks only
     * as far as it must, and nowhere if it stands next to whom it wants. Taken for more, it is cast where slowing the own side costs
     * the fight more than the thorns give back.
     */
    private static final int THORNS = 6;
    /** What it costs to lay such ground under a friend that fights in melee. */
    private static final int THORNS_IN_A_FRIENDS_WAY = 5;
    /** The mark for a reach that nobody has asked after yet; no reach is negative. */
    private static final int NOT_ASKED = -1;
    /**
     * Rounds a control effect is assumed to keep a target locked, for valuation; {@link SaveActionTactics} values what a
     * failed save does with it too.
     */
    static final double ROUNDS_DENIED = 2;
    /** What the hold of a spell takes from a creature, in turns a round: it is Restrained, and fights on from where it stands. */
    private static final double TURNS_A_HOLD_DENIES = 0.35;
    /** A creature below this fraction of its HP is worth a heal. */
    private static final double BADLY_HURT_FRACTION = 0.4;
    /** Rounds a buff is assumed to go on helping, when it is weighed against what the action would otherwise do. */
    private static final double BUFF_ROUNDS = 3;
    /** The rounds a mark is assumed to go on helping at most, when it is weighed against the slot it costs. */
    private static final double MOST_ROUNDS_OF_A_MARK = 10;

    /** What the die of a Second Wind gives on average, counted down; the fighter's level comes on top. */
    private static final int SECOND_WIND_AVERAGE = 5;

    /** From how far off a sleeping ally is woken. */
    private static final int WAKING_REACH_FT = 5;

    /** The default shared policy. */
    public static final TurnPolicy DEFAULT = create(TacticsWeights.DEFAULT);

    private TacticalPolicy() {}

    /** Build the shared tactical policy with the given weights. */
    public static TurnPolicy create(TacticsWeights weights) {
        return new Shared(weights);
    }

    /** The policy with its weights: what a creature does on its turn, and what it makes of its legendary options. */
    private record Shared(TacticsWeights weights) implements TurnPolicy {

        @Override
        public void act(TurnApi api) {
            TacticalPolicy.act(api, weights);
            finish(api);
        }

        /** A Rage that ends the fright begins the turn, as it does any other ({@link TacticalPolicy#act}); for nothing else is there time. */
        @Override
        public void beforeItRuns(TurnApi api) {
            if (api.self().isImmuneOnItsTurnTo(Condition.FRIGHTENED)) {
                ActionFirst.of(api).startLastingFeature();
            }
        }

        @Override
        public double worthOf(Outlook outlook, AttackProfile attack, Combatant target) {
            return LegendaryTactics.worthOf(outlook, attack, target);
        }

        @Override
        public Optional<Aim> bestAim(Outlook outlook, SaveAction action) {
            return LegendaryTactics.bestAim(outlook, action);
        }

        @Override
        public List<Combatant> inOrder(Outlook outlook, AttackProfile attack, List<Combatant> opponents) {
            return LegendaryTactics.inOrder(outlook, attack, opponents);
        }

        @Override
        public double worthOf(Outlook outlook, SelfSpell spell) {
            return LegendaryTactics.worthOf(outlook, spell);
        }
    }

    // ---- weapons and threat --------------------------------------------------------------------

    /** Average damage of one hit with a weapon, counting its extra-damage riders. */
    public static double weaponAverageDamage(AttackProfile weapon) {
        return weapon.averageDamage();
    }

    /** The best weapon by average damage (the primary) of the form the creature has; null if it has none. */
    public static AttackProfile primaryWeapon(Combatant c) {
        return primaryWeapon(c, Footing.FREE);
    }

    /** The weapon worth most from where the creature stands, the first of equals; null if it has none. */
    private static AttackProfile primaryWeapon(Combatant c, Footing here) {
        return strongest(c, c.activeAttacks(), here).map(Weighed::attack).orElse(null);
    }

    /**
     * What a turn of the creature's attacks deals by themselves when they all hit: what a Haste or a Bless on it has to work with.
     * Whom they will go at is not asked, so nothing that hangs on it is counted. What there is to fear of the creature is
     * {@link #worthOfATurn}.
     */
    public static double threatOf(Combatant c) {
        return turnDamage(c, Footing.FREE, ATTACKS_ONLY);
    }

    /** How many attacks the creature makes with its Attack action: those of its longest routine if it has any; 0 when it has nothing to attack with. */
    static int attacksOf(Combatant c) {
        List<AttackRoutine> routines = routinesOf(c);
        if (!routines.isEmpty()) {
            return routines.stream().mapToInt(r -> r.slots().size()).max().orElse(0);
        }
        return primaryWeapon(c) == null ? 0 : 1 + c.extraAttacks();
    }

    /** Whether the attack that is worth most to the creature is one with Strength. */
    static boolean strikesWithStrength(Combatant c) {
        AttackProfile weapon = primaryWeapon(c);
        return weapon != null && weapon.usesStrength();
    }

    /**
     * What is gained by taking a turn away from the creature, for whoever weighs that: what it is worth by its attacks and the spells
     * it has a slot for ({@link #worthOfATurn(Combatant, Combatant)}), or by the best of its own save actions
     * ({@link SaveActionTactics#feared}), a breath or a monster's spell, if that is more. Whom to attack is decided without those.
     */
    static double worthOfATurn(Outlook outlook, Combatant c) {
        return Math.max(worthOfATurn(c, outlook.self()), SaveActionTactics.feared(outlook, c));
    }

    /**
     * What there is of a turn of the creature for something that hinders its attacks to take a share of: the more of its attacks
     * and of its best spell with an attack roll, with what comes on top of their hits. A spell or a breath that asks for a save is
     * hindered by nothing of the kind.
     */
    static double worthOfItsAttacks(Combatant c, Combatant asker) {
        return Math.max(attacksAsFeared(c, asker),
                bestCast(c, asker, spell -> spell.kind() instanceof SpellKind.AttackDamage, 1, NOBODY_IN_PARTICULAR)) * ASSUMED_HIT;
    }

    /** What a turn of the creature's attacks deals when they all hit, with what comes on top of the hits, as {@code asker} has to fear it. */
    static double attacksAsFeared(Combatant c, Combatant asker) {
        return turnDamage(c, Footing.fearedBy(asker), ATTACKS_ONLY);
    }

    /**
     * What a turn of the creature is worth in the eyes of {@code asker}, an opponent of it, whoever it is spent on: the more of its
     * attacks at the assumed chance to hit, with what comes on top of its hits ({@link DamageOnTop}), and of its best damage spell
     * ({@link #bestCast}). What it knows, which slots and uses it has left and whom it has marked counts as known, and all of it
     * for what it is now: a Rage only while there is one or a use for one, a smite only with a slot, a mark only to the one it is
     * on. One creature is taken to be caught by an area, whatever Hit Points it has, and the price of a slot is the caster's
     * affair. What it would do otherwise is not counted: control, healing, its save actions, and attacks beyond its Attack action.
     */
    static double worthOfATurn(Combatant c, Combatant asker) {
        return dangerOf(c, asker) * ASSUMED_HIT;
    }

    /**
     * The same as if every attack hit: {@link #threatOf} for a creature that casts no damage spell and whose hits nothing comes on
     * top of. Spell attacks and weapons are on this scale without rounding, so that two creatures that are as dangerous as each
     * other are equal.
     */
    private static double dangerOf(Combatant c, Combatant asker) {
        return Math.max(attacksAsFeared(c, asker), bestCast(c, asker, ANY_SPELL, 1, NOBODY_IN_PARTICULAR));
    }

    private static final Predicate<Spell> ANY_SPELL = spell -> true;

    /** The share of a save spell's damage that comes through where nobody in particular saves. */
    private static final ToDoubleFunction<SpellKind.SaveDamage> NOBODY_IN_PARTICULAR =
            sd -> SaveActionTactics.shareTaken(ASSUMED_SAVE_FAIL, sd.onSuccess() == SpellKind.OnSuccess.HALF, false);

    /**
     * What the creature's best damage spell is worth against {@code victim}, on the scale of {@link #threatOf}: of its cantrips and
     * of the spells it has a slot for, each from the highest slot it has left. A creature that has none, or no slot for one,
     * casts nothing.
     *
     * @param counts which of its spells are asked about
     * @param hits how the chance that its spell attacks hit compares with the assumed one: 1 for nobody in particular
     * @param share the share of the damage of one of its spells with a save that comes through
     */
    private static double bestCast(
            Combatant c, Combatant victim, Predicate<Spell> counts, double hits, ToDoubleFunction<SpellKind.SaveDamage> share) {
        if (!c.canCastSpells()) {
            return 0;
        }
        double best = 0;
        for (Spell cantrip : c.cantrips()) {
            if (counts.test(cantrip)) {
                best = Math.max(best, worthOfACast(c, cantrip, 0, victim, hits, share));
            }
        }
        int highest = c.highestSlotLevel();
        for (Spell spell : c.spells()) {
            if (spell.level() <= highest && counts.test(spell)) {
                best = Math.max(best, worthOfACast(c, spell, highest, victim, hits, share));
            }
        }
        return best;
    }

    /** From how far off an attack or a spell is made "from afar": as far as most creatures walk in a turn. */
    private static final int AFAR_FT = 30;

    /**
     * Whether the creature, in the form it has, fights from afar: it goes no nearer to whom it attacks than {@link #AFAR_FT}, an archer, or
     * has a damage spell that carries that far and does at least as much as its attacks, a caster. It is asked of nobody in particular, of
     * averages, and with the slots it has left. Whoever carries a javelin beside a better sword does not, nor does one that throws no
     * better than it strikes and so walks up ({@link #attackRangeFt}).
     */
    static boolean fightsFromAfar(Combatant c) {
        // The creature itself stands for a victim that is nobody in particular: nobody has marked itself.
        double cast = bestCast(c, c, spell -> spell.rangeFt() >= AFAR_FT, 1, NOBODY_IN_PARTICULAR);
        return attacksFromFt(c) >= AFAR_FT || cast > 0 && cast >= threatOf(c);
    }

    /** How near the creature goes to whom it attacks; 0 for one with nothing to attack with. */
    private static int attacksFromFt(Combatant c) {
        List<AttackRoutine> routines = routinesOf(c);
        if (!routines.isEmpty()) {
            return routineRangeFt(routines);
        }
        AttackProfile weapon = primaryWeapon(c);
        return weapon == null ? 0 : weaponRangeFt(weapon);
    }

    private static double worthOfACast(
            Combatant c, Spell spell, int slotLevel, Combatant victim, double hits, ToDoubleFunction<SpellKind.SaveDamage> share) {
        return switch (spell.kind()) {
            case SpellKind.AttackDamage ad -> raysOf(c, spell, ad, slotLevel) * averageRay(c, ad, slotLevel, victim) * hits;
            case SpellKind.SaveDamage sd -> (AverageRoll.of(c, sd, slotLevel).whole() * share.applyAsDouble(sd)
                    + later(sd, victim) * ASSUMED_SAVE_FAIL) / ASSUMED_HIT;
            case SpellKind.PowerWord word -> wordDamage(c, word, victim);
            case SpellKind.HurtfulGround ground -> 0;
            case SpellKind.Control ctl -> 0;
            case SpellKind.Heal heal -> 0;
            case SpellKind.Buff buff -> 0;
            case SpellKind.Mark mark -> 0;
            case SpellKind.Ward ward -> 0;
            case SpellKind.Strike strike -> 0;
        };
    }

    /**
     * What a word of power takes off the Hit Points of {@code victim} if it is spoken now: all that are left, or its damage, or nothing
     * for one that stuns or halts.
     */
    private static double wordDamage(Combatant caster, SpellKind.PowerWord word, Combatant victim) {
        if (!SpellReach.hurts(word, victim)) {
            return 0;
        }
        return switch (word.on(victim.hp())) {
            case SpellKind.Word.Kills() -> victim.hp();
            case SpellKind.Word.Wounds(Dice damage, DamageType type) -> Math.max(0, damage.mean() - DamageOnTop.offARoll(caster));
            case SpellKind.Word.Stuns(Ability save) -> 0;
            case SpellKind.Word.Halts() -> 0;
        };
    }

    /**
     * What a word of power is worth: what it takes off the creature's Hit Points, or for one that stuns, the turns the creature loses,
     * as of a hold that is sure to take. Greater Magic Resistance keeps no word off, but the save that shakes the stun off is one it
     * does not fail, so that one loses a single turn.
     */
    private static double wordValue(Outlook outlook, SpellKind.PowerWord word, Combatant victim) {
        if (!(word.on(victim.hp()) instanceof SpellKind.Word.Stuns)) {
            return wordDamage(outlook.self(), word, victim);
        }
        boolean stunnable = Conditions.canAct(victim) && !victim.isImmuneTo(Condition.STUNNED);
        return stunnable ? worthOfATurn(outlook, victim) * (victim.isProofAgainstMagic() ? 1 : ROUNDS_DENIED) : 0;
    }

    /** The damage expected of the attacks of the creature's Attack action at the target of {@code there}. */
    private static double expectedTurnDamage(Combatant self, Footing there) {
        return turnDamage(self, there, ATTACKS_ONLY);
    }

    /**
     * What a full Attack action is worth on this footing: the strongest attack routine for a creature that has routines, else
     * the primary weapon once per attack; 0 for a creature with nothing to attack with.
     */
    private static double turnDamage(Combatant c, Footing here, ToDoubleFunction<AttackRoutine.Slot> insteadOfAnAttack) {
        List<AttackRoutine> routines = routinesOf(c);
        if (!routines.isEmpty()) {
            return worthOfTheBest(c, routines, here, insteadOfAnAttack);
        }
        return strongest(c, c.activeAttacks(), here).map(weapon -> attackActionWith(c, weapon, here)).orElse(0.0);
    }

    /**
     * What the Attack action of a creature without routines is worth on this footing when all of it goes to one weapon. Beside a melee
     * weapon the strikes count that a monk makes for its Bonus Action; one that shoots or throws stands where they reach nobody.
     */
    private static double attackActionWith(Combatant c, Weighed weapon, Footing here) {
        boolean strikes = weapon.attack().kind() == AttackKind.MELEE && here.target() != null && here.hasBonusAction();
        return new AttacksOfATurn(c, here).with(weapon.attack(), weapon.worth(), 1 + c.extraAttacks() + (strikes ? strikesOf(c) : 0)).worth();
    }

    /** How many strikes a monk makes on its turn beside its Attack action, for its Bonus Action; 0 for any other. */
    static int strikesOf(Combatant c) {
        int strikes = 0;
        for (Feature feature : c.features()) {
            strikes += feature.strikesOnItsTurn(c);
        }
        return strikes;
    }

    // ---- attack routines -----------------------------------------------------------------------

    /**
     * The attack routines a creature may use right now: its own, or those of the Beast whose form it has, without the spells it is
     * barred from.
     */
    private static List<AttackRoutine> routinesOf(Combatant c) {
        List<AttackRoutine> own = c.statBlock().routines();
        return c.isBarredFromSpells() ? own.stream().flatMap(routine -> routine.keeping(c::mayMake).stream()).toList() : own;
    }

    /** The strongest profile an attack of a routine may be made with; the first of equals wins. */
    private static AttackProfile bestOption(AttackRoutine.Slot slot) {
        return Picks.firstMax(slot.options(), TacticalPolicy::weaponAverageDamage).orElseThrow();
    }

    /** The save actions that a part of a routine may be in place of an attack count for nothing. */
    private static final ToDoubleFunction<AttackRoutine.Slot> ATTACKS_ONLY = slot -> 0;

    /** What the strongest of these routines is worth ({@link #routineDamage}). A Beast's are weighed so too, before a druid takes its form. */
    static double worthOfTheBest(
            Combatant c, List<AttackRoutine> routines, Footing here, ToDoubleFunction<AttackRoutine.Slot> insteadOfAnAttack) {
        double best = Double.NEGATIVE_INFINITY;
        for (AttackRoutine routine : routines) {
            best = Math.max(best, routineDamage(c, routine, FROM_ANYWHERE, here, insteadOfAnAttack));
        }
        return routines.isEmpty() ? 0 : best;
    }

    /** Every attack of a routine counts, from however far off it can be made. */
    private static final Predicate<AttackProfile> FROM_ANYWHERE = attack -> true;

    /**
     * What a routine is worth on this footing, every attack made with the profile that is worth most. A part that may be a save
     * action counts for the more of the two.
     *
     * @param usable which attacks count
     * @param insteadOfAnAttack what a save action in the place of the attack is worth
     */
    private static double routineDamage(
            Combatant c, AttackRoutine routine, Predicate<AttackProfile> usable, Footing here,
            ToDoubleFunction<AttackRoutine.Slot> insteadOfAnAttack) {
        // Loops, not streams: whoever weighs a target asks for its threat, many times a turn.
        AttacksOfATurn turn = new AttacksOfATurn(c, here);
        AttackRoutine.Slot weighed = null;
        Weighed best = null;
        double instead = 0;
        for (AttackRoutine.Slot slot : routine.slots()) {
            if (slot != weighed) { // the second of "two Claw attacks" is worth what the first is
                weighed = slot;
                best = bestOption(c, slot, usable, here);
                instead = insteadOfAnAttack.applyAsDouble(slot);
            }
            if (best == null || instead > best.worth()) {
                turn.withInstead(Math.max(0, instead));
            } else {
                turn.with(best.attack(), best.worth(), 1);
            }
        }
        return turn.worth();
    }

    /** The attack that counts and is worth most of those that a part of a routine may be, the first of equals; null when none is worth anything. */
    private static Weighed bestOption(Combatant c, AttackRoutine.Slot slot, Predicate<AttackProfile> usable, Footing here) {
        Weighed best = null;
        for (AttackProfile option : slot.options()) {
            double worth = usable.test(option) ? here.worth(c, option) : 0;
            if (worth > (best == null ? 0 : best.worth())) {
                best = new Weighed(option, worth);
            }
        }
        return best;
    }

    /**
     * What the best save action of a part of a routine is worth from where the creature stands. In place of an attack that can
     * be made at {@code target} it is weighed against that one ({@link SaveActionTactics#usedInRoutine}).
     */
    private static ToDoubleFunction<AttackRoutine.Slot> savesFromHere(TurnApi api, Combatant target) {
        int distanceFt = GridMath.distanceFt(api.self().position(), target.position());
        return slot -> SaveActionTactics.worthFromHere(api, slot.saveActions(), reaches(slot, distanceFt) ? target : null);
    }

    /** The same before the creature has moved: one that catches nobody yet counts for what it will do to {@code target}. */
    private static ToDoubleFunction<AttackRoutine.Slot> savesOnceClose(TurnApi api, Combatant target) {
        return slot -> SaveActionTactics.worthOnceCloseTo(api, slot.saveActions(), target);
    }

    /** Whether an attack can be made at this distance: within reach, or within the longest range of a ranged attack. */
    private static boolean usableAt(AttackProfile weapon, int distanceFt) {
        if (weapon.kind() == AttackKind.MELEE) {
            return distanceFt > 0 && distanceFt <= weapon.reachFtOrDefault();
        }
        int normal = weapon.rangeFt() != null ? weapon.rangeFt() : 0;
        return distanceFt <= (weapon.rangeLongFt() != null ? weapon.rangeLongFt() : normal);
    }

    /**
     * The profile of a slot that the creature attacks {@code target} with from where it stands, if any: of those that are
     * usable at that distance, and that the target is not spared by being held, the one with which it takes hold
     * ({@link HoldTactics#attackThatHolds}), else the strongest.
     *
     * @param enemies the standing opponents of the creature, whoever it holds among them
     */
    private static Optional<AttackProfile> bestAgainst(
            Combatant self, AttackRoutine.Slot slot, Combatant target, List<Combatant> enemies, Footing here) {
        int distanceFt = GridMath.distanceFt(self.position(), target.position());
        List<AttackProfile> usable = slot.options().stream().filter(o -> usableAt(o, distanceFt) && !target.isSparedFrom(self, o)).toList();
        return HoldTactics.attackThatHolds(self, usable, target, enemies).or(() -> strongest(self, usable, here.against(target)).map(Weighed::attack));
    }

    /** An attack and what one of it is worth on the footing it was chosen on ({@link Footing#worth}), so that nobody weighs it a second time. */
    private record Weighed(AttackProfile attack, double worth) {}

    /** The one of these attacks that is worth most on this footing, the first of equals; empty when there is none. */
    private static Optional<Weighed> strongest(Combatant c, List<AttackProfile> attacks, Footing here) {
        Weighed best = null;
        for (AttackProfile attack : attacks) {
            double worth = here.worth(c, attack);
            if (best == null || worth > best.worth()) {
                best = new Weighed(attack, worth);
            }
        }
        return Optional.ofNullable(best);
    }

    /** What the routine is worth against a target at this distance, counting only the attacks that can be made from here. */
    private static double routineDamageAt(
            Combatant c, AttackRoutine routine, int distanceFt, Footing here, ToDoubleFunction<AttackRoutine.Slot> insteadOfAnAttack) {
        return routineDamage(c, routine, attack -> usableAt(attack, distanceFt), here, insteadOfAnAttack);
    }

    /** Whether any profile of a slot can be used at this distance. */
    private static boolean reaches(AttackRoutine.Slot slot, int distanceFt) {
        return slot.options().stream().anyMatch(o -> usableAt(o, distanceFt));
    }

    /**
     * How close the creature must be to make every attack of its strongest routine with the strongest profile: the routine
     * whose attacks are worth most if they all hit, the first of equals. A part of it that is never an attack asks for the
     * range of its save action.
     */
    static int routineRangeFt(List<AttackRoutine> routines) {
        AttackRoutine strongest = Picks.firstMax(routines, TacticalPolicy::averageDamage).orElseThrow();
        return strongest.slots().stream().mapToInt(TacticalPolicy::rangeFt).min().orElseThrow();
    }

    /** What the attacks of the routine deal by themselves if they all hit, each with its strongest profile. */
    private static double averageDamage(AttackRoutine routine) {
        return routine.slots().stream().filter(slot -> !slot.options().isEmpty())
                .mapToDouble(slot -> bestOption(slot).averageDamage()).reduce(0, Double::sum);
    }

    private static int rangeFt(AttackRoutine.Slot slot) {
        return slot.options().isEmpty()
                ? slot.saveActions().stream().mapToInt(action -> action.area().aimedReachFt()).max().orElseThrow()
                : weaponRangeFt(bestOption(slot));
    }

    /**
     * Attack with a stat block's routines: pick the opponent to attack ({@link MovementTactics#weaponTarget}), with a charge or
     * a teleport first when there is none to be had by walking ({@link SpecialMoveTactics#comeWithin}), close in for the
     * strongest routine, then make whichever routine does the most from where the creature ended up, each attack with its
     * strongest usable profile (so a creature that cannot reach its target throws or shoots instead of doing nothing). A
     * creature that can do neither this turn may Dash towards its target, and then attacks nobody. An attack that cannot be
     * made at the target goes to somebody else ({@link #routineTarget}); it has no say in which routine that is.
     *
     * <p>A part of the routine that may be a save action is that one when it is ready and is expected to do more than the
     * attack; of equals the attack. One that catches a single creature is weighed against whom the attack
     * would be made at, an area aimed as well as it can be from where the creature then stands.
     * The parts are played in the stat block's order, and the save action takes the place of one of them only.
     *
     * <p>A creature that may take hold of its target with a Bonus Action, and gains by it, does so before it attacks
     * ({@link HoldTactics#takeHold}). One that Haste gives an attack more makes it after the routine
     * ({@link #attackBesideTheRoutine}).
     *
     * <p>What an attack is worth is weighed where the creature then stands ({@link Footing}): with an enemy at arm's length a
     * bow is worth less than usual, so an archer strikes a target in its blade's reach with the blade. Whom it attacks and how
     * near it goes are settled as if nobody stood beside it: it goes after nobody with the blade that it would else shoot at.
     */
    private static void attackWithRoutine(
            TurnApi api, MovementTactics moves, List<AttackRoutine> routines, Targets targets, TacticsWeights weights) {
        int rangeFt = routineRangeFt(routines);
        Combatant target = SpecialMoveTactics.comeWithin(api, moves, targets.damage(), rangeFt, targets.toAttack(), weights);
        boolean dashed = moves.closeInOrDash(target, rangeFt,
                ft -> routines.stream().anyMatch(r -> doesSomethingFrom(api, r, ft, target)), targets.enemies());
        if (dashed) {
            return;
        }
        Combatant self = api.self();
        int distanceFt = GridMath.distanceFt(self.position(), target.position());
        HoldTactics.takeHold(api, self.activeAttacks().stream().filter(attack -> usableAt(attack, distanceFt)).toList(), target);
        Footing afterTheWalk = Footing.of(api).against(target);
        ToDoubleFunction<AttackRoutine.Slot> saves = savesFromHere(api, target);
        AttackRoutine chosen = Picks.firstMax(routines, r -> routineDamageAt(self, r, distanceFt, afterTheWalk, saves)).orElseThrow();
        for (AttackRoutine.Slot slot : chosen.slots()) {
            // Asked for each attack: the one before may have dropped the enemy beside the creature.
            Footing now = Footing.of(api);
            Optional<Combatant> at = routineTarget(api, slot, target, targets.enemies(), weights);
            Optional<AttackProfile> weapon = at.flatMap(victim -> bestAgainst(self, slot, victim, targets.enemies(), now));
            double attack = weapon.isEmpty() ? 0 : now.against(at.get()).worth(self, weapon.get());
            Combatant goneOnWith = isPastReach(self, slot, target) ? null : at.orElse(null);
            if (!SaveActionTactics.usedInRoutine(api, slot.saveActions(), goneOnWith, attack) && weapon.isPresent()) {
                api.attack(at.get(), weapon.get(), thenAt(api, weapon.get(), at.get(), targets.enemies(), weights));
            }
        }
        attackBesideTheRoutine(api, target, targets, weights);
    }

    /**
     * After the routine, the attack that Haste gives ("one attack only"), if it is there. It may be any one attack of the stat block,
     * since only a Multiattack says how attacks are combined: the one worth the most from where the creature stands, at whomever an
     * attack of the routine would go. It is never a save action, and the creature does not walk for it.
     */
    private static void attackBesideTheRoutine(TurnApi api, Combatant target, Targets targets, TacticsWeights weights) {
        Combatant self = api.self();
        int more = self.activeAttacks().isEmpty() ? 0 : api.resources().extraAttackActions();
        for (int made = 0; made < more; made++) {
            AttackRoutine.Slot anyWeapon = new AttackRoutine.Slot(self.activeAttacks());
            routineTarget(api, anyWeapon, target, targets.enemies(), weights).ifPresent(at ->
                    bestAgainst(self, anyWeapon, at, targets.enemies(), Footing.of(api)).ifPresent(weapon -> api.attack(at, weapon)));
        }
    }

    /** Whether some part of the routine can be done to {@code target} from this far off, as an attack or as a save action. */
    private static boolean doesSomethingFrom(TurnApi api, AttackRoutine routine, int distanceFt, Combatant target) {
        return routineDamageAt(api.self(), routine, distanceFt, Footing.FREE, ATTACKS_ONLY) > 0
                || routine.slots().stream().anyMatch(s -> SaveActionTactics.works(api, s.saveActions(), distanceFt, target));
    }

    /**
     * Whom one attack of a routine is made at, from where the creature stands; empty when it is lost.
     *
     * <ul>
     *   <li>While the target stands and the attack can be made at it, the target.
     *   <li>Otherwise the best-scored opponent the attack can be made at: when the target has dropped, when the attack does not
     *       reach it (a claw after a bite of 10 ft, or a walk that was cut short), and when the target is spared it because the
     *       creature holds it (the tyrannosaurus's tail, once its jaws are shut). The creature does not walk for it. Nothing in
     *       the rules ties the attacks of one action to one target.
     * </ul>
     */
    private static Optional<Combatant> routineTarget(
            TurnApi api, AttackRoutine.Slot slot, Combatant target, List<Combatant> enemies, TacticsWeights weights) {
        Combatant self = api.self();
        if (target.isInTheFight() && bestAgainst(self, slot, target, enemies, Footing.FREE).isPresent()) {
            return Optional.of(target);
        }
        List<Combatant> others = worthAttacking(standing(enemies)).stream()
                .filter(e -> bestAgainst(self, slot, e, enemies, Footing.FREE).isPresent()).toList();
        return Picks.firstMax(others, e -> scoreTarget(api, e, weights));
    }

    /**
     * Whether the target stands where no attack of this part of a routine reaches it. A save action in the attack's place is then
     * aimed as well as it can be, and not at whom the attack has to make do with: it may reach the target where the attack does not.
     */
    private static boolean isPastReach(Combatant self, AttackRoutine.Slot slot, Combatant target) {
        return target.isInTheFight() && !reaches(slot, GridMath.distanceFt(self.position(), target.position()));
    }

    /** Score a target for selection on a turn of the creature; higher is more attractive. */
    static double scoreTarget(TurnApi api, Combatant target, TacticsWeights weights) {
        return scoreTarget(api.self(), api.resources().bonus(), target, weights);
    }

    /**
     * The same by what the score depends on.
     *
     * @param hasBonusAction the Bonus Action of its turn is not spent: with it gone there is no smite, and whom only a smite would
     *     fell is not there to be finished
     */
    static double scoreTarget(Combatant self, boolean hasBonusAction, Combatant target, TacticsWeights weights) {
        double hpFrac = (double) target.hp() / target.maxHp();
        double score = weights.woundedPreference() * (1 - hpFrac);
        score += weights.threatPreference() * normalizeThreat(dangerOf(target, self));
        score -= weights.distancePenalty() * (GridMath.distanceFt(self.position(), target.position()) / 5.0);
        if (expectedTurnDamage(self, Footing.withABonusAction(hasBonusAction).against(target)) >= target.hp()) {
            score += weights.finishBonus();
        }
        return score;
    }

    /**
     * The most that the danger of a creature counts for: as much as it is worth to finish somebody off ({@link TacticsWeights#DEFAULT}), the
     * most that any other term gives, so that nobody is dangerous enough to be worth more than somebody about to fall. 50 a turn
     * reach it. Where it ends everybody beyond is alike: at 30 most heroes of level 11 were.
     */
    private static final double MOST_DANGER = 5;

    /** Map a raw threat number into the range of the other terms, from 0 to {@link #MOST_DANGER}. */
    private static double normalizeThreat(double threat) {
        return Math.min(MOST_DANGER, threat / 10);
    }

    /** The reach/range of a weapon in feet for positioning. */
    private static int weaponRangeFt(AttackProfile weapon) {
        if (weapon.kind() == AttackKind.MELEE) {
            return weapon.reachFtOrDefault();
        }
        return weapon.rangeFt() != null ? weapon.rangeFt() : 5;
    }

    /**
     * How close the creature must be to attack {@code target} the way it means to: for its strongest routine when it has
     * routines, else for the weapon that does the most to it. Empty for a creature with neither.
     */
    private static OptionalInt attackRangeFt(Combatant self, Combatant target) {
        List<AttackRoutine> routines = routinesOf(self);
        if (!routines.isEmpty()) {
            return OptionalInt.of(routineRangeFt(routines));
        }
        AttackProfile weapon = weaponAgainst(self, target);
        return weapon == null ? OptionalInt.empty() : OptionalInt.of(weaponRangeFt(weapon));
    }

    // ---- spell valuation -----------------------------------------------------------------------

    /** A spell the AI has chosen to cast, with the slot and estimated value. */
    private record SpellChoice(Spell spell, int slotLevel, double ev, int rangeFt, Combatant target) {}

    /**
     * Expected useful damage of casting {@code spell} at {@code slotLevel}, capped at each target's remaining HP so
     * overkill does not make a big nuke look good against a weak single target (which keeps the AI from wasting
     * slots), and nothing for a target that it cannot hurt ({@link SpellReach}). An area goes to where it is worth the most
     * ({@link AreaSpellTactics}).
     */
    private static AreaSpellTactics.Aimed expectedOf(Outlook outlook, Castable cast, Combatant target, List<Combatant> enemies) {
        Spell spell = cast.spell();
        int slotLevel = cast.slotLevel();
        return switch (spell.kind()) {
            case SpellKind.AttackDamage ad -> only(target, attackDamageValue(outlook.self(), spell, ad, slotLevel, target));
            case SpellKind.Control ctl when isNoGain(ctl, enemies) -> only(target, 0);
            case SpellKind.Control ctl when ctl.area() == null -> only(target,
                    controlValue(outlook, ctl, target) + worthOf(furtherHeld(outlook, spell, ctl, slotLevel, target, enemies)));
            case SpellKind.Control ctl -> cast.area().best(target, new Controlled(outlook, ctl));
            case SpellKind.SaveDamage sd when sd.area() == null -> only(target,
                    singleTargetValue(outlook, AverageRoll.of(outlook.self(), sd, slotLevel), slotLevel, target, enemies));
            case SpellKind.SaveDamage sd -> cast.area().best(target, new Damaged(outlook, AverageRoll.of(outlook.self(), sd, slotLevel)));
            case SpellKind.PowerWord word -> only(target, wordValue(outlook, word, target));
            case SpellKind.HurtfulGround ground -> cast.area().best(target, new Thorned(ground));
            case SpellKind.Heal heal -> only(target, 0); // healing, buffs and marks are valued by their own steps
            case SpellKind.Buff buff -> only(target, 0);
            case SpellKind.Mark mark -> only(target, 0);
            case SpellKind.Ward ward -> only(target, 0); // the engine casts it, when a hit comes
            case SpellKind.Strike strike -> only(target, 0); // a feature casts it, on a hit of its own
        };
    }

    /**
     * What ground that hurts is worth where it is laid. An enemy that fights in melee has to walk, and is taken to lose {@link #THORNS}
     * to it, at most what it has left; one that fights from afar may stay where it is, and is worth nothing. A friend in melee costs
     * {@link #THORNS_IN_A_FRIENDS_WAY}, and so does the caster if it fights there.
     */
    private record Thorned(SpellKind.HurtfulGround ground) implements AreaSpellTactics.Measure {

        @Override
        public double worth(Combatant opponent) {
            return walksIntoIt(opponent) ? Math.min(THORNS, opponent.hp()) : 0;
        }

        @Override
        public double harm(Combatant friend) {
            return walksIntoIt(friend) ? THORNS_IN_A_FRIENDS_WAY : 0;
        }

        private boolean walksIntoIt(Combatant c) {
            return SpellReach.hurts(ground, c) && !fightsFromAfar(c);
        }
    }

    private static AreaSpellTactics.Aimed only(Combatant target, double value) {
        return new AreaSpellTactics.Aimed(target, target.position(), value, false);
    }

    private static double attackDamageValue(Combatant self, Spell spell, SpellKind.AttackDamage ad, int slotLevel, Combatant target) {
        if (!SpellReach.hurts(ad, target)) {
            return 0;
        }
        double dmg = raysOf(self, spell, ad, slotLevel) * averageRay(self, ad, slotLevel, target) * Footing.chanceToHit(self.spellAttackBonus(), target);
        return Math.min(dmg, target.hp());
    }

    /** How many attack rolls the spell makes, by the caster's level or by the slot. */
    private static int raysOf(Combatant self, Spell spell, SpellKind.AttackDamage ad, int slotLevel) {
        return ad.beams() == null ? Spell.raysAt(ad, slotLevel, Math.max(1, spell.level())) : ad.beams().applyAsInt(self.level());
    }

    /**
     * The one damage roll of a spell with a save, on average: what it comes to of the first kind of damage and of the second, which is
     * nothing for a spell that has but one. What weakens the caster comes off the first, and off the second what the first did not have.
     */
    private record AverageRoll(SpellKind.SaveDamage sd, double first, double second) {

        static AverageRoll of(Combatant caster, SpellKind.SaveDamage sd, int slotLevel) {
            double first = sd.damage().at(slotLevel, caster.level()).mean() - DamageOnTop.offARoll(caster);
            double second = sd.also() == null ? 0 : sd.also().damage().at(slotLevel, caster.level()).mean() + Math.min(0, first);
            return new AverageRoll(sd, Math.max(0, first), Math.max(0, second));
        }

        double whole() {
            return first + second;
        }

        /** What of it can hurt {@code target}: the kinds that it is neither immune to nor absorbs. */
        double against(Combatant target) {
            double hurting = target.isUnhurtBy(sd.damageType()) ? 0 : first;
            return second == 0 || target.isUnhurtBy(sd.also().type()) ? hurting : hurting + second;
        }
    }

    /** What the spell is expected to do to {@code target} later, if that one fails the save; 0 for a spell that is over at once. */
    private static double later(SpellKind.SaveDamage sd, Combatant target) {
        return sd.later() == null || target.isUnhurtBy(sd.later().type()) ? 0 : sd.later().damage().mean();
    }

    /** What one of its rays deals on average when it hits {@code target}, with the caster's mark if that is on it. */
    private static double averageRay(Combatant self, SpellKind.AttackDamage ad, int slotLevel, Combatant target) {
        int bonus = ad.addSpellMod() && self.spellAbility() != null ? self.abilityMod(self.spellAbility()) : 0;
        return Math.max(0, ad.damage().at(slotLevel, self.level()).mean() + bonus + DamageOnTop.ofARay(self, target));
    }

    /**
     * A hold that the first hit ends is no gain on the last enemy able to act: there is nobody else to fight while it stands there, and
     * whoever strikes it frees it.
     */
    private static boolean isNoGain(SpellKind.Control ctl, List<Combatant> enemies) {
        return ctl.endsOnDamage() && enemies.stream().filter(Conditions::canAct).count() <= 1;
    }

    /** What a spell that locks down whoever is in its area is worth. One that would lock down its caster is never cast. */
    private record Controlled(Outlook outlook, SpellKind.Control ctl) implements AreaSpellTactics.Measure {

        @Override
        public double worth(Combatant opponent) {
            return controlValue(outlook, ctl, opponent);
        }

        @Override
        public double harm(Combatant friend) {
            return friend == outlook.self() ? OwnSide.NEVER : controlValue(outlook, ctl, friend);
        }
    }

    /** What a spell that deals damage to whoever is in its area is worth: per target after the save, capped per target's HP. */
    private record Damaged(Outlook outlook, AverageRoll roll) implements AreaSpellTactics.Measure {

        @Override
        public double worth(Combatant opponent) {
            return SpellReach.hurts(roll.sd(), opponent) ? damageAfterASave(outlook, roll, opponent) - costOfWaking(outlook, opponent) : 0;
        }

        @Override
        public double harm(Combatant friend) {
            SpellKind.SaveDamage sd = roll.sd();
            boolean hurts = SpellReach.hurts(sd, friend);
            double damage = hurts ? roll.against(friend) : 0;
            double whenFailed = damage + (hurts ? later(sd, friend) : 0);
            boolean half = sd.onSuccess() == SpellKind.OnSuccess.HALF;
            boolean evades = half && friend.evades(sd.save());
            OwnSide.Blow blow = new OwnSide.Blow(evades ? whenFailed / 2 : whenFailed, half && !evades ? damage / 2 : 0,
                    SpellReach.chanceToFailASave(outlook, outlook.self(), sd, friend));
            return OwnSide.harm(outlook, friend, damageAfterASave(outlook, roll, friend), blow);
        }
    }

    /** What a damage spell without an area is worth: at its target, and at the further creatures it goes on to. */
    private static double singleTargetValue(
            Outlook outlook, AverageRoll roll, int slotLevel, Combatant target, List<Combatant> enemies) {
        return saveDamageValue(outlook, roll, target) + worthOf(furtherTargets(outlook, roll, slotLevel, target, enemies));
    }

    /** What these further targets add up to. */
    private static double worthOf(List<Scored> further) {
        double value = 0;
        for (Scored one : further) {
            value += one.score();
        }
        return value;
    }

    /**
     * Whom a spell that goes on from its target is sent to, as many as the slot gives it: of the opponents near enough to the target,
     * those on whom it is worth the most, the most first, the first of equals before the others, and none on whom it is worth nothing.
     * A spell that goes to one creature has none.
     */
    private static List<Scored> furtherTargets(
            Outlook outlook, AverageRoll roll, int slotLevel, Combatant target, List<Combatant> enemies) {
        SpellKind.FurtherTargets further = roll.sd().targets();
        if (further == null) {
            return List.of();
        }
        int cellFt = outlook.grid().cellFt();
        Stream<Combatant> near = enemies.stream()
                .filter(e -> GridMath.distanceFt(target.position(), e.position(), cellFt) <= further.withinFt());
        return worthMost(outlook, near, target, e -> saveDamageValue(outlook, roll, e) - costOfWaking(outlook, e), further.at(slotLevel));
    }

    /** The same for a spell that holds more creatures from a higher slot: each only has to be within the spell's range. */
    private static List<Scored> furtherHeld(
            Outlook outlook, Spell spell, SpellKind.Control ctl, int slotLevel, Combatant target, List<Combatant> enemies) {
        SpellKind.FurtherTargets further = ctl.targets();
        if (further == null) {
            return List.of();
        }
        int cellFt = outlook.grid().cellFt();
        Stream<Combatant> near = enemies.stream()
                .filter(e -> GridMath.distanceFt(outlook.self().position(), e.position(), cellFt) <= spell.rangeFt());
        return worthMost(outlook, near, target, e -> controlValue(outlook, ctl, e), further.at(slotLevel));
    }

    /** Of these, the {@code howMany} on whom the spell is worth the most, beside its target; none on whom it is worth nothing. */
    private static List<Scored> worthMost(
            Outlook outlook, Stream<Combatant> near, Combatant target, ToDoubleFunction<Combatant> worth, int howMany) {
        return near.filter(e -> e != target && e.isInTheFight() && !outlook.self().isCharmedBy(e))
                .map(e -> new Scored(e, worth.applyAsDouble(e)))
                .filter(scored -> scored.score() > 0)
                .sorted(Comparator.comparingDouble(Scored::score).reversed())
                .limit(howMany)
                .toList();
    }

    /**
     * Save-damage to one creature: expected damage after the save, capped at its HP; and for a spell that hinders the next
     * attack roll of a creature that fails (Vicious Mockery), what that is expected to take from its strongest attack, which hits
     * only {@link #ASSUMED_HIT} of the time.
     */
    private static double saveDamageValue(Outlook outlook, AverageRoll roll, Combatant target) {
        SpellKind.SaveDamage sd = roll.sd();
        double hindered = sd.hindersNextAttack()
                ? SpellReach.chanceToFailASave(outlook, outlook.self(), sd, target)
                        * SaveActionTactics.SHARE_HINDERED * ASSUMED_HIT * strongestAttack(target, outlook.self())
                : 0;
        return damageAfterASave(outlook, roll, target) + hindered;
    }

    /** What {@code target} is expected to take of the damage of the creature's own spell, at once and later. */
    private static double damageAfterASave(Outlook outlook, AverageRoll roll, Combatant target) {
        SpellKind.SaveDamage sd = roll.sd();
        if (!SpellReach.hurts(sd, target)) {
            return 0;
        }
        boolean half = sd.onSuccess() == SpellKind.OnSuccess.HALF;
        boolean evades = half && target.evades(sd.save());
        double fails = SpellReach.chanceToFailASave(outlook, outlook.self(), sd, target);
        double damage = roll.against(target) * SaveActionTactics.shareTaken(fails, half, evades)
                + later(sd, target) * (evades ? fails / 2 : fails);
        return Math.min(damage, target.hp());
    }

    /** The share of the damage of a spell of {@code caster} with a save that {@code target} is expected to take. */
    private static double shareAfterASave(Outlook outlook, Combatant caster, SpellKind.SaveDamage sd, Combatant target) {
        boolean half = sd.onSuccess() == SpellKind.OnSuccess.HALF;
        return SaveActionTactics.shareTaken(
                SpellReach.chanceToFailASave(outlook, caster, sd, target), half, half && target.evades(sd.save()));
    }

    /**
     * Average damage of the creature's strongest single attack, as {@code observer} knows of it ({@link WeaponKnowledge}); 0 for
     * one with nothing to attack with.
     */
    private static double strongestAttack(Combatant c, Combatant observer) {
        return c.activeAttacks().stream()
                .mapToDouble(weapon -> weaponAverageDamage(weapon) - WeaponKnowledge.unseenBonus(c, weapon, observer))
                .max().orElse(0);
    }

    /**
     * What it costs to damage a creature that damage frees (Hypnotic Pattern): the two rounds a control is assumed to
     * deny, of what its turns are worth, and with certainty, since it is held already. Nothing for anybody else.
     */
    private static double costOfWaking(Outlook outlook, Combatant enemy) {
        return enemy.heldUntilDamaged() ? worthOfATurn(outlook, enemy) * ROUNDS_DENIED : 0;
    }

    /** Left-to-right sum, so the floating-point result matches an accumulating loop exactly. */
    private static double sum(List<Combatant> combatants, ToDoubleFunction<Combatant> value) {
        return combatants.stream().mapToDouble(value).reduce(0, Double::sum);
    }

    /**
     * Control valued as damage prevented: a locked creature loses its turns ({@link #worthOfATurn(Outlook, Combatant)}) for the rounds it
     * stays locked, weighted by the chance that it takes hold ({@link SpellReach#chanceToTakeHold}). Locking down one that the effect
     * cannot take hold of, or that is held already, is worth nothing. A spell that only holds ({@link SpellKind.Control#holds}) takes
     * {@link #TURNS_A_HOLD_DENIES} of those turns.
     */
    private static double controlValue(Outlook outlook, SpellKind.Control ctl, Combatant t) {
        if (!SpellReach.holds(ctl, t) || ctl.holds() && t.hasCondition(ctl.condition())) {
            return 0;
        }
        double worth = worthOfATurn(outlook, t) * ROUNDS_DENIED * SpellReach.chanceToTakeHold(outlook, ctl, t);
        return ctl.holds() ? worth * TURNS_A_HOLD_DENIES : worth;
    }

    /**
     * The enemy that can act and that the effect can take hold of against whom it is worth the most: what its turns are worth times
     * the chance that it takes hold ({@link #controlValue}), so not always the most dangerous. Else {@code other}, on whom it is worth
     * nothing.
     */
    private static Combatant controlTargetFor(Outlook outlook, SpellKind.Control ctl, List<Combatant> enemies, Combatant other) {
        List<Combatant> worthHolding = enemies.stream().filter(e -> SpellReach.holds(ctl, e)).toList();
        return Picks.firstMax(worthHolding, e -> controlValue(outlook, ctl, e)).orElse(other);
    }

    /** The enemy in the fight on whom the word is worth the most, the first of equals; {@code other} when there is none. */
    private static Combatant wordTargetFor(Outlook outlook, SpellKind.PowerWord word, List<Combatant> enemies, Combatant other) {
        List<Combatant> standing = enemies.stream().filter(Combatant::isInTheFight).toList();
        return Picks.firstMax(standing, e -> wordValue(outlook, word, e)).filter(e -> wordValue(outlook, word, e) > 0).orElse(other);
    }

    /** The spells of one kind the combatant knows, in the order it knows them; none while its form keeps it from casting. */
    private static <K extends SpellKind> List<Spell> spellsOfKind(Combatant c, Class<K> kind) {
        if (!c.canCastSpells()) {
            return List.of();
        }
        List<Spell> known = new ArrayList<>();
        for (Spell spell : c.spells()) {
            if (kind.isInstance(spell.kind())) {
                known.add(spell);
            }
        }
        return known;
    }

    /**
     * The best offensive spell to cast from here, or null. Damage spells are valued against the damage target (the
     * wounded/best kill target); control spells against the control target (the one against whom they are worth
     * the most, {@link #controlTargetFor}). The first of equally valuable choices wins.
     *
     * @param slotSpent the turn's one spell slot is spent already, so only what takes none is considered
     */
    private static SpellChoice bestSpell(Outlook outlook, Targets targets, Footing here, boolean slotSpent) {
        List<SpellChoice> choices = castable(outlook, targets.enemies(), slotSpent).stream().map(c -> choice(outlook, c, targets, here)).toList();
        if (outlook.self().keepsTheKillingWord()) {
            choices = keptToKill(outlook, choices, targets.enemies(), here);
        }
        return Picks.firstMax(choices, SpellChoice::ev).orElse(null);
    }

    /**
     * For a caster that keeps the word that kills ({@link org.omnomnom.dnd.sim.domain.combat.spell.CastingWays#keepsTheKillingWord}):
     * while another spell of a level is worth casting, the word is aimed only at a creature that it kills, and left out when there
     * is none. Spent as damage alone it takes the turn and the slot from a spell that can end the fight.
     */
    private static List<SpellChoice> keptToKill(Outlook outlook, List<SpellChoice> choices, List<Combatant> enemies, Footing here) {
        boolean somethingBetter = choices.stream().anyMatch(c -> !kills(c.spell()) && c.slotLevel() > 0 && c.ev() > 0);
        if (!somethingBetter) {
            return choices;
        }
        return choices.stream()
                .flatMap(c -> kills(c.spell()) ? atOneItKills(outlook, c, enemies, here).stream() : Stream.of(c))
                .toList();
    }

    private static boolean kills(Spell spell) {
        return spell.kind() instanceof SpellKind.PowerWord word && word.atOrBelow() instanceof SpellKind.Word.Kills;
    }

    /** The same cast at the enemy it kills on whom it is worth the most; empty when it kills none. */
    private static Optional<SpellChoice> atOneItKills(Outlook outlook, SpellChoice choice, List<Combatant> enemies, Footing here) {
        SpellKind.PowerWord word = (SpellKind.PowerWord) choice.spell().kind();
        List<Combatant> mortal = enemies.stream()
                .filter(e -> e.isInTheFight() && word.on(e.hp()) instanceof SpellKind.Word.Kills)
                .toList();
        return Picks.firstMax(mortal, e -> wordValue(outlook, word, e))
                .map(e -> aimedAt(outlook, new Castable(choice.spell(), choice.slotLevel(), null), e, enemies, here));
    }

    /**
     * A spell and the slot level it would be cast at; 0 for a cantrip.
     *
     * @param area where a spell with an area can be aimed, one for all the slots of the spell; null for any other
     */
    private record Castable(Spell spell, int slotLevel, AreaSpellTactics area) {

        static Castable cantrip(Outlook outlook, Spell cantrip, List<Combatant> enemies) {
            return new Castable(cantrip, 0, areaOf(outlook, cantrip, enemies));
        }

        static AreaSpellTactics areaOf(Outlook outlook, Spell spell, List<Combatant> enemies) {
            return spell.area() == null ? null : new AreaSpellTactics(outlook, spell, enemies);
        }
    }

    /**
     * What the creature may cast with its action: its cantrips, then each levelled spell at every slot level it can
     * pay for, so a damage spell upcasts into a higher slot when the extra dice (capped at the target's HP) beat the
     * slot's cost. Healing, buffs and marks are handled by their own steps (tryHeal / tryBuff / tryMark). A turn has one
     * slot: once it is spent (a Healing Word for a fallen ally), cantrips are what is left. What is cast as a Reaction is
     * nothing for a turn. And a caster keeps what
     * holds: while it concentrates it considers no other spell that needs concentration, but for one that does its damage at once
     * while all it holds is ground that hurts ({@link #keeps}). In the form of a Beast it casts nothing.
     * The list is good for as long as nobody moves or changes ({@link AreaSpellTactics}).
     */
    private static List<Castable> castable(Outlook outlook, List<Combatant> enemies, boolean slotSpent) {
        Combatant self = outlook.self();
        if (!self.canCastSpells()) {
            return List.of();
        }
        List<Castable> castable = new ArrayList<>();
        for (Spell cantrip : self.cantrips()) {
            castable.add(Castable.cantrip(outlook, cantrip, enemies));
        }
        List<Integer> slots = slotSpent ? List.of() : self.availableSlotLevels();
        for (Spell spell : self.spells()) {
            if (isForTheAction(self, spell)) {
                AreaSpellTactics area = Castable.areaOf(outlook, spell, enemies);
                levelsToCastAt(self, spell, slots).forEach(slot -> castable.add(new Castable(spell, slot, area)));
            }
        }
        return castable;
    }

    /** The slot levels the creature may cast a spell at: of those it has, and the spell's own where a use of its own pays. */
    private static Stream<Integer> levelsToCastAt(Combatant self, Spell spell, List<Integer> slots) {
        Stream<Integer> paid = slots.stream().filter(slot -> slot >= spell.level());
        return hasFreeCast(self, spell) ? Stream.concat(Stream.of(spell.level()), paid).distinct() : paid;
    }

    /** Whether a use of the creature's own pays for the spell at its own level, as a Mystic Arcanum does, in place of a slot. */
    private static boolean hasFreeCast(Combatant self, Spell spell) {
        return spell.level() > 0 && self.resourceCount(spell.id()) > 0;
    }

    /** The slot level a cast is paid with: 0 for a cantrip and for one that a use of the creature's own pays for. */
    private static int price(Combatant self, Castable cast) {
        return cast.slotLevel() == cast.spell().level() && hasFreeCast(self, cast.spell()) ? 0 : cast.slotLevel();
    }

    /** Whether a creature that has a slot for the spell considers it for its action ({@link #castable}). */
    private static boolean isForTheAction(Combatant self, Spell spell) {
        return spell.action() != Spell.CastingTime.REACTION
                && !keeps(self, spell)
                && !spell.targetsAllies() && !(spell.kind() instanceof SpellKind.Mark) && !(spell.kind() instanceof SpellKind.Strike);
    }

    /**
     * Whether the creature passes a spell over for what it concentrates on: a second spell that needs concentration would end that one.
     * Ground that hurts may be given up for a spell that does its damage at once ({@link SpellKind.SaveDamage}), and is when that spell
     * is the best thing to do; a hold, a boon for friends and a mark are not.
     */
    private static boolean keeps(Combatant self, Spell spell) {
        return spell.concentration() && self.concentratingOn() != null
                && !(spell.kind() instanceof SpellKind.SaveDamage && thornsHeld(self).isPresent());
    }

    /** What the best cantrip the creature knows is worth, cast from where it stands; 0 when none carries to its target or hurts it. */
    private static double cantripFromHere(TurnApi api, Targets targets) {
        Combatant self = api.self();
        Footing here = Footing.of(api);
        return self.cantrips().stream()
                .map(cantrip -> choice(api, Castable.cantrip(api, cantrip, targets.enemies()), targets, here))
                .filter(cast -> GridMath.distanceFt(self.position(), cast.target().position()) <= cast.rangeFt())
                .mapToDouble(SpellChoice::ev)
                .reduce(0, Math::max);
    }

    private static SpellChoice choice(Outlook outlook, Castable cast, Targets targets, Footing here) {
        return aimedAt(outlook, cast, targetOf(outlook, cast.spell(), targets.enemies(), targets.damage()), targets.enemies(), here);
    }

    /**
     * Whom a spell is meant for: a hold and a word of power go to the enemy on whom they are worth the most, everything else to
     * {@code usual}.
     */
    private static Combatant targetOf(Outlook outlook, Spell spell, List<Combatant> enemies, Combatant usual) {
        if (spell.kind() instanceof SpellKind.Control ctl) {
            return controlTargetFor(outlook, ctl, enemies, usual);
        }
        return spell.kind() instanceof SpellKind.PowerWord word ? wordTargetFor(outlook, word, enemies, usual) : usual;
    }

    /**
     * Whether the cast spends nothing and is at one that it can hurt: a cantrip on one creature. Worth nothing against a target that
     * never fails its save, it is still what a creature with nothing to attack with does: it acts rather than stands.
     */
    private static boolean costsNothingToTry(Castable cast, Combatant target) {
        return cast.slotLevel() == 0 && cast.spell().area() == null && SpellReach.hurts(cast.spell().kind(), target);
    }

    /**
     * The cast aimed at {@code target}, valued with whomever it would catch, less its slot; an area perhaps at another of {@code enemies}. Every spell with
     * an attack roll is a ranged attack, and a cantrip that has one is worth less with an enemy at arm's length
     * ({@link Footing}). A levelled spell is worth what it usually is there too: the price of its slot is a flat guess at what
     * the slot would do later, and marked down against that the spell would stay uncast to the end of the fight.
     */
    private static SpellChoice aimedAt(Outlook outlook, Castable cast, Combatant target, List<Combatant> enemies, Footing here) {
        Spell spell = cast.spell();
        AreaSpellTactics.Aimed aimed = expectedOf(outlook, cast, target, enemies);
        double usual = aimed.value();
        boolean attackCantrip = cast.slotLevel() == 0 && spell.kind() instanceof SpellKind.AttackDamage;
        double worth = attackCantrip ? here.cantrip(usual, Footing.chanceToHit(outlook.self().spellAttackBonus(), target)) : usual;
        double ev = worth - price(outlook.self(), cast) * SLOT_PENALTY;
        boolean forNothing = usual <= 0 && !(spell.kind() instanceof SpellKind.Control) && !costsNothingToTry(cast, target);
        return new SpellChoice(spell, cast.slotLevel(), forNothing ? Math.min(ev, NO_ATTACK) : ev, spell.rangeFt(), aimed.target());
    }

    /** The ground that hurts which the creature holds by its concentration; empty when it holds something else or nothing. */
    private static Optional<SpellKind.HurtfulGround> thornsHeld(Combatant self) {
        return self.spells().stream()
                .filter(held -> held.id().equals(self.concentratingOn()))
                .map(Spell::kind)
                .filter(SpellKind.HurtfulGround.class::isInstance)
                .map(SpellKind.HurtfulGround.class::cast)
                .findFirst();
    }

    // ---- healing, buffs and class riders -------------------------------------------------------

    /**
     * Who is in need of a heal, the neediest first: the {@code allies} at 0 Hit Points in the order given; then, of
     * the conscious ones among them and the healer itself that are below {@link #BADLY_HURT_FRACTION} of their Hit
     * Points, the one with the lowest fraction first, an ally before the healer and the allies in the order given
     * when the fractions are equal. A creature that cannot regain Hit Points (the bone devil's sting) is not among
     * them. A healer can be its own patient: the seed's Cure Wounds heals "A creature you
     * touch", its Healing Word "A creature of your choice that you can see within range", and its Lay On Hands "a
     * creature (which could be yourself)".
     */
    private static List<Combatant> inNeedOfHealing(Combatant self, List<Combatant> allies) {
        List<Combatant> conscious = new ArrayList<>(allies);
        conscious.add(self);
        List<Combatant> inNeed = new ArrayList<>(allies.stream().filter(a -> a.isDying() && a.canRegainHitPoints()).toList());
        conscious.stream()
                .filter(a -> a.isConscious() && a.canRegainHitPoints() && hpFraction(a) < BADLY_HURT_FRACTION)
                .sorted(Comparator.comparingDouble(TacticalPolicy::hpFraction))
                .forEach(inNeed::add);
        return inNeed;
    }

    private static double hpFraction(Combatant c) {
        return (double) c.hp() / c.maxHp();
    }

    private static Integer firstSlotAtLeast(Combatant c, int level) {
        for (Integer slot : c.availableSlotLevels()) {
            if (slot >= level) {
                return slot;
            }
        }
        return null;
    }

    /**
     * The heals a caster has to hand for one creature in need ({@link HealChoice}).
     *
     * @param bonus the one it would cast as a Bonus Action; empty if it has none
     * @param action the one it would cast as an action; empty if it has none
     */
    private record Heals(Optional<HealChoice.Offer> bonus, Optional<HealChoice.Offer> action) {

        static Heals of(TurnApi api, List<Spell> heals, Combatant patient) {
            return new Heals(
                    HealChoice.best(api, heals, Spell.CastingTime.BONUS, patient),
                    HealChoice.best(api, heals, Spell.CastingTime.ACTION, patient));
        }
    }

    /** What the heal step did for one creature in need: nothing, a heal that left the action, or one that took it. */
    private enum Healed {
        NOBODY,
        KEEPING_THE_ACTION,
        WITH_THE_ACTION
    }

    /**
     * The heal step: a caster with a heal spell and a slot heals the neediest creature it can heal this turn
     * ({@link #inNeedOfHealing}, {@link #healSelf}, {@link #healAlly}). A creature it cannot heal this turn does not
     * stand in the way of the next: an ally out of range of every heal, with no walk to it that the caster will make,
     * is passed over for the next in need, the caster itself included. When nobody can be healed this turn the caster
     * walks towards the neediest ally ({@link #walkTowards}), to heal it on a later turn.
     *
     * <p>Returns whether the turn's action was spent, which is so only when a cast spent it: a heal that cannot be
     * delivered never ends the turn.
     */
    private static boolean tryHeal(TurnApi api, MovementTactics moves) {
        Combatant self = api.self();
        List<Spell> healSpells = spellsOfKind(self, SpellKind.Heal.class);
        if (healSpells.isEmpty() || firstSlotAtLeast(self, 1) == null) {
            return false;
        }
        List<Combatant> inNeed = inNeedOfHealing(self, api.allAllies());
        for (Combatant patient : inNeed) {
            Heals heals = Heals.of(api, healSpells, patient);
            Healed healed = patient == self ? healSelf(api, heals) : healAlly(api, moves, patient, heals);
            if (healed != Healed.NOBODY) {
                return healed == Healed.WITH_THE_ACTION;
            }
        }
        inNeed.stream().filter(patient -> patient != self).findFirst()
                .ifPresent(ally -> walkTowards(api, moves, ally, Heals.of(api, healSpells, ally)));
        return false;
    }

    /**
     * The caster heals itself. With a Bonus Action heal it does, and keeps its action; the cast is refused, and
     * nothing spent, when its Bonus Action is gone. Otherwise it spends its action on a heal only when the heal buys
     * a round: its average is at least what the enemies that can act are expected to deal in a round if they all go for
     * the caster, each with its attacks or with its best damage spell.
     */
    private static Healed healSelf(TurnApi api, Heals heals) {
        Combatant self = api.self();
        if (castBonusHeal(api, self, heals)) {
            return Healed.KEEPING_THE_ACTION;
        }
        if (heals.action().isEmpty()) {
            return Healed.NOBODY;
        }
        HealChoice.Offer offer = heals.action().get();
        double expectedDamage = sum(api.enemies().stream().filter(Conditions::canAct).toList(),
                e -> expectedTurnAt(api, self, e));
        boolean healed = buys(self, offer) >= expectedDamage && api.castSpell(offer.spell(), self, offer.slot(), false).isPresent();
        return healed ? Healed.WITH_THE_ACTION : Healed.NOBODY;
    }

    /** What a heal is worth to a caster that weighs it against the blows it expects: its average, or what one of several really heals. */
    private static double buys(Combatant self, HealChoice.Offer offer) {
        boolean ofSeveral = offer.spell().kind() instanceof SpellKind.Heal heal && heal.isOfSeveral();
        return ofSeveral ? offer.restores() : HealChoice.average(self, offer.spell(), offer.slot());
    }

    /** What {@code enemy} is expected to deal in a turn that it spends on {@code victim}: nothing if that one has charmed it. */
    static double expectedTurnAt(Outlook outlook, Combatant victim, Combatant enemy) {
        if (enemy.isCharmedBy(victim)) {
            return 0;
        }
        double cast = bestCast(enemy, victim, ANY_SPELL, Footing.chanceToHit(enemy.spellAttackBonus(), victim) / ASSUMED_HIT,
                sd -> shareAfterASave(outlook, enemy, sd, victim)) * ASSUMED_HIT;
        return Math.max(cast, expectedTurnDamage(enemy, Footing.FREE.seenBy(outlook).against(victim)));
    }

    /**
     * The caster heals an ally this turn if it can, with the first of these that applies:
     *
     * <ol>
     *   <li>an ally at 0 Hit Points that a Bonus Action heal reaches gets that one, and the caster keeps its action;
     *   <li>an ally the action heal reaches from where the caster stands gets that one;
     *   <li>a Bonus Action heal that reaches is cast, and the caster keeps its action: a heal that reaches is used
     *       before one that must be walked for;
     *   <li>the caster walks to the ally for its action heal (a touch) and casts it, if the walk brings it there this
     *       turn and is one it will make ({@link #worthAWalk}, {@link MovementTactics#walkToHelp}).
     * </ol>
     *
     * <p>Otherwise the ally is not healed this turn, and the caster has not moved. Whether a heal reaches, and
     * whether the action or Bonus Action it takes is left, is the engine's to say: a cast it refuses spends nothing.
     */
    private static Healed healAlly(TurnApi api, MovementTactics moves, Combatant ally, Heals heals) {
        if (ally.isDying() && castBonusHeal(api, ally, heals)) {
            return Healed.KEEPING_THE_ACTION;
        }
        if (castActionHeal(api, ally, heals)) {
            return Healed.WITH_THE_ACTION;
        }
        if (castBonusHeal(api, ally, heals)) {
            return Healed.KEEPING_THE_ACTION;
        }
        boolean walkedAndHealed = heals.action().isPresent()
                && api.resources().action()
                && moves.walkToHelp(ally, heals.action().get().spell().rangeFt(), worthAWalk(ally, heals.action().get()), true)
                && castActionHeal(api, ally, heals);
        return walkedAndHealed ? Healed.WITH_THE_ACTION : Healed.NOBODY;
    }

    /**
     * What a walk for a heal may cost the caster. For a conscious ally, less than the heal is expected to restore:
     * its average, or what the ally has lost if that is less (of a heal of several, what it really heals). A caster does not take a strike worth more than the
     * heal it carries. For an ally at 0 Hit Points nothing is set against the walk here, and the movement policy's
     * tolerance alone decides.
     */
    private static double worthAWalk(Combatant ally, HealChoice.Offer heal) {
        return ally.isDying() ? Double.POSITIVE_INFINITY : heal.restores();
    }

    /**
     * Nobody can be healed this turn: the caster with an action heal walks towards the neediest ally as far as it
     * will go, and casts a Bonus Action heal if the walk has brought that into range. Its action is left for the rest
     * of the turn, though not for a Dash ({@link MovementTactics#walkToHelp}).
     */
    private static void walkTowards(TurnApi api, MovementTactics moves, Combatant ally, Heals heals) {
        if (heals.action().isPresent() && api.resources().action()) {
            HealChoice.Offer heal = heals.action().get();
            moves.walkToHelp(ally, heal.spell().rangeFt(), worthAWalk(ally, heal), false);
        }
        castBonusHeal(api, ally, heals);
    }

    /** Cast the Bonus Action heal on {@code patient}, if the caster has one and the engine allows the cast. */
    private static boolean castBonusHeal(TurnApi api, Combatant patient, Heals heals) {
        return heals.bonus().isPresent() && cast(api, heals.bonus().get(), patient);
    }

    /** Cast the action heal on {@code ally}, if the caster has one and the engine allows the cast. */
    private static boolean castActionHeal(TurnApi api, Combatant ally, Heals heals) {
        return heals.action().isPresent() && cast(api, heals.action().get(), ally);
    }

    private static boolean cast(TurnApi api, HealChoice.Offer heal, Combatant patient) {
        return api.castSpell(heal.spell(), patient, heal.slot(), false).isPresent();
    }

    private record BuffValue(double value, List<Combatant> targets) {}

    /** A buff the caster has chosen to cast: the spell, who to aim it at, and its estimated value. */
    private record BuffPlan(Spell spell, Combatant target, double value) {}

    /**
     * Estimated value of casting {@code spell} (a buff) now, with the allies it would cover. Allies are ranked by
     * threat and capped at the target count of the spell at the slot that pays for it; the per-ally benefit credits an extra attack (Haste), a to-hit
     * rider (Bless, about +12% hit) and a small survivability bump for +AC. A creature that has the buff already is
     * not one of them: a buff does not stack, so a second cast gives it nothing and only takes the buff over from
     * the caster that sustains it, which would then cast it again.
     */
    private static BuffValue buffValue(Combatant self, Spell spell, List<Combatant> alliesInRange) {
        if (!(spell.kind() instanceof SpellKind.Buff kind)) {
            return new BuffValue(0, List.of());
        }
        List<Combatant> sorted = new ArrayList<>(alliesInRange.stream().filter(a -> !a.hasBuff(kind.buffId())).toList());
        sorted.sort((a, b) -> Double.compare(threatOf(b), threatOf(a)));
        int targets = kind.targetsAt(Objects.requireNonNullElse(firstSlotAtLeast(self, spell.level()), spell.level()));
        List<Combatant> ranked = sorted.size() > targets ? sorted.subList(0, targets) : sorted;
        double value = 0;
        for (Combatant a : ranked) {
            value = withBuffBenefit(value, kind, a);
        }
        return new BuffValue(value, ranked);
    }

    /** {@code value} plus what the buff is worth to one ally; the terms are added one by one, in order. */
    private static double withBuffBenefit(double value, SpellKind.Buff kind, Combatant ally) {
        double total = value;
        if (kind.extraAttackAction()) {
            total += 0.5 * threatOf(ally); // roughly one extra attack
        }
        if (kind.attackBonusDice() != null) {
            total += 0.12 * threatOf(ally); // +~2.5 to hit is about +12% of output
        }
        if (kind.acBonus() != 0) {
            total += 0.5 * kind.acBonus();
        }
        return total;
    }

    /**
     * The buff step. A caster that has a buff spell it can pay for and is not already concentrating casts the most
     * valuable one, if it beats what its action would otherwise do. Buffs are concentration, so this fires once and
     * then the buffer acts normally while the effect holds. Returns true if the turn's action was spent casting.
     *
     * <p><b>Whom it covers.</b> The creatures of its side that attack, the caster among them: a buff can be cast on
     * oneself (the seed's Bless: "You bless up to three creatures within range").
     *
     * <p><b>Whether it is worth the action.</b> A buff helps for as long as it lasts and costs the turn it is cast on,
     * so it is weighed over {@link #BUFF_ROUNDS} rounds, less the price of its slot, against {@code otherwise}: the
     * value of the attack or spell the action would go to. It is cast only when it is worth more. The value is that
     * of covering every creature it could, in range yet or not. A caster with no ally to cover is weighed the same way,
     * and may bless itself if that is ever worth its turn, but <b>does not cast Haste on itself</b>
     * ({@link #hastes}): the value above says that an attack more each round pays for the turn and the slot, and
     * measured it does not. A lone bard that does it wins less at levels 11 and 17, since the Haste takes the place
     * of a control spell in the one concentration it has.
     *
     * <p><b>Where it is cast from.</b> With an ally it would cover in range, or with no ally to cover at all, from
     * where the caster stands. With allies to cover and none of them in range, it closes in on the strongest first,
     * and casts only if that brought one into range: it does not spend the spell on itself alone when it has allies.
     *
     * @param otherwise what the action would be worth if it did not go to a buff; asked only of a caster that has a
     *     buff to cast and somebody to cast it on
     */
    private static boolean tryBuff(TurnApi api, MovementTactics moves, DoubleSupplier otherwise) {
        Combatant self = api.self();
        if (self.concentratingOn() != null || !api.resources().action() || api.resources().slotSpent()) {
            return false;
        }
        List<Spell> payable = spellsOfKind(self, SpellKind.Buff.class).stream().filter(s -> firstSlotAtLeast(self, s.level()) != null).toList();
        if (payable.isEmpty()) {
            return false; // before anybody's attacks are weighed: hardly anybody knows a buff
        }
        // Creatures that actually attack are worth buffing.
        List<Combatant> allies = api.allies().stream().filter(a -> threatOf(a) > 0).toList();
        List<Combatant> covered = new ArrayList<>(allies);
        if (threatOf(self) > 0) {
            covered.add(self);
        }
        List<Spell> affordable = payable.stream().filter(s -> !(allies.isEmpty() && hastes(s))).toList();
        if (covered.isEmpty() || affordable.isEmpty() || !worthTheAction(self, affordable, covered, otherwise)) {
            return false;
        }

        boolean anAllyInRange = affordable.stream().anyMatch(s -> !inRangeOf(self, allies, s).isEmpty());
        Optional<BuffPlan> plan = allies.isEmpty() || anAllyInRange
                ? bestBuffInRange(self, covered, affordable)
                : approachForBuff(api, moves, allies, covered, affordable);
        if (plan.isEmpty()) {
            return false;
        }
        Spell spell = plan.get().spell();
        var cast = api.castSpell(spell, plan.get().target(), firstSlotAtLeast(self, spell.level()), false);
        return cast.isPresent() && spell.action() == Spell.CastingTime.ACTION;
    }

    /** Whether the spell is Haste, by what it does: it grants one more attack each round. */
    private static boolean hastes(Spell spell) {
        return spell.kind() instanceof SpellKind.Buff buff && buff.extraAttackAction();
    }

    /** Whether the best of the buffs, over the rounds a buff is assumed to help and less its slot, beats {@code otherwise}. */
    private static boolean worthTheAction(
            Combatant self, List<Spell> affordable, List<Combatant> covered, DoubleSupplier otherwise) {
        double best = affordable.stream()
                .mapToDouble(s -> buffValue(self, s, covered).value() * BUFF_ROUNDS - s.level() * SLOT_PENALTY)
                .max()
                .orElse(0);
        return best > otherwise.getAsDouble();
    }

    /** Rank affordable buffs by value against the creatures currently in range; the first of equal values wins. */
    private static Optional<BuffPlan> bestBuffInRange(Combatant self, List<Combatant> combatants, List<Spell> affordable) {
        List<BuffPlan> plans = affordable.stream()
                .map(s -> planFor(s, buffValue(self, s, inRangeOf(self, combatants, s))))
                .flatMap(Optional::stream)
                .filter(p -> p.value() > 0)
                .toList();
        return Picks.firstMax(plans, BuffPlan::value);
    }

    /**
     * No ally in range: approach the strongest ally for the highest-level affordable buff, then cast it on whoever of
     * {@code covered} is in range from there, or not at all if the walk brought no ally into range.
     */
    private static Optional<BuffPlan> approachForBuff(
            TurnApi api, MovementTactics moves, List<Combatant> allies, List<Combatant> covered, List<Spell> affordable) {
        Combatant strongest = Picks.firstMax(allies, TacticalPolicy::threatOf).orElseThrow();
        Spell spell = Picks.firstMax(affordable, Spell::level).orElseThrow();
        moves.walkToHelp(strongest, spell.rangeFt(), Double.POSITIVE_INFINITY, false);
        if (inRangeOf(api.self(), allies, spell).isEmpty()) {
            return Optional.empty();
        }
        return planFor(spell, buffValue(api.self(), spell, inRangeOf(api.self(), covered, spell)));
    }

    /** The plan to cast {@code spell} at the allies' best-ranked member, or empty if it would cover nobody. */
    private static Optional<BuffPlan> planFor(Spell spell, BuffValue value) {
        return value.targets().isEmpty() ? Optional.empty() : Optional.of(new BuffPlan(spell, value.targets().get(0), value.value()));
    }

    private static List<Combatant> inRangeOf(Combatant self, List<Combatant> allies, Spell s) {
        return within(self, allies, s.rangeFt());
    }

    /**
     * Metamagic (Sorcerer): after the main action, spend Sorcery Points to cast a damage cantrip as a Bonus Action - a
     * second spell in the turn. Fires when the caster has a 'sorcery' pool, a free bonus action, a damage cantrip, and
     * an enemy to aim it at ({@link #followUpTarget}). It follows a cantrip or a weapon attack: a turn whose action
     * went to a levelled spell was played the other way round by the action step ({@link #castChosen}), and has no
     * Bonus Action left.
     */
    private static void tryQuickenedCantrip(TurnApi api, Targets targets, TacticsWeights weights) {
        secondCantrip(api, targets.damage()).ifPresent(
                cantrip -> followUpTarget(api, cantrip, targets.damage(), targets.enemies(), weights).ifPresent(
                        target -> api.castSpell(cantrip, target, 0, true, thenAt(api, cantrip, 0, target, targets.enemies(), weights))));
    }

    /**
     * The cantrip a sorcerer would cast as its second spell of the turn: its first damage cantrip that can hurt the
     * turn's damage target, if it has its Bonus Action beside its action and the Sorcery Points.
     */
    private static Optional<Spell> secondCantrip(TurnApi api, Combatant damageTarget) {
        Combatant self = api.self();
        boolean both = api.resources().bonus() && !api.resources().actionOrBonus();
        if (!both || self.resourceCount(ResourceIds.SORCERY) < ResourceIds.QUICKENED_SPELL_COST) {
            return Optional.empty();
        }
        return self.cantrips().stream().filter(cantrip -> SpellReach.hurts(cantrip.kind(), damageTarget)).findFirst();
    }

    /**
     * Whom the second spell of a turn is aimed at, asked when it is cast: the first spell may have changed who is worth
     * it. The turn's damage target, if it still stands, is not asleep and is in range; when it has dropped to 0 Hit
     * Points or is held by something damage ends, the best-scored enemy in range among those worth attacking as they
     * are now ({@link #worthAttacking}: a sleeping one only when every conscious enemy sleeps). Empty when that leaves
     * nobody: the spell is not thrown at the fallen, nor at a sleeper while somebody else is up, nor at a creature that it
     * cannot hurt.
     *
     * @param enemies the opponents of the turn, some of whom may have dropped since it began
     */
    private static Optional<Combatant> followUpTarget(
            TurnApi api, Spell cantrip, Combatant damageTarget, List<Combatant> enemies, TacticsWeights weights) {
        List<Combatant> candidates = damageTarget.isInTheFight() && !damageTarget.heldUntilDamaged()
                ? List.of(damageTarget)
                : worthAttacking(standing(enemies)).stream().filter(e -> SpellReach.hurts(cantrip.kind(), e)).toList();
        return bestWithin(api, candidates, cantrip.rangeFt(), weights);
    }

    /**
     * Whom the rest of a spell's rays go at when {@code target} has dropped: the other enemies that stand and that it can
     * hurt, the best-scored first. One that is held by something damage ends is among them only when all of the others are.
     * Nobody is looked for when the spell has no ray to go on with. For a spell that goes on from its target to further
     * creatures, those are {@link #furtherTargets}.
     */
    private static List<Combatant> thenAt(
            TurnApi api, Spell spell, int slotLevel, Combatant target, List<Combatant> enemies, TacticsWeights weights) {
        if (spell.kind() instanceof SpellKind.SaveDamage sd && sd.targets() != null) {
            return furtherTargets(api, AverageRoll.of(api.self(), sd, slotLevel), slotLevel, target, enemies).stream()
                    .map(Scored::enemy)
                    .toList();
        }
        if (spell.kind() instanceof SpellKind.Control ctl && ctl.targets() != null) {
            return furtherHeld(api, spell, ctl, slotLevel, target, enemies).stream().map(Scored::enemy).toList();
        }
        return spell.kind() instanceof SpellKind.AttackDamage ad && raysOf(api.self(), spell, ad, slotLevel) > 1
                ? thenAt(api, target, standing(enemies).stream().filter(e -> SpellReach.hurts(ad, e)).toList(), weights)
                : List.of();
    }

    /** The same for an attack of a monster's routine: nobody, unless it is a spell with several rays. */
    private static List<Combatant> thenAt(
            TurnApi api, AttackProfile spell, Combatant target, List<Combatant> enemies, TacticsWeights weights) {
        return spell.isASpell() && spell.casting().rolls() > 1
                ? thenAt(api, target, standing(enemies).stream().filter(e -> spell.averageDamageTo(e) > 0 && !e.isProofAgainstMagic()).toList(), weights)
                : List.of();
    }

    private static List<Combatant> thenAt(TurnApi api, Combatant target, List<Combatant> hurt, TacticsWeights weights) {
        return worthAttacking(hurt.stream().filter(e -> e != target).toList()).stream()
                .map(e -> new Scored(e, scoreTarget(api, e, weights)))
                .sorted(Comparator.comparingDouble(Scored::score).reversed())
                .map(Scored::enemy)
                .toList();
    }

    /** An enemy and its score as a target ({@link #scoreTarget}), which is worked out once for a comparison with many. */
    private record Scored(Combatant enemy, double score) {}

    /** Those of the turn's opponents that have not dropped since it began, in the order they were in. */
    private static List<Combatant> standing(List<Combatant> enemies) {
        return enemies.stream().filter(Combatant::isInTheFight).toList();
    }

    /**
     * Lay on Hands (Paladin): a Bonus Action top-up from the healing pool, costing no spell slot, for whoever needs it
     * most ({@link #inNeedOfHealing}) among the allies the paladin can touch and the paladin itself. It does not walk for it.
     * It uses only the bonus action, so the paladin still takes its action normally this turn.
     */
    private static void tryLayOnHands(TurnApi api) {
        Combatant self = api.self();
        if (self.resourceCount(ResourceIds.LAY_ON_HANDS) <= 0 || !api.resources().bonus()) {
            return;
        }
        List<Combatant> withinTouch = api.allAllies().stream()
                .filter(a -> GridMath.distanceFt(self.position(), a.position()) <= ResourceIds.LAY_ON_HANDS_REACH_FT)
                .toList();
        inNeedOfHealing(self, withinTouch).stream().findFirst().ifPresent(api::layOnHands);
    }

    /**
     * Second Wind (Fighter): for the Bonus Action, once as many Hit Points are missing as it gives on average. It comes before
     * anything else the Bonus Action could go to on the turn, and a use is not saved for a worse moment.
     */
    private static void trySecondWind(TurnApi api) {
        Combatant self = api.self();
        if (self.resourceCount(ResourceIds.SECOND_WIND) > 0 && Healing.missing(self) >= SECOND_WIND_AVERAGE + self.level()) {
            api.secondWind();
        }
    }

    /**
     * The mark step: Hunter's Mark (Ranger) and Hex (Warlock), for a Bonus Action before the attacks that carry it. The mark
     * goes on the creature the turn's attacks will go at ({@link #markTarget}).
     *
     * <ul>
     *   <li>A creature that concentrates on its mark moves it when the creature marked is down, for nothing but the Bonus
     *       Action, and does nothing while that one stands. A Hex cannot be moved on the turn on which its creature dropped:
     *       the engine refuses it, and nothing else is tried.
     *   <li>One that concentrates on something else keeps that.
     *   <li>Otherwise a mark that a free use pays for is cast; a ranger out of uses and without slots marks no more.
     *   <li>A mark that costs a slot is cast when it is worth more than the slot's best other use ({@link #worthItsSlot}).
     * </ul>
     */
    private static void tryMark(TurnApi api, MovementTactics moves, Targets targets, TacticsWeights weights) {
        Combatant self = api.self();
        Optional<Spell> known = spellsOfKind(self, SpellKind.Mark.class).stream().findFirst();
        if (known.isEmpty() || !api.resources().bonus()) {
            return;
        }
        Spell mark = known.get();
        if (self.concentratingOn() != null) {
            boolean marksTheFallen = self.concentratingOn().equals(mark.id())
                    && targets.enemies().stream().noneMatch(e -> e.id().equals(self.markedTarget()));
            if (marksTheFallen) {
                api.moveMark(markTarget(api, moves, targets, weights));
            }
            return;
        }
        if (self.resourceCount(mark.id()) > 0) {
            api.castSpell(mark, markTarget(api, moves, targets, weights));
        } else if (!api.resources().slotSpent() && worthItsSlot(api, mark, targets)) {
            api.castSpell(mark, markTarget(api, moves, targets, weights), firstSlotAtLeast(self, mark.level()), false);
        }
    }

    /**
     * Whom a mark goes on: the creature the attacks of the turn will go at. For a creature whose action goes to its weapon or
     * routine that is the one it will attack ({@link MovementTactics#weaponTarget}); for one that casts, or has nothing to
     * attack with, the damage target.
     */
    private static Combatant markTarget(TurnApi api, MovementTactics moves, Targets targets, TacticsWeights weights) {
        OptionalInt rangeFt = attackRangeFt(api.self(), targets.damage());
        return rangeFt.isEmpty() || actionOptions(api, targets, weights).casts()
                ? targets.damage()
                : moves.weaponTarget(targets.damage(), rangeFt.getAsInt(), targets.toAttack());
    }

    /**
     * Whether a mark that costs a slot (Hex) is worth it: more than the best the caster's other levelled spells could do with
     * the slot now, as the action step values them, and more than nothing.
     *
     * <p>The mark adds its die to every hit of the caster's cantrip for the rest of the fight. So its worth is the attack rolls
     * of the caster's best attack cantrip that are expected to hit in a turn, times what the die adds to a hit, times the
     * rounds the fight has left, less the price of the slot. A hit adds the die's average, but no more than what one average
     * hit leaves the damage target. The rounds are the Hit Points of all the enemies over what those attacks are expected to
     * deal a turn, rounded up, and at most {@link #MOST_ROUNDS_OF_A_MARK}. For a caster with no attack cantrip that can hurt
     * the damage target it is worth nothing, and so is a die that cannot hurt it. A caster that counts its weapons for a mark
     * ({@link org.omnomnom.dnd.sim.domain.combat.spell.CastingWays#marksByWeapons}) reckons with the attacks of its best
     * weapon instead where those deal more.
     */
    private static boolean worthItsSlot(Outlook outlook, Spell mark, Targets targets) {
        Combatant self = outlook.self();
        Integer slot = firstSlotAtLeast(self, mark.level());
        Optional<HitsOfATurn> attack = hitsForAMark(self, targets.damage());
        if (slot == null || attack.isEmpty() || !(mark.kind() instanceof SpellKind.Mark kind)
                || targets.damage().isUnhurtBy(kind.damageType())) {
            return false;
        }
        double perHit = Math.clamp(targets.damage().hp() - attack.get().perHit(), 0, kind.extraDamage().mean());
        double hitPoints = sum(targets.enemies(), Combatant::hp);
        double rounds = Math.min(MOST_ROUNDS_OF_A_MARK, Math.ceil(hitPoints / attack.get().perTurn()));
        double worth = attack.get().hits() * perHit * rounds - slot * SLOT_PENALTY;
        double other = castable(outlook, targets.enemies(), false).stream()
                // A cast that takes no slot competes with the mark only for Concentration.
                .filter(cast -> price(self, cast) > 0 || cast.slotLevel() > 0 && cast.spell().concentration())
                .mapToDouble(cast -> choice(outlook, cast, targets, Footing.FREE).ev())
                .max()
                .orElse(0);
        return worth > Math.max(0, other);
    }

    /**
     * What the die of a mark would go on: the turn of the caster's best attack cantrip, or of its best weapon where it counts
     * that and it deals more; the cantrip of equals.
     */
    private static Optional<HitsOfATurn> hitsForAMark(Combatant self, Combatant target) {
        Optional<HitsOfATurn> cantrip = bestCantripAttack(self, target);
        if (!self.marksByWeapons()) {
            return cantrip;
        }
        return Picks.firstMax(Stream.concat(cantrip.stream(), bestWeaponAttacks(self, target).stream()).toList(), HitsOfATurn::perTurn);
    }

    /** Of the caster's weapons that can hurt {@code target}, the one whose Attack action deals most to it. */
    private static Optional<HitsOfATurn> bestWeaponAttacks(Combatant self, Combatant target) {
        List<HitsOfATurn> attacks = self.activeAttacks().stream()
                .filter(weapon -> weapon.averageDamageTo(target) > 0)
                .map(weapon -> new HitsOfATurn((1 + self.extraAttacks()) * Footing.chanceToHit(weapon.attackBonus(), target),
                        weapon.averageDamageTo(target)))
                .toList();
        return Picks.firstMax(attacks, HitsOfATurn::perTurn);
    }

    /**
     * What an attack cantrip, or the Attack action with a weapon, does in a turn.
     *
     * @param hits how many of its attack rolls are expected to hit
     * @param perHit the average damage of one that hits
     */
    private record HitsOfATurn(double hits, double perHit) {

        /** What it is expected to deal a turn. */
        double perTurn() {
            return hits * perHit;
        }
    }

    /** Of the caster's cantrips with an attack roll that can hurt {@code target}, the one that deals most in a turn. */
    private static Optional<HitsOfATurn> bestCantripAttack(Combatant self, Combatant target) {
        List<HitsOfATurn> attacks = self.cantrips().stream()
                .filter(cantrip -> cantrip.kind() instanceof SpellKind.AttackDamage && SpellReach.hurts(cantrip.kind(), target))
                .map(cantrip -> cantripAttack(self, cantrip, (SpellKind.AttackDamage) cantrip.kind(), target))
                .toList();
        return Picks.firstMax(attacks, HitsOfATurn::perTurn);
    }

    private static HitsOfATurn cantripAttack(Combatant self, Spell cantrip, SpellKind.AttackDamage ad, Combatant target) {
        double hits = raysOf(self, cantrip, ad, 0) * Footing.chanceToHit(self.spellAttackBonus(), target);
        return new HitsOfATurn(hits, averageRay(self, ad, 0, target));
    }

    /**
     * Steady Aim (Rogue): a creature that has it and means to attack with a weapon takes it when some enemy can be
     * attacked from where it stands, and attacks without moving ({@link #attackFromHere}): with the rapier when somebody is
     * beside it, and else with the bow. The Advantage makes up for an enemy at arm's length. What it would have to walk for,
     * a better target or the better weapon, is not weighed against the Advantage. When nobody can be attacked from where it
     * stands it does not aim, and closes in as any other creature does. Returns the attack it aimed; the engine refuses it to
     * a creature that has moved or has spent its Bonus Action ({@link TurnApi#steadyAim}).
     */
    private static Optional<WeaponAttack> trySteadyAim(TurnApi api, Targets targets, TacticsWeights weights) {
        Combatant self = api.self();
        if (self.features().stream().noneMatch(Feature::steadyAim) || !attacksWithAWeapon(api, targets, weights)) {
            return Optional.empty();
        }
        return attackFromHere(api, targets.toAttack(), TacticalPolicy::utmostRangeFt, weights)
                .filter(attack -> !breathBeats(api, attack))
                .filter(attack -> api.steadyAim());
    }

    /** Whether the action of the turn is there and would go to a weapon: not to a spell, a routine or a save action. */
    private static boolean attacksWithAWeapon(TurnApi api, Targets targets, TacticsWeights weights) {
        Combatant self = api.self();
        return api.resources().action() && primaryWeapon(self) != null && routinesOf(self).isEmpty() && self.statBlock().saveActions().isEmpty()
                && !actionOptions(api, targets, weights).casts();
    }

    // ---- the turn ------------------------------------------------------------------------------

    /**
     * The last step of a turn, however it ended. A Bonus Action that is still free goes to a Dash that gives something beside its
     * movement (Adrenaline Rush's Temporary Hit Points), by a creature that has none of them while an enemy is still there.
     */
    private static void finish(TurnApi api) {
        Combatant self = api.self();
        if (self.features().stream().anyMatch(f -> f.gainsByADash(self)) && api.resources().bonus() && self.tempHp() == 0
                && !api.enemies().isEmpty()) {
            api.dashForBonusAction();
        }
    }

    private static void act(TurnApi turn, TacticsWeights weights) {
        // Every step up to the action goes through this: no Bonus Action may cost a creature its action.
        TurnApi api = ActionFirst.of(turn);
        MovementTactics moves = new MovementTactics(api, weights);
        // Rage lasts, so it is worth the most when it begins the turn: nothing else a creature that has it can do with a
        // Bonus Action comes before it.
        api.startLastingFeature();
        // A creature that lies Prone and can stand up does, before anything else: everything after it is worked out with
        // the movement that is left.
        api.standUp();
        // Lay on Hands first: a free bonus-action top-up that keeps the action open. Healing then takes priority when
        // somebody is down or badly hurt.
        tryLayOnHands(api);
        trySecondWind(api);
        if (tryHeal(api, moves)) {
            return;
        }

        List<Combatant> enemies = api.enemies();
        if (enemies.isEmpty()) {
            return;
        }

        // Best to kill; the first of equals wins. A creature that damage would free (Hypnotic Pattern) is left alone while
        // anybody else stands.
        List<Combatant> toAttack = worthAttacking(enemies);
        Combatant damageTarget = Picks.firstMax(toAttack, e -> scoreTarget(api, e, weights)).orElseThrow();
        Targets targets = new Targets(enemies, toAttack, damageTarget);

        // An ally beside it that sleeps, if that one is worth more awake than what the action would else do.
        if (wokeAnAlly(api, damageTarget, () -> actionOptions(api, targets, weights).value())) {
            return;
        }

        // A buff (Bless, Haste), if we are not concentrating and it is worth more than what the action would else do.
        if (tryBuff(api, moves, () -> doneThisTurn(api, moves, targets, actionOptions(api, targets, weights)))) {
            return;
        }

        // Steady Aim (bonus action) at somebody it can attack from where it stands; it then attacks that one.
        Optional<WeaponAttack> aimed = trySteadyAim(api, targets, weights);
        // Hunter's Mark or Hex on the creature it will attack (bonus action), before attacking.
        tryMark(api, moves, targets, weights);
        if (aimed.isPresent()) {
            strike(api, moves, aimed.get(), targets, weights);
        } else {
            WildShapeTactics.chooseForm(
                    api, moves, targets.damage(), targets.toAttack(), () -> cantripFromHere(api, targets), weights);
            castOrAttack(api, moves, targets, weights);
        }
        breakFree(api, moves, targets);
        // A rampage goes on from an attack, so it comes after the action and before what else a Bonus Action could do.
        SpecialMoveTactics.rampage(turn, moves);
        bonusActionInsteadOfTheAction(turn);

        // Sorcerer Metamagic: a quickened cantrip as a bonus action, after the action.
        tryQuickenedCantrip(turn, targets, weights);

        // A monster's bonus-action save action, after everything else, from where it now stands. Like the two
        // bonus-action steps above it is not reached on a turn whose action went to a heal or a buff.
        SaveActionTactics.useForBonusAction(turn);
    }

    /**
     * Of the allies within 5 feet that sleep a sleep somebody else can end, the one whose turn is expected to deal {@code foe} the
     * most, by its attacks or by its best damage spell, is woken with the action when that is at least what the creature's own
     * action is worth ({@code otherwise}): an ally awake is another whole turn. The first of equals is. Nobody walks to a
     * sleeper. Returns whether the action went to it, and the turn with it.
     *
     * @param foe whom the creature itself would go for
     */
    private static boolean wokeAnAlly(TurnApi api, Combatant foe, DoubleSupplier otherwise) {
        List<Combatant> asleep = api.allies().stream().filter(Combatant::canBeWoken).toList();
        return Picks.firstMax(within(api.self(), asleep, WAKING_REACH_FT), ally -> expectedTurnAt(api, foe, ally))
                .filter(ally -> expectedTurnAt(api, foe, ally) >= otherwise.getAsDouble())
                .filter(api::wake)
                .isPresent();
    }

    /**
     * The creature's action is spent, and on no attack: it went to a save action, mostly from where the creature stood, or to a
     * spell of its stat block. One that fights hand to hand closes in with the movement it has left, as it does after any other
     * action, so that it can strike on its next turn; whom it goes for is chosen anew, for the one it had in mind may have been
     * felled. One that fights from afar has no business there.
     */
    private static void closeInForTheNextTurn(TurnApi api, MovementTactics moves, Targets before, TacticsWeights weights) {
        List<Combatant> enemies = standing(before.enemies());
        if (enemies.isEmpty() || fightsFromAfar(api.self())) {
            return;
        }
        List<Combatant> toAttack = worthAttacking(enemies);
        Combatant target = Picks.firstMax(toAttack, e -> scoreTarget(api, e, weights)).orElseThrow();
        closeInAnew(api, moves, new Targets(enemies, toAttack, target));
    }

    /** Close in on whom the creature would attack from where it now stands, with its action spent. */
    private static void closeInAnew(TurnApi api, MovementTactics moves, Targets targets) {
        attackRangeFt(api.self(), targets.damage()).ifPresent(rangeFt -> moves.closeInAnew(targets.damage(), rangeFt, targets.toAttack()));
    }

    /**
     * A creature that something holds, and whose action is still there after the action step, tries to break free with
     * it: from where it is held it could do nothing to anybody. If it does, it closes in with the movement it then has.
     * A creature that can attack or cast from where it is held does that and stays held. Measured, that wins as often
     * as breaking free first.
     */
    private static void breakFree(TurnApi api, MovementTactics moves, Targets targets) {
        if (api.self().isHeld() && api.resources().action() && api.escape()) {
            closeInAnew(api, moves, targets);
        }
    }

    /**
     * A creature that has one of its action and its Bonus Action has kept the action until now ({@link ActionFirst}). One
     * whose action is still there had no use for it: it asks once more for what it gave up for it, a heal, or else the Rage
     * it would have begun the turn with. The first of them to be legal spends both. A form of a Beast is taken for its
     * attacks and so not without the action.
     */
    private static void bonusActionInsteadOfTheAction(TurnApi turn) {
        if (!turn.resources().actionOrBonus() || !turn.resources().action()) {
            return;
        }
        tryLayOnHands(turn);
        trySecondWind(turn);
        Combatant self = turn.self();
        if (firstSlotAtLeast(self, 1) != null) {
            List<Spell> heals = spellsOfKind(self, SpellKind.Heal.class);
            for (Combatant patient : inNeedOfHealing(self, turn.allAllies())) {
                castBonusHeal(turn, patient, Heals.of(turn, heals, patient));
            }
        }
        turn.startLastingFeature();
    }

    /**
     * The opponents of a turn, and the one the policy picked among them before it moved.
     *
     * @param toAttack those of {@code enemies} a weapon is turned on: all but the ones that damage would free, or
     *     all of them when there is nobody else
     * @param damage the best to kill of those
     */
    private record Targets(List<Combatant> enemies, List<Combatant> toAttack, Combatant damage) {}

    /**
     * The enemies worth attacking: those that are not held by something damage ends (Hypnotic Pattern), since to hit
     * such a creature is to hand it its turns back. When every enemy is held that way, all of them: one has to be
     * woken, and the first blow makes it the one everybody then attacks.
     */
    static List<Combatant> worthAttacking(List<Combatant> enemies) {
        List<Combatant> free = enemies.stream().filter(e -> !e.heldUntilDamaged()).toList();
        return free.isEmpty() ? enemies : free;
    }

    /**
     * Cast if a spell beats the weapon; otherwise make weapon attacks. A creature with a save action (a breath weapon)
     * uses it instead when it is worth more than whichever of the two it would otherwise do; if it then cannot bring
     * anybody into the area, it does that after all. Its attacks then count for what they do this turn
     * ({@link #attacksThisTurn}): a dragon does not walk past the fighter beside it, its breath unspent, for the sake of
     * claws that would be worth more at a wizard it cannot reach. A spell on itself, the action of a monster that can make itself
     * Invisible, is weighed against all of that. After any of these it closes in for its next turn
     * ({@link #closeInForTheNextTurn}): one that throws an Ice Storm from 64 ft would else have nobody in reach of its claws until then.
     *
     * <p>Whichever it means to do, it closes in for it on the creature it has in mind: the spell's target at the
     * spell's range, or the opponent it attacks at its routine's or weapon's range. When nothing can be done to that
     * creature this turn, the action may go to a Dash instead ({@link MovementTactics#closeInOrDash}), and nothing
     * more is done with it: no attack follows a Dash, not even one a Haste action would pay for.
     */
    private static void castOrAttack(TurnApi api, MovementTactics moves, Targets targets, TacticsWeights weights) {
        List<AttackRoutine> routines = routinesOf(api.self());
        AttackProfile weapon = weaponAgainst(api.self(), targets.damage());
        ActionOptions options = actionOptions(api, targets, weights);
        SpellChoice spell = options.spell();

        DoubleSupplier otherwise = () -> doneThisTurn(api, moves, targets, options);
        boolean isSpent = LegendaryTactics.castOnItself(api,
                () -> Math.max(otherwise.getAsDouble(), SaveActionTactics.worthForAction(api, targets.damage())))
                || SaveActionTactics.usedForAction(api, moves, targets.damage(), otherwise);
        if (isSpent) {
            closeInForTheNextTurn(api, moves, targets, weights);
            return;
        }
        if (options.casts()) {
            if (breathedInsteadOfTheCantrip(api, spell)) {
                attackFromHere(api, targets.toAttack(), TacticalPolicy::weaponRangeFt, weights)
                        .filter(attack -> hasAttacksLeft(api))
                        .ifPresent(next -> strike(api, moves, next, targets, weights));
                closeInForTheNextTurn(api, moves, targets, weights);
                return;
            }
            cast(api, moves, spell, targets, weights);
        } else if (!routines.isEmpty()) {
            attackWithRoutine(api, moves, routines, targets, weights);
        } else if (weapon != null) {
            attackWithWeapon(api, moves, weapon, targets, weights);
        }
        // With nothing else to do with its action, it breathes on whoever it can.
        if (api.resources().action()) {
            SaveActionTactics.breathed(api, api.breaths(), 0);
        }
    }

    /**
     * Whether the creature breathed instead of the cantrip it was about to cast, because that is expected to do more. A
     * spell that takes a slot is never given up for it.
     */
    private static boolean breathedInsteadOfTheCantrip(TurnApi api, SpellChoice spell) {
        return spell.spell().level() == 0 && SaveActionTactics.breathed(api, api.breaths(), spell.ev());
    }

    /**
     * What the action will do this turn if it goes to neither a save action nor a buff: the spell the creature would cast, or
     * its attacks as far as it gets to make them ({@link #attacksThisTurn}).
     */
    private static double doneThisTurn(TurnApi api, MovementTactics moves, Targets targets, ActionOptions options) {
        return options.casts() ? options.spell().ev() : attacksThisTurn(api, moves, targets);
    }

    /**
     * What the Attack action is worth this turn, at whom it will go ({@link MovementTactics#wouldAttack}) and from as near as
     * the creature then comes: at the target if it gets to it, else at somebody it does get to, else what carries that far. An
     * attack that is not made is worth nothing. A save action that is a part of the routine counts as it would count alone.
     */
    private static double attacksThisTurn(TurnApi api, MovementTactics moves, Targets targets) {
        Combatant self = api.self();
        OptionalInt rangeFt = attackRangeFt(self, targets.damage());
        if (rangeFt.isEmpty()) {
            return NO_ATTACK;
        }
        Combatant attacked = moves.wouldAttack(targets.damage(), rangeFt.getAsInt(), targets.toAttack());
        int distanceFt = moves.distanceOnceClosedIn(attacked, rangeFt.getAsInt());
        return attackActionAt(api, attacked, distanceFt, savesOnceClose(api, attacked));
    }

    /**
     * What the Attack action is worth against {@code target} from this many feet off, counting what carries that far.
     *
     * @param insteadOfAnAttack what a save action in the place of an attack of a routine is worth
     */
    private static double attackActionAt(
            TurnApi api, Combatant target, int distanceFt, ToDoubleFunction<AttackRoutine.Slot> insteadOfAnAttack) {
        Combatant self = api.self();
        Footing there = Footing.of(api).against(target);
        List<AttackRoutine> routines = routinesOf(self);
        return routines.isEmpty()
                ? strongest(self, self.activeAttacks().stream().filter(weapon -> usableAt(weapon, distanceFt)).toList(), there)
                        .map(weapon -> attackActionWith(self, weapon, there)).orElse(0.0)
                : routines.stream().mapToDouble(r -> routineDamageAt(self, r, distanceFt, there, insteadOfAnAttack)).max().orElse(0);
    }

    /**
     * What the creature's action is worth against {@code target} from this many feet off: the most of its Attack action with
     * what carries that far and of each spell that does; 0 when nothing does. It is what a creature weighs that may have to
     * walk through ground that hurts to come nearer ({@link MovementTactics}).
     */
    static double worthFrom(TurnApi api, Combatant target, int distanceFt) {
        List<Combatant> enemies = standing(api.enemies());
        Footing there = Footing.of(api).against(target);
        double spells = castable(api, enemies, api.resources().slotSpent()).stream()
                .filter(cast -> cast.spell().rangeFt() >= distanceFt)
                .mapToDouble(cast -> aimedAt(api, cast, target, enemies, there).ev())
                .max()
                .orElse(0);
        double attacks = attackActionAt(api, target, distanceFt, slot -> SaveActionTactics.works(api, slot.saveActions(), distanceFt, target)
                ? SaveActionTactics.worthOnceCloseTo(api, slot.saveActions(), target)
                : 0);
        return Math.max(0, Math.max(attacks, spells));
    }

    /**
     * What a creature's action can go to, valued: its weapon or routine, and its best spell.
     *
     * @param weaponEv what is expected of its Attack action, save actions that are a part of its routine included;
     *     {@link #NO_ATTACK} for a creature with nothing to attack with
     * @param spell the best spell to cast; null for a creature with none
     */
    private record ActionOptions(double weaponEv, SpellChoice spell) {

        /** Whether the spell is worth more than the weapon. */
        boolean casts() {
            return spell != null && spell.ev() > weaponEv;
        }

        /** The value of whichever of the two the creature would do. */
        double value() {
            return casts() ? spell.ev() : weaponEv;
        }
    }

    private static ActionOptions actionOptions(TurnApi api, Targets targets, TacticsWeights weights) {
        Combatant self = api.self();
        boolean armed = primaryWeapon(self) != null || !routinesOf(self).isEmpty();
        Footing here = Footing.of(api);
        Combatant target = targets.damage();
        double weaponEv = armed
                ? turnDamage(self, here.against(target), savesOnceClose(api, target))
                : NO_ATTACK;
        SpellChoice spell = bestSpell(api, targets, here, api.resources().slotSpent());
        return new ActionOptions(weaponEv, spell);
    }

    /**
     * Close in to the spell's range of its target and cast it from there. When the spell cannot be brought to bear
     * this turn, or is not cast after all, the creature falls back on what reaches ({@link #fallBack}); only a
     * creature with nothing that reaches walks on or Dashes as the movement policy has it.
     */
    private static void cast(TurnApi api, MovementTactics moves, SpellChoice spell, Targets targets, TacticsWeights weights) {
        int rangeFt = spell.rangeFt();
        if (fellBackInsteadOfClosingIn(api, moves, spell.target(), rangeFt, targets, weights)) {
            return;
        }
        if (moves.closeInOrDash(spell.target(), rangeFt, actsFrom(api, spell.target(), targets.enemies(), rangeFt), targets.enemies())) {
            return;
        }
        if (GridMath.distanceFt(api.self().position(), spell.target().position()) <= rangeFt) {
            castChosen(api, spell, targets.damage(), targets.enemies(), weights);
        }
        if (api.resources().action()) {
            fallBack(api, moves, targets, weights);
        }
    }

    /**
     * What the action step chose cannot be done to {@code target} this turn: no walk the creature accepts brings it
     * within {@code rangeFt}. If something else reaches from where the creature stands, it does that with its action,
     * and then closes in on the target with the movement it has, for the next turn. It does not Dash away from an
     * opponent it could have done something to. Returns whether that is what happened.
     */
    private static boolean fellBackInsteadOfClosingIn(
            TurnApi api, MovementTactics moves, Combatant target, int rangeFt, Targets targets, TacticsWeights weights) {
        if (moves.reachesThisTurn(target, rangeFt) || !fallBack(api, moves, targets, weights)) {
            return false;
        }
        moves.closeIn(target, rangeFt);
        return true;
    }

    /**
     * Fall back on what reaches: the action step chose something and could not do it, and the action is unspent.
     * The creature chooses again among what it can do from where it stands: each cantrip and each levelled spell it
     * can pay for (not a second slot this turn, and no second spell that needs concentration) that has an enemy
     * within its range, valued as usual against the enemy it would be aimed at among those in range; and the weapon
     * attack it can make without moving ({@link #attackFromHere}). The better of the two is done, by the same measure
     * as the first time ({@link ActionOptions#casts}). Who stands and who sleeps is asked anew, since a sorcerer may
     * come here after a Quickened spell that left its cantrip nobody to go at. Returns whether anything was done.
     */
    private static boolean fallBack(TurnApi api, MovementTactics moves, Targets targets, TacticsWeights weights) {
        Combatant self = api.self();
        List<Combatant> enemies = standing(targets.enemies());
        List<Combatant> toAttack = worthAttacking(enemies);
        SpellChoice spell = Picks.firstMax(spellsThatReach(api, enemies, toAttack, weights), SpellChoice::ev).orElse(null);
        Optional<WeaponAttack> attack = attackFromHere(api, toAttack, TacticalPolicy::weaponRangeFt, weights);
        double weaponEv = attack.map(a -> expectedTurnDamage(api, a)).orElse(NO_ATTACK);
        if (new ActionOptions(weaponEv, spell).casts()) {
            return breathedInsteadOfTheCantrip(api, spell) || castChosen(api, spell, spell.target(), enemies, weights);
        }
        attack.ifPresent(first -> strike(api, moves, first, targets, weights));
        return attack.isPresent();
    }

    /** Every spell the creature may cast now that has an enemy within its range, aimed at the best of those in range. */
    private static List<SpellChoice> spellsThatReach(
            TurnApi api, List<Combatant> enemies, List<Combatant> toAttack, TacticsWeights weights) {
        Footing here = Footing.of(api);
        return castable(api, enemies, api.resources().slotSpent()).stream()
                .flatMap(cast -> aimWithinReach(api, cast, enemies, toAttack, weights)
                        .map(target -> aimedAt(api, cast, target, enemies, here)).stream())
                .toList();
    }

    /**
     * The enemy the cast would go to among those within its range of the caster: for a control spell the
     * one against whom it is worth the most, else the best-scored one worth attacking. Empty when nobody worth attacking is
     * in range. Only the aim is limited by the range: the cast is valued with every enemy, since an area reaches past
     * the creature it is aimed at, and whether anybody else can act is asked of the whole field.
     */
    private static Optional<Combatant> aimWithinReach(
            TurnApi api, Castable cast, List<Combatant> enemies, List<Combatant> toAttack, TacticsWeights weights) {
        Combatant self = api.self();
        int rangeFt = cast.spell().rangeFt();
        return bestWithin(api, toAttack, rangeFt, weights)
                .map(best -> targetOf(api, cast.spell(), within(self, enemies, rangeFt), best));
    }

    /**
     * Whether the creature can use its action on {@code target} from so many feet: from {@code knownFt} or nearer it can, and beyond
     * that {@link #farthestReachFt} says, which weighs every spell. So that is asked only when a walk wants to know, and once: whoever
     * asks does so before it moves.
     */
    private static IntPredicate actsFrom(TurnApi api, Combatant target, List<Combatant> enemies, int knownFt) {
        AtomicInteger farthest = new AtomicInteger(NOT_ASKED);
        return ft -> {
            if (ft <= knownFt) {
                return true;
            }
            if (farthest.get() == NOT_ASKED) {
                farthest.set(farthestReachFt(api, target, enemies));
            }
            return ft <= farthest.get();
        };
    }

    /**
     * From how far off the creature could still do something to {@code target} with its action: the longest range
     * among its weapons that can hurt it and the spells it would cast at it if it had nothing better to do. A creature that
     * a plain move brings this near does not Dash: it walks, and falls back on what reaches from there.
     */
    private static int farthestReachFt(TurnApi api, Combatant target, List<Combatant> enemies) {
        Combatant self = api.self();
        int weaponFt = self.activeAttacks().stream()
                .filter(weapon -> isOfUse(self, weapon, target))
                .mapToInt(TacticalPolicy::weaponRangeFt)
                .max()
                .orElse(0);
        int farthest = weaponFt;
        for (Castable cast : castable(api, enemies, api.resources().slotSpent())) {
            int rangeFt = cast.spell().rangeFt();
            if (rangeFt > farthest && aimedAt(api, cast, target, enemies, Footing.FREE).ev() > NO_ATTACK) {
                farthest = rangeFt; // the other slots of the spell carry no farther, and need not be weighed
            }
        }
        return farthest;
    }

    /** The best-scored of {@code candidates} within {@code rangeFt} of the creature, the first of equals. */
    private static Optional<Combatant> bestWithin(TurnApi api, List<Combatant> candidates, int rangeFt, TacticsWeights weights) {
        return Picks.firstMax(within(api.self(), candidates, rangeFt), e -> scoreTarget(api, e, weights));
    }

    private static List<Combatant> within(Combatant self, List<Combatant> creatures, int rangeFt) {
        return creatures.stream().filter(c -> GridMath.distanceFt(self.position(), c.position()) <= rangeFt).toList();
    }

    /**
     * Cast the spell the action step chose. A sorcerer that would follow a levelled spell with a Quickened cantrip
     * casts the pair the way Quickened Spell allows it: the levelled spell Quickened, as a Bonus Action, and then the
     * cantrip with its action. They are the same two spells for the same slot and Sorcery Points, resolved in the
     * same order; the other order is refused by the engine ({@link TurnApi#castSpell}). It plans the pair when the
     * damage target is in the cantrip's range, and aims the cantrip when it throws it ({@link #followUpTarget}).
     * A spell with an area is aimed anew, for the caster may have walked, and is not cast when it has become no good.
     * Returns whether the chosen spell was cast.
     */
    private static boolean castChosen(
            TurnApi api, SpellChoice spell, Combatant damageTarget, List<Combatant> enemies, TacticsWeights weights) {
        boolean levelledAsAnAction = spell.spell().level() > 0 && spell.spell().action() == Spell.CastingTime.ACTION;
        Optional<Spell> cantrip = secondCantrip(api, damageTarget)
                .filter(c -> levelledAsAnAction && GridMath.distanceFt(api.self().position(), damageTarget.position()) <= c.rangeFt());
        AreaSpellTactics anew = Castable.areaOf(api, spell.spell(), enemies);
        AreaSpellTactics.Aimed aimed = anew == null
                ? only(spell.target(), spell.ev())
                : expectedOf(api, new Castable(spell.spell(), spell.slotLevel(), anew), spell.target(), enemies);
        if (aimed.isNoGood() || !isCast(api, spell, aimed, cantrip.isPresent(), enemies, weights)) {
            return false;
        }
        cantrip.ifPresent(c -> followUpTarget(api, c, damageTarget, enemies, weights)
                .ifPresent(target -> api.castSpell(c, target, 0, false, thenAt(api, c, 0, target, enemies, weights))));
        return true;
    }

    private static boolean isCast(TurnApi api, SpellChoice spell, AreaSpellTactics.Aimed aimed, boolean quickened, List<Combatant> enemies,
            TacticsWeights weights) {
        return (aimed.isAtItsTarget()
                ? api.castSpell(spell.spell(), aimed.target(), spell.slotLevel(), quickened,
                        thenAt(api, spell.spell(), spell.slotLevel(), aimed.target(), enemies, weights))
                : api.castSpellAt(spell.spell(), aimed.cell(), spell.slotLevel(), quickened)).isPresent();
    }

    // ---- weapon attacks ------------------------------------------------------------------------

    /** An attack with a weapon: which one, and at whom. */
    private record WeaponAttack(AttackProfile weapon, Combatant target) {}

    /** The weapon that does the most to {@code target}, the first of equals; null for a creature with none. */
    private static AttackProfile weaponAgainst(Combatant self, Combatant target) {
        return primaryWeapon(self, Footing.FREE.against(target));
    }

    /**
     * Whether it makes sense to attack {@code target} with the weapon: it can hurt it, or nothing the creature has can. Nobody
     * throws a javelin at what only its sword can hurt.
     */
    private static boolean isOfUse(Combatant self, AttackProfile weapon, Combatant target) {
        Footing there = Footing.FREE.against(target);
        return there.worth(self, weapon) > 0 || there.worth(self, weaponAgainst(self, target)) <= 0;
    }

    /**
     * How far off the creature attacks somebody it would not walk to, because it aims or has attacks left: with what it has
     * in hand as far as that goes at all, as an archer shoots at long range rather than not at all. What it carries beside
     * that it uses within its normal range only, here as everywhere.
     */
    private static int utmostRangeFt(AttackProfile weapon) {
        boolean atLongRange = weapon.isInHand() && weapon.rangeLongFt() != null;
        return atLongRange ? weapon.rangeLongFt() : weaponRangeFt(weapon);
    }

    /** What the Attack action is expected to deal if it goes to this attack from where the creature stands; to its routine, if it has one. */
    private static double expectedTurnDamage(TurnApi api, WeaponAttack attack) {
        Combatant self = api.self();
        Footing here = Footing.of(api).against(attack.target());
        return routinesOf(self).isEmpty()
                ? attackActionWith(self, new Weighed(attack.weapon(), here.worth(self, attack.weapon())), here)
                : expectedTurnDamage(self, here);
    }

    /**
     * The attack the creature makes if it stays where it stands. It goes at the best-scored of {@code candidates} that its main
     * weapon, the one that deals most, carries to; if that carries to nobody, at the best-scored that the next does, and so
     * on. Whoever it is, it is attacked with the weapon worth most from here ({@link #attackAt}). Empty when nothing carries
     * to anybody.
     *
     * @param rangeFt how far a weapon is used
     */
    private static Optional<WeaponAttack> attackFromHere(
            TurnApi api, List<Combatant> candidates, ToIntFunction<AttackProfile> rangeFt, TacticsWeights weights) {
        return api.self().activeAttacks().stream()
                .filter(api.resources()::pays)
                .sorted(Comparator.comparingDouble(TacticalPolicy::weaponAverageDamage).reversed())
                .flatMap(weapon -> bestFor(api, weapon, rangeFt.applyAsInt(weapon), candidates, weights).stream())
                .findFirst()
                .flatMap(target -> attackAt(api, target, rangeFt, weights));
    }

    /**
     * The attack at {@code target} from where the creature stands with the weapon that is worth most there ({@link Footing}),
     * the first of equals, of those that carry to it, are of use against it, and that the turn has an attack left for.
     */
    private static Optional<WeaponAttack> attackAt(
            TurnApi api, Combatant target, ToIntFunction<AttackProfile> rangeFt, TacticsWeights weights) {
        Combatant self = api.self();
        List<AttackProfile> usable = self.activeAttacks().stream()
                .filter(weapon -> api.resources().pays(weapon) && threatens(self, weapon, self.position(), rangeFt.applyAsInt(weapon), target))
                .toList();
        return strongest(self, usable, Footing.of(api).against(target)).map(weapon -> new WeaponAttack(weapon.attack(), target));
    }

    /** The best-scored of {@code candidates} within {@code rangeFt} that the weapon is of use against. */
    private static Optional<Combatant> bestFor(
            TurnApi api, AttackProfile weapon, int rangeFt, List<Combatant> candidates, TacticsWeights weights) {
        Combatant self = api.self();
        List<Combatant> inRange = candidates.stream().filter(e -> threatens(self, weapon, self.position(), rangeFt, e)).toList();
        return Picks.firstMax(inRange, e -> scoreTarget(api, e, weights));
    }

    /** Whether the weapon, used as far as {@code rangeFt}, carries from this cell to {@code target} and is of use against it. */
    private static boolean threatens(Combatant self, AttackProfile weapon, Cell from, int rangeFt, Combatant target) {
        return GridMath.distanceFt(from, target.position()) <= rangeFt && isOfUse(self, weapon, target);
    }

    /**
     * Attack with {@code weapon}, the one that does the most to the damage target, or with another. The creature closes in
     * with that weapon on whom it goes at this turn ({@link MovementTactics#weaponTarget}), and attacks that one with
     * whichever weapon is worth most against it from there: an archer beset by the very enemy it means to attack strikes it
     * with its blade, and shoots past anybody else.
     *
     * <p>When no walk it accepts brings that weapon to anybody this turn, it walks as near as it can all the same, and then
     * does what it can from there: it throws a javelin or shoots. When nothing carries from there either, it does what it can
     * from where it stands before it walks; and only a creature that has nothing to do from either may Dash.
     */
    private static void attackWithWeapon(
            TurnApi api, MovementTactics moves, AttackProfile weapon, Targets targets, TacticsWeights weights) {
        int rangeFt = weaponRangeFt(weapon);
        Combatant target = SpecialMoveTactics.comeWithin(api, moves, targets.damage(), rangeFt, targets.toAttack(), weights);
        if (!moves.reachesThisTurn(target, rangeFt)
                && moves.closeInIf(target, rangeFt, end -> carriesFrom(api, end, targets.toAttack()))) {
            fallBack(api, moves, targets, weights);
            return;
        }
        if (fellBackInsteadOfClosingIn(api, moves, target, rangeFt, targets, weights)) {
            return;
        }
        if (!moves.reachesThisTurn(target, rangeFt) && breathedFromNearer(api, moves, target, rangeFt)) {
            return;
        }
        if (moves.closeInOrDash(target, rangeFt, actsFrom(api, target, targets.enemies(), 0), targets.enemies())) {
            return;
        }
        if (GridMath.distanceFt(api.self().position(), target.position()) > rangeFt) {
            fallBack(api, moves, targets, weights);
            return;
        }
        attackAt(api, target, TacticalPolicy::weaponRangeFt, weights)
                .ifPresent(first -> strike(api, moves, first, targets, weights));
    }

    /** A creature that cannot attack this turn walks on and breathes, rather than Dash, if its breath catches somebody from there. */
    private static boolean breathedFromNearer(TurnApi api, MovementTactics moves, Combatant target, int rangeFt) {
        List<SaveAction> breaths = api.breaths();
        return !breaths.isEmpty()
                && moves.closeInIf(target, rangeFt, end -> SaveActionTactics.worthFromCell(api, breaths, end) > 0)
                && SaveActionTactics.breathed(api, breaths, 0);
    }

    /** Whether some weapon of the creature carries from this cell to one of {@code candidates} that it is of use against. */
    private static boolean carriesFrom(TurnApi api, Cell from, List<Combatant> candidates) {
        Combatant self = api.self();
        return self.activeAttacks().stream()
                .anyMatch(weapon -> candidates.stream().anyMatch(e -> threatens(self, weapon, from, weaponRangeFt(weapon), e)));
    }

    /**
     * Make {@code first}, which can be made from here, and go on with every attack the turn has: those of the Attack action,
     * its Extra Attacks, then any single attack that Haste or Martial Arts gives, and then those of an Action Surge
     * ({@link #surged}). They go to one creature until it drops, and
     * the rest to the next ({@link #nextAttack}). The seed's Extra Attack ties them to nobody: "You can attack twice instead
     * of once whenever you take the Attack action". Nor does it tie them to one weapon: each is made with the one that is
     * worth most at that moment.
     */
    private static void strike(TurnApi api, MovementTactics moves, WeaponAttack first, Targets targets, TacticsWeights weights) {
        Optional<WeaponAttack> attack = Optional.of(first);
        while (attack.isPresent() && attackedOrBreathed(api, attack.get()) && (hasAttacksLeft(api) || surged(api, moves, targets))) {
            attack = again(api, attack.get().target(), weights).or(() -> nextAttack(api, moves, targets, weights));
        }
    }

    /** Make the attack, or breathe in its place where that is expected to do more. Returns whether either was done. */
    private static boolean attackedOrBreathed(TurnApi api, WeaponAttack attack) {
        return (breathBeats(api, attack) && SaveActionTactics.breathed(api, api.breaths(), 0))
                || api.attack(attack.target(), attack.weapon()).isPresent();
    }

    /** Whether a breath is expected to do more from here than the attack it would take the place of. */
    private static boolean breathBeats(TurnApi api, WeaponAttack attack) {
        List<SaveAction> breaths = api.breaths();
        TurnResources turn = api.resources();
        return !breaths.isEmpty() && (turn.action() || turn.attacksRemaining() > 0)
                && SaveActionTactics.worthFromHere(api, breaths, null) > worthOfOne(api, attack);
    }

    /**
     * What this attack is worth among those the Attack action still has: what they are all worth with the weapon, less what
     * one fewer is. So what comes once in a turn (a Sneak Attack) counts only as far as another attack would not bring it.
     */
    private static double worthOfOne(TurnApi api, WeaponAttack attack) {
        Combatant self = api.self();
        TurnResources turn = api.resources();
        int attacks = turn.action() ? 1 + self.extraAttacks() : turn.attacksRemaining();
        Footing here = Footing.of(api).against(attack.target());
        double each = here.worth(self, attack.weapon());
        return new AttacksOfATurn(self, here).with(attack.weapon(), each, attacks).worth()
                - new AttacksOfATurn(self, here).with(attack.weapon(), each, attacks - 1).worth();
    }

    private static boolean hasAttacksLeft(TurnApi api) {
        return api.self().activeAttacks().stream().anyMatch(api.resources()::pays);
    }

    /**
     * Action Surge (Fighter): with no attack left, the further action is taken at once, on the first turn that has a use for
     * it: an enemy worth attacking is within the range of the main weapon, or a walk with what movement is left brings one
     * there. No use is saved for later.
     */
    private static boolean surged(TurnApi api, MovementTactics moves, Targets targets) {
        Combatant self = api.self();
        if (self.resourceCount(ResourceIds.ACTION_SURGE) <= 0) {
            return false;
        }
        AttackProfile main = Picks.firstMax(self.activeAttacks(), TacticalPolicy::weaponAverageDamage).orElseThrow();
        List<Combatant> ofUse = worthAttacking(standing(targets.enemies())).stream().filter(e -> isOfUse(self, main, e)).toList();
        return moves.canStillReach(weaponRangeFt(main), ofUse) && api.actionSurge();
    }

    /** Another attack at the creature just attacked, if it stands and one can be made from here. */
    private static Optional<WeaponAttack> again(TurnApi api, Combatant target, TacticsWeights weights) {
        return target.isInTheFight() ? attackAt(api, target, TacticalPolicy::utmostRangeFt, weights) : Optional.empty();
    }

    /**
     * The creature attacked has dropped, or cannot be attacked with what is left, and attacks are left. If the creature's main
     * weapon carries to somebody from where it stands, the next is the best attack from there. If not, it walks up to another
     * that it can bring in the main weapon's range with the movement it has left, on a walk it would make for any attack
     * ({@link MovementTactics#closeInOnAnother}). Without such a walk it makes the best attack it can from where it stands,
     * and failing that walks until another of its weapons carries. Empty when there is none of these: the attacks are lost,
     * and it does not walk for them.
     *
     * <p>Moving between the attacks of one action is not in the seed; the 2024 rule as remembered: "If you move on your turn
     * and make multiple attacks with the Attack action, you can use some or all of your movement to move between those
     * attacks."
     */
    private static Optional<WeaponAttack> nextAttack(TurnApi api, MovementTactics moves, Targets targets, TacticsWeights weights) {
        Combatant self = api.self();
        List<Combatant> candidates = worthAttacking(standing(targets.enemies()));
        List<AttackProfile> weapons = self.activeAttacks().stream().filter(api.resources()::pays).toList();
        AttackProfile main = Picks.firstMax(weapons, TacticalPolicy::weaponAverageDamage).orElseThrow();
        Optional<WeaponAttack> fromHere = attackFromHere(api, candidates, TacticalPolicy::utmostRangeFt, weights);
        if (candidates.stream().anyMatch(e -> threatens(self, main, self.position(), utmostRangeFt(main), e))) {
            return fromHere;
        }
        return walkFor(api, moves, main, candidates, weights)
                .or(() -> fromHere)
                .or(() -> Picks.firstMax(weapons, TacticalPolicy::weaponRangeFt)
                        .filter(farthest -> !farthest.equals(main))
                        .flatMap(farthest -> walkFor(api, moves, farthest, candidates, weights)));
    }

    /** Walk until the weapon carries to one of {@code candidates} that it is of use against, and attack that one; empty when no walk does. */
    private static Optional<WeaponAttack> walkFor(
            TurnApi api, MovementTactics moves, AttackProfile weapon, List<Combatant> candidates, TacticsWeights weights) {
        List<Combatant> ofUse = candidates.stream().filter(e -> isOfUse(api.self(), weapon, e)).toList();
        return moves.closeInOnAnother(weaponRangeFt(weapon), ofUse)
                .flatMap(target -> attackAt(api, target, TacticalPolicy::weaponRangeFt, weights));
    }
}
