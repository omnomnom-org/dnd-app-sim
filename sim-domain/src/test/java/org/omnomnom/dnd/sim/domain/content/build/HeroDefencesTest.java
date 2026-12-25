package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.feature.DeflectAttacksFeature;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;

/** From which level each class has the features that defend it, as the seed has them: compiled from its class tables. */
class HeroDefencesTest {

    private static final int HIGHEST = 20;
    private static final Map<String, List<Combatant>> BY_LEVEL = new HashMap<>();

    @BeforeAll
    static void open() {
        WeaponInfo fist = WeaponInfo.melee("Fist", 1, 6, DamageType.BLUDGEONING);
        try (SqliteContentSource source = SqliteContentSource.open()) {
            for (String slug : List.of("barbarian", "fighter", "monk", "paladin", "ranger", "rogue")) {
                BY_LEVEL.put(slug, IntStream.rangeClosed(1, HIGHEST).mapToObj(level -> CharacterCompiler.compile(
                        BuildSpec.builder("T", source.classInfo(slug), level, AbilityScores.of(10, 14, 12, 10, 10, 10), fist)
                                .progression(source.progression(slug, level)).build())).toList());
            }
        }
    }

    private static Combatant hero(String slug, int level) {
        return BY_LEVEL.get(slug).get(level - 1);
    }

    private static List<Integer> levelsWith(String slug, String feature) {
        return IntStream.rangeClosed(1, HIGHEST)
                .filter(level -> hero(slug, level).features().stream().map(Feature::id).anyMatch(feature::equals)).boxed().toList();
    }

    @ParameterizedTest
    @CsvSource({"rogue, uncanny-dodge, 5", "monk, deflect, 3"})
    void eachFeatureComesAtTheLevelTheSeedGivesAndToNoOtherClass(String slug, String feature, int from) {
        assertThat(levelsWith(slug, feature)).isEqualTo(IntStream.rangeClosed(from, HIGHEST).boxed().toList());
        assertThat(BY_LEVEL.keySet()).filteredOn(other -> !levelsWith(other, feature).isEmpty()).containsExactly(slug);
    }

    @Test
    void roguesAndMonksEvadeFromSevenAndNobodyElse() {
        List<Integer> fromSeven = IntStream.rangeClosed(7, HIGHEST).boxed().toList();
        assertThat(BY_LEVEL.keySet()).filteredOn(slug -> !levelsWith(slug, "evasion").isEmpty()).containsExactlyInAnyOrder("rogue", "monk")
                .allSatisfy(slug -> assertThat(levelsWith(slug, "evasion")).isEqualTo(fromSeven));
    }

    @Test
    void aMonkDeflectsWithItsOwnLevelAndAnyDamageFromThirteen() {
        assertThat(hero("monk", 3).features()).contains(new DeflectAttacksFeature(3, false));
        assertThat(hero("monk", 12).features()).contains(new DeflectAttacksFeature(12, false));
        assertThat(hero("monk", 13).features()).contains(new DeflectAttacksFeature(13, true));
    }
}
