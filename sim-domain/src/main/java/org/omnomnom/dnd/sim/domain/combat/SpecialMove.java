package org.omnomnom.dnd.sim.domain.combat;

/**
 * A way to move, or to move and attack, that a stat block gives a creature beside its walk: a charge, a rampage, a teleport.
 * It is made through the {@link TurnApi}, costs what its row costs and may be limited like a {@link SaveAction}. The name is
 * the one in the stat block; no other special move and no save action of the creature has it.
 */
public sealed interface SpecialMove extends Limited {

    /**
     * "The troll moves up to half its Speed straight toward an enemy it can see." A Bonus Action that adds that many feet to
     * the movement of the turn.
     *
     * @param halfSpeed half the creature's Speed, rounded down; else all of it
     */
    record Charge(String name, boolean halfSpeed) implements SpecialMove {

        /** How many feet it adds to the movement of a creature with this Speed. */
        public int feet(int speedFt) {
            return halfSpeed ? speedFt / 2 : speedFt;
        }

        @Override
        public SaveAction.Usage usage() {
            return new SaveAction.Usage.AtWill();
        }
    }

    /**
     * "Immediately after dealing damage to a creature that is already Bloodied, the gnoll moves up to half its Speed, and it
     * makes one Rend attack." A Bonus Action for the rest of a turn on which it has dealt such damage with an attack.
     *
     * @param attack the attack it makes, a melee one
     */
    record Rampage(String name, AttackProfile attack, SaveAction.Usage usage) implements SpecialMove {

        public Rampage {
            if (attack.kind() != AttackKind.MELEE) {
                throw new IllegalArgumentException("a rampage ends in a melee attack: " + attack.name());
            }
        }
    }

    /**
     * "The dog teleports up to 40 feet to an unoccupied space it can see."
     *
     * @param cost an action or a Bonus Action
     * @param spellLevel the level of the spell that it is (Misty Step), which is then logged as a cast and is barred as a spell
     *     is; 0 for a move that is no spell
     * @param walksOn whether its user also jumps to a cell from which it still has to walk to get at somebody
     */
    record Teleport(String name, SaveAction.Cost cost, int rangeFt, SaveAction.Usage usage, int spellLevel, boolean walksOn)
            implements SpecialMove {

        public Teleport {
            if (cost != SaveAction.Cost.ACTION && cost != SaveAction.Cost.BONUS_ACTION) {
                throw new IllegalArgumentException("a teleport of a creature's turn costs an action or a Bonus Action: " + cost);
            }
            if (rangeFt <= 0) {
                throw new IllegalArgumentException("a teleport goes some way: " + rangeFt);
            }
        }

        /** A teleport that is no spell, made only to a cell from which its user attacks. */
        public Teleport(String name, SaveAction.Cost cost, int rangeFt, SaveAction.Usage usage) {
            this(name, cost, rangeFt, usage, 0, false);
        }

        @Override
        public boolean isASpell() {
            return spellLevel > 0;
        }
    }
}
