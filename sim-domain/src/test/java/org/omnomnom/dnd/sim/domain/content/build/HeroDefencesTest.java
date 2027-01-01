package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.feature.DeflectAttacksFeature;
import org.omnomnom.dnd.sim.domain.content.feature.IndomitableFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RageFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RelentlessRageFeature;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;

/** From which level each class has the features that defend it, as the seed has them: compiled from its class tables. */
class HeroDefencesTest {

    private static final int HIGHEST = 20;
    /** From this level on a paladin's aura is wider than 10 ft by the rules, which the simulator does not play. */
    private static final int AURA_EXPANSION = 18;
    private static final Map<String, List<Combatant>> BY_LEVEL = new HashMap<>();
    /** The same of one path: "class path". */
    private static final Map<String, List<Combatant>> BY_LEVEL_AND_PATH = new HashMap<>();
    /** From this level on a druid has a Beast to become. */
    private static final int LOWEST_OF_A_CASTER = 3;
    /** The fighter of each level as the old and the new rules compile it. */
    private static final Map<HeroHabits, List<Combatant>> FIGHTERS = new HashMap<>();
    /** What the package of each caster has beside its spells, by level from the lowest. */
    private static final Map<String, List<List<Feature>>> CASTERS = new HashMap<>();

    @BeforeAll
    static void open() {
        WeaponInfo fist = WeaponInfo.melee("Fist", 1, 6, DamageType.BLUDGEONING);
        try (SqliteContentSource source = SqliteContentSource.open()) {
            for (String slug : List.of("barbarian", "fighter", "monk", "paladin", "ranger", "rogue")) {
                BY_LEVEL.put(slug, IntStream.rangeClosed(1, HIGHEST).mapToObj(level -> CharacterCompiler.compile(
                        BuildSpec.builder("T", source.classInfo(slug), level, AbilityScores.of(10, 14, 12, 10, 10, 10), fist)
                                .progression(source.progression(slug, level)).build())).toList());
            }
            for (HeroHabits habits : List.of(HeroHabits.RULES_25, HeroHabits.RULES_26)) {
                FIGHTERS.put(habits, IntStream.rangeClosed(1, HIGHEST).mapToObj(level -> CharacterCompiler.compile(
                        BuildSpec.builder("T", source.classInfo("fighter"), level, AbilityScores.of(10, 14, 12, 10, 10, 10), fist)
                                .progression(source.progression("fighter", level)).habits(habits).build())).toList());
            }
            for (String ofThePath : List.of("barbarian path-of-the-berserker", "paladin oath-of-devotion", "paladin oath-of-the-ancients",
                    "fighter champion")) {
                String slug = ofThePath.split(" ")[0];
                BY_LEVEL_AND_PATH.put(ofThePath, IntStream.rangeClosed(1, HIGHEST).mapToObj(level -> CharacterCompiler.compile(
                        BuildSpec.builder("T", source.classInfo(slug), level, AbilityScores.of(10, 14, 12, 10, 10, 10), fist)
                                .subclass(ofThePath.split(" ")[1]).progression(source.progression(slug, level)).build())).toList());
            }
            for (String slug : List.of("bard", "druid", "cleric", "sorcerer", "warlock", "wizard")) {
                CASTERS.put(slug, IntStream.rangeClosed(LOWEST_OF_A_CASTER, HIGHEST).mapToObj(level -> ClassKit.load(source, slug, level).casterPackage().features().stream()
                        .map(FeatureFactory::create).toList()).toList());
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
    @CsvSource({"rogue, uncanny-dodge, 5", "monk, deflect, 3", "barbarian, danger-sense, 2", "barbarian, relentless-rage, 11", "fighter, indomitable, 9",
            "barbarian, feral-instinct, 7",
            "fighter, studied-attacks, 13", "monk, disciplined-survivor, 14", "monk, self-restoration, 10"})
    void eachFeatureComesAtTheLevelTheSeedGivesAndToNoOtherClass(String slug, String feature, int from) {
        assertThat(levelsWith(slug, feature)).isEqualTo(IntStream.rangeClosed(from, HIGHEST).boxed().toList());
        assertThat(BY_LEVEL.keySet()).filteredOn(other -> !levelsWith(other, feature).isEmpty()).containsExactly(slug);
    }

    /** Remarkable Athlete is the Champion's, from the level it is one: no other fighter has it. */
    @Test
    void aChampionIsARemarkableAthleteFromThree() {
        assertThat(IntStream.rangeClosed(1, HIGHEST).filter(level -> BY_LEVEL_AND_PATH.get("fighter champion").get(level - 1).features().stream()
                .anyMatch(Feature::advantageOnInitiative)).boxed().toList()).isEqualTo(IntStream.rangeClosed(3, HIGHEST).boxed().toList());
        assertThat(BY_LEVEL.get("fighter")).hasSize(HIGHEST).noneMatch(fighter -> fighter.features().stream().anyMatch(Feature::advantageOnInitiative));
    }

    /** "If you're Charmed or Frightened when you enter your Rage": a Berserker's from 6, and only while it rages; no other barbarian's. */
    @Test
    void aBerserkersRageIsMindlessFromSix() {
        Set<Condition> both = Set.of(Condition.CHARMED, Condition.FRIGHTENED);
        for (int level = 1; level <= HIGHEST; level++) {
            for (Combatant barbarian : List.of(hero("barbarian", level), BY_LEVEL_AND_PATH.get("barbarian path-of-the-berserker").get(level - 1))) {
                boolean mindless = level >= 6 && barbarian != hero("barbarian", level);
                Feature rage = barbarian.features().stream().filter(RageFeature.class::isInstance).findFirst().orElseThrow();
                assertThat(rage.wards(barbarian)).as("level %d at rest", level).isEmpty();
                assertThat(rage.startAsBonusAction(barbarian)).isTrue();
                assertThat(rage.wards(barbarian)).as("level %d", level).isEqualTo(mindless ? both : Set.of());
                barbarian.longRest();
            }
        }
    }

    /** Aura of Courage from 10 for every paladin, Aura of Devotion from 7 for one of that oath, both as wide as the Aura of Protection. */
    @ParameterizedTest
    @CsvSource({"paladin oath-of-devotion, 7", "paladin oath-of-the-ancients, 21"})
    void aPaladinsAuraKeepsFearOffFromTenAndCharmByItsOath(String ofTheOath, int devoted) {
        for (int level = 1; level <= HIGHEST; level++) {
            Combatant paladin = BY_LEVEL_AND_PATH.get(ofTheOath).get(level - 1);
            Set<Condition> expected = EnumSet.noneOf(Condition.class);
            if (level >= devoted) {
                expected.add(Condition.CHARMED);
            }
            if (level >= 10) {
                expected.add(Condition.FRIGHTENED);
            }
            Set<Condition> near = EnumSet.noneOf(Condition.class);
            Set<Condition> far = EnumSet.noneOf(Condition.class);
            for (Feature feature : paladin.features()) {
                if (feature instanceof Feature.WardsAllies aura) {
                    near.addAll(aura.wardsAllies(paladin, 10));
                    far.addAll(aura.wardsAllies(paladin, 15));
                }
            }
            assertThat(near).as("level %d", level).isEqualTo(expected);
            if (level < AURA_EXPANSION) {
                assertThat(far).as("level %d", level).isEmpty();
            }
        }
    }

    /** Countercharm for a bard of 7, and Nature's Ward for a druid of the land of 10: no poison comes upon it. */
    @ParameterizedTest
    @CsvSource({"bard, countercharm, 7", "druid, natures-ward, 10"})
    void eachCasterHasItsOwnFromTheLevelTheSeedGives(String slug, String feature, int from) {
        CASTERS.forEach((caster, byLevel) -> assertThat(IntStream.rangeClosed(LOWEST_OF_A_CASTER, HIGHEST)
                .filter(level -> byLevel.get(level - LOWEST_OF_A_CASTER).stream().map(Feature::id).anyMatch(feature::equals)).boxed().toList())
                .as(caster).isEqualTo(caster.equals(slug) ? IntStream.rangeClosed(from, HIGHEST).boxed().toList() : List.of()));
    }

    @Test
    void roguesAndMonksEvadeFromSevenAndNobodyElse() {
        List<Integer> fromSeven = IntStream.rangeClosed(7, HIGHEST).boxed().toList();
        assertThat(levelsWith("rogue", "evasion")).isEqualTo(fromSeven);
        assertThat(levelsWith("monk", "evasion")).isEqualTo(fromSeven);
        assertThat(BY_LEVEL.keySet()).filteredOn(slug -> !levelsWith(slug, "evasion").isEmpty()).containsExactlyInAnyOrder("rogue", "monk");
    }

    /** "twice before a Long Rest starting at level 13 and three times before a Long Rest starting at level 17", with its level as the bonus. */
    @ParameterizedTest
    @CsvSource({"9, 1", "12, 1", "13, 2", "16, 2", "17, 3", "20, 3"})
    void aFightersIndomitableUses(int level, int uses) {
        Combatant fighter = FIGHTERS.get(HeroHabits.RULES_25).get(level - 1);
        assertThat(fighter.resourceCount("indomitable")).isEqualTo(uses);
        assertThat(fighter.features()).contains(new IndomitableFeature(level));
        assertThat(fighter.spec().resources()).containsExactly(ResourceSpec.longRest("indomitable", uses));
        // The new rules give it other pools beside this one.
        assertThat(FIGHTERS.get(HeroHabits.RULES_26).get(level - 1).spec().resources())
                .contains(ResourceSpec.longRest("indomitable", uses));
    }

    /** "When you finish a Short or Long Rest, the DC resets to 10." */
    @Test
    void aBarbariansUsesOfRelentlessRageAreForgottenAtEitherRest() {
        Combatant barbarian = new Combatant(hero("barbarian", 11).spec());
        assertThat(barbarian.features()).contains(new RelentlessRageFeature(11));
        for (Consumer<Combatant> rest : List.<Consumer<Combatant>>of(Combatant::shortRest, Combatant::longRest)) {
            assertThat(barbarian.spendResource(ResourceIds.RELENTLESS_RAGE, 2)).isTrue();
            assertThat(barbarian.resourceSpent(ResourceIds.RELENTLESS_RAGE)).isEqualTo(2);
            rest.accept(barbarian);
            assertThat(barbarian.resourceSpent(ResourceIds.RELENTLESS_RAGE)).isZero();
        }
    }

    @Test
    void aRogueOfFifteenAndAMonkOfFourteenAreProficientInMoreSaves() {
        Set<Ability> two = Set.of(Ability.DEX, Ability.INT);
        Set<Ability> four = Set.of(Ability.DEX, Ability.INT, Ability.WIS, Ability.CHA);
        assertThat(hero("rogue", 14).spec().saveProficiencies()).isEqualTo(two);
        assertThat(hero("rogue", 15).spec().saveProficiencies()).isEqualTo(four);
        assertThat(hero("monk", 13).spec().saveProficiencies()).isEqualTo(Set.of(Ability.STR, Ability.DEX));
        assertThat(hero("monk", 14).spec().saveProficiencies()).isEqualTo(Set.of(Ability.values()));
        // Wisdom 10 (+0): the proficiency bonus of its level is all the save has.
        assertThat(hero("monk", 13).saveBonus(Ability.WIS)).isZero();
        assertThat(hero("monk", 14).saveBonus(Ability.WIS)).isEqualTo(5);
        assertThat(hero("rogue", 15).saveBonus(Ability.CHA)).isEqualTo(5);
    }

    @Test
    void aMonkDeflectsWithItsOwnLevelAndAnyDamageFromThirteen() {
        assertThat(hero("monk", 3).features()).contains(new DeflectAttacksFeature(3, false));
        assertThat(hero("monk", 12).features()).contains(new DeflectAttacksFeature(12, false));
        assertThat(hero("monk", 13).features()).contains(new DeflectAttacksFeature(13, true));
    }
}
