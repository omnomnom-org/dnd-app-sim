package org.omnomnom.dnd.sim.testsupport;

import java.util.HashMap;
import java.util.Map;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantTestAccess;
import org.omnomnom.dnd.sim.domain.content.ContentSource;
import org.omnomnom.dnd.sim.domain.content.build.Fillers;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCompiler;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;
import tools.jackson.databind.JsonNode;

/**
 * Builds combatants from the build-sweep "recipes" through the real content layer (the seed data, the compilers, the
 * fillers and the class features). {@code GoldenInputs} writes the recipes.
 *
 * <p>A hero is a genome and a level, built by {@link Genomes#build} as the optimizer and the service build one, so
 * every hero of the sweep is a legal character. The other recipes are a filler of the reference party and a monster
 * of the seed.
 */
public final class RecipeFactory {

    /** The recipe of a hero: its level and its genome. */
    public static final String HERO = "hero";

    private static final String LEVEL = "level";
    private static final String GENOME = "genome";
    private static final String FILLER = "filler";
    private static final String MONSTER = "monster";

    private final ContentSource source;
    private final MonsterCatalog monsters;
    private final Map<Integer, MartialCatalog> catalogsByLevel = new HashMap<>();
    private final Map<Integer, Map<Role, Fillers.Filler>> fillersByLevel = new HashMap<>();

    public RecipeFactory(ContentSource source) {
        this.source = source;
        this.monsters = MonsterCatalog.load(source);
    }

    public static boolean isRecipe(JsonNode c) {
        return c.has(HERO) || c.has(FILLER) || c.has(MONSTER);
    }

    /** The genome of a hero recipe, as it is written. */
    public static Genome genome(JsonNode combatant) {
        return GenomeJson.read(combatant.get(HERO).get(GENOME));
    }

    /** The catalog heroes of a level are built from. */
    public MartialCatalog catalog(int level) {
        return catalogsByLevel.computeIfAbsent(level, l -> MartialCatalog.load(source, monsters, l));
    }

    private static Side side(JsonNode c) {
        return c.get("side").asString().equals("party") ? Side.PARTY : Side.ENEMY;
    }

    private static Cell position(JsonNode c) {
        return new Cell(c.get("position").get(0).asInt(), c.get("position").get(1).asInt());
    }

    private Combatant hero(JsonNode c) {
        if (side(c) != Side.PARTY) {
            throw new IllegalArgumentException("a hero fights for the party: " + c.get("id"));
        }
        Combatant hero = Genomes.build(genome(c), catalog(c.get(HERO).get(LEVEL).asInt()), c.get("id").asString());
        hero.setPosition(position(c));
        return hero;
    }

    public Combatant make(JsonNode c) {
        Combatant combatant;
        if (c.has(HERO)) {
            combatant = hero(c);
        } else if (c.has(FILLER)) {
            Map<Role, Fillers.Filler> fillers = fillersByLevel.computeIfAbsent(c.get(LEVEL).asInt(), l -> Fillers.load(source, l));
            combatant = fillers.get(Role.fromCode(c.get(FILLER).asString())).make(c.get("id").asString(), side(c), position(c));
        } else {
            combatant = MonsterCompiler.spawn(monsters.require(c.get(MONSTER).asString()),
                    new MonsterCompiler.Placement(c.get("id").asString(), side(c), position(c)));
        }
        if (c.has("startHp")) {
            CombatantTestAccess.setHp(combatant, c.get("startHp").asInt());
        }
        c.path("conditions").forEach(cond -> combatant.addCondition(Condition.fromCode(cond.asString())));
        return combatant;
    }
}
