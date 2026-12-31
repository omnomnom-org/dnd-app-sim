package org.omnomnom.dnd.sim.application.encounter;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import org.omnomnom.dnd.sim.application.content.ContentCatalogs;
import org.omnomnom.dnd.sim.application.error.BadRequestException;
import org.omnomnom.dnd.sim.application.error.UnprocessableException;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.scenario.ChallengeRule;
import org.omnomnom.dnd.sim.domain.scenario.Difficulty;
import org.omnomnom.dnd.sim.domain.scenario.EncounterDifficulty;
import org.omnomnom.dnd.sim.domain.scenario.EncounterRule;
import org.omnomnom.dnd.sim.domain.scenario.MonsterRoster;
import org.omnomnom.dnd.sim.domain.scenario.Shape;

/** Turns a request that names a challenge into one that names its enemies. */
final class ChallengePicker {

    private static final double LARGEST_WRITTEN = 1_000;

    private ChallengePicker() {}

    /**
     * @param command the request to play
     * @param view what the answer says of the challenge; null for a request without one
     */
    record Picked(EncounterCommand command, ChallengeView view) {}

    /** @param levels the level of each character of the party */
    static Picked pick(EncounterCommand cmd, List<Integer> levels, ContentCatalogs catalogs) {
        ChallengeSpec spec = cmd.challenge();
        if (spec == null) {
            return new Picked(cmd, null);
        }
        if (cmd.scenarioId() != null || (cmd.enemies() != null && !cmd.enemies().isEmpty())) {
            throw new UnprocessableException("invalid-enemy-spec", "give exactly one of enemies, scenarioId or challenge", "enemies");
        }
        MonsterRoster roster = catalogs.challengeRoster();
        long plain = plainBudget(spec, levels, roster);
        List<Shape> shapes = shapes(spec);
        int asked = ChallengeRule.budgetAt(plain, spec.percent());
        ChallengeRule.Fight fight = ChallengeRule.pick(roster, shapes, asked, levels.size(), spec.variant())
                .orElseThrow(() -> nothingFits(spec.shape(), asked));
        boolean unchanged = ChallengeRule.pick(roster, shapes, ChallengeRule.budgetAt(plain, 0), levels.size(), spec.variant())
                .equals(Optional.of(fight));
        return new Picked(cmd.withEnemies(enemiesOf(fight)), view(spec, fight, (int) plain, unchanged, catalogs.xpByChallengeRating()));
    }

    private static List<Shape> shapes(ChallengeSpec spec) {
        if (spec.shape() != null) {
            return List.of(spec.shape());
        }
        return spec.cr() != null ? List.of(Shape.SINGLE) : ChallengeRule.SHAPES_TRIED;
    }

    private static long plainBudget(ChallengeSpec spec, List<Integer> levels, MonsterRoster roster) {
        if (spec.cr() != null) {
            return xpOfRating(spec.cr(), roster);
        }
        if (spec.xp() != null) {
            return spec.xp();
        }
        Difficulty difficulty = Objects.requireNonNullElse(spec.difficulty(), Difficulty.MODERATE);
        return EncounterDifficulty.Budget.of(levels).at(difficulty);
    }

    private static int xpOfRating(double cr, MonsterRoster roster) {
        return roster.entries().stream()
                .filter(entry -> entry.monster().cr() == cr)
                .mapToInt(MonsterRoster.Entry::xp)
                .findFirst()
                .orElseThrow(() -> new BadRequestException("unknown-challenge-rating", "no monster to pick has " + named(cr)
                        + "; there are monsters of Challenge Rating " + ratings(roster), "challenge.cr"));
    }

    private static String ratings(MonsterRoster roster) {
        return roster.entries().stream()
                .map(entry -> entry.monster().cr())
                .distinct()
                .map(ChallengePicker::written)
                .collect(Collectors.joining(", "));
    }

    /** A number far from every rating is not written back: a whole one past the longs would read as another number. */
    private static String named(double cr) {
        return Math.abs(cr) < LARGEST_WRITTEN ? "Challenge Rating " + written(cr) : "that Challenge Rating";
    }

    /** A Challenge Rating as the books write it: 1/8, 1/4, 1/2 and whole numbers. */
    private static String written(double cr) {
        if (cr == 0.125) {
            return "1/8";
        }
        if (cr == 0.25) {
            return "1/4";
        }
        if (cr == 0.5) {
            return "1/2";
        }
        return cr == Math.rint(cr) ? String.valueOf((long) cr) : String.valueOf(cr);
    }

    private static UnprocessableException nothingFits(Shape named, int budget) {
        String wanted = named == null ? "No monsters fit" : "No " + called(named) + " fits";
        return new UnprocessableException("no-fitting-monsters",
                wanted + " a budget of " + budget + " XP for this party. Ask for a bigger fight"
                        + (named == null ? "." : " or another kind of group."),
                named == null ? "challenge" : "challenge.shape");
    }

    private static String called(Shape shape) {
        return switch (shape) {
            case SINGLE -> "single monster";
            case PACK -> "pack";
            case SWARM -> "swarm";
            case MIXED -> "mixed group";
        };
    }

    private static List<EncounterCommand.EnemyGroup> enemiesOf(ChallengeRule.Fight fight) {
        return fight.groups().stream().map(g -> new EncounterCommand.EnemyGroup(g.monster().slug(), g.count())).toList();
    }

    private static ChallengeView view(
            ChallengeSpec spec, ChallengeRule.Fight fight, int plain, boolean unchanged, Map<Double, Integer> xpByCr) {
        List<MonsterTemplate> monsters = fight.groups().stream()
                .flatMap((EncounterRule.Group g) -> Collections.nCopies(g.count(), g.monster()).stream())
                .toList();
        int xp = EncounterDifficulty.xpOf(monsters, xpByCr);
        List<ChallengeView.Enemy> enemies = fight.groups().stream()
                .map(g -> new ChallengeView.Enemy(g.monster().slug(), g.monster().name(), g.monster().cr(), g.count()))
                .toList();
        return new ChallengeView(plain, xp, fight.shape(), spec.percent(), ChallengeRule.reachedPercent(xp, plain), unchanged, enemies);
    }
}
