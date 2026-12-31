package org.omnomnom.dnd.sim.application.encounter;

import java.util.List;
import org.omnomnom.dnd.sim.domain.scenario.Shape;

/**
 * What was made of a challenge.
 *
 * @param budget the XP of the challenge before {@code percent}
 * @param xp the XP the monsters have together
 * @param shape the shape played
 * @param reachedPercent how far {@code xp} is from {@code budget}, in percent of it
 * @param sameAsUnchanged whether {@code percent} changed no monster
 * @param enemies the monsters; sent again as {@code enemies} they give the same fight
 */
public record ChallengeView(int budget, int xp, Shape shape, int percent, int reachedPercent, boolean sameAsUnchanged, List<Enemy> enemies) {

    public ChallengeView {
        enemies = List.copyOf(enemies);
    }

    /** One group of equal monsters. */
    public record Enemy(String monsterSlug, String name, double cr, int count) {}
}
