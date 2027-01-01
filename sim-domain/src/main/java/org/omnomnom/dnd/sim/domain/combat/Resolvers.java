package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import java.util.OptionalInt;
import java.util.function.Supplier;

/** The parts of a fight that carry out what a turn, a legendary action or the round asks for. */
record Resolvers(
        FightContext ctx, Rolls rolls, WeaponAttackResolver weapons, MovementResolver movement, SpellResolver spells,
        SaveActionResolver saveActions, SpecialMoves specialMoves, Effects effects, Concentration concentration,
        StartOfTurn startOfTurn, LaterDamage later, MonsterSpells monsterSpells, Compulsions compulsions, DamageApplier applier) {

    /** Wire the parts together over one fight's shared context. */
    static Resolvers create(FightContext ctx) {
        Rolls rolls = new Rolls(ctx);
        Effects effects = new Effects(ctx, rolls);
        Concentration concentration = new Concentration(ctx, rolls, effects);
        DamageApplier applier = new DamageApplier(ctx, rolls, concentration, effects);
        LaterDamage later = new LaterDamage(ctx, applier);
        effects.whenARepeatFails(later::failedRepeat);
        GroundDamage ground = new GroundDamage(ctx, applier);
        Riders riders = new Riders(rolls, effects, concentration, new ForcedMovement(ctx, effects, ground), later);
        SaveActionResolver saveActions = new SaveActionResolver(ctx, new SaveActionStrike(ctx, rolls, applier, riders, later));
        applier.atDeath(saveActions::useAtDeath);
        WeaponAttackResolver weapons = new WeaponAttackResolver(ctx, rolls, applier, riders);
        MovementResolver movement = new MovementResolver(ctx, weapons, effects, ground, applier.answers());
        return new Resolvers(ctx, rolls, weapons, movement, new SpellResolver(ctx, rolls, applier, riders, effects, later),
                saveActions, new SpecialMoves(ctx, movement, weapons, saveActions), effects, concentration,
                new StartOfTurn(ctx, applier, saveActions), later, new MonsterSpells(ctx, weapons, saveActions, riders, concentration), new Compulsions(ctx, effects), applier);
    }

    /** Carry out {@code use}, and then let those answer whom it has hurt. */
    <T> T answered(Supplier<T> use) {
        return applier.answered(use);
    }

    /**
     * An attack that {@code self} makes with its action: with a weapon, or a spell of its stat block, whose further rolls go on.
     *
     * @param ofHaste whether Haste gives this attack, which is then no spell
     */
    OptionalInt attack(Combatant self, Combatant target, AttackProfile profile, List<Combatant> thenAt, TurnResources turn, boolean ofHaste) {
        return profile.isASpell()
                ? monsterSpells.cast(self, target, profile, thenAt, SaveAction.Cost.ACTION, turn)
                : weapons.attackOnItsTurn(self, target, profile, turn, ofHaste);
    }

    /** Cast one of its own spells on itself with the action; false when it is none of those, or the action is spent. */
    boolean castOnItself(Combatant self, SelfSpell spell, TurnResources turn) {
        if (!turn.allowsMagicAction() || self.isBarredFromSpells() || !self.spec().selfSpells().contains(spell)) {
            return false;
        }
        turn.spendAction();
        monsterSpells.castOnItself(self, spell, SaveAction.Cost.ACTION);
        return true;
    }

    /** What the Death Saving Throw of a creature that lies at 0 Hit Points comes to. */
    DeathSaveOutcome deathSave(Combatant dying) {
        return rolls.deathSave(dying);
    }

    /** Whether {@code runner}, once it runs from {@code feared}, has a way that takes it farther off. */
    boolean hasSomewhereToRun(Combatant runner, Combatant feared) {
        return compulsions.hasAWayFrom(List.of(feared), runner);
    }
}
