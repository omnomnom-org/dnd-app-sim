package org.omnomnom.dnd.sim.domain.combat;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.IntToDoubleFunction;
import java.util.stream.IntStream;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.AttackParams;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.AttackResult;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.RolledSave;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.SaveParams;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.SaveResult;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.dice.Advantage;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/**
 * The rolls that several parts of a fight make the same way: the dice buffs add to attack rolls and saving throws,
 * what bears on every attack roll whatever makes it, and a saving throw itself (the creature's conditions, its ability
 * modifier, buff dice and Aura of Protection). Every saving throw of a fight is made here, and the one ability check
 * there is, the escape from a grip. Every draw comes from a stream named by its caller, so results do not depend on
 * the order things are rolled in.
 */
final class Rolls {

    /** Ends the stream label of a saving throw, keeping each save's draws distinct and reproducible. */
    static final String SAVE_SUFFIX = ":save";

    /** Ends the stream label of a saving throw that its maker rolls again. */
    private static final String REROLL_SUFFIX = ":reroll";

    /** Ends the stream label of a saving throw that is rolled again by an ally's Reaction. */
    private static final String HELPED_SUFFIX = ":helped";

    private static final int MELEE_FT = 5;

    private final FightContext ctx;

    Rolls(FightContext ctx) {
        this.ctx = ctx;
    }

    /**
     * The new roll that a feature of {@code self} gives for a weapon attack that has just missed, from a stream of its own: asked
     * of the last attack of a turn of its own, from the second round on, of a roll without Disadvantage ({@link Feature#rerollsAMiss}).
     * One die is rolled again. With Advantage both had missed and the other one stays, so the new one alone decides.
     *
     * @param streamLabel the label of the roll that missed
     */
    Optional<AttackResult> againAfterAMiss(Combatant self, AttackParams params, String streamLabel) {
        if (ctx.round() < 2 || params.advantage() == Advantage.DISADVANTAGE) {
            return Optional.empty();
        }
        for (Feature f : self.features()) {
            Optional<String> name = f.rerollsAMiss(self);
            if (name.isPresent()) {
                ctx.log(CombatEvent.AbilityUse.harmless(self.id(), name.get(), CombatEvent.AbilityUse.NO_COST));
                AttackParams oneDie = new AttackParams(
                        params.attackBonus(), params.targetAc(), Advantage.NORMAL, params.critRange(), params.rerollsOnes());
                return Optional.of(AttackResolver.resolveAttack(ctx.rng().stream(streamLabel + REROLL_SUFFIX), oneDie));
            }
        }
        return Optional.empty();
    }

    /**
     * Roll what the attacker's buffs add to an attack roll (Bless's +1d4). Whoever makes the attack logs it, when it knows what
     * the attack came to. {@code tag} keeps the stream distinct per attack.
     */
    AttackBoosts attackBoosts(Combatant self, String tag) {
        List<BuffBonus> buffs = self.buffAttackBonuses();
        if (buffs.isEmpty()) {
            return AttackBoosts.NONE;
        }
        return new AttackBoosts(buffs.stream()
                .map(b -> new AttackBoosts.Die(b, b.dice().roll(ctx.rng().stream(self.id() + ":buff-atk:" + b.id() + ":" + tag)), false))
                .toList());
    }

    /** Roll what the effects on {@code self} take off one of its attack rolls. {@code tag} keeps the streams distinct per attack. */
    int offAttack(Combatant self, String tag) {
        return rolled(self, "less-atk", tag, self.effects().lesseningAttacksAndChecks(), Limits.Penalties::attacksAndChecks);
    }

    /**
     * Roll what the effects on {@code self} take off one of its damage rolls, which comes to no less than 0. It is rolled once for
     * each damage roll, so once for a spell that hurts several.
     *
     * @param tag names what the damage is rolled for
     */
    int offDamage(Combatant self, String tag) {
        return rolled(self, "less-dmg", tag, self.effects().lesseningDamage(), Limits.Penalties::damage);
    }

    /** The dice of these effects' penalties, each from a stream of its own, added up. */
    private int rolled(Combatant self, String off, String tag, Collection<EffectSpec> effects, Function<Limits.Penalties, Dice> dice) {
        int sum = 0;
        for (EffectSpec effect : effects) {
            sum += dice.apply(effect.limits().penalties()).roll(ctx.rng().stream(self.id() + ":" + off + ":" + effect.name() + ":" + tag));
        }
        return sum;
    }

