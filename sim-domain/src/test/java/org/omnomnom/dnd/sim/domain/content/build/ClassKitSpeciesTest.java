package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.SpecialMove;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.content.feature.HellishRebukeFeature;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.species.Species;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesChoice;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesOption;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.HeroKits;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;

/** What a species lays over the hero that a kit builds: its numbers and features, and nothing else moved. */
class ClassKitSpeciesTest {

    private static final List<Integer> LEVELS = List.of(1, 2, 3, 5, 10, 11, 17, 20);

    private static SqliteContentSource source;
    private static MonsterCatalog monsters;

    @BeforeAll
    static void load() {
        source = SqliteContentSource.open();
        monsters = MonsterCatalog.load(source);
    }

    @AfterAll
    static void close() {
        source.close();
    }

    /** Every species with each of its options, and without one where it has none. */
    private static List<SpeciesChoice> everyChoice() {
        return Stream.of(Species.values())
                .flatMap(species -> species.options().isEmpty()
                        ? Stream.of(new SpeciesChoice(species, null))
                        : species.options().stream().map(option -> new SpeciesChoice(species, option)))
                .toList();
    }

    private static SpeciesChoice chosen(Species species) {
        return new SpeciesChoice(species, null);
    }

    private static SpeciesChoice chosen(SpeciesOption option) {
        return new SpeciesChoice(option.species(), option);
    }

    private static HeroChoices choosing(AbilityScores sheet, SpeciesChoice species) {
        return new HeroChoices(sheet, null, null, null, null, species);
    }

    private static Combatant standard(MartialCatalog catalog, BuildClass c, AbilityScores sheet, SpeciesChoice species) {
        MartialCatalog own = catalog.with(c, catalog.kitFor(c).with(choosing(sheet, species)));
        return Genomes.build(HeroKits.standard(c), own, "hero");
    }

    private static Combatant standard(String classSlug, int level, SpeciesChoice species) {
        return standard(MartialCatalog.load(source, monsters, level), BuildClass.fromCode(classSlug), null, species);
    }

    private static List<String> features(Combatant hero) {
        return hero.features().stream().map(Feature::id).toList();
    }

    @ParameterizedTest
    @CsvSource({"fighter, 1", "wizard, 5", "monk, 20"})
    void aDwarfHasAHitPointMoreForEveryLevelAndResistsPoison(String classSlug, int level) {
        Combatant plain = standard(classSlug, level, null);
        Combatant dwarf = standard(classSlug, level, chosen(Species.DWARF));

        assertThat(dwarf.maxHp()).isEqualTo(plain.maxHp() + level);
        assertThat(dwarf.hp()).isEqualTo(dwarf.maxHp());
        assertThat(dwarf.damageResponseFor(DamageType.POISON)).isEqualTo(DamageResponse.RESISTANT);
        assertThat(features(dwarf)).containsAll(features(plain)).contains("dwarven-resilience");
    }

    /** A wizard uses the ability of its spells, a fighter the best of the three that a species lets it choose. */
    @ParameterizedTest
    @CsvSource({"wizard, INT", "fighter, WIS"})
    void anInfernalTieflingSetsTheDifficultyOfItsRebukeByTheAbilityOfItsSpells(String classSlug, Ability ability) {
        AbilityScores sheet = AbilityScores.of(14, 14, 14, 16, 20, 8);
        Combatant tiefling = standard(MartialCatalog.load(source, monsters, 5), BuildClass.fromCode(classSlug), sheet,
                chosen(SpeciesOption.INFERNAL));

        assertThat(tiefling.features()).filteredOn(HellishRebukeFeature.class::isInstance)
                .containsExactly(new HellishRebukeFeature(8 + 3 + tiefling.abilityMod(ability)));
        assertThat(tiefling.abilityMod(Ability.WIS)).isGreaterThan(tiefling.abilityMod(Ability.INT));
    }

    @ParameterizedTest
    @CsvSource({"2, 0", "3, 1", "20, 1"})
    void theRebukeComesAtLevelThreeAndOnceADay(int level, int uses) {
        Combatant tiefling = standard("fighter", level, chosen(SpeciesOption.INFERNAL));

        assertThat(tiefling.resourceCount(HellishRebukeFeature.ID)).isEqualTo(uses);
        assertThat(features(tiefling).contains(HellishRebukeFeature.ID)).isEqualTo(uses == 1);
    }

