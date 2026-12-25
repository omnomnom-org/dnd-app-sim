package org.omnomnom.dnd.sim.domain.content.monster;

import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.RepeatSave;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics;

/**
 * Turns what the prose of a stat block says a hit or a failed save does beyond damage into what the engine plays. The
 * text leaves two things to the row it stands in: how far a grip reaches, which is as far as the attack or the action
 * does, and which save is repeated, which is the one that was failed.
 */
final class MonsterRiders {

    private MonsterRiders() {}

    /**
     * What a hit does, with an attack that reaches or carries this far.
     *
     * @param effects what was read of the attack's text; a save that is repeated is the one the hit asks for
     */
    static List<Rider> of(List<MonsterMechanics.Effect> effects, int reachFt) {
        return effects.stream().map(effect -> rider(effect, reachFt, effect.save())).toList();
    }

    /** What a failed save does, against an action that reaches this far. */
    static List<Rider> ofFailedSave(List<MonsterMechanics.Effect> effects, int reachFt, Rider.Save failed) {
        return effects.stream().map(effect -> rider(effect, reachFt, failed)).toList();
    }

    private static Rider rider(MonsterMechanics.Effect effect, int reachFt, Rider.Save repeated) {
        boolean twoStages = effect.then() != null;
        RepeatSave repeat = effect.repeats() || twoStages ? new RepeatSave(repeated.ability(), repeated.dc(), true) : null;
        Rider then = twoStages ? rider(effect.then(), reachFt, repeated) : null;
        return new Rider(
                effect.conditions(), effect.until(), repeat, limits(effect, reachFt), effect.save(), effect.onAttacker(), then, effect.after(),
                effect.move());
    }

    private static Limits limits(MonsterMechanics.Effect effect, int reachFt) {
        MonsterMechanics.Grip grip = effect.grip();
        return grip == null
                ? effect.limits()
                : effect.limits().withHold(new Limits.Hold(grip.escapeDc(), grip.escapeAtDisadvantage(), reachFt, grip.limbs(), grip.sparedFrom()));
    }
}
