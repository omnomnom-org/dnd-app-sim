package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Passage;
import org.omnomnom.dnd.sim.domain.grid.Route;

/**
 * What a {@link TurnPolicy} may do on its turn: the {@link TurnApi} for one combatant, enforcing the action economy
 * against that turn's {@link TurnResources}. Anything illegal returns empty (or false) and changes nothing. What the policy may
 * only ask about the fight is in {@link TurnOutlook}.
 *
 * <p>A turn can end before its policy is done: an opportunity attack on the creature's own walk can drop it or leave
 * it Incapacitated (Stunned, say). From then on every action and bonus action it asks for is illegal: an attack, a
 * spell, a Dash, a Disengage, Lay on Hands, Second Wind, Action Surge, Steady Aim, a move of a mark, a save action, a special
 * move. The seed's text of the condition (SRD 5.2.1) is the rule: "Inactive. You can't take any action, Bonus Action, or
 * Reaction."
 *
 * <p>A walk is not in that list. That text says nothing of movement, so being Incapacitated does not by itself stop
 * a creature walking: a walk is refused, and a walk in progress ends, only when the creature is not conscious, its
 * Speed is 0 or it lies Prone, and it is the conditions that say "Speed 0" (Grappled, Restrained, Paralyzed, Petrified,
 * Unconscious) that bring the second about. So a creature that is merely held (Speed 0) may still act, and one that
 * is merely Incapacitated, or Stunned, may still walk.
 *
 * @param resolvers the engine parts that carry out movement, attacks, spells, save actions and special moves
 */
record TurnActions(Combatant self, TurnResources resources, Resolvers resolvers) implements TurnApi, TurnOutlook {

    /** What an attempt to break free is called in the log. */
    static final String ESCAPE = "Escape";

    /** What waking an ally is called in the log. */
    static final String WAKE = "Wake";

    /** What the Disengage action is called in the log. */
    static final String DISENGAGE = "Disengage";

    private static final int WAKING_REACH_FT = 5;