    @ParameterizedTest
    @EnumSource(names = {"STONES_ENDURANCE", "STORMS_THUNDER"})
    void theGiftsOfAReactionAreBuilt(SpeciesOption gift) {
        assertThat(features(standard("fighter", 5, chosen(gift)))).contains(ResourceIds.GIANT_ANCESTRY);
    }

    /** DC 8 plus Constitution plus the Proficiency Bonus, and dice that grow at levels 5, 11 and 17. */
    @ParameterizedTest
    @CsvSource({"1, 1, 2", "4, 1, 2", "5, 2, 3", "10, 2, 4", "11, 3, 4", "17, 4, 6", "20, 4, 6"})
    void aDragonbornBreathesAConeOrALineFromItsOwnPool(int level, int dice, int proficiency) {
        AbilityScores sheet = AbilityScores.of(16, 12, 18, 10, 10, 8);
        Combatant dragonborn = standard(MartialCatalog.load(source, monsters, level), BuildClass.fromCode("fighter"), sheet,
                chosen(SpeciesOption.BLUE_DRAGON));

        assertThat(dragonborn.spec().inPlaceOfAnAttack())
                .extracting(SaveAction::name, SaveAction::area, SaveAction::save, SaveAction::dc, SaveAction::damage,
                        SaveAction::damageType, SaveAction::halfOnSuccess, SaveAction::usage)
                .containsExactly(
                        tuple("Breath Weapon, cone", new Area.Cone(15), Ability.DEX, 8 + 4 + proficiency, Dice.of(dice, 10),
                                DamageType.LIGHTNING, true, new SaveAction.Usage.Pool(ResourceIds.BREATH_WEAPON)),
                        tuple("Breath Weapon, line", new Area.Line(30, 5), Ability.DEX, 8 + 4 + proficiency, Dice.of(dice, 10),
                                DamageType.LIGHTNING, true, new SaveAction.Usage.Pool(ResourceIds.BREATH_WEAPON)));
        assertThat(dragonborn.resourceCount(ResourceIds.BREATH_WEAPON)).isEqualTo(proficiency);
        assertThat(dragonborn.spec().saveActions()).isEmpty();
    }

    @Test
    void nobodyElseHasABreath() {
        Combatant orc = standard("fighter", 5, chosen(Species.ORC));

        assertThat(orc.spec().inPlaceOfAnAttack()).isEmpty();
        assertThat(orc.resourceCount(ResourceIds.BREATH_WEAPON)).isZero();
    }

    @Test
    void theScoresOfASheetDoNotTakeTheHitPointsAway() {
        AbilityScores sheet = AbilityScores.of(16, 12, 18, 10, 10, 8);
        MartialCatalog catalog = MartialCatalog.load(source, monsters, 5);

        assertThat(standard(catalog, BuildClass.FIGHTER, sheet, chosen(Species.DWARF)).maxHp())
                .isEqualTo(standard(catalog, BuildClass.FIGHTER, sheet, null).maxHp() + 5);
    }

    @Test
    void goliathsAndWoodElvesAreFiveFeetFasterAndAMonkKeepsItsOwnGain() {
        Combatant monk = standard("monk", 6, null);

        assertThat(standard("monk", 6, chosen(SpeciesOption.FIRES_BURN)).speedFt()).isEqualTo(monk.speedFt() + 5);
        assertThat(standard("fighter", 1, chosen(SpeciesOption.WOOD_ELF)).speedFt()).isEqualTo(35);
        assertThat(standard("fighter", 1, chosen(SpeciesOption.HIGH_ELF)).speedFt()).isEqualTo(30);
        assertThat(standard("fighter", 1, chosen(Species.HALFLING)).speedFt()).isEqualTo(30);
    }

    /** Armor that a hero is too weak for takes its 10 feet from a species as from anybody. */
    @Test
    void armorTooHeavyStillSlowsAHero() {
        ClassKit kit = ClassKit.load(source, "fighter", 1);
        Loadout plate = new Loadout(MartialCatalog.load(source, monsters, 1).weaponByName("Longsword"), false,
                kit.with(choosing(null, null)).armorFor(AbilityScores.of(20, 10, 10, 10, 10, 10)), true, FightingStyle.DEFENSE);
        AbilityScores weak = AbilityScores.of(8, 10, 10, 10, 10, 10);
        Combatant plain = kit.martial("hero", "Hero", Side.PARTY, new Cell(0, 0), weak, plate);
        Combatant goliath = kit.with(choosing(null, chosen(SpeciesOption.FIRES_BURN)))
                .martial("hero", "Hero", Side.PARTY, new Cell(0, 0), weak, plate);

        assertThat(plain.speedFt()).isEqualTo(20);
        assertThat(goliath.speedFt()).isEqualTo(25);
    }

