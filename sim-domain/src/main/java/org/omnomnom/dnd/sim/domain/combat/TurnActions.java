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
 * a creature walking: a walk is refused, and a walk in progress ends, only when the creature is not conscious or its
 * Speed is 0, and it is the conditions that say "Speed 0" (Grappled, Restrained, Stunned, Paralyzed, Petrified,
 * Unconscious) that bring that about. So a creature that is merely held (Speed 0) may still act, and one that is
 * merely Incapacitated may still walk.
 *
 * @param resolvers the engine parts that carry out movement, attacks, spells and save actions
 */
record TurnActions(Combatant self, TurnResources resources, Resolvers resolvers) implements TurnApi {

    /** The parts of a fight that carry out what a turn asks for. */
    record Resolvers(
            FightContext ctx, WeaponAttackResolver weapons, MovementResolver movement, SpellResolver spells,
            SaveActionResolver saveActions, Concentration concentration) {

        /** Wire the parts together over one fight's shared context. */
        static Resolvers create(FightContext ctx) {
            Rolls rolls = new Rolls(ctx);
            Concentration concentration = new Concentration(ctx, rolls);
            DamageApplier applier = new DamageApplier(ctx, concentration);
            WeaponAttackResolver weapons = new WeaponAttackResolver(ctx, rolls, applier);
            return new Resolvers(ctx, weapons, new MovementResolver(ctx, weapons), new SpellResolver(ctx, rolls, applier),
                    new SaveActionResolver(ctx, rolls, applier), concentration);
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
     * The Dash action. The extra movement is the creature's Speed after its conditions, so Exhaustion shortens a Dash
     * as it shortens a move, and a creature held in place gains nothing and keeps its action.
     */
    @Override
    public boolean dash() {
        int speedFt = Conditions.effectiveSpeedFt(self);
        if (!canAct() || !resources.action || speedFt == 0) {
            return false;
        }
        resources.action = false;
        resources.movementFt += speedFt;
        resolvers.ctx().log(new CombatEvent.Dash(self.id()));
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
                resources.action = false;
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
    public OptionalInt castSpell(Spell spell, Combatant target, Integer slotLevel, boolean quickened) {
        if (!canAct()) {
            return OptionalInt.empty();
        }
        return resolvers.spells().cast(self, spell, target, slotLevel, resources, quickened);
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
        int healed = target.heal(draw);
        self.spendResource(ResourceIds.LAY_ON_HANDS, draw);
        resources.bonus = false;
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
        resources.bonus = false;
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
