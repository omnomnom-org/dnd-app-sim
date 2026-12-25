package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.SaveParams;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.SaveResult;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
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

    /** Ends the stream label of a saving throw that is rolled again. */
    private static final String REROLL_SUFFIX = ":reroll";

    private static final int MELEE_FT = 5;

    private final FightContext ctx;

    Rolls(FightContext ctx) {
        this.ctx = ctx;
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

    /** Roll the defender's buff bonus to a saving throw (Bless's +1d4). */
    private int buffSaveBonus(Combatant self, String tag) {
        int bonus = 0;
        for (BuffBonus b : self.buffSaveBonuses()) {
            bonus += b.dice().roll(ctx.rng().stream(self.id() + ":buff-save:" + b.id() + ":" + tag));
        }
        return bonus;
    }

    /**
     * What bears on an attack roll by {@code self} against {@code target} whatever the attack is made with, a weapon or
     * a spell: the conditions of both, what the target's features give an attacker or take from it, and what waits for
     * this roll (the Disadvantage on "the next attack roll it makes", the Advantage on "the next attack roll made
     * against" it), which the roll uses up, hit or miss. So this is asked once for each attack roll that is made. What
     * the weapon and the attacker's features bring is added by the caller, who then nets everything once.
     */
    Circumstances attackCircumstances(Combatant self, Combatant target) {
        return Conditions.attackAdvantage(self, target, ctx.distanceFt(self, target) <= MELEE_FT, ctx.roster()::isThere)
                .and(new Circumstances(
                        target.features().stream().anyMatch(f -> f.grantsAttackersAdvantage(target)),
                        target.features().stream().anyMatch(f -> f.imposesAttackersDisadvantage(target))))
                .and(self.effects().takeForOwnAttack())
                .and(target.effects().takeForAttackAgainst());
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
     * against the escape DC. It is an ability check, so a Poisoned creature has Disadvantage on it, and a Frightened
     * one while what it fears is not dead. No proficiency is added: the simulator does not model skills.
     *
     * @param atDisadvantage the grip itself makes escaping harder (the mimic's)
     */
    boolean escapes(Combatant creature, int escapeDc, boolean atDisadvantage) {
        Circumstances check = Circumstances.disadvantageIf(atDisadvantage
                || creature.hasCondition(Condition.POISONED)
                || Conditions.fears(creature, ctx.roster()::isThere));
        int modifier = Math.max(creature.abilityMod(Ability.STR), creature.abilityMod(Ability.DEX));
        return Dice.rollD20(ctx.rng().stream(creature.id() + ":escape"), check.net()) + modifier >= escapeDc;
    }

    /**
     * {@code saver} makes a saving throw: d20 from the stream {@code streamLabel}, plus its modifier for the ability, its
     * buff dice (drawn from streams keyed by {@code buffTag}) and any Aura of Protection, with what its conditions and its
     * features bring to it. A creature that is proof against magic succeeds on a save that a spell forces, and one whose
     * conditions make it fail such a save fails it, without a roll: no stream is drawn from, the buff dice included.
     *
     * <p>A creature that fails where a condition is at stake may have a way to succeed instead (Legendary Resistance). It
     * takes it, the first time and every time while it lasts; against damage alone it never does. Another may have a way to
     * roll the save again (Indomitable), and takes that when enough is at stake ({@link SavingThrow#isWorthAReroll}). Both are
     * choices of this simulator, which has nobody to ask: a save falls on other creatures' turns.
     */
    SaveResult save(String streamLabel, Combatant saver, SavingThrow save, String buffTag) {
        if (save.magical() && saver.isProofAgainstMagic()) {
            return SaveResult.SUCCEEDED_WITHOUT_A_ROLL;
        }
        if (Conditions.autoFailsSave(saver, save.ability())) {
            return orTurned(SaveResult.FAILED_WITHOUT_A_ROLL, saver, save);
        }
        SaveParams params = paramsOf(saver, save, buffTag);
        SaveResult first = orTurned(AttackResolver.resolveSave(ctx.rng().stream(streamLabel), params), saver, save);
        return first.success() || !save.isWorthAReroll(saver) ? first : rolledAgain(first, streamLabel, saver, params);
    }

    /** What is rolled for a save: everything but the d20. */
    private SaveParams paramsOf(Combatant saver, SavingThrow save, String buffTag) {
        int bonus = saver.saveBonus(save.ability()) + buffSaveBonus(saver, buffTag) + ctx.roster().auraSaveBonus(saver);
        Circumstances all = Conditions.saveAdvantage(saver, save.ability());
        for (Feature f : saver.features()) {
            all = all.and(f.incomingSave(saver, save));
        }
        return new SaveParams(bonus, save.dc(), all.net());
    }

    /**
     * The save rolled again, if a feature of the creature allows it: a new d20 from a stream of its own, with all that the first
     * roll had, Advantage or Disadvantage and the buff dice as they fell, and what the feature adds. The seed: "You must use the new
     * roll". A save that failed without a roll has none to roll again.
     */
    private SaveResult rolledAgain(SaveResult first, String streamLabel, Combatant saver, SaveParams params) {
        for (Feature f : saver.features()) {
            Optional<SaveReroll> again = f.rerollFailedSave(saver);
            if (again.isPresent()) {
                ctx.log(CombatEvent.AbilityUse.harmless(saver.id(), again.get().name(), CombatEvent.AbilityUse.NO_COST));
                return AttackResolver.resolveSave(ctx.rng().stream(streamLabel + REROLL_SUFFIX),
                        new SaveParams(params.saveBonus() + again.get().bonus(), params.dc(), params.advantage()));
            }
        }
        return first;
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
