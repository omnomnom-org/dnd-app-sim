package org.omnomnom.dnd.sim.application.encounter;

/**
 * One fight that a request wants told round by round: run {@code run} of the request as it would be with the seed
 * {@code seed}.
 */
public record FightPick(long seed, int run) {}
