package org.omnomnom.dnd.sim.domain.core;

/**
 * The version of the rules a result was made with. Two results made under different rules versions are not
 * comparable, whatever else they share.
 *
 * <p>Raise {@link #CURRENT} with any change after which the same fight, evaluation, build or compiled monster can come
 * out differently: the engine, the turn policy, a compiler, a class kit, the seed, the monster-mechanics file. Do not
 * raise it for a refactoring that leaves every golden file as it is, nor for a change to the scenario libraries or to
 * the inputs of the golden tests alone. The recorder of the golden files refuses to record a changed outcome of an
 * unchanged input under an unchanged rules version.
 */
public final class RulesVersion {

    /** The rules this engine plays. */
    public static final int CURRENT = 12;

    private RulesVersion() {}
}
