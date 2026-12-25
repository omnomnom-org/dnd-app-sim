package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import java.util.OptionalInt;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.Passage;
import org.omnomnom.dnd.sim.domain.grid.Route;

/**
 * What a {@link TurnPolicy} may do on its turn: the {@link TurnApi} for one combatant, enforcing the action economy
 * against that turn's {@link TurnResources}. Anything illegal returns empty (or false) and changes nothing.
 *
 * <p>A turn can end before its policy is done: an opportunity attack on the creature's own walk can drop it or leave
 * it Incapacitated (Stunned, say). From then on every action and bonus action it asks for is illegal: an attack, a
 * spell, Lay on Hands, Hunter's Mark, a save action. The seed's text of the condition (SRD 5.2.1) is the rule:
 * "Inactive. You can't take any action, Bonus Action, or Reaction."
 *
 * <p>A walk is not in that list. That text says nothing of movement, so being Incapacitated does not by itself stop
 * a creature walking: a walk is refused, and a walk in progress ends, only when the creature is not conscious, its
 * Speed is 0 or it lies Prone, and it is the conditions that say "Speed 0" (Grappled, Restrained, Paralyzed, Petrified,
 * Unconscious) that bring the second about. So a creature that is merely held (Speed 0) may still act, and one that
 * is merely Incapacitated, or Stunned, may still walk.
 *
 * @param resolvers the engine parts that carry out movement, attacks, spells and save actions
 */
record TurnActions(Combatant self, TurnResources resources, Resolvers resolvers) implements TurnApi {

    /** What an attempt to break free is called in the log. */
    static final String ESCAPE = "Escape";
    /** What Steady Aim is called in the log, and the effects it is made of. */
    static final String STEADY_AIM = "Steady Aim";

    /** The parts of a fight that carry out what a turn asks for. */
    record Resolvers(
            FightContext ctx, WeaponAttackResolver weapons, MovementResolver movement, SpellResolver spells,
            SaveActionResolver saveActions, Effects effects, Concentration concentration) {

        /** Wire the parts together over one fight's shared context. */
        static Resolvers create(FightContext ctx) {
            Rolls rolls = new Rolls(ctx);
            Effects effects = new Effects(ctx, rolls);
            Concentration concentration = new Concentration(ctx, rolls, effects);
            DamageApplier applier = new DamageApplier(ctx, concentration, effects);
            Riders riders = new Riders(rolls, effects, concentration);
            WeaponAttackResolver weapons = new WeaponAttackResolver(ctx, rolls, applier, riders);
            return new Resolvers(ctx, weapons, new MovementResolver(ctx, weapons, effects),
                    new SpellResolver(ctx, rolls, applier, riders, effects),
                    new SaveActionResolver(ctx, rolls, applier, riders), effects, concentration);
        }
    }

    /** How one weapon attack is paid for. */
    private enum Funding {
        /** The Attack action itself, which also grants any Extra Attacks. */
        ACTION,
        /** One of the further attacks granted by Extra Attack. */
        EXTRA_ATTACK,
        /** A Haste-style extra action, good for a single weapon attack. */
        EXTRA_ACTION,
        NONE
    }

    @Override
    public List<Combatant> enemies() {
        return resolvers.ctx().roster().consciousOpponents(self);
    }

    @Override
    public List<Combatant> allies() {
        return resolvers.ctx().roster().consciousAllies(self);
    }

    @Override
    public List<Combatant> allAllies() {
        return resolvers.ctx().roster().livingAllies(self);
    }

    @Override
    public Grid grid() {
        return resolvers.ctx().grid();
    }

    @Override
    public Passage passage() {
        return MovementRules.passageFor(resolvers.ctx(), self);
    }

    @Override
    public List<Threat> threats() {
        return MovementRules.threatsTo(resolvers.ctx(), self);
    }

    @Override
    public MoveOutcome move(Route route) {
        return resolvers.movement().move(self, route, resources);
    }

