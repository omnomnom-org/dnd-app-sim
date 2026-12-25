package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.IntStream;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/**
 * Resolves a {@link SaveAction} (a breath weapon, a burst, a gaze): who the area catches, the damage rolled once and
 * shared, each victim's saving throw against the fixed DC, and the limit the use counts against. It follows a hero's
 * save-for-damage spell in {@link SpellResolver}, without a spell slot, except that every victim saves before any of
 * them is hurt: damage and what follows from it (dropping, death, concentration checks) are applied victim by victim
 * in roster order, after all the saves against the action itself. What a failed save does beyond damage comes last,
 * after the damage of them all and after the use is logged, to those that failed and are still up; the action's own
 * save has decided it, and nothing more is rolled.
 *
 * <p>One that is a spell ({@link SpellMark}) is resolved the same way. Its saves are saves against magic; when it needs
 * concentration, what its caster concentrated on before ends first; and it is logged as a cast, after everything it
 * caused.
 *
 * <p>Creatures can share a cell. An area catches every conscious opponent on a cell it covers that is not immune to the
 * action, with one exception: a {@link Area.Single single-target} action affects exactly one creature, the first of
 * those on the aimed cell in roster order. An action that asks something of its targets ({@link SaveAction#mayTarget})
 * passes over everybody else. {@link #victims} is the one place this is decided, so what the policy
 * values, what a legendary action is weighed by and what a use does are the same creatures.
 *
 * <p>What each creature has used up, and who has become immune to what, belongs to the fight and is kept here, not on
 * the {@link Combatant}: a fight is one day for a monster, so a new {@link Encounter} starts every creature with its
 * save actions ready and nobody immune, even over combatants that have fought before. A creature is remembered here
 * from its first use of a save action; one that never uses one is never recorded, and nothing is rolled for it.
 */
final class SaveActionResolver {

    private static final int RECHARGE_DIE = 6;

    private final FightContext ctx;
    private final Rolls rolls;
    private final DamageApplier applier;
    private final Riders riders;
    private final LaterDamage later;
    /** What each creature has used up, by creature id, from its first use of a save action; nothing for it until then. */
    private final Map<String, SaveActionUses> usesById = new HashMap<>();

    SaveActionResolver(FightContext ctx, Rolls rolls, DamageApplier applier, Riders riders, LaterDamage later) {
        this.ctx = ctx;
        this.rolls = rolls;
        this.applier = applier;
        this.riders = riders;
        this.later = later;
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
        SaveActionUses uses = usesById.get(self.id());
        return uses == null || uses.isAvailable(action);
    }

    /** Count one use of an action or a move against its limit. */
    void spend(Combatant self, Limited action) {
        recordOf(self).spend(action);
    }

    /** The action and bonus-action save actions of {@code self} whose limits let it use them now, in its own order. */
    List<SaveAction> available(Combatant self) {
        List<SaveAction> own = self.spec().saveActions();
        return own.isEmpty() ? own : own.stream().filter(a -> isAvailable(self, a)).toList();
    }

    /**
     * The creatures a use of the action aimed at {@code aim} affects from where {@code self} stands: the conscious
     * opponents whose cells the area covers, that are in the state it asks for and that are not immune to it, in roster
     * order. A single-target action affects only the first of them, however many stand on the aimed cell. Empty when the
     * aim is not allowed, as the cell of a creature that has charmed {@code self} never is (an area aimed at somebody else may
     * still catch that one). Nothing is rolled, spent or logged.
     */
    List<Combatant> victims(Combatant self, SaveAction action, Cell aim) {
        Area area = action.area();
        Cell origin = self.position();
        int cellFt = ctx.grid().cellFt();
        List<Combatant> opponents = ctx.roster().consciousOpponents(self);
        if (opponents.stream().anyMatch(o -> self.isCharmedBy(o) && o.position().equals(aim))) {
            return List.of();
        }
        List<Combatant> caught = opponents.stream()
                .filter(o -> area.covers(origin, aim, o.position(), cellFt) && isOpenTo(self, action, o)).toList();
        return area instanceof Area.Single && caught.size() > 1 ? List.of(caught.get(0)) : caught;
    }

