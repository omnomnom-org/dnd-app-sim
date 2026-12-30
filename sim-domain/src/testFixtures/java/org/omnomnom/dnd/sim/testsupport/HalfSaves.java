package org.omnomnom.dnd.sim.testsupport;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.Aim;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Outlook;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SavingThrow;
import org.omnomnom.dnd.sim.domain.combat.SelfSpell;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;

/**
 * For tests that turn on how the policy weighs what a save can do, and must not turn on how likely the save is failed or on how
 * the dice fall: what a blow that hits half the time is for hits. The policy is told that every save is failed half the time, except by a
 * creature that is proof against the magic that asks for it. The dice still decide by the sheets, so a test settles what really
 * happens with a save bonus of -50 or +50.
 */
public final class HalfSaves implements TurnPolicy {

    private static final double HALF = 0.5;

    private final TurnPolicy policy;

    private HalfSaves(TurnPolicy policy) {
        this.policy = policy;
    }

    public static TurnPolicy told(TurnPolicy policy) {
        return new HalfSaves(policy);
    }

    @Override
    public void act(TurnApi api) {
        policy.act(told(api, TurnApi.class));
    }

    @Override
    public void beforeItRuns(TurnApi api) {
        policy.beforeItRuns(told(api, TurnApi.class));
    }

    @Override
    public double worthOf(Outlook outlook, AttackProfile attack, Combatant target) {
        return policy.worthOf(told(outlook, Outlook.class), attack, target);
    }

    @Override
    public Optional<Aim> bestAim(Outlook outlook, SaveAction action) {
        return policy.bestAim(told(outlook, Outlook.class), action);
    }

    @Override
    public List<Combatant> inOrder(Outlook outlook, AttackProfile attack, List<Combatant> opponents) {
        return policy.inOrder(told(outlook, Outlook.class), attack, opponents);
    }

    @Override
    public double worthOf(Outlook outlook, SelfSpell spell) {
        return policy.worthOf(told(outlook, Outlook.class), spell);
    }

    /** The same view of the fight, but for the answer to how likely a save is failed. */
    private static <T extends Outlook> T told(T real, Class<T> view) {
        return view.cast(Proxy.newProxyInstance(view.getClassLoader(), new Class<?>[] {view}, (proxy, method, arguments) -> {
            if ("chanceToFail".equals(method.getName())) {
                Combatant victim = (Combatant) arguments[0];
                return ((SavingThrow) arguments[1]).magical() && victim.isProofAgainstMagic() ? 0.0 : HALF;
            }
            try {
                return method.invoke(real, arguments);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        }));
    }
}