    /**
     * Stand up from Prone for half the creature's Speed, rounded down. The seed, Prone: "Your only movement options are
     * to crawl or to spend an amount of movement equal to half your Speed (round down) to right yourself and thereby end
     * the condition. If your Speed is 0, you can't right yourself." Crawling is not played.
     */
    @Override
    public boolean standUp() {
        int speedFt = Conditions.effectiveSpeedFt(self);
        int costFt = speedFt / 2;
        if (!self.isConscious() || speedFt == 0 || resources.movementFt < costFt || !resolvers.effects().canBeStoodUpFrom(self)) {
            return false;
        }
        resources.spendMovement(costFt);
        resolvers.effects().standUp(self);
        return true;
    }

    /**
     * Spend the action to break free of whatever holds the creature. It is logged as the use of an ability, whether or
     * not it comes off; when it does, the creature has its movement back as far as it has not spent it.
     */
    @Override
    public boolean escape() {
        if (!canAct() || !resources.action || !self.isHeld()) {
            return false;
        }
        resources.spendAction();
        resolvers.ctx().log(new CombatEvent.AbilityUse(self.id(), ESCAPE, SaveAction.Cost.ACTION.code(), 0, 0));
        boolean free = resolvers.effects().escapes(self);
        if (free) {
            resources.workOutMovementAfresh(Conditions.effectiveSpeedFt(self));
        }
        return free;
    }

    /**
     * The Dash action. The extra movement is the creature's Speed after its conditions, so Exhaustion shortens a Dash
     * as it shortens a move, and a creature held in place gains nothing and keeps its action.
     */
    @Override
    public boolean dash() {
        int speedFt = Conditions.effectiveSpeedFt(self);
        if (!canAct() || !resources.action || speedFt == 0) {
            return false;
        }
        resources.spendAction();
        resources.movementFt += speedFt;
        resolvers.ctx().log(new CombatEvent.Dash(self.id()));
        return true;
    }

    /**
     * Steady Aim. The seed: "As a Bonus Action, you give yourself Advantage on your next attack roll on the current turn.
     * You can use this feature only if you haven't moved during this turn, and after you use it, your Speed is 0 until the
     * end of the current turn." Both are effects on the creature itself that end with the turn; the Advantage is used up
     * by the attack roll if one is made before.
     */
    @Override
    public boolean steadyAim() {
        if (!canAct() || !resources.bonus || resources.moved() || self.features().stream().noneMatch(Feature::steadyAim)) {
            return false;
        }
        resources.spendBonus();
        resolvers.ctx().log(new CombatEvent.AbilityUse(self.id(), STEADY_AIM, SaveAction.Cost.BONUS_ACTION.code(), 0, 0));
        EffectSpec untilTheTurnEnds = EffectSpec.of(self.id(), STEADY_AIM, Ending.END_OF_THIS_TURN);
        resolvers.effects().apply(self, untilTheTurnEnds.limiting(Limits.NONE.withNextAttack(Limits.NextAttack.OWN_WITH_ADVANTAGE)));
        resolvers.effects().apply(self, untilTheTurnEnds.limiting(Limits.NONE.withSpeed(Limits.Speed.ZERO)));
        resources.workOutMovementAfresh(0);
        return true;
    }

    /**
     * The first attack spends the Attack action and grants the Extra Attack(s); further attacks in the same action draw
     * from attacksRemaining. Once both are spent, a Haste-style extra action can fund one more single weapon attack.
     */
    @Override
    public OptionalInt attack(Combatant target, AttackProfile profile) {
        Funding funding = funding();
        if (!canAct() || !target.isConscious() || funding == Funding.NONE) {
            return OptionalInt.empty();
        }
        OptionalInt dealt = resolvers.weapons().resolve(self, target, profile, WeaponAttackResolver.Source.ACTION, resources);
        if (dealt.isPresent()) {
            pay(funding);
        }
        return dealt;
    }

    /**
     * Whether the creature can still take an action or a bonus action this turn: it could when the turn began, and
     * may have been struck down or left Incapacitated since. It is not asked of a walk: see the class comment.
     */
    private boolean canAct() {
        return Conditions.canAct(self);
    }