    @ParameterizedTest
    @EnumSource(SpeciesOption.class)
    void anOptionThatGivesResistanceGivesThatOneAlone(SpeciesOption option) {
        Combatant plain = standard("fighter", 5, null);
        Combatant hero = standard("fighter", 5, chosen(option));

        for (DamageType type : DamageType.values()) {
            boolean resisted = option.damage().filter(type::equals).isPresent();
            assertThat(hero.damageResponseFor(type)).as(type.code())
                    .isEqualTo(resisted ? DamageResponse.RESISTANT : plain.damageResponseFor(type));
        }
    }

    @ParameterizedTest
    @CsvSource({"1, 2", "5, 3", "9, 4", "13, 5", "17, 6"})
    void aGiftOfTheGiantsComesBackAsOftenAsTheProficiencyBonus(int level, int uses) {
        Combatant goliath = standard("barbarian", level, chosen(SpeciesOption.FIRES_BURN));

        assertThat(goliath.resourceCount(ResourceIds.GIANT_ANCESTRY)).isEqualTo(uses);
        assertThat(standard("barbarian", level, chosen(SpeciesOption.HILLS_TUMBLE)).resourceCount(ResourceIds.GIANT_ANCESTRY))
                .isEqualTo(uses);
        assertThat(standard("barbarian", level, chosen(Species.ORC)).resourceCount(ResourceIds.GIANT_ANCESTRY)).isZero();
    }

    @Test
    void aCloudGoliathAndAHighElfFromLevel5AloneHaveATeleport() {
        assertThat(standard("fighter", 1, chosen(SpeciesOption.CLOUDS_JAUNT)).spec().specialMoves())
                .extracting(SpecialMove::name, SpecialMove::isASpell)
                .containsExactly(tuple("Cloud's Jaunt", false));
        assertThat(standard("fighter", 5, chosen(SpeciesOption.HIGH_ELF)).spec().specialMoves())
                .extracting(SpecialMove::name, SpecialMove::isASpell)
                .containsExactly(tuple("Misty Step", true));
        assertThat(standard("fighter", 5, chosen(SpeciesOption.HIGH_ELF)).resourceCount(ResourceIds.MISTY_STEP)).isEqualTo(1);
        assertThat(standard("fighter", 4, chosen(SpeciesOption.HIGH_ELF)).spec().specialMoves()).isEmpty();
        assertThat(standard("fighter", 5, chosen(SpeciesOption.WOOD_ELF)).spec().specialMoves()).isEmpty();
        assertThat(standard("fighter", 5, chosen(SpeciesOption.STONES_ENDURANCE)).spec().specialMoves()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"fighter", "monk", "ranger", "cleric"})
    void nothingElseOfTheHeroMoves(String classSlug) {
        Combatant plain = standard(classSlug, 5, null);
        Combatant orc = standard(classSlug, 5, chosen(Species.ORC));

        assertThat(orc.spec()).usingRecursiveComparison().ignoringFields("features", "resources").isEqualTo(plain.spec());
        assertThat(features(orc))
                .containsExactlyElementsOf(
                        Stream.concat(features(plain).stream(), Stream.of("adrenaline-rush", "relentless-endurance")).toList());
        assertThat(orc.spec().resources()).containsAll(plain.spec().resources());
        assertThat(orc.resourceCount(ResourceIds.ADRENALINE_RUSH)).isEqualTo(3);
        assertThat(orc.spendResource(ResourceIds.ADRENALINE_RUSH, 3)).isTrue();
        orc.shortRest();
        assertThat(orc.resourceCount(ResourceIds.ADRENALINE_RUSH)).isEqualTo(3);
        assertThat(orc.resourceCount(ResourceIds.RELENTLESS_ENDURANCE)).isEqualTo(1);
    }

    /** Every trait of every species can be built into every class, whatever the level. */
    @ParameterizedTest
    @EnumSource(BuildClass.class)
    void everySpeciesBuildsIntoEveryClassAtEveryLevel(BuildClass c) {
        List<Combatant> built = new ArrayList<>();
        for (int level : LEVELS) {
            MartialCatalog catalog = MartialCatalog.load(source, monsters, level);
            everyChoice().forEach(choice -> built.add(standard(catalog, c, null, choice)));
        }

        assertThat(built).hasSize(LEVELS.size() * everyChoice().size());
    }
}
