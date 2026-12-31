package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.List;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.AddedDamage;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.ExtraDamage;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.OnHitContext;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.SavingThrow;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/**
 * Rage: resistance to bludgeoning, piercing and slashing while raging, Advantage on Strength saves, and a damage bonus "when you make an
 * attack using Strength": with a greataxe and with a handaxe that is thrown, and not with a rapier swung with Dexterity.
 *
 * <p>The barbarian enters it as a Bonus Action, when it has a use of it and is not raging. It ends when the barbarian is
 * Incapacitated (the seed: "it ends early if you ... have the Incapacitated condition"), and does not last from one fight
 * to the next ("You can maintain a Rage for up to 10 minutes"). From level 15 it takes more to end it, Persistent Rage:
 * "Your Rage ends early if you have the Unconscious condition (not just the Incapacitated condition)".
 *
 * <p>A Berserker's from level 6 on is a Mindless Rage. The seed: "You have Immunity to the Charmed and Frightened conditions while your Rage is
 * active. If you're Charmed or Frightened when you enter your Rage, the condition ends on you."
 *
 * <p>Documented simplification (as upstream): otherwise it stays active, since the extend-each-turn rule almost always
 * keeps it up in combat.
 */
public final class RageFeature implements Feature {

    private static final Set<Condition> CHARM_AND_FEAR = Set.of(Condition.CHARMED, Condition.FRIGHTENED);

    private final int damageBonus;
    private final boolean persistent;
    private final boolean mindless;
    private boolean raging;

    /** @param persistent the barbarian has Persistent Rage: nothing less than being Unconscious ends its Rage */
    public RageFeature(int damageBonus, boolean persistent) {
        this(damageBonus, persistent, false);
    }

    /** @param mindless it has Mindless Rage: while it rages nothing charms or frightens it */
    public RageFeature(int damageBonus, boolean persistent, boolean mindless) {
        this.damageBonus = damageBonus;
        this.persistent = persistent;
        this.mindless = mindless;
    }

    @Override
    public String id() {
        return "rage";
    }

    @Override
    public boolean startAsBonusAction(Combatant self) {
        if (raging || !self.spendResource(ResourceIds.RAGE, 1)) {
            return false;
        }
        raging = true;
        return true;
    }

    @Override
    public Set<Condition> wards(Combatant self) {
        return raging && mindless ? CHARM_AND_FEAR : Set.of();
    }

    /** A barbarian begins its turn with its Rage, before it does anything else, so what the Rage ends costs it nothing. */
    @Override
    public Set<Condition> wardsOnItsTurn(Combatant self) {
        return mindless && ragesOnItsTurn(self) ? CHARM_AND_FEAR : Set.of();
    }

    @Override
    public void onIncapacitated(Combatant self) {
        raging &= persistent && !self.hasCondition(Condition.UNCONSCIOUS);
    }

    @Override
    public void onFightOver(Combatant self) {
        raging = false;
    }

    @Override
    public boolean resistsDamage(Combatant self, DamageType type) {
        return raging
                && (type == DamageType.BLUDGEONING || type == DamageType.PIERCING || type == DamageType.SLASHING);
    }

    /** The seed, Rage: "You have Advantage on Strength checks and Strength saving throws." The checks are not played. */
    @Override
    public Circumstances incomingSave(Combatant self, SavingThrow save) {
        return Circumstances.advantageIf(raging && save.ability() == Ability.STR);
    }

    @Override
    public List<ExtraDamage> onHit(OnHitContext ctx) {
        return raging && ctx.weapon().usesStrength() ? List.of(bonusWith(ctx.weapon())) : List.of();
    }

    @Override
    public List<AddedDamage> addsOnItsTurn(Combatant self, AttackProfile weapon, Combatant target) {
        return ragesOnItsTurn(self) && weapon.usesStrength() ? List.of(AddedDamage.toEveryHit(bonusWith(weapon))) : List.of();
    }

    private ExtraDamage bonusWith(AttackProfile weapon) {
        return new ExtraDamage(Dice.of(0, 1, damageBonus), weapon.damageType());
    }

    public boolean isRaging() {
        return raging;
    }

    @Override
    public boolean forbidsCasting() {
        return raging;
    }

    /** Whether the owner rages on its next turn: it does now, or it has a use left and a Bonus Action to begin with. */
    boolean ragesOnItsTurn(Combatant self) {
        return raging || self.resourceCount(ResourceIds.RAGE) > 0 && !self.hasOnlyOneOfActionAndBonusAction();
    }
}