    private Funding funding() {
        if (resources.action) {
            return Funding.ACTION;
        }
        if (resources.attacksRemaining > 0) {
            return Funding.EXTRA_ATTACK;
        }
        return resources.extraAttackActions > 0 ? Funding.EXTRA_ACTION : Funding.NONE;
    }

    private void pay(Funding funding) {
        switch (funding) {
            case ACTION -> {
                resources.spendAction();
                resources.attacksRemaining = self.extraAttacks();
            }
            case EXTRA_ACTION -> {
                resources.extraAttackActions -= 1; // one attack only, no Extra Attack chain
                String source = self.buffSourceFor("haste");
                if (source != null) {
                    resolvers.ctx().log(new CombatEvent.BuffBoost(source, "haste", self.id(), 1));
                }
            }
            case EXTRA_ATTACK -> resources.attacksRemaining -= 1;
            case NONE -> throw new IllegalStateException("an attack that is not funded cannot be paid for");
        }
    }

    @Override
    public OptionalInt castSpell(Spell spell, Combatant target, Integer slotLevel, boolean quickened, List<Combatant> thenAt) {
        if (!canAct()) {
            return OptionalInt.empty();
        }
        return resolvers.spells().cast(self, spell, target, slotLevel, resources, quickened, thenAt);
    }

    /**
     * Lay on Hands: a Bonus Action that heals {@code target} from the 'lay-on-hands' pool. It is a touch: the target
     * is the paladin itself or a creature within {@link ResourceIds#LAY_ON_HANDS_REACH_FT} of it.
     */
    @Override
    public OptionalInt layOnHands(Combatant target) {
        if (!canAct() || !resources.bonus) {
            return OptionalInt.empty();
        }
        int pool = self.resourceCount(ResourceIds.LAY_ON_HANDS);
        boolean touches = resolvers.ctx().distanceFt(self, target) <= ResourceIds.LAY_ON_HANDS_REACH_FT;
        if (pool <= 0 || !target.isAlive() || !touches) {
            return OptionalInt.empty();
        }
        int missing = Math.max(1, target.maxHp() - target.hp());
        int draw = Math.min(pool, missing);
        int healed = resolvers.effects().heal(target, draw);
        self.spendResource(ResourceIds.LAY_ON_HANDS, draw);
        resources.spendBonus();
        resolvers.ctx().log(new CombatEvent.Heal(self.id(), target.id(), healed));
        return OptionalInt.of(healed);
    }

    /**
     * Place Hunter's Mark (Ranger): a Bonus Action that marks an enemy and starts concentration, spending one of the
     * ranger's free uses (Favored Enemy). The Hunter's Mark feature then adds its damage to hits on the target.
     */
    @Override
    public boolean markTarget(Combatant target) {
        if (!canAct() || !resources.bonus || target.side() == self.side() || self.resourceCount(ResourceIds.HUNTERS_MARK) <= 0) {
            return false;
        }
        self.spendResource(ResourceIds.HUNTERS_MARK, 1);
        // The mark needs concentration: whatever the ranger sustained until now ends first.
        resolvers.concentration().beforeAnother(self);
        self.setMarkedTarget(target.id());
        self.setConcentratingOn(ResourceIds.HUNTERS_MARK);
        resources.spendBonus();
        resolvers.ctx().log(new CombatEvent.Marked(self.id(), target.id()));
        return true;
    }

    @Override
    public List<SaveAction> availableSaveActions() {
        return resolvers.saveActions().available(self);
    }

    @Override
    public List<Combatant> saveActionVictims(SaveAction action, Cell aim) {
        return resolvers.saveActions().victims(self, action, aim);
    }

    @Override
    public OptionalInt useSaveAction(SaveAction action, Cell aim) {
        if (!canAct()) {
            return OptionalInt.empty();
        }
        return resolvers.saveActions().useOnTurn(self, action, aim, resources);
    }
}
