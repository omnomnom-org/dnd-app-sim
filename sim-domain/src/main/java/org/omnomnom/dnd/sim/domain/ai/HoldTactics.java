package org.omnomnom.dnd.sim.domain.ai;

import java.util.List;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackWhen;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;

/**
 * Taking hold first: a creature with an attack that rolls with Advantage against whom it holds ("with Advantage if the target
 * is Grappled by the bugbear") takes hold of its target before it makes that attack, with an attack of the same action or
 * with a save action that costs a Bonus Action. A hold is worth nothing else to the policy.
 */
final class HoldTactics {

    private HoldTactics() {}

    /**
     * The one of these attacks with which the creature takes hold of {@code target}, when another of them has Advantage
     * against a creature it holds (the bugbear's Grab, for its Light Hammer; the mimic's Pseudopod, for its Bite). Empty
     * when none has, when it holds the target already, when the target is immune to the hold, and when the attack has no limb
     * free for it: a bugbear that holds one hero and has turned to another can hold no second. That somebody else holds the
     * target is no reason not to: the Advantage is only against whom the creature holds itself.
     *
     * @param enemies the standing opponents of the creature, whoever it holds among them
     */
    static Optional<AttackProfile> attackThatHolds(
            Combatant self, List<AttackProfile> attacks, Combatant target, List<Combatant> enemies) {
        if (!gainsByHolding(self, attacks, target)) {
            return Optional.empty();
        }
        return attacks.stream()
                .filter(attack -> attack.advantageWhen() != AttackWhen.TARGET_HELD)
                .filter(attack -> takesHold(self, attack.name(), attack.onHit(), target, enemies))
                .findFirst();
    }

    /**
     * Before the attacks: take hold of {@code target} with a save action that costs a Bonus Action and that catches it from
     * where the creature stands (the bugbear stalker's Quick Grapple), on the same terms as with an attack. Nothing happens
     * when there is none, or when none of {@code attacks}, those the creature can make at the target from there, gains by it.
     */
    static void takeHold(TurnApi api, List<AttackProfile> attacks, Combatant target) {
        Combatant self = api.self();
        if (!api.resources().bonus() || !gainsByHolding(self, attacks, target)) {
            return;
        }
        api.availableSaveActions().stream()
                .filter(action -> action.cost() == SaveAction.Cost.BONUS_ACTION)
                .filter(action -> takesHold(self, action.name(), action.onFail(), target, api.enemies()))
                .filter(action -> api.saveActionVictims(action, target.position()).contains(target))
                .findFirst()
                .ifPresent(action -> api.useSaveAction(action, target.position()));
    }

    /** Whether one of these attacks would have Advantage against {@code target} if the creature held it, and it does not yet. */
    private static boolean gainsByHolding(Combatant self, List<AttackProfile> attacks, Combatant target) {
        return attacks.stream().anyMatch(attack -> attack.advantageWhen() == AttackWhen.TARGET_HELD) && !target.isHeldBy(self);
    }

    /** Whether the attack or action of that name can take hold of {@code target}: it holds, the target is not immune, and a limb is free. */
    private static boolean takesHold(Combatant self, String name, List<Rider> does, Combatant target, List<Combatant> enemies) {
        long held = enemies.stream().filter(enemy -> enemy.isHeldBy(self, name)).count();
        return does.stream().anyMatch(rider -> {
            Limits.Hold hold = rider.limits().hold();
            return hold != null && held < hold.limbs() && !rider.conditions().stream().allMatch(target::isImmuneTo);
        });
    }
}
