package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/**
 * Resolves a {@link SaveAction} (a breath weapon, a burst, a gaze): whether it can be used, who the area catches, and the limit
 * the use counts against. What it does to them is {@link SaveActionStrike}'s.
 *
 * <p>Creatures can share a cell. An area catches everybody on a cell it covers, of either side, that is not dead and not immune to
 * the action, with one exception: a {@link Area.Single single-target} action affects exactly one opponent, the first of
 * those on the aimed cell in roster order; one that may be aimed at several affects one for each of its aims. An action
 * that asks something of its targets ({@link SaveAction#mayTarget}) passes over everybody else. {@link #caught} is the one place this
 * is decided, so what the policy values, what a legendary action is weighed by and what a use does are the same creatures.
 *
 * <p>What each creature has used up, and who has become immune to what, belongs to the fight and is kept here, not on
 * the {@link Combatant}: a fight is one day for a monster, so a new {@link Encounter} starts every creature with its
 * save actions ready and nobody immune, even over combatants that have fought before. A creature is remembered here
 * from its first use of a save action; one that never uses one is never recorded, and nothing is rolled for it.
 */
final class SaveActionResolver {

    private static final int RECHARGE_DIE = 6;

    private final FightContext ctx;
    private final Areas areas;
    private final SaveActionStrike strikes;
    /** What each creature has used up, by creature id, from its first use of a save action; nothing for it until then. */
    private final Map<String, SaveActionUses> usesById = new HashMap<>();

    SaveActionResolver(FightContext ctx, SaveActionStrike strikes) {
        this.ctx = ctx;
        this.areas = new Areas(ctx);
        this.strikes = strikes;
    }

    /** What {@code self} has used up, to add to. */
    private SaveActionUses recordOf(Combatant self) {
        return usesById.computeIfAbsent(self.id(), id -> new SaveActionUses());
    }

    /**
     * Whether the action's limit lets {@code self} use it now (its cost is another matter). A creature that has used
     * nothing yet has every action ready.
     */
    boolean isAvailable(Combatant self, Limited action) {
        if (action.isASpell() && self.isBarredFromSpells()) {
            return false;
        }
        if (action.usage() instanceof SaveAction.Usage.Pool(String resourceId)) {
            return self.resourceCount(resourceId) > 0;
        }
        SaveActionUses uses = usesById.get(self.id());
        return uses == null || uses.isAvailable(action);
    }

    /** Count one use of an action or a move against its limit. */
    void spend(Combatant self, Limited action) {
        if (action.usage() instanceof SaveAction.Usage.Pool(String resourceId)) {
            self.spendResource(resourceId, 1);
        } else {
            recordOf(self).spend(action);
        }
    }

    /** The action and bonus-action save actions of {@code self} whose limits let it use them now, in its own order. */
    List<SaveAction> available(Combatant self) {
        List<SaveAction> own = self.statBlock().saveActions();
        return own.isEmpty() ? own : own.stream().filter(a -> isAvailable(self, a)).toList();
    }

    /** Those of {@code self} that take the place of an attack and whose limits let it use them now. */
    List<SaveAction> availableInPlaceOfAnAttack(Combatant self) {
        List<SaveAction> own = self.statBlock().inPlaceOfAnAttack();
        return own.isEmpty() ? own : own.stream().filter(a -> isAvailable(self, a)).toList();
    }

    /**
     * {@link #caught(Combatant, SaveAction, Cell)} for each of the aims of an action that may be aimed at several creatures, in
     * the order of the aims and no creature twice; for any other action those of the first aim, which is the only one it has.
     */
    Caught caught(Combatant self, SaveAction action, List<Cell> aims) {
        if (!(action.area() instanceof Area.Single each) || each.creatures() == 1) {
            return caught(self, action, aims.getFirst());
        }
        List<Combatant> chosen = new ArrayList<>();
        for (Cell aim : aims) {
            if (chosen.size() < each.creatures()) {
                everybodyAt(self, action, aim).victims().stream().filter(o -> !chosen.contains(o)).findFirst().ifPresent(chosen::add);
            }
        }
        return Caught.only(chosen);
    }

