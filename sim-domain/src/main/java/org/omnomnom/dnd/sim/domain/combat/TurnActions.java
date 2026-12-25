package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.BooleanSupplier;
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
 * spell, Lay on Hands, Steady Aim, a move of a mark, a save action. The seed's text of the condition (SRD 5.2.1) is the rule:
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

    /** The parts of a fight that carry out what a turn asks for. */
    record Resolvers(
            FightContext ctx, WeaponAttackResolver weapons, MovementResolver movement, SpellResolver spells,
            SaveActionResolver saveActions, Effects effects, Concentration concentration) {

        /** Wire the parts together over one fight's shared context. */
        static Resolvers create(FightContext ctx) {
            Rolls rolls = new Rolls(ctx);
            Effects effects = new Effects(ctx, rolls);
            Concentration concentration = new Concentration(ctx, rolls, effects);
            DamageApplier applier = new DamageApplier(ctx, rolls, concentration, effects);
            Riders riders = new Riders(rolls, effects, concentration);
            SaveActionResolver saveActions = new SaveActionResolver(ctx, rolls, applier, riders);
            applier.atDeath(saveActions::useAtDeath);
            WeaponAttackResolver weapons = new WeaponAttackResolver(ctx, rolls, applier, riders);
            return new Resolvers(ctx, weapons, new MovementResolver(ctx, weapons, effects),
                    new SpellResolver(ctx, rolls, applier, riders, effects),
                    saveActions, effects, concentration);
        }
    }

    /** The turn of {@code self} as it begins: what is asked later of the moment it began is noted now. */
    static TurnActions begin(Combatant self, TurnResources resources, Resolvers resolvers) {
        resources.markWasLoose = Marks.isLoose(self, resolvers.ctx().roster());
        return new TurnActions(self, resources, resolvers);
    }

    /** How one weapon attack is paid for. */
    private enum Funding {
        /** The Attack action itself, which also grants any Extra Attacks. */
        ACTION,
        /** One of the further attacks granted by Extra Attack. */
        EXTRA_ATTACK,
        /** A Haste-style extra action, good for a single weapon attack. */
        EXTRA_ACTION,
        /** A strike hand to hand that a feature gives beside the action (Martial Arts). */
        BONUS_STRIKE,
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
     * not it comes off.
     */
    @Override
    public boolean escape() {
        if (!canAct() || !resources.action || !self.isHeld()) {
            return false;
        }
        resources.spendAction();
        resolvers.ctx().log(CombatEvent.AbilityUse.harmless(self.id(), ESCAPE, SaveAction.Cost.ACTION.code()));
        boolean free = resolvers.effects().escapes(self);
        mayWalkAgain();
        return free;
    }

    /**
     * What the creature just did may have ended what gave it a Speed of 0: it broke free, killed whoever held it, or broke
     * the concentration of whoever did. It then has the movement of its Speed, less what it has spent.
     */
    private void mayWalkAgain() {
        resources.speedIs(Conditions.effectiveSpeedFt(self));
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

    @Override
    public boolean isBeset() {
        return resolvers.ctx().roster().hasWatchfulOpponentBeside(self);
    }

    @Override
    public boolean steadyAim() {
        return canAct() && SteadyAim.take(self, resources, resolvers.effects(), resolvers.ctx());
    }

    /**
     * The first attack spends the Attack action and grants the Extra Attack(s); further attacks in the same action draw
     * from attacksRemaining. Once both are spent, a Haste-style extra action can fund one more single weapon attack, and
     * then come the strikes of Martial Arts, which are made hand to hand ({@link TurnResources#pays}). The seed sets no order
     * between these two; this one spends what is free before what may cost a Focus Point.
     */
    @Override
    public OptionalInt attack(Combatant target, AttackProfile profile) {
        Funding funding = funding(profile);
        if (!canAct() || !target.isConscious() || funding == Funding.NONE) {
            return OptionalInt.empty();
        }
        Optional<Dealt> dealt = resolvers.weapons().resolve(self, target, profile, WeaponAttackResolver.Source.ACTION, resources);
        if (dealt.isEmpty()) {
            return OptionalInt.empty();
        }
        pay(funding, dealt.get());
        mayWalkAgain();
        return OptionalInt.of(dealt.get().damage());
    }

    /**
     * Whether the creature can still take an action or a bonus action this turn: it could when the turn began, and
     * may have been struck down or left Incapacitated since. It is not asked of a walk: see the class comment.
     */
    private boolean canAct() {
        return Conditions.canAct(self);
    }

    private Funding funding(AttackProfile weapon) {
        if (!resources.pays(weapon)) {
            return Funding.NONE;
        }
        if (resources.action) {
            return Funding.ACTION;
        }
        if (resources.attacksRemaining > 0) {
            return Funding.EXTRA_ATTACK;
        }
        return resources.extraAttackActions > 0 ? Funding.EXTRA_ACTION : Funding.BONUS_STRIKE;
    }

    /** @param dealt what the attack did that is paid for */
    private void pay(Funding funding, Dealt dealt) {
        switch (funding) {
            case ACTION -> {
                resources.spendAction();
                resources.attacksRemaining = self.extraAttacks();
            }
            case EXTRA_ACTION -> {
                resources.extraAttackActions -= 1; // one attack only, no Extra Attack chain
                String source = self.buffSourceFor("haste");
                if (source != null) {
                    resolvers.ctx().log(new CombatEvent.BuffBoost(source, "haste", self.id(), 1, dealt.taken()));
                }
            }
            case EXTRA_ATTACK -> resources.attacksRemaining -= 1;
            case BONUS_STRIKE -> {
                resources.bonusStrikes -= 1;
                self.features().forEach(f -> f.onBonusStrike(self));
            }
            case NONE -> throw new IllegalStateException("an attack that is not funded cannot be paid for");
        }
    }

    @Override
    public OptionalInt castSpell(Spell spell, Combatant target, Integer slotLevel, boolean quickened, List<Combatant> thenAt) {
        if (!canAct()) {
            return OptionalInt.empty();
        }
        OptionalInt dealt = resolvers.spells().cast(self, spell, target, slotLevel, resources, quickened, thenAt);
        mayWalkAgain();
        return dealt;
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

    @Override
    public boolean startLastingFeature() {
        if (!canAct() || !resources.bonus || self.features().stream().noneMatch(f -> f.startAsBonusAction(self))) {
            return false;
        }
        resources.spendBonus();
        return true;
    }

    @Override
    public boolean takeForm() {
        return changeForm(() -> self.features().stream().anyMatch(feature -> feature.takeForm(self)));
    }

    @Override
    public boolean leaveForm() {
        return self.activeForm() != null && changeForm(() -> {
            self.clearForm();
            return true;
        });
    }

    /** Spend the Bonus Action on this change of form, if the creature has one and the change comes about. */
    private boolean changeForm(BooleanSupplier change) {
        int speedFt = Conditions.effectiveSpeedFt(self);
        if (!canAct() || !resources.bonus || !change.getAsBoolean()) {
            return false;
        }
        resources.spendBonus();
        resources.speedChanges(speedFt, Conditions.effectiveSpeedFt(self));
        return true;
    }

    @Override
    public boolean moveMark(Combatant target) {
        if (!canAct() || !resources.bonus || !Marks.canMove(self, target, resources, resolvers.ctx())) {
            return false;
        }
        resources.spendBonus();
        self.setMarkedTarget(target.id());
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
        OptionalInt dealt = resolvers.saveActions().useOnTurn(self, action, aim, resources);
        mayWalkAgain();
        return dealt;
    }
}