    /** Roll the defender's buff bonus to a saving throw (Bless's +1d4). */
    private int buffSaveBonus(Combatant self, String tag) {
        int bonus = 0;
        for (BuffBonus b : self.buffSaveBonuses()) {
            bonus += b.dice().roll(ctx.rng().stream(self.id() + ":buff-save:" + b.id() + ":" + tag));
        }
        return bonus;
    }

    /** What is added to every saving throw of {@code saver}, whatever its ability and with none: the dice of a Bless and a paladin's aura. */
    private int everySaveBonus(Combatant saver, String tag) {
        return buffSaveBonus(saver, tag) + ctx.roster().auraSaveBonus(saver);
    }

    /**
     * What bears on an attack roll by {@code self} against {@code target} whatever the attack is made with, a weapon or
     * a spell: the conditions of both, what the target's features give an attacker or take from it, and what waits for
     * this roll (the Disadvantage on "the next attack roll it makes", the Advantage on "the next attack roll made
     * against" it, or on its own next one "against that creature"), which the roll uses up, hit or miss. So this is asked once
     * for each attack roll that is made. What the weapon and the attacker's features bring is added by the caller, who then nets
     * everything once.
     */
    Circumstances attackCircumstances(Combatant self, Combatant target) {
        return Conditions.attackAdvantage(self, target, ctx.distanceFt(self, target) <= MELEE_FT, ctx.roster()::isThere)
                .and(new Circumstances(
                        target.features().stream().anyMatch(f -> f.grantsAttackersAdvantage(target)),
                        target.features().stream().anyMatch(f -> f.imposesAttackersDisadvantage(target))))
                .and(self.effects().takeForOwnAttack())
                .and(target.effects().takeForAttackBy(self.id()));
    }

    /** What hinders the Strength of {@code self} brings to an attack roll it makes with Strength; a spell is not cast with it. */
    Circumstances hinderedStrength(Combatant self, AttackProfile weapon) {
        return Circumstances.disadvantageIf(weapon.usesStrength() && self.effects().hindersStrength());
    }

    /**
     * What an enemy at arm's length brings to a ranged attack roll by {@code self}, whomever it is aimed at and whatever
     * makes it: a weapon that shoots or is thrown, or a spell. Not in the seed; the 2024 rule as remembered: "When you
     * make a ranged attack roll with a weapon, a spell, or some other means, you have Disadvantage on the roll if you are
     * within 5 feet of an enemy who can see you and doesn't have the Incapacitated condition." In this arena everybody
     * is in sight, so an enemy sees unless it is Blinded.
     */
    Circumstances rangedInCloseCombat(Combatant self) {
        return Circumstances.disadvantageIf(ctx.roster().hasWatchfulOpponentBeside(self));
    }

    /**
     * {@code creature} tries to break free of a grip: d20 plus the better of its Strength and Dexterity modifiers
     * against the escape DC, or plus its Strength alone where a spell holds it. It is an ability check, so a Poisoned creature has Disadvantage on it, and a Frightened
     * one while what it fears is not dead; one whose Strength alone is hindered uses whichever of the two then gives it the better
     * chance. No proficiency is added: the simulator does not model skills.
     *
     * @param atDisadvantage the grip itself makes escaping harder (the mimic's)
     * @param strengthOnly the check is one of Strength and no other
     * @param inAGrip a creature's own body holds it, so that it has the Grappled condition: some have Advantage on the check
     */
    boolean escapes(Combatant creature, int escapeDc, boolean atDisadvantage, boolean strengthOnly, boolean inAGrip) {
        boolean hindered = atDisadvantage
                || creature.hasCondition(Condition.POISONED)
                || Conditions.fears(creature, ctx.roster()::isThere);
        int strength = creature.abilityMod(Ability.STR) + creature.worn().checks();
        int dexterity = creature.abilityMod(Ability.DEX) + creature.worn().checks();
        Circumstances helped = Circumstances.advantageIf(inAGrip && creature.advantageOnGrips());
        Advantage withStrength = helped.and(Circumstances.disadvantageIf(hindered || creature.effects().hindersStrength())).net();
        Advantage withDexterity = helped.and(Circumstances.disadvantageIf(hindered)).net();
        boolean byStrength = strengthOnly || Dice.chanceToHit(escapeDc - strength, withStrength) >= Dice.chanceToHit(escapeDc - dexterity, withDexterity);
        int off = rolled(creature, "less-check", "escape", creature.effects().lesseningAttacksAndChecks(), Limits.Penalties::attacksAndChecks);
        int d20 = Dice.rollD20(
                ctx.rng().stream(creature.id() + ":escape"), byStrength ? withStrength : withDexterity, creature.rerollsOnes());
        return d20 + (byStrength ? strength : dexterity) - off >= escapeDc;
    }