    /**
     * The creatures a use of the action aimed at {@code aim} catches from where {@code self} stands: those of either side whose
     * cells the area covers, that are in the state it asks for and that are not immune to it. A single-target action affects one
     * opponent and nobody else, the first in roster order of those on the aimed cell. Nobody when the aim is not allowed
     * ({@link Areas#mayBeAimed}). Nothing is rolled, spent or logged.
     */
    Caught caught(Combatant self, SaveAction action, Cell aim) {
        Caught caught = everybodyAt(self, action, aim);
        return action.area() instanceof Area.Single ? Caught.only(caught.victims().stream().limit(1).toList()) : caught;
    }

    /** Whom {@code self} could catch with the action, wherever they stand: those of either side that are open to it. */
    Caught openTo(Combatant self, SaveAction action) {
        return areas.everybody(self, c -> isOpenTo(self, action, c));
    }

    /** All whom the area covers with that aim, everybody on the one cell for an action with a single target. */
    private Caught everybodyAt(Combatant self, SaveAction action, Cell aim) {
        return areas.mayBeAimed(self, action.area(), aim)
                ? areas.caught(self, action.area(), self.position(), aim, c -> isOpenTo(self, action, c))
                : Caught.NOBODY;
    }

    /**
     * {@code self} uses one of its own save actions on its turn, paying with its action (no Extra Attacks follow) or
     * its bonus action. Total damage dealt, or empty (nothing spent, rolled or logged) when the action is not one of
     * its own, cannot be paid for, or cannot be {@linkplain #use used}.
     */
    OptionalInt useOnTurn(Combatant self, SaveAction action, List<Cell> aims, TurnResources resources) {
        // Its own save actions cost an action or a bonus action; CombatantSpec admits no other.
        boolean costsAction = action.cost() == SaveAction.Cost.ACTION;
        boolean canPay = costsAction ? resources.action : resources.bonus;
        if (!self.statBlock().saveActions().contains(action) || !canPay) {
            return OptionalInt.empty();
        }
        OptionalInt dealt = use(self, action, aims);
        if (dealt.isEmpty()) {
            return dealt;
        }
        if (costsAction) {
            resources.spendAction(); // not the Attack action: attacksRemaining stays as it is
        } else {
            resources.spendBonus();
        }
        return dealt;
    }

    /**
     * {@code self} uses a save action in the place of an attack of one of its routines. Whoever calls sees to the cost, that of
     * the attack. Total damage dealt, or empty (nothing spent, rolled or logged) when no routine of the creature has a part
     * that may be this action, or it cannot be {@linkplain #use used}.
     */
    OptionalInt useInRoutine(Combatant self, SaveAction action, List<Cell> aims) {
        boolean inARoutine = self.statBlock().routines().stream().anyMatch(routine -> routine.mayUse(action));
        return inARoutine ? use(self, action, aims) : OptionalInt.empty();
    }

    /**
     * At the start of {@code self}'s turn each of its spent Recharge actions and moves rolls a d6, from a stream of its own, and
     * is ready again on its minimum or more. They roll in the order the creature's stat block lists them, one roll for each
     * name, and every roll is logged.
     */
    void rechargeAtTurnStart(Combatant self) {
        SaveActionUses uses = usesById.get(self.id());
        if (uses == null) {
            return;
        }
        Set<String> rolledFor = new HashSet<>();
        for (Limited action : listed(self.statBlock())) {
            boolean spent = !uses.isAvailable(action);
            if (action.usage() instanceof SaveAction.Usage.Recharge(int min) && spent && rolledFor.add(action.name())) {
                int d6 = Dice.rollDie(ctx.rng().stream(self.id() + ":recharge:" + action.name()), RECHARGE_DIE);
                boolean recharged = d6 >= min;
                if (recharged) {
                    uses.recharge(action);
                }
                ctx.log(new CombatEvent.Recharge(self.id(), action.name(), d6, recharged));
            }
        }
    }

    /**
     * What may have a limit, in the order the stat block lists it: its own save actions, those of its legendary options,
     * then its special moves.
     */
    private static List<Limited> listed(CombatantSpec spec) {
        List<Limited> listed = new ArrayList<>(spec.saveActions());
        for (LegendaryOption option : spec.legendaryOptions()) {
            if (option.saveAction() != null) {
                listed.add(option.saveAction());
            }
        }
        listed.addAll(spec.specialMoves());
        return listed;
    }

