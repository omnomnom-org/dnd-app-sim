package org.omnomnom.dnd.sim.domain.scenario;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterFidelity;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.grid.Area;

/**
 * The monsters the scenario libraries are made of, in a fixed order. The roster says which monsters the benchmark's
 * world holds; it carries no counts and no difficulty: {@link EncounterRule} works those out from a budget.
 *
 * <p>The order is part of the rule, because it breaks ties: by challenge rating, and within one as listed. The
 * monsters of the libraries that came before the rule stand first in their rating. <b>The roster is never edited to
 * move a win rate.</b> It changes when a monster's fidelity changes: one that becomes {@code minimal} has to leave,
 * one that becomes playable may be appended at the end of its rating. Any such change changes scenarios and so raises
 * {@link LibraryVersion}.
 *
 * <p>A monster is eligible when the engine plays every action it has ({@code full} or {@code partial} fidelity), it
 * has an attack, it walks at least {@value #MIN_SPEED_FT} ft a turn (the engine reads the walking speed only, so a
 * creature that flies or swims is understated) and its challenge rating has an XP value in the seed. An ineligible
 * monster in the list stops the libraries from being built.
 */
public final class MonsterRoster {

    /** How every message about a monster that cannot be in the roster begins. */
    private static final String ROSTER = "roster: ";

    /** The walking speed below which a monster is not eligible. */
    public static final int MIN_SPEED_FT = 30;

    /** The roster, in order. */
    public static final List<String> SLUGS = List.of(
            // challenge rating 1/8
            "goblin-minion", "bandit", "guard",
            // 1/4
            "goblin-warrior", "skeleton", "wolf", "grimlock",
            // 1/2
            "hobgoblin-warrior", "gnoll-warrior", "black-bear", "scout", "worg",
            // 1
            "bugbear-warrior", "dire-wolf", "brown-bear", "tiger",
            // 2
            "ogre", "berserker", "bandit-captain", "polar-bear", "black-dragon-wyrmling",
            // 3
            "owlbear", "winter-wolf", "knight", "manticore", "hell-hound",
            // 4
            "ettin", "guard-captain", "red-dragon-wyrmling", "wereboar-human",
            // 5
            "troll", "hill-giant", "werebear-human", "earth-elemental", "triceratops",
            // 6
            "wyvern", "young-white-dragon", "mammoth", "medusa",
            // 7
            "stone-giant", "young-black-dragon", "shield-guardian", "giant-ape",
            // 8
            "hezrou", "tyrannosaurus-rex", "frost-giant", "young-green-dragon", "hydra",
            // 9
            "fire-giant", "young-blue-dragon", "bone-devil",
            // 10
            "young-red-dragon", "stone-golem",
            // 11, 13, 15, 16, 19, 20
            "remorhaz", "adult-white-dragon", "purple-worm", "iron-golem", "balor", "ancient-white-dragon");

    /** What a monster brings to an encounter, read from its template. */
    public enum Kind {
        /** It has no ranged attack and no action that makes it an {@link #AREA} monster. */
        MELEE,
        /** One of its attacks has a range. */
        RANGED,
        /** It has an action that forces a saving throw for damage on more than one creature at once (a breath weapon, a burst). */
        AREA
    }

    /**
     * A monster of the roster.
     *
     * @param xp the XP of its challenge rating, from the seed
     * @param legendary whether it has legendary actions the engine plays; such a monster leads an encounter or stands
     *     alone, and never fills a pack
     */
    public record Entry(MonsterTemplate monster, int xp, Kind kind, boolean legendary) {}

    private final List<Entry> entries;

    private MonsterRoster(List<Entry> entries) {
        this.entries = List.copyOf(entries);
    }

    /** The roster of {@link #SLUGS}; throws if one of them is unknown or not eligible. */
    public static MonsterRoster load(MonsterCatalog monsters, Map<Double, Integer> xpByCr) {
        List<MonsterTemplate> templates = new ArrayList<>();
        for (String slug : SLUGS) {
            MonsterTemplate template = monsters.find(slug);
            if (template == null) {
                throw new IllegalArgumentException(ROSTER + "monster not found: " + slug);
            }
            templates.add(template);
        }
        return of(templates, xpByCr);
    }

    /** A roster of these monsters in this order; throws if one is not eligible, is listed twice or is out of order. */
    public static MonsterRoster of(List<MonsterTemplate> monsters, Map<Double, Integer> xpByCr) {
        List<Entry> entries = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        double rating = 0;
        for (MonsterTemplate monster : monsters) {
            Optional<String> reason = ineligible(monster, xpByCr);
            if (reason.isPresent()) {
                throw new IllegalArgumentException(ROSTER + monster.slug() + " is not eligible: " + reason.get());
            }
            if (!seen.add(monster.slug())) {
                throw new IllegalArgumentException(ROSTER + monster.slug() + " is listed twice");
            }
            if (monster.cr() < rating) {
                throw new IllegalArgumentException(ROSTER + monster.slug() + " is out of order: the roster ascends by challenge rating");
            }
            rating = monster.cr();
            entries.add(new Entry(monster, xpByCr.get(monster.cr()), kindOf(monster), monster.legendaryActions() > 0));
        }
        return new MonsterRoster(entries);
    }

    /** Why a monster cannot be in the roster, or empty if it can. */
    public static Optional<String> ineligible(MonsterTemplate monster, Map<Double, Integer> xpByCr) {
        if (monster.fidelity().tier() == MonsterFidelity.Tier.MINIMAL) {
            return Optional.of("the engine does not play all of its actions (minimal fidelity)");
        }
        if (monster.attacks().isEmpty()) {
            return Optional.of("it has no attack");
        }
        if (monster.speedFt() < MIN_SPEED_FT) {
            return Optional.of("it walks " + monster.speedFt() + " ft a turn, less than " + MIN_SPEED_FT);
        }
        if (!xpByCr.containsKey(monster.cr())) {
            return Optional.of("its challenge rating " + monster.cr() + " has no XP in the seed");
        }
        return Optional.empty();
    }

    /**
     * A monster's kind: area if it has a save action for damage that can catch more than one creature (one that names "one
     * creature", as a Trample does, is as good as an attack), else ranged if one of its attacks has a range, else melee.
     */
    public static Kind kindOf(MonsterTemplate monster) {
        if (monster.saveActions().stream().anyMatch(action -> action.dealsDamage() && !(action.area() instanceof Area.Single))) {
            return Kind.AREA;
        }
        return monster.attacks().stream().anyMatch(a -> a.rangeFt() != null) ? Kind.RANGED : Kind.MELEE;
    }

    /** The monsters, in roster order. */
    public List<Entry> entries() {
        return entries;
    }
}
