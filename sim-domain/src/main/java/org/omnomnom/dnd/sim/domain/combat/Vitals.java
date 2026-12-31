package org.omnomnom.dnd.sim.domain.combat;

/**
 * Hit Points, temporary HP, exhaustion and the 0-HP / death-save pipeline of one combatant. Purely internal:
 * condition flags and Wild Shape side effects stay with {@link Combatant}.
 *
 * <p>A hero at 0 Hit Points lies dying and makes death saves; a monster is dead there. Not in the seed; the 2024 rules as
 * remembered: "Monster Death. A monster dies the instant it drops to 0 Hit Points, although a Dungeon Master can ignore this
 * rule for an individual monster and treat it like a character." This simulator makes no exception.
 */
final class Vitals {

    /** What a death saving throw has to come to. */
    private static final int DEATH_SAVE_DC = 10;

    /** So many successes make a creature stable, and so many failures kill it. */
    private static final int DEATH_SAVES_THAT_DECIDE = 3;

    private final int maxHp;
    private final boolean diesAtZero;
    private int hp;
    private int tempHp;
    private int exhaustionLevel;
    private int deathSuccesses;
    private int deathFailures;
    private boolean stable;
    private boolean dead;

    /** @param diesAtZero the creature is dead at 0 Hit Points and never dying */
    Vitals(int maxHp, boolean diesAtZero) {
        this.maxHp = maxHp;
        this.diesAtZero = diesAtZero;
        this.hp = maxHp;
    }

    int hp() {
        return hp;
    }

    int tempHp() {
        return tempHp;
    }

    boolean dead() {
        return dead;
    }

    boolean stable() {
        return stable;
    }

    int deathSuccesses() {
        return deathSuccesses;
    }

    int deathFailures() {
        return deathFailures;
    }

    int exhaustionLevel() {
        return exhaustionLevel;
    }

    /** Alive and above 0 HP (not unconscious). */
    boolean isConscious() {
        return !dead && hp > 0;
    }

    /** Not dead (may be unconscious at 0 HP). */
    boolean isAlive() {
        return !dead;
    }

    /** At 0 HP, not dead: unconscious and dying (or stable). */
    boolean isDying() {
        return !dead && hp == 0;
    }

    // Package-private mutators for the engine and tests.
    void setHp(int v) {
        this.hp = v;
        this.dead |= v == 0 && diesAtZero;
    }

    void setDead(boolean v) {
        this.dead = v;
    }

    void setDeathFailures(int v) {
        this.deathFailures = v;
    }

    /** Grant temporary HP. Temp HP does not stack; the larger pool wins. */
    void grantTempHp(int amount) {
        if (amount > tempHp) {
            tempHp = amount;
        }
    }

    /**
     * Apply {@code amount} damage (already mitigated for type). {@code critical} matters only when the creature is
     * at 0 HP, where a crit inflicts two death-save failures.
     */
    DamageOutcome takeDamage(int amount, boolean critical) {
        if (dead || amount <= 0) {
            return DamageOutcome.NONE;
        }

        // Damage taken while already at 0 HP causes death-save failures, not HP loss.
        if (hp == 0) {
            int fails = critical ? 2 : 1;
            stable = false;
            if (amount >= maxHp) {
                dead = true;
                return new DamageOutcome(0, 0, false, true, fails);
            }
            deathFailures += fails;
            boolean died = deathFailures >= DEATH_SAVES_THAT_DECIDE;
            if (died) {
                dead = true;
            }
            return new DamageOutcome(0, 0, false, died, fails);
        }

        int absorbedByTemp = Math.min(tempHp, amount);
        tempHp -= absorbedByTemp;
        int toHp = amount - absorbedByTemp;
        int newHp = hp - toHp;

        if (newHp > 0) {
            hp = newHp;
            return new DamageOutcome(toHp, absorbedByTemp, false, false, 0);
        }

        // Reduced to 0: it loses the Hit Points it had, whatever the damage was. Massive damage: if the overflow equals or
        // exceeds max HP, die.
        int hpLost = hp;
        int overflow = -newHp;
        hp = 0;
        if (overflow >= maxHp) {
            dead = true;
            return new DamageOutcome(hpLost, absorbedByTemp, true, true, 0);
        }
        return dropped(hpLost, absorbedByTemp);
    }