    /**
     * {@code saver} makes a saving throw: d20 from the stream {@code streamLabel}, plus its modifier for the ability, its
     * buff dice (drawn from streams keyed by {@code buffTag}) and any Aura of Protection, with what its conditions and its
     * features bring to it. A creature that is proof against magic succeeds on a save that a spell forces, and one whose
     * conditions make it fail such a save fails it, without a roll: no stream is drawn from, the buff dice included.
     *
     * <p>A creature that fails where a condition is at stake may have a way to succeed instead (Legendary Resistance). It
     * takes it, the first time and every time while it lasts; against damage alone it never does. An ally may have it roll the
     * save again with a Reaction (Countercharm), and does the first time that this may spare it more than half a walk. And it
     * may have a way of its own to roll again (Indomitable), which it takes when it has failed all the same and enough is at
     * stake ({@link SavingThrow#isWorthAReroll}): the Reaction comes first, for it is back within a round. All of these are
     * choices of this simulator, which has nobody to ask: a save falls on other creatures' turns.
     */
    SaveResult save(String streamLabel, Combatant saver, SavingThrow save, String buffTag) {
        return save(streamLabel, saver, save, buffTag, Circumstances.NONE);
    }

    /** The save of a creature that has been hurt, to keep its concentration; what hinders that hinders no other of its saves. */
    SaveResult saveToConcentrate(String streamLabel, Combatant saver, int dc, String buffTag) {
        return save(streamLabel, saver, SavingThrow.against(Ability.CON, dc).withConcentrationAtStake(), buffTag,
                Circumstances.disadvantageIf(saver.effects().hindersConcentration()));
    }

    /** @param also what this save has beside what the creature's conditions and features bring to it */
    SaveResult save(String streamLabel, Combatant saver, SavingThrow save, String buffTag, Circumstances also) {
        if (save.magical() && saver.isProofAgainstMagic()) {
            return SaveResult.SUCCEEDED_WITHOUT_A_ROLL;
        }
        if (Conditions.autoFailsSave(saver, save.ability())) {
            return orTurned(SaveResult.FAILED_WITHOUT_A_ROLL, saver, save);
        }
        Terms terms = termsOf(saver, save, also).plus(buffSaveBonus(saver, buffTag));
        RolledSave rolled = AttackResolver.rollSave(ctx.rng().stream(streamLabel), terms.params());
        rolled = new RolledSave(orTurned(rolled.result(), saver, save), rolled.oneDieCanMend());
        if (!rolled.result().success() && save.turnAtStake() && saver.hp() > 0) {
            rolled = helped(rolled, streamLabel, saver, save, terms);
        }
        SaveResult result = rolled.result();
        return result.success() || !save.isWorthAReroll(saver) ? result : rolledAgain(rolled, streamLabel, saver, terms);
    }

    /**
     * How likely {@code saver} is to fail this save as things stand: with what {@link #save} would roll it with, the dice of its buffs
     * taken at every way they can fall, and with the new roll that an ally's Reaction would give it, if one has that to give. Nothing is
     * rolled, spent or logged. What turns a failure into a success ({@link Feature#turnFailedSave}) is no part of it, nor is a way of the
     * creature's own to roll again, which it spends by a rule of its own.
     */
    double chanceToFail(Combatant saver, SavingThrow save) {
        if (save.magical() && saver.isProofAgainstMagic()) {
            return 0;
        }
        if (Conditions.autoFailsSave(saver, save.ability())) {
            return 1;
        }
        Terms terms = termsOf(saver, save, Circumstances.NONE);
        Help help = save.turnAtStake() && saver.hp() > 0 ? helpFor(saver, save) : null;
        SaveReroll again = help == null ? null : help.again();
        List<BuffBonus> buffs = saver.buffSaveBonuses();
        return buffs.isEmpty() ? failing(terms, again)
                : overEveryFall(buffs.stream().map(BuffBonus::dice).toList(), rolled -> failing(terms.plus(rolled), again));
    }

    /** How likely a save on these terms is failed, {@code again} being the new roll that a failure is given, or null. */
    private static double failing(Terms terms, SaveReroll again) {
        double fails = 1 - AttackResolver.chanceSaveSucceeds(terms.params());
        return again == null ? fails : fails * (1 - AttackResolver.chanceSaveSucceeds(terms.again(again)));
    }

