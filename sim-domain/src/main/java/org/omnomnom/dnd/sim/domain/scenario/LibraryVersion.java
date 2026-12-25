package org.omnomnom.dnd.sim.domain.scenario;

/**
 * The version of the scenario libraries a result was made with. Two results that played library scenarios under
 * different library versions faced different encounters and are not comparable.
 *
 * <p>Raise {@link #CURRENT} when any scenario of any library changes for some level or party size: an id, a monster, a
 * count, a budget, the day's list, or a map, whether a scenario moves to another or one is laid out otherwise. A change
 * to the rules that leaves every scenario as it is does not raise it, also when the engine plays a monster of the roster
 * more completely by it. The recorder of the golden files refuses to record changed libraries under an unchanged library
 * version.
 */
public final class LibraryVersion {

    /** The libraries this service plays. */
    public static final int CURRENT = 2;

    private LibraryVersion() {}
}