    /** It has just come to 0 Hit Points: dead, or unconscious with its death saves still to make. */
    private DamageOutcome dropped(int hpLost, int absorbedByTemp) {
        dead = diesAtZero;
        deathSuccesses = 0;
        deathFailures = 0;
        stable = false;
        return new DamageOutcome(hpLost, absorbedByTemp, true, dead, 0);
    }

    /**
     * Lose {@code amount} Hit Points, or all that are left, without taking damage: Temporary Hit Points do not go first, no
     * excess kills, and a creature at 0 Hit Points has none to lose.
     */
    DamageOutcome lose(int amount) {
        if (!isConscious() || amount <= 0) {
            return DamageOutcome.NONE;
        }
        int lost = Math.min(hp, amount);
        hp -= lost;
        return hp > 0 ? new DamageOutcome(lost, 0, false, false, 0) : dropped(lost, 0);
    }

    /** It dies outright, of no damage: there is nothing that Temporary Hit Points or a death save could stand before. */
    DamageOutcome kill() {
        if (dead) {
            return DamageOutcome.NONE;
        }
        int lost = hp;
        hp = 0;
        dead = true;
        return new DamageOutcome(lost, 0, lost > 0, true, 0);
    }

    /** Restore HP. Healing from 0 revives: clears dying/stable and resets death saves. Returns HP restored. */
    int heal(int amount) {
        if (dead || amount <= 0) {
            return 0;
        }
        int before = hp;
        hp = Math.min(maxHp, hp + amount);
        int healed = hp - before;
        if (before == 0 && hp > 0) {
            deathSuccesses = 0;
            deathFailures = 0;
            stable = false;
        }
        return healed;
    }

    /** Stabilize a dying creature (for example a successful Medicine check). */
    void stabilize() {
        if (isDying()) {
            stable = true;
        }
    }

    /** Whether a dying creature that rolls this on its death save dies of it. See {@link #deathSave}. */
    boolean diesOf(int d20, int bonus) {
        return isDying() && !stable && deathFailures + failuresOf(d20, bonus) >= DEATH_SAVES_THAT_DECIDE;
    }

    /** How many failures a death save is that comes up so: a natural 1 is two, whatever is added to it. */
    static int failuresOf(int d20, int bonus) {
        if (d20 == 1) {
            return 2;
        }
        return d20 + bonus >= DEATH_SAVE_DC ? 0 : 1;
    }

    /**
     * What a death saving throw comes to (made at the start of a turn spent at 0 HP). 10+ succeeds; a natural 20 revives at
     * 1 HP; a natural 1 is two failures; three successes stabilize; three failures kill.
     *
     * @param d20 the roll
     * @param bonus what is added to it
     * @param canRegain the creature can regain Hit Points; when it cannot, a natural 20 is a success like another
     */
    DeathSaveOutcome deathSave(int d20, int bonus, boolean canRegain) {
        if (!isDying() || stable) {
            return new DeathSaveOutcome(0, 0, false, stable, dead, false);
        }
        if (d20 == 20 && canRegain) {
            heal(1);
            return new DeathSaveOutcome(d20, bonus, true, false, false, true);
        }
        int failures = failuresOf(d20, bonus);
        boolean success = failures == 0;
        deathFailures += failures;
        deathSuccesses += success ? 1 : 0;
        if (deathFailures >= DEATH_SAVES_THAT_DECIDE) {
            dead = true;
            return new DeathSaveOutcome(d20, bonus, false, false, true, false);
        }
        if (deathSuccesses >= DEATH_SAVES_THAT_DECIDE) {
            stable = true;
            return new DeathSaveOutcome(d20, bonus, success, true, false, false);
        }
        return new DeathSaveOutcome(d20, bonus, success, false, false, false);
    }

    /** Raise exhaustion by {@code n} levels (0-6); at level 6 the creature dies. */
    void gainExhaustion(int n) {
        exhaustionLevel = Math.clamp((long) exhaustionLevel + n, 0, 6);
        if (exhaustionLevel >= 6) {
            dead = true;
        }
    }
}