    /** The mean of {@code of} over every way these dice can fall, asked with their sum. */
    private static double overEveryFall(List<Dice> dice, IntToDoubleFunction of) {
        IntStream sums = IntStream.of(0);
        for (Dice term : dice) {
            for (int die = 0; die < term.count(); die++) {
                sums = sums.flatMap(sum -> IntStream.rangeClosed(1, term.sides()).map(face -> sum + face));
            }
            sums = sums.map(sum -> sum + term.bonus());
        }
        return sums.mapToDouble(of::applyAsDouble).average().orElseThrow();
    }

    /** What a save is rolled with, everything but the d20: what is added to it, the DC, and all that gives it Advantage or Disadvantage. */
    private record Terms(int bonus, int dc, Circumstances with, boolean rerollsOnes) {

        Terms plus(int more) {
            return new Terms(bonus + more, dc, with, rerollsOnes);
        }

        SaveParams params() {
            return new SaveParams(bonus, dc, with.net(), rerollsOnes);
        }

        /** The same for a new roll, which has something more. */
        SaveParams again(SaveReroll more) {
            return new SaveParams(
                    bonus + more.bonus(), dc, with.and(Circumstances.advantageIf(more.withAdvantage())).net(), rerollsOnes);
        }

        /** The same for one die rolled again: what the other die came to stands, so the new one alone decides. */
        SaveParams oneDie(SaveReroll more) {
            return new SaveParams(bonus + more.bonus(), dc, Advantage.NORMAL, rerollsOnes);
        }
    }

    /** All of them but the dice of its buffs, which are rolled. */
    private Terms termsOf(Combatant saver, SavingThrow save, Circumstances also) {
        int bonus = saver.saveBonus(save.ability()) + ctx.roster().auraSaveBonus(saver);
        Circumstances all = Conditions.saveAdvantage(saver, save.ability()).and(also)
                .and(Circumstances.disadvantageIf(save.ability() == Ability.STR && saver.effects().hindersStrength()));
        for (Feature f : saver.features()) {
            all = all.and(f.incomingSave(saver, save));
        }
        return new Terms(bonus, save.dc(), all, saver.rerollsOnes());
    }

    /**
     * The save rolled again by the Reaction of an ally, or of the creature itself, that has a way to (Countercharm): of several the first in
     * roster order, once. A new d20 from a stream of its own, with all that the first roll had and what the feature adds. By the
     * seed "the save" is "rerolled": the new roll counts.
     */
    private RolledSave helped(RolledSave failed, String streamLabel, Combatant saver, SavingThrow save, Terms terms) {
        Help help = helpFor(saver, save);
        if (help == null) {
            return failed;
        }
        SaveReroll again = help.again();
        ctx.reactions().spend(help.helper());
        ctx.log(CombatEvent.AbilityUse.harmless(help.helper().id(), again.name(), CombatEvent.AbilityUse.REACTION));
        return AttackResolver.rollSave(ctx.rng().stream(streamLabel + HELPED_SUFFIX), terms.again(again));
    }

    private record Help(Combatant helper, SaveReroll again) {}

    /** Who would use its Reaction to have {@code saver} roll this save again, and what it gives; the first in roster order, or null. */
    private Help helpFor(Combatant saver, SavingThrow save) {
        return ctx.roster().firstOfItsSide(saver, helper -> offerOf(helper, saver, save));
    }

    /** What {@code helper} gives by the first of its features that has something, if it has a Reaction to give it with; else null. */
    private Help offerOf(Combatant helper, Combatant saver, SavingThrow save) {
        if (helper.features().isEmpty()) {
            return null;
        }
        int distanceFt = ctx.distanceFt(helper, saver);
        for (Feature f : helper.features()) {
            Optional<SaveReroll> again = f.rerollsForAnAlly(helper, save, distanceFt);
            if (again.isPresent()) {
                return Conditions.canReact(helper) && ctx.reactions().available(helper) ? new Help(helper, again.get()) : null;
            }
        }
        return null;
    }

