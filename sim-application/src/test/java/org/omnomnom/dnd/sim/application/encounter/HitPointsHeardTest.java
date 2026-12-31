package org.omnomnom.dnd.sim.application.encounter;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.application.content.ContentCatalogs;
import org.omnomnom.dnd.sim.application.evaluation.GenomeInput;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.FightWatch;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCompiler;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * A {@link FightWatch} hears of every Hit Point: in fights of built heroes and SRD monsters, what each creature is short
 * of at the end is what the watch heard it lose less what it heard it regain.
 */
class HitPointsHeardTest {

    private static final int FIGHTS = 60;
    private static final int HERO_LEVEL = 5;
    /** Far enough apart that creatures four squares wide do not stand on one another. */
    private static final int SPACING = 4;

    static ContentCatalogs catalogs;

    @BeforeAll
    static void load() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            catalogs = ContentCatalogs.load(source);
        }
    }

    private record Foes(String slug, int count) {}

    /** Parties and monsters with ground that hurts, healing, temporary Hit Points, regeneration and rising again. */
    enum Matchup {
        GROUND_AND_REGENERATION(
                List.of(BuildClass.DRUID, BuildClass.RANGER, BuildClass.PALADIN, BuildClass.CLERIC),
                List.of(new Foes("zombie", 5), new Foes("troll", 1))),
        AREAS_AND_TEMPORARY_HIT_POINTS(
                List.of(BuildClass.BARBARIAN, BuildClass.BARD, BuildClass.WARLOCK, BuildClass.SORCERER),
                List.of(new Foes("young-black-dragon", 1), new Foes("ogre", 3))),
        LEGENDARY_ACTIONS(
                List.of(BuildClass.FIGHTER, BuildClass.WIZARD, BuildClass.ROGUE, BuildClass.MONK),
                List.of(new Foes("ancient-gold-dragon", 1)));

        private final List<BuildClass> heroes;
        private final List<Foes> foes;

        Matchup(List<BuildClass> heroes, List<Foes> foes) {
            this.heroes = heroes;
            this.foes = foes;
        }
    }

    /** What the watch heard of each creature's Hit Points. */
    private static final class Heard implements FightWatch {
        private final Map<String, Integer> lost = new HashMap<>();
        private final Map<String, Integer> regained = new HashMap<>();

        @Override
        public void hurt(String source, String target, int amount, boolean toZero, boolean died) {
            lost.merge(target, amount, Integer::sum);
        }

        @Override
        public void healed(String healer, String target, int amount, boolean wasDown) {
            regained.merge(target, amount, Integer::sum);
        }

        int shortOf(String id) {
            return lost.getOrDefault(id, 0) - regained.getOrDefault(id, 0);
        }
    }

    private static List<Combatant> spawn(Matchup matchup) {
        List<Combatant> all = new ArrayList<>();
        for (BuildClass build : matchup.heroes) {
            String id = "hero-" + all.size();
            var spec = new PartyMemberSpec.Hero(null, null, HERO_LEVEL, null, null, GenomeInput.of(build));
            all.add(HeroResolver.resolve(spec, id, "party", catalogs.heroes(HERO_LEVEL).martial())
                    .make().apply(new Cell(1, 1 + all.size() * SPACING)));
        }
        int n = 0;
        for (Foes group : matchup.foes) {
            for (int i = 0; i < group.count(); i++, n++) {
                Cell at = new Cell(10 + SPACING * (n / 5), 1 + SPACING * (n % 5));
                all.add(MonsterCompiler.spawn(catalogs.monsters().require(group.slug()),
                        new MonsterCompiler.Placement("enemy-" + n, Side.ENEMY, at)));
            }
        }
        return all;
    }

    @ParameterizedTest
    @EnumSource(Matchup.class)
    void whatACreatureIsShortOfIsWhatTheWatchHeard(Matchup matchup) {
        Map<String, Integer> missing = new LinkedHashMap<>();
        Map<String, Integer> heard = new LinkedHashMap<>();
        int regained = 0;
        for (int seed = 0; seed < FIGHTS; seed++) {
            List<Combatant> all = spawn(matchup);
            Heard watch = new Heard();
            Encounter.builder(Grid.open(24, 24), all, new LabeledRandom(seed))
                    .policyFor(c -> TacticalPolicy.DEFAULT)
                    .sink(watch)
                    .build()
                    .run(30);
            for (Combatant c : all) {
                missing.put(seed + " " + c.id(), c.maxHp() - c.hp());
                heard.put(seed + " " + c.id(), watch.shortOf(c.id()));
            }
            regained += watch.regained.values().stream().mapToInt(Integer::intValue).sum();
        }
        assertThat(missing.values()).isNotEmpty().anyMatch(points -> points > 0);
        assertThat(heard).isEqualTo(missing);
        assertThat(regained).isPositive();
    }
}
