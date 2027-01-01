package org.omnomnom.dnd.sim.application.content;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.omnomnom.dnd.sim.application.error.UnprocessableException;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.content.ContentSource;
import org.omnomnom.dnd.sim.domain.content.build.Fillers;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.opt.evaluation.PartyEvaluator;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;
import org.omnomnom.dnd.sim.domain.scenario.ChallengeRule;
import org.omnomnom.dnd.sim.domain.scenario.MonsterRoster;

/**
 * Every immutable catalog the service reads, built once at startup from the content source: the compiled monsters; for
 * each level from 1 to 20 the genome catalog and the reference-party fillers; and for the four checkpoint levels the
 * party harness. Simulations never touch the data source after this; the object is safe to share across threads.
 */
public final class ContentCatalogs {

    /** The checkpoint levels content is authored for. */
    public static final List<Integer> CHECKPOINT_LEVELS = List.of(3, 5, 11, 17);

    /** The lowest and the highest level a hero can be. */
    public static final int LOWEST_LEVEL = 1;

    public static final int HIGHEST_LEVEL = 20;

    /** What a party member of one level is built from. */
    public record HeroContent(MartialCatalog martial, Map<Role, Fillers.Filler> fillers) {}

    /** The catalogs for one checkpoint level. */
    public record LevelContent(int level, MartialCatalog martial, Map<Role, Fillers.Filler> fillers, PartyEvaluator.Harness partyHarness) {}

    private final MonsterCatalog monsters;
    private final Map<Double, Integer> xpByChallengeRating;
    private final Map<Integer, LevelContent> levels;

    private final Map<Integer, HeroContent> heroes;
    private final MonsterRoster challengeRoster;

    private ContentCatalogs(
            MonsterCatalog monsters, Map<Double, Integer> xp, Map<Integer, LevelContent> levels, Map<Integer, HeroContent> heroes) {
        this.monsters = monsters;
        this.xpByChallengeRating = Map.copyOf(xp);
        this.levels = Map.copyOf(levels);
        this.heroes = Map.copyOf(heroes);
        this.challengeRoster = ChallengeRule.roster(monsters, xp);
    }

    public static ContentCatalogs load(ContentSource source) {
        return load(source, HeroHabits.STANDARD);
    }

    /**
     * The same with these habits instead of the standard ones: for tests and measurements, as nothing a person asks for
     * reaches it.
     */
    public static ContentCatalogs load(ContentSource source, HeroHabits habits) {
        MonsterCatalog monsters = MonsterCatalog.load(source);
        Map<Double, Integer> xp = source.xpByChallengeRating();
        Map<Integer, LevelContent> levels = new LinkedHashMap<>();
        Map<Integer, HeroContent> heroes = new LinkedHashMap<>();
        for (int level = LOWEST_LEVEL; level <= HIGHEST_LEVEL; level++) {
            HeroContent of = new HeroContent(
                    MartialCatalog.load(source, monsters, level, habits), Fillers.load(source, level, habits));
            heroes.put(level, of);
            if (CHECKPOINT_LEVELS.contains(level)) {
                levels.put(level, new LevelContent(level, of.martial(), of.fillers(),
                        PartyEvaluator.Harness.load(of.fillers(), monsters, xp, level)));
            }
        }
        return new ContentCatalogs(monsters, xp, levels, heroes);
    }

    public MonsterCatalog monsters() {
        return monsters;
    }

    public Map<Double, Integer> xpByChallengeRating() {
        return xpByChallengeRating;
    }

    /** The monsters a fight is picked from for a caller who names none. */
    public MonsterRoster challengeRoster() {
        return challengeRoster;
    }

    /** The catalogs for a level; throws {@link UnprocessableException} for an unsupported level. */
    public LevelContent level(int level) {
        LevelContent c = levels.get(level);
        if (c == null) {
            throw new UnprocessableException("unsupported-level", "level must be one of " + CHECKPOINT_LEVELS, "level");
        }
        return c;
    }

    /** What a party member of any level from 1 to 20 is built from; refuses every other level. */
    public HeroContent heroes(int level) {
        HeroContent c = heroes.get(level);
        if (c == null) {
            throw new UnprocessableException("unsupported-level",
                    "a hero's level is " + LOWEST_LEVEL + " to " + HIGHEST_LEVEL, "level");
        }
        return c;
    }
}