    /**
     * The save rolled again, if a feature of the creature allows it: a new d20 from a stream of its own, with all that the first
     * roll had, Advantage or Disadvantage and the buff dice as they fell, and what the feature adds. The seed: "You must use the new
     * roll". A feature that rolls one die again ({@link Feature#rerollsOneDie}) leaves the other as it fell. A save that failed
     * without a roll has none to roll again.
     */
    private SaveResult rolledAgain(RolledSave first, String streamLabel, Combatant saver, Terms terms) {
        return rerollOfItsOwn(saver, first.oneDieCanMend())
                .map(own -> AttackResolver.resolveSave(ctx.rng().stream(streamLabel + REROLL_SUFFIX),
                        own.oneDie() ? terms.oneDie(own.more()) : terms.again(own.more())))
                .orElse(first.result());
    }

    /** A creature's own way to roll a failed save again, and whether it rolls one die of two only. */
    private record Own(SaveReroll more, boolean oneDie) {}

    /**
     * The first of the creature's own ways to roll a failed save again that has a use left: the use is spent, and logged. One that
     * rolls one die again is kept where one die cannot make the save.
     */
    private Optional<Own> rerollOfItsOwn(Combatant saver, boolean oneDieCanMend) {
        for (Feature f : saver.features()) {
            Optional<SaveReroll> again = f.rerollsOneDie() && !oneDieCanMend ? Optional.empty() : f.rerollFailedSave(saver);
            if (again.isPresent()) {
                ctx.log(CombatEvent.AbilityUse.harmless(saver.id(), again.get().name(), CombatEvent.AbilityUse.NO_COST));
                return Optional.of(new Own(again.get(), f.rerollsOneDie()));
            }
        }
        return Optional.empty();
    }

    /**
     * {@code dying}, at 0 Hit Points and not stable, makes its Death Saving Throw: a d20 against 10. It is a saving throw that no ability
     * belongs to. So what counts on every save counts on it: the dice of a Bless, the Aura of Protection of a paladin that is up, the
     * proficiency of whoever has it in all of them, and what lets a creature roll a failed one again (the seed, Indomitable: "If you fail
     * a saving throw, you can reroll it with a bonus equal to your Fighter level"). What counts on the saves of one ability does not. A
     * natural 1 stays two failures and a natural 20 brings it back whatever is added.
     *
     * <p>Nothing that is played takes from every save. The seed has two things that do, and no creature here brings either: Bane, and
     * Exhaustion with 2 a level off every D20 Test. Whoever builds one of them has to count it here too.
     */
    DeathSaveOutcome deathSave(Combatant dying) {
        String label = "death:" + dying.id();
        int bonus = everySaveBonus(dying, "death") + dying.worn().saves();
        for (Feature f : dying.features()) {
            bonus += f.deathSaveBonus(dying);
        }
        int d20 = Dice.rollD20(ctx.rng().stream(label), Advantage.NORMAL, dying.rerollsOnes());
        if (isWorthAReroll(dying, d20, bonus)) {
            Optional<Own> own = rerollOfItsOwn(dying, true);
            if (own.isPresent()) {
                SaveReroll again = own.get().more();
                Advantage advantage = Circumstances.advantageIf(again.withAdvantage()).net();
                return dying.deathSave(Dice.rollD20(ctx.rng().stream(label + REROLL_SUFFIX), advantage, dying.rerollsOnes()),
                        bonus + again.bonus());
            }
        }
        return dying.deathSave(d20, bonus);
    }

    /**
     * Whether {@code dying} spends a use of something to roll this death save again: on any that failed, but its last use only on the
     * failure that would kill it and on a natural 1, which is two. That is a choice of this simulator, as with the other saves
     * ({@link SavingThrow#isWorthAReroll}). Left to itself a fighter dies least often so, with few uses and a bonus as with many and none,
     * and so does a monk with one or two Focus Points. A monk with three or more could do a little better, by at most 0.02 cases in 100.
     */
    private static boolean isWorthAReroll(Combatant dying, int d20, int bonus) {
        int failures = Vitals.failuresOf(d20, bonus);
        return failures > 0 && (failures > 1 || dying.diesOf(d20, bonus) || dying.features().stream().mapToInt(f -> f.rerollsLeft(dying)).sum() > 1);
    }

    private SaveResult orTurned(SaveResult result, Combatant saver, SavingThrow save) {
        return result.success() || !save.conditionAtStake() || !turnsItsFailure(saver) ? result : result.turned();
    }

    private boolean turnsItsFailure(Combatant saver) {
        for (Feature f : saver.features()) {
            Optional<String> spent = f.turnFailedSave();
            if (spent.isPresent()) {
                ctx.log(CombatEvent.AbilityUse.harmless(saver.id(), spent.get(), CombatEvent.AbilityUse.NO_COST));
                return true;
            }
        }
        return false;
    }
}