    /** The turn of {@code self} as it begins: what is asked later of the moment it began is noted now. */
    static TurnActions begin(Combatant self, TurnResources resources, Resolvers resolvers) {
        resolvers.ctx().turnBegins(self, resources);
        BonusActions.turnBegins(self, resources, resolvers.ctx());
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
    public List<Combatant> allies() {
        return resolvers.ctx().roster().consciousAllies(self);
    }

    @Override
    public List<Combatant> allAllies() {
        return resolvers.ctx().roster().livingAllies(self);
    }

    @Override
    public Passage passage() {
        return resolvers.movement().passageOf(self);
    }

    @Override
    public Map<Cell, Double> hurtfulGround() {
        return resolvers.ctx().grounds().harm();
    }

    @Override
    public List<Threat> threats() {
        return resolvers.movement().threatsTo(self);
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
        resolvers.ctx().logActionOf(self, ESCAPE);
        boolean free = resolvers.effects().escapes(self);
        mayWalkAgain();
        return free;
    }

    /** It is logged as the use of an ability, and the conditions the ally loses follow. */
    @Override
    public boolean wake(Combatant ally) {
        boolean beside = ally != self && ally.side() == self.side() && resolvers.ctx().distanceFt(self, ally) <= WAKING_REACH_FT;
        if (!canAct() || !resources.action || !beside || !ally.canBeWoken()) {
            return false;
        }
        resources.spendAction();
        resolvers.ctx().logActionOf(self, WAKE);
        resolvers.ctx().aimed(self.id(), ally.id());
        resolvers.effects().wake(ally);
        return true;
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
        resolvers.ctx().logDashOf(self);
        return true;
    }

    @Override
    public boolean dashForBonusAction() {
        return canAct() && BonusActions.dash(self, resources, resolvers.ctx());
    }

    /** It is logged as the use of an ability, with what it cost. */
    @Override
    public boolean disengage() {
        if (!canAct() || !resources.action || resources.hasDisengaged()) {
            return false;
        }
        resources.spendAction();
        resources.disengages();
        resolvers.ctx().logActionOf(self, DISENGAGE);
        return true;
    }

    @Override
    public boolean disengageForBonusAction() {
        return canAct() && BonusActions.disengage(self, resources, resolvers.ctx());
    }

    @Override
    public boolean steadyAim() {
        return canAct() && BonusActions.steadyAim(self, resources, resolvers.effects(), resolvers.ctx());
    }

    /**
     * The first attack spends the Attack action and grants the Extra Attack(s); further attacks in the same action draw
     * from attacksRemaining. Once both are spent, a Haste-style extra action can fund one more single weapon attack, and
     * then come the strikes of Martial Arts, which are made hand to hand ({@link TurnResources#pays}). The seed sets no order
     * between these two; this one spends what is free before what may cost a Focus Point. Neither of the two pays for a spell.
     */
    @Override
    public OptionalInt attack(Combatant target, AttackProfile profile, List<Combatant> thenAt) {
        Funding funding = profile.isASpell() ? attackAction() : funding(profile);
        if (!canAct() || !target.isInTheFight() || funding == Funding.NONE) {
            return OptionalInt.empty();
        }
        boolean bloodied = target.isBloodied();
        boolean ofHaste = funding == Funding.EXTRA_ACTION;
        OptionalInt dealt = resolvers.answered(() -> resolvers.attack(self, target, profile, thenAt, resources, ofHaste));
        if (dealt.isPresent()) {
            if (bloodied && dealt.getAsInt() > 0) {
                resources.hasHurtTheBloodied();
            }
            pay(funding);
            mayWalkAgain();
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

    private Funding funding(AttackProfile weapon) {
        if (!resources.pays(weapon)) {
            return Funding.NONE;
        }
        Funding attackAction = attackAction();
        if (attackAction != Funding.NONE) {
            return attackAction;
        }
        return resources.extraAttackActions > 0 ? Funding.EXTRA_ACTION : Funding.BONUS_STRIKE;
    }

    /** What pays for an attack of the Attack action: the action itself, or what is left of it; {@link Funding#NONE} when neither is there. */
    private Funding attackAction() {
        if (resources.action) {
            return Funding.ACTION;
        }
        return resources.attacksRemaining > 0 ? Funding.EXTRA_ATTACK : Funding.NONE;
    }

    private void pay(Funding funding) {
        switch (funding) {
            case ACTION -> {
                resources.spendAction();
                resources.attacksRemaining = self.extraAttacks();
            }
            case EXTRA_ACTION -> resources.extraAttackActions -= 1; // one attack only, no Extra Attack chain
            case EXTRA_ATTACK -> resources.attacksRemaining -= 1;
            case BONUS_STRIKE -> resources.payBonusStrike(self);
            case NONE -> throw new IllegalStateException("an attack that is not funded cannot be paid for");
        }
    }

    @Override
    public OptionalInt castSpell(Spell spell, Combatant target, Integer slotLevel, boolean quickened, List<Combatant> thenAt) {
        if (!canAct()) {
            return OptionalInt.empty();
        }
        OptionalInt dealt = resolvers
                .answered(() -> resolvers.spells().cast(self, spell, target, slotLevel, resources, quickened, thenAt));
        mayWalkAgain();
        return dealt;
    }

    @Override
    public OptionalInt castSpellAt(Spell spell, Cell point, Integer slotLevel, boolean quickened) {
        if (!canAct()) {
            return OptionalInt.empty();
        }
        OptionalInt dealt = resolvers
                .answered(() -> resolvers.spells().castAtAPoint(self, spell, point, slotLevel, resources, quickened));
        mayWalkAgain();
        return dealt;
    }

    @Override
    public OptionalInt layOnHands(Combatant target) {
        return canAct() ? BonusActions.layOnHands(self, target, resources, resolvers.effects(), resolvers.ctx()) : OptionalInt.empty();
    }

    @Override
    public OptionalInt secondWind() {
        return canAct() ? BonusActions.secondWind(self, resources, resolvers.effects(), resolvers.ctx()) : OptionalInt.empty();
    }

    @Override
    public boolean actionSurge() {
        if (!canAct() || self.resourceCount(ResourceIds.ACTION_SURGE) <= 0 || !resources.surge()) {
            return false;
        }
        self.spendResource(ResourceIds.ACTION_SURGE, 1);
        resolvers.ctx().log(CombatEvent.AbilityUse.harmless(self.id(), FighterUses.ACTION_SURGE, CombatEvent.AbilityUse.NO_COST));
        return true;
    }

    @Override
    public boolean startLastingFeature() {
        boolean done = canAct() && BonusActions.startLastingFeature(self, resources, resolvers);
        mayWalkAgain();
        return done;
    }

    @Override
    public boolean takeForm() {
        return canAct() && BonusActions.takeForm(self, resources);
    }

    @Override
    public boolean leaveForm() {
        return canAct() && BonusActions.leaveForm(self, resources);
    }

    @Override
    public boolean moveMark(Combatant target) {
        return canAct() && BonusActions.moveMark(self, target, resources, resolvers.ctx());
    }

    @Override
    public boolean castOnItself(SelfSpell spell) {
        return canAct() && resolvers.castOnItself(self, spell, resources);
    }

    @Override
    public List<SaveAction> availableSaveActions() {
        return resolvers.saveActions().available(self);
    }

    @Override
    public OptionalInt useSaveAction(SaveAction action, List<Cell> aims) {
        if (!canAct()) {
            return OptionalInt.empty();
        }
        OptionalInt dealt = resolvers.saveActions().useOnTurn(self, action, aims, resources);
        mayWalkAgain();
        return dealt;
    }

    @Override
    public OptionalInt useInRoutine(SaveAction action, List<Cell> aims) {
        Funding funding = attackAction();
        if (!canAct() || funding == Funding.NONE) {
            return OptionalInt.empty();
        }
        OptionalInt dealt = resolvers.saveActions().useInRoutine(self, action, aims);
        if (dealt.isPresent()) {
            pay(funding);
            mayWalkAgain();
        }
        return dealt;
    }

    @Override
    public List<SaveAction> breaths() {
        return resources.breathed ? List.of() : resolvers.saveActions().availableInPlaceOfAnAttack(self);
    }

    @Override
    public OptionalInt breathe(SaveAction action, List<Cell> aims) {
        Funding funding = attackAction();
        if (!canAct() || funding == Funding.NONE || !breaths().contains(action)) {
            return OptionalInt.empty();
        }
        OptionalInt dealt = resolvers.saveActions().use(self, action, aims);
        if (dealt.isPresent()) {
            resources.breathed = true;
            pay(funding);
            mayWalkAgain();
        }
        return dealt;
    }

    @Override
    public List<SpecialMove> availableMoves() {
        return resolvers.specialMoves().available(self);
    }

    @Override
    public boolean charge(SpecialMove.Charge charge) {
        return canAct() && resolvers.specialMoves().charge(self, charge, resources);
    }

    @Override
    public boolean rampage(SpecialMove.Rampage rampage, Combatant target, Route walk) {
        boolean done = canAct()
                && resolvers.answered(() -> resolvers.specialMoves().rampage(self, rampage, target, walk, resources));
        mayWalkAgain();
        return done;
    }

    @Override
    public boolean teleport(SpecialMove.Teleport teleport, Cell cell) {
        boolean done = canAct() && resolvers.specialMoves().teleport(self, teleport, cell, resources);
        mayWalkAgain();
        return done;
    }
}
