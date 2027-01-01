package org.omnomnom.dnd.sim.domain.combat;

import java.util.OptionalInt;
import java.util.function.BooleanSupplier;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/**
 * What a creature's features let it do with a Bonus Action: Lay on Hands, Second Wind, a feature that lasts, a form taken or
 * left, the mark moved on, Steady Aim, a Dash, a Disengage. Each takes the Bonus Action when it is legal, and otherwise changes nothing. Whether the
 * creature can act at all is for whoever calls to ask.
 */
final class BonusActions {

    /** What Steady Aim is called in the log, and the name of its effects. */
    private static final String STEADY_AIM = "Steady Aim";
    private static final String LAY_ON_HANDS = "Lay on Hands";
    private static final String RAGE = "Rage";
    private static final String WILD_SHAPE = "Wild Shape";

    private BonusActions() {}

    /** The turn of {@code self} begins: whether the creature it has marked was down already is noted now, for {@link #moveMark}. */
    static void turnBegins(Combatant self, TurnResources turn, FightContext ctx) {
        turn.markWasLoose = Marks.isLoose(self, ctx.roster());
    }

    /**
     * Lay on Hands: heals {@code target} from the 'lay-on-hands' pool. It is a touch: the target is the paladin itself or a
     * creature within {@link ResourceIds#LAY_ON_HANDS_REACH_FT} of it.
     */
    static OptionalInt layOnHands(Combatant self, Combatant target, TurnResources turn, Effects effects, FightContext ctx) {
        int pool = self.resourceCount(ResourceIds.LAY_ON_HANDS);
        boolean touches = ctx.distanceFt(self, target) <= ResourceIds.LAY_ON_HANDS_REACH_FT;
        if (!turn.bonus || pool <= 0 || !target.isAlive() || !touches) {
            return OptionalInt.empty();
        }
        int missing = Math.max(1, target.maxHp() - target.hp());
        int draw = Math.min(pool, missing);
        ctx.aimed(self.id(), target.id());
        int healed = effects.heal(self, target, draw);
        self.spendResource(ResourceIds.LAY_ON_HANDS, draw);
        turn.spendBonus();
        ctx.used(self.id(), LAY_ON_HANDS, true);
        ctx.log(new CombatEvent.Heal(self.id(), target.id(), healed));
        return OptionalInt.of(healed);
    }

    /**
     * Second Wind (Fighter): "As a Bonus Action, you can use it to regain Hit Points equal to 1d10 plus your Fighter level."
     * Returns the Hit Points regained, or empty without a use or a Bonus Action.
     */
    static OptionalInt secondWind(Combatant self, TurnResources turn, Effects effects, FightContext ctx) {
        if (!turn.bonus || self.resourceCount(ResourceIds.SECOND_WIND) <= 0) {
            return OptionalInt.empty();
        }
        int rolled = Dice.of(1, 10, self.level()).roll(ctx.rng().stream(self.id() + ":second-wind"));
        ctx.aimed(self.id(), self.id());
        // Under the deed's name, which makes it a big one; its use is counted from its entry in the log.
        int healed = ctx.under(self.id(), FighterUses.SECOND_WIND, true, () -> effects.heal(self, self, rolled));
        self.spendResource(ResourceIds.SECOND_WIND, 1);
        turn.spendBonus();
        ctx.log(CombatEvent.AbilityUse.harmless(self.id(), FighterUses.SECOND_WIND, SaveAction.Cost.BONUS_ACTION.code()));
        ctx.log(new CombatEvent.Heal(self.id(), self.id(), healed));
        return OptionalInt.of(healed);
    }

    /** A feature that lasts begins (Rage), and with it the conditions end that it keeps from its owner (Mindless Rage). */
    static boolean startLastingFeature(Combatant self, TurnResources turn, Resolvers resolvers) {
        if (!turn.bonus || self.features().stream().noneMatch(f -> f.startAsBonusAction(self))) {
            return false;
        }
        turn.spendBonus();
        resolvers.ctx().used(self.id(), RAGE, true);
        if (resolvers.effects().endConditions(self, self.wardsOfItsOwn(), CombatEvent.ConditionChange.ENDED)) {
            resolvers.concentration().settle();
        }
        return true;
    }