    /**
     * {@code self} uses one of its own save actions on its turn, paying with its action (no Extra Attacks follow) or
     * its bonus action. Total damage dealt, or empty (nothing spent, rolled or logged) when the action is not one of
     * its own, cannot be paid for, or cannot be {@linkplain #use used}.
     */
    OptionalInt useOnTurn(Combatant self, SaveAction action, Cell aim, TurnResources resources) {
        // Its own save actions cost an action or a bonus action; CombatantSpec admits no other.
        boolean costsAction = action.cost() == SaveAction.Cost.ACTION;
        boolean canPay = costsAction ? resources.action : resources.bonus;
        if (!self.spec().saveActions().contains(action) || !canPay) {
            return OptionalInt.empty();
        }
        OptionalInt dealt = use(self, action, aim);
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
    OptionalInt useInRoutine(Combatant self, SaveAction action, Cell aim) {
        boolean inARoutine = self.spec().routines().stream().anyMatch(routine -> routine.mayUse(action));
        return inARoutine ? use(self, action, aim) : OptionalInt.empty();
    }

    /**
     * At the start of {@code self}'s turn each of its spent Recharge actions and moves rolls a d6, from a stream of its own, and
     * is ready again on its minimum or more. They roll in the order the creature's spec lists them, one roll for each
     * name, and every roll is logged.
     */
    void rechargeAtTurnStart(Combatant self) {
        SaveActionUses uses = usesById.get(self.id());
        if (uses == null) {
            return;
        }
        Set<String> rolledFor = new HashSet<>();
        for (Limited action : listed(self.spec())) {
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
     * What may have a limit, in the order the creature's spec lists it: its own save actions, those of its legendary options,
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
     * Carry the action out, aimed at {@code aim} from where {@code self} stands, and count the use against its limit.
     * Whoever calls sees to its cost. Total damage dealt, or empty (nothing spent, rolled or logged) when the action
     * is spent or would affect nobody with that aim.
     */
    OptionalInt use(Combatant self, SaveAction action, Cell aim) {
        if (!isAvailable(self, action)) {
            return OptionalInt.empty();
        }
        List<Combatant> victims = victims(self, action, aim);
        if (victims.isEmpty()) {
            return OptionalInt.empty();
        }
        spend(self, action);
        return OptionalInt.of(carryOut(self, action, victims, fallenIn(self, action, aim)));
    }

    /**
     * What happens at the moment {@code dead} dies ("The mephit explodes when it dies"), once, from the cell it died on. It
     * is nobody's choice, so unlike a {@link #use} it also goes off when all it reaches are opponents at 0 Hit Points.
     */
    void useAtDeath(Combatant dead) {
        for (Feature f : dead.features()) {
            f.onDeath().ifPresent(action -> {
                List<Combatant> victims = victims(dead, action, dead.position());
                List<Combatant> fallen = fallenIn(dead, action, dead.position());
                if (!victims.isEmpty() || !fallen.isEmpty()) {
                    carryOut(dead, action, victims, fallen);
                }
            });
        }
    }

    /**
     * {@code c} starts its turn: it saves against each aura it stands in, of every opponent above 0 Hit Points in roster order. A
     * creature at 0 Hit Points starts its turns as well: it saves, and may be immune from then on, but nothing comes upon it.
     */
    void aurasAtTheStartOfTheTurnOf(Combatant c) {
        for (Combatant owner : ctx.roster().consciousOpponents(c)) {
            for (Feature f : owner.features()) {
                f.aura(owner).filter(aura -> reaches(owner, aura, c)).ifPresent(aura -> {
                    List<Combatant> itself = List.of(c);
                    boolean up = c.isInTheFight();
                    carryOut(owner, aura, up ? itself : List.of(), up ? List.of() : itself);
                });
            }
        }
    }

    private boolean reaches(Combatant owner, SaveAction aura, Combatant c) {
        Cell origin = owner.position();
        return aura.area().covers(origin, origin, c.position(), ctx.grid().cellFt()) && isOpenTo(owner, aura, c);
    }

    /**
     * What the saves and the damage of one use have come to.
     *
     * @param failed the victims that failed their save and are still up
     * @param hurt the victims that took damage
     * @param damage the damage they took, all together
     */
    record Toll(List<Combatant> failed, Set<Combatant> hurt, int damage) {}

    /**
     * What an attack bursts into goes off at {@code at}, whoever is there, at no cost and against no limit. Whoever calls logs it
     * as a part of what the attack was.
     */
    Toll burst(Combatant self, SaveAction burst, Cell at) {
        Toll toll = strike(self, burst, victims(self, burst, at), fallenIn(self, burst, at));
        riders.onFailedSave(toll.failed(), self, burst);
        return toll;
    }

    /** One use: the saves, the damage, the effects and the log. Returns the damage dealt. */
    private int carryOut(Combatant self, SaveAction action, List<Combatant> victims, List<Combatant> fallen) {
        if (action.needsConcentration()) {
            applier.concentration().beforeAnother(self);
        }
        Toll toll = strike(self, action, victims, fallen);
        if (action.spell() == null) {
            ctx.log(new CombatEvent.AbilityUse(self.id(), action.name(), action.cost().code(), victims.size(), toll.damage()));
            riders.onFailedSave(toll.failed(), self, action);
            return toll.damage();
        }
        riders.onFailedSave(toll.failed(), self, action);
        if (action.needsConcentration()) {
            applier.concentration().on(self, action.name());
        }
        int targets = action.dealsDamage() ? toll.hurt().size() : toll.failed().size();
        ctx.log(action.spell().castBy(self, action.name(), action.cost(), targets, toll.damage()));
        return toll.damage();
    }

    /**
     * The saves and the damage of one use.
     *
     * @param fallen who lies in the area at 0 Hit Points or stands in it as stone; settled, like the victims, before anybody is
     *     hurt: a creature this use drops is not hit twice
     */
    private Toll strike(Combatant self, SaveAction action, List<Combatant> victims, List<Combatant> fallen) {
        Damage rolled = rollDamage(self, action);
        // Every victim saves before anybody is hurt: an aura or a buff that is in place when the action is used helps
        // them all, whoever the same action drops or shakes out of concentration.
        boolean[] saved = new boolean[victims.size()];
        for (int i = 0; i < saved.length; i++) {
            saved[i] = saves(self, action, victims.get(i));
        }
        boolean[] fallenSaved = new boolean[fallen.size()];
        for (int i = 0; i < fallenSaved.length; i++) {
            fallenSaved[i] = saves(self, action, fallen.get(i));
        }
        int total = 0;
        Set<Combatant> hurt = new HashSet<>();
        for (int i = 0; i < saved.length; i++) {
            int dealt = hurt(self, action, victims.get(i), saved[i], rolled);
            total += dealt;
            if (dealt > 0) {
                hurt.add(victims.get(i));
            }
        }
        // What a creature at 0 Hit Points takes removes none: it is not part of the damage dealt. Nor are the fallen counted.
        for (int i = 0; i < fallenSaved.length; i++) {
            boolean hasHitPoints = fallen.get(i).isConscious();
            int dealt = hurt(self, action, fallen.get(i), fallenSaved[i], rolled);
            total += hasHitPoints ? dealt : 0;
        }
        List<Combatant> failed = IntStream.range(0, saved.length).filter(i -> !saved[i]).mapToObj(victims::get)
                .filter(Combatant::isConscious).toList();
        return new Toll(failed, hurt, total);
    }

    /**
     * The opponents that lie at 0 Hit Points, not dead, in the area of a use aimed at {@code aim}, in roster order, and those
     * that are out of the fight as stone: an area hurts them too. One at 0 Hit Points is Unconscious and saves like one ({@link Rolls#save}): it fails a
     * Strength or Dexterity save without rolling and rolls any other. The damage is a failed death save, or death when
     * it equals its Hit Point maximum. None for an action with a single target: nobody aims at the fallen. They are no
     * part of {@link #victims}, so no aim is chosen for them and an action is never used on them alone.
     */
    private List<Combatant> fallenIn(Combatant self, SaveAction action, Cell aim) {
        Area area = action.area();
        if (area instanceof Area.Single) {
            return List.of();
        }
        Cell origin = self.position();
        int cellFt = ctx.grid().cellFt();
        return ctx.roster().fallenOpponents(self).stream()
                .filter(o -> area.covers(origin, aim, o.position(), cellFt) && isOpenTo(self, action, o)).toList();
    }

    /** Whether the action can do anything to {@code target}: it is in the state the action asks for, and not immune to it. */
    private boolean isOpenTo(Combatant self, SaveAction action, Combatant target) {
        // Nobody is immune to anything of a creature that has used nothing yet.
        SaveActionUses uses = usesById.get(self.id());
        return action.mayTarget(self, target) && (uses == null || !uses.isImmune(action, target));
    }

    /** Every component of the damage, rolled once and shared by all the victims (2024 rule); nothing for an action without any. */
    private Damage rollDamage(Combatant self, SaveAction action) {
        if (!action.dealsDamage()) {
            return new Damage(List.of(), false);
        }
        Rng stream = ctx.rng().stream(self.id() + ":" + action.name() + ":dmg");
        List<Damage.Component> rolled = new ArrayList<>();
        rolled.add(new Damage.Component(action.damageType(), action.damage().roll(stream)));
        for (ExtraDamage extra : action.extraDamage()) {
            rolled.add(new Damage.Component(extra.type(), extra.damage().roll(stream)));
        }
        return new Damage(rolled, false);
    }

    /** One victim's saving throw, from a stream of its own; a success may make it immune from now on. */
    private boolean saves(Combatant self, SaveAction action, Combatant victim) {
        String label = self.id() + ":" + action.name() + ":" + victim.id() + Rolls.SAVE_SUFFIX;
        SavingThrow asked = SavingThrow.against(action.save(), action.dc()).ofMagic(action.spell() != null)
                .withConditionAtStake(action.onFail().stream().anyMatch(Rider::weighsMoreThanARoll));
        boolean saved = rolls.save(label, victim, asked, action.name() + ":" + self.id()).success();
        if (saved && action.immuneOnSuccess()) {
            recordOf(self).makeImmune(action, victim);
        }
        return saved;
    }

    /**
     * What one victim takes: on a success each component is halved (rounded down) or dropped, and each is then reduced
     * by the victim's response to its type. What a spell does later to one that failed is noted. Returns the damage dealt.
     */
    private int hurt(Combatant self, SaveAction action, Combatant victim, boolean saved, Damage rolled) {
        if (!saved && action.spell() != null) {
            later.after(self, victim, action.name(), action.spell());
        }
        if (saved && !action.halfOnSuccess()) {
            return 0;
        }
        return applier.deal(self, victim, saved ? rolled.halved() : rolled);
    }
}
