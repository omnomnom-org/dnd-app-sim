package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import java.util.OptionalInt;

/** The parts of a fight that carry out what a turn, a legendary action or the round asks for. */
record Resolvers(
        FightContext ctx, WeaponAttackResolver weapons, MovementResolver movement, SpellResolver spells,
        SaveActionResolver saveActions, SpecialMoves specialMoves, Effects effects, Concentration concentration,
        StartOfTurn startOfTurn, EndOfTurn endOfTurn, MonsterSpells monsterSpells, Compulsions compulsions) {

    /** Wire the parts together over one fight's shared context. */
    static Resolvers create(FightContext ctx) {
        Rolls rolls = new Rolls(ctx);
        Effects effects = new Effects(ctx, rolls);
        Concentration concentration = new Concentration(ctx, rolls, effects);
        DamageApplier applier = new DamageApplier(ctx, rolls, concentration, effects);
        Riders riders = new Riders(rolls, effects, concentration, new ForcedMovement(ctx, effects));
        LaterDamage later = new LaterDamage(ctx, applier);
        SaveActionResolver saveActions = new SaveActionResolver(ctx, new SaveActionStrike(ctx, rolls, applier, riders, later));
        applier.atDeath(saveActions::useAtDeath);
        WeaponAttackResolver weapons = new WeaponAttackResolver(ctx, rolls, applier, riders, later);
        MovementResolver movement = new MovementResolver(ctx, weapons, effects);
        return new Resolvers(ctx, weapons, movement, new SpellResolver(ctx, rolls, applier, riders, effects),
                saveActions, new SpecialMoves(ctx, movement, weapons, saveActions), effects, concentration,
                new StartOfTurn(ctx, applier, saveActions), new EndOfTurn(ctx, applier, later), new MonsterSpells(ctx, weapons, saveActions, riders, concentration), new Compulsions(ctx, effects));
    }

    /** An attack that {@code self} makes with its action: with a weapon, or a spell of its stat block, whose further rolls go on. */
    OptionalInt attack(Combatant self, Combatant target, AttackProfile profile, List<Combatant> thenAt, TurnResources turn) {
        return profile.isASpell()
                ? monsterSpells.cast(self, target, profile, thenAt, SaveAction.Cost.ACTION, turn)
                : weapons.resolve(self, target, profile, WeaponAttackResolver.Source.ACTION, turn);
    }

    /** Somebody wakes {@code c}, which may have been the last that a spell held, and its caster was concentrating on. */
    void wake(Combatant c) {
        effects.wake(c);
        concentration.settle();
    }
}