    static boolean takeForm(Combatant self, TurnResources turn, FightContext ctx) {
        boolean taken = changeForm(self, turn, () -> self.features().stream().anyMatch(feature -> feature.takeForm(self)));
        if (taken) {
            ctx.used(self.id(), WILD_SHAPE, true);
        }
        return taken;
    }

    static boolean leaveForm(Combatant self, TurnResources turn) {
        return self.activeForm() != null && changeForm(self, turn, () -> {
            self.clearForm();
            return true;
        });
    }

    /** Spend the Bonus Action on this change of form, if the creature has one and the change comes about. */
    private static boolean changeForm(Combatant self, TurnResources turn, BooleanSupplier change) {
        int speedFt = Conditions.effectiveSpeedFt(self);
        if (!turn.bonus || !change.getAsBoolean()) {
            return false;
        }
        turn.spendBonus();
        turn.speedChanges(speedFt, Conditions.effectiveSpeedFt(self));
        return true;
    }

    static boolean moveMark(Combatant self, Combatant target, TurnResources turn, FightContext ctx) {
        if (!turn.bonus || !Marks.canMove(self, target, turn, ctx)) {
            return false;
        }
        turn.spendBonus();
        self.setMarkedTarget(target.id());
        ctx.aimed(self.id(), target.id());
        ctx.log(new CombatEvent.Marked(self.id(), target.id()));
        return true;
    }

    /**
     * Steady Aim (Rogue). The seed: "As a Bonus Action, you give yourself Advantage on your next attack roll on the current turn.
     * You can use this feature only if you haven't moved during this turn, and after you use it, your Speed is 0 until the end of
     * the current turn." The Advantage and the Speed are two effects on the creature itself that end with the turn; the Advantage
     * is used up by the attack roll if one is made before.
     */
    static boolean steadyAim(Combatant self, TurnResources turn, Effects effects, FightContext ctx) {
        if (!turn.bonus || turn.moved() || self.features().stream().noneMatch(Feature::steadyAim)) {
            return false;
        }
        turn.spendBonus();
        ctx.log(CombatEvent.AbilityUse.harmless(self.id(), STEADY_AIM, SaveAction.Cost.BONUS_ACTION.code()));
        EffectSpec untilTheTurnEnds = EffectSpec.of(self.id(), STEADY_AIM, Ending.END_OF_THIS_TURN);
        effects.apply(self, untilTheTurnEnds.limiting(Limits.NONE.withNextAttack(Limits.NextAttack.OWN_WITH_ADVANTAGE)));
        effects.apply(self, untilTheTurnEnds.limiting(Limits.NONE.withSpeed(Limits.Speed.ZERO)));
        turn.spendMovement(turn.movementFt());
        return true;
    }

    /**
     * The Dash action for a Bonus Action. The extra movement is the creature's Speed after its conditions, as with the action. One
     * that would gain no movement by it takes it only for what else it gives.
     */
    static boolean dash(Combatant self, TurnResources turn, FightContext ctx) {
        int speedFt = turn.mayGoFarther() ? Conditions.effectiveSpeedFt(self) : 0;
        boolean worthless = speedFt == 0 && self.features().stream().noneMatch(f -> f.gainsByADash(self));
        if (!turn.bonus || worthless || self.features().stream().noneMatch(f -> f.dashesForABonusAction(self))) {
            return false;
        }
        turn.spendBonus();
        turn.movementFt += speedFt;
        ctx.log(new CombatEvent.Dash(self.id(), SaveAction.Cost.BONUS_ACTION.code()));
        self.features().forEach(f -> f.onDashForABonusAction(self).ifPresent(used -> ctx.log(
                CombatEvent.AbilityUse.harmless(self.id(), used, CombatEvent.AbilityUse.NO_COST))));
        return true;
    }

    /** The Disengage action for a Bonus Action. */
    static boolean disengage(Combatant self, TurnResources turn, FightContext ctx) {
        if (!turn.bonus || turn.hasDisengaged() || self.features().stream().noneMatch(Feature::disengagesForABonusAction)) {
            return false;
        }
        turn.spendBonus();
        turn.disengages();
        ctx.log(CombatEvent.AbilityUse.harmless(self.id(), TurnActions.DISENGAGE, SaveAction.Cost.BONUS_ACTION.code()));
        return true;
    }
}