    // ---- one use -------------------------------------------------------------------------------

    /**
     * Carry the action out, aimed at {@code aims} from where {@code self} stands, and count the use against its limit.
     * Whoever calls sees to its cost. Total damage dealt, or empty (nothing spent, rolled or logged) when the action
     * is spent or would affect nobody with those aims.
     */
    OptionalInt use(Combatant self, SaveAction action, List<Cell> aims) {
        if (!isAvailable(self, action)) {
            return OptionalInt.empty();
        }
        Caught caught = caught(self, action, aims);
        if (caught.victims().isEmpty()) {
            return OptionalInt.empty();
        }
        spend(self, action);
        ctx.aimedAtFoes(self.id());
        return OptionalInt.of(carryOut(self, action, caught));
    }

    /**
     * What happens at the moment {@code dead} dies ("The mephit explodes when it dies"), once, from the cell it died on. It
     * is nobody's choice, so unlike a {@link #use} it also goes off when all it reaches are opponents at 0 Hit Points or creatures of
     * its own side.
     */
    void useAtDeath(Combatant dead) {
        for (Feature f : dead.features()) {
            f.onDeath().ifPresent(action -> {
                Caught caught = caught(dead, action, dead.position());
                if (!caught.isNobody()) {
                    // It costs nothing, as later damage does, so no event counts it as a use. An aura is none: nobody uses it.
                    ctx.used(dead.id(), action.name(), true);
                    carryOut(dead, action, caught);
                }
            });
        }
    }

    /**
     * {@code c} starts its turn: it saves against each aura it stands in ("any creature that starts its turn in"), of everybody else
     * above 0 Hit Points in roster order, its opponents before its own side. A creature at 0 Hit Points starts its turns as well: it
     * saves, and may be immune from then on, but nothing comes upon it. One that is away starts them somewhere else.
     */
    void aurasAtTheStartOfTheTurnOf(Combatant c) {
        if (c.isAway()) {
            return;
        }
        for (Combatant owner : ctx.roster().consciousOpponents(c)) {
            aurasOf(owner, c);
        }
        for (Combatant owner : ctx.roster().consciousAllies(c)) {
            aurasOf(owner, c);
        }
    }

    private void aurasOf(Combatant owner, Combatant c) {
        for (Feature f : owner.features()) {
            Optional<SaveAction> aura = f.aura(owner);
            if (aura.isPresent() && reaches(owner, aura.get(), c)) {
                carryOut(owner, aura.get(), Caught.of(owner, List.of(c)));
            }
        }
    }

    private boolean reaches(Combatant owner, SaveAction aura, Combatant c) {
        Cell origin = owner.position();
        return aura.area().covers(origin, origin, c.position(), ctx.grid().cellFt()) && isOpenTo(owner, aura, c);
    }

    /** One use, on these. Returns the damage dealt to opponents. */
    private int carryOut(Combatant self, SaveAction action, Caught caught) {
        SaveActionStrike.Toll toll = strikes.carryOut(self, action, caught);
        if (action.immuneOnSuccess()) {
            toll.saved().forEach(victim -> recordOf(self).makeImmune(action, victim));
        }
        return toll.dealt().damage();
    }

    /**
     * What an attack bursts into goes off at {@code at}, whoever is there, at no cost and against no limit. Whoever calls logs it
     * as a part of what the attack was.
     */
    SaveActionStrike.Toll burst(Combatant self, SaveAction burst, Cell at) {
        return strikes.burst(self, burst, caught(self, burst, at));
    }

    /**
     * Whether the action can do anything to {@code target}: it is in the state the action asks for, and not immune to it, neither since it
     * has saved against it before nor to every condition that it gives ({@link SaveAction#passesOver}).
     */
    private boolean isOpenTo(Combatant self, SaveAction action, Combatant target) {
        // Nobody is immune to anything of a creature that has used nothing yet.
        SaveActionUses uses = usesById.get(self.id());
        return action.mayTarget(self, target) && (uses == null || !uses.isImmune(action, target)) && !action.passesOver(target);
    }
}
