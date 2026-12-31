package org.omnomnom.dnd.sim.domain.ai;

import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.AttackParams;
import org.omnomnom.dnd.sim.domain.combat.AttackWhen;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.DamageOnTop;
import org.omnomnom.dnd.sim.domain.combat.Outlook;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.combat.WeaponKnowledge;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;

/**
 * What the attacks of a creature are worth where it stands now, when it chooses among them: the damage that is expected of
 * them, by the attack's bonus and the target's Armor Class, which is in sight. A ranged attack made with an enemy at arm's
 * length has Disadvantage ({@link Outlook#isBeset}): two rolls that must both hit, so a blade a little weaker than the bow is
 * the better choice. One rule for heroes and monsters, for weapons, for the options of a stat block's routine and for cantrips
 * with an attack roll. A levelled spell is not weighed so: it has the price of its slot set against it.
 *
 * <p>It weighs close combat and no other source of Disadvantage, and one source of Advantage: an attack that has it against
 * whom the creature holds ({@link AttackWhen#TARGET_HELD}), where one of two rolls has to hit. An attack with both is a plain
 * roll. Nor does it weigh Critical Hits, a die that a Bless adds, or a reaction that raises the Armor Class. It is asked anew
 * whenever the creature may stand elsewhere, an enemy beside it may have dropped, or it may have taken hold of somebody.
 *
 * <p>What the creature's features, its mark and the attack's own text add to a hit on the target counts too
 * ({@link DamageOnTop}).
 *
 * @param self the creature on a turn of its own; null where nothing is asked of where it stands
 * @param beset the creature's ranged attacks have Disadvantage where it stands
 * @param hasBonusAction the Bonus Action of its turn is not spent
 * @param target whom the attacks would go at: damage of a type that cannot hurt it is worth nothing. Null while that is open
 * @param feared the target asks what there is to fear of the creature, whoever it will attack: every attack is worth what it deals
 *     when it hits
 * @param outlook what is asked how likely a save against what a hit bursts into is failed; null where there is nobody to ask
 */
record Footing(Combatant self, boolean beset, boolean hasBonusAction, Combatant target, boolean feared, Outlook outlook) {

    /** A footing with nobody to ask about a save. */
    Footing(Combatant self, boolean beset, boolean hasBonusAction, Combatant target, boolean feared) {
        this(self, beset, hasBonusAction, target, feared, null);
    }

    /** Nobody at arm's length, and nobody in mind. */
    static final Footing FREE = withABonusAction(true);

    /** The same for one that has its Bonus Action still, or no longer. */
    static Footing withABonusAction(boolean hasBonusAction) {
        return new Footing(null, false, hasBonusAction, null, false);
    }

    static Footing of(TurnApi api) {
        return new Footing(api.self(), api.isBeset(), api.resources().bonus(), null, false, api);
    }

    /** For an attack that is not made on a turn of the creature's own, such as a legendary action: it has no Bonus Action to go with it. */
    static Footing outsideItsTurn(Outlook outlook) {
        return new Footing(outlook.self(), outlook.isBeset(), false, null, false, outlook);
    }

    /**
     * For a turn of somebody else as {@code asker} has to fear it. A weapon counts whole though it cannot hurt the asker, since it is for
     * whoever the creature will attack; what a feature or a mark adds is asked for the asker, and is nothing if it cannot hurt it.
     */
    static Footing fearedBy(Combatant asker) {
        return new Footing(null, false, true, asker, true);
    }

    /** The same footing, with somebody to ask about a save. */
    Footing seenBy(Outlook by) {
        return new Footing(self, beset, hasBonusAction, target, feared, by);
    }

    /** The same footing, for attacks at {@code victim}. */
    Footing against(Combatant victim) {
        return new Footing(self, beset, hasBonusAction, victim, feared, outlook);
    }

    /**
     * What one attack of the creature with the weapon is worth from here: its average damage to the target, with all that comes
     * on top of every hit, times the chance that it hits. Of a spell of a stat block what it does on a miss counts too, and what it
     * bursts into, for the target alone. While the target is open there is no chance to speak of, and nothing on top: it is what the
     * attack by itself deals when it hits.
     */
    double worth(Combatant attacker, AttackProfile weapon) {
        if (target == null) {
            return weapon.averageDamage();
        }
        // what is feared is reckoned by the one who fears it, who may not know yet that the weapon is magic
        double whole = feared
                ? weapon.averageDamage() - WeaponKnowledge.unseenBonus(attacker, weapon, target)
                : weapon.averageDamageTo(target);
        double onAHit = Math.max(0, whole + DamageOnTop.ofEveryHit(attacker, weapon, target));
        double chance = chanceOf(weapon);
        double besides = weapon.isASpell() ? besidesTheHit(weapon, chance) : 0;
        return feared ? onAHit + besides / chance : onAHit * chance + besides;
    }

    /** What a spell is expected to do to the target that does not hang on a hit: something on a miss, and the burst either way. */
    private double besidesTheHit(AttackProfile spell, double chance) {
        SaveAction burst = spell.casting().burst();
        return spell.averageOnAMissTo(target) * (1 - chance) + (burst == null ? 0 : burstAtTheTarget(burst));
    }

    private double burstAtTheTarget(SaveAction burst) {
        return outlook == null || feared
                ? SaveActionTactics.assumedDamage(burst, target)
                : SaveActionTactics.expectedDamage(outlook, burst, target);
    }

    /**
     * What comes once in a turn on top of a hit with the weapon, when there is one. A creature that weighs its own turn sets the price
     * of a slot against it, as it does for its spells.
     */
    double onceATurn(Combatant attacker, AttackProfile weapon) {
        if (target == null) {
            return 0;
        }
        double slotPenalty = self == null ? 0 : TacticalPolicy.SLOT_PENALTY;
        return DamageOnTop.onceATurn(attacker, weapon, target, hasBonusAction, slotPenalty);
    }

    /** The chance that an attack with the weapon hits the target, or the assumed one where the target only fears the creature. */
    double chanceOf(AttackProfile weapon) {
        return feared ? TacticalPolicy.ASSUMED_HIT : chanceToHit(weapon);
    }

    private double chanceToHit(AttackProfile weapon) {
        boolean gains = self != null && weapon.advantageWhen() == AttackWhen.TARGET_HELD && target.isHeldBy(self);
        boolean hindered = beset && weapon.kind() == AttackKind.RANGED;
        return chanceToHit(weapon.attackBonus(), target, new Circumstances(gains, hindered));
    }

    /**
     * What a cantrip with an attack roll that is usually worth {@code usual} is worth from here: with an enemy at arm's length the
     * second roll has to hit too.
     *
     * @param chance the chance that one roll of it hits
     */
    double cantrip(double usual, double chance) {
        return beset ? usual * chance : usual;
    }

    /** The chance that a plain attack roll with this bonus hits {@code target}: at least a 20 does, and a 1 never. */
    static double chanceToHit(int attackBonus, Combatant target) {
        return chanceToHit(attackBonus, target, Circumstances.NONE);
    }

    private static double chanceToHit(int attackBonus, Combatant target, Circumstances circumstances) {
        return AttackResolver.chanceAttackHits(AttackParams.of(attackBonus, target.effectiveAc()).withAdvantage(circumstances.net()));
    }
}
