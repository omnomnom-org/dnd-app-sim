package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.content.equipment.Gear;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.HeroKits;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;

/** The kit of a class and level for a hero who names a background and feats: what it is built with. */
class ClassKitFeatsTest {

    private static final AbilityScores BASE = AbilityScores.of(12, 14, 13, 8, 10, 15);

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

    private static FeatChoice atLevel(int level, Feat feat, Ability... raise) {
        return new FeatChoice(feat, FeatChoice.Source.CLASS, level, List.of(raise), null, null);
    }

    private static FeatChoice other(Feat feat) {
        return new FeatChoice(feat, FeatChoice.Source.OTHER, null, List.of(), null, null);
    }

    private static FeatChoices named(FeatChoice... feats) {
        return new FeatChoices(null, List.of(feats));
    }

    private static FeatChoices background(Background background, FeatChoice... feats) {
        Ability first = background.abilities().get(0);
        return new FeatChoices(new BackgroundChoice(background,
                List.of(first, first, background.abilities().get(1))), List.of(feats));
    }

    private static HeroChoices choosing(FeatChoices feats) {
        return new HeroChoices(null, null, feats);
    }

    private static ClassKit kit(String classSlug, int level, FeatChoices feats) {
        return ClassKit.load(source, classSlug, level).with(choosing(feats));
    }

    /** The standard fighter of a level (greatsword), or one with another weapon and the style for it, for these feats. */
    private static Combatant fighter(int level, String weapon, FeatChoices feats) {
        MartialCatalog catalog = MartialCatalog.load(source, monsters, level);
        MartialCatalog own = catalog.with(BuildClass.FIGHTER, catalog.kitFor(BuildClass.FIGHTER).with(choosing(feats)));
        Genome standard = HeroKits.standard(BuildClass.FIGHTER);
        Genome wanted = weapon == null ? standard : new Genome(BuildClass.FIGHTER, standard.abilityAssignment(), weapon, null,
                false, true, Gear.LONGBOW.equals(weapon) ? FightingStyle.ARCHERY : standard.fightingStyle());
        return Genomes.build(wanted, own, "hero");
    }

    private static List<String> features(Combatant hero) {
        return hero.features().stream().map(Feature::id).toList();
    }

    @Test
    void aStrengthFromAFeatLetsAHeroWearTheArmorThatAsksForIt() {
        // Strength 12, +1 from the background: 13 is enough for chain mail; with 15 splint is too.
        FeatChoices quick = background(Background.CRIMINAL, atLevel(4, Feat.ABILITY_SCORE_IMPROVEMENT, Ability.DEX, Ability.DEX));
        FeatChoices strong = background(Background.CRIMINAL, atLevel(4, Feat.ABILITY_SCORE_IMPROVEMENT, Ability.STR, Ability.STR),
                atLevel(6, Feat.ABILITY_SCORE_IMPROVEMENT, Ability.STR, Ability.DEX));
        assertThat(kit("fighter", 6, strong).scores(BASE).get(Ability.STR)).isEqualTo(15);
        assertThat(kit("fighter", 6, strong).armorFor(BASE).name()).isEqualTo(Gear.SPLINT_ARMOR);
        assertThat(kit("fighter", 6, quick).armorFor(BASE).name()).isNotEqualTo(Gear.SPLINT_ARMOR);
    }

    @ParameterizedTest
    @CsvSource({"barbarian, STR, CON", "monk, DEX, WIS"})
    void theCapstoneOfAClassStaysWithAHeroWhoNamedAFeat(String classSlug, Ability first, Ability second) {
        FeatChoices feats = named(other(Feat.SKILLED));
        AbilityScores before = kit(classSlug, 19, feats).scores(BASE);
        AbilityScores after = kit(classSlug, 20, feats).scores(BASE);

        assertThat(List.of(after.get(first), after.get(second)))
                .containsExactly(before.get(first) + 4, before.get(second) + 4);
    }

    @Test
    void aConstitutionFromAFeatRaisesHitPoints() {
        Combatant hardy = fighter(5, null, named(atLevel(4, Feat.ABILITY_SCORE_IMPROVEMENT, Ability.CON, Ability.CON)));
        Combatant quick = fighter(5, null, named(atLevel(4, Feat.ABILITY_SCORE_IMPROVEMENT, Ability.DEX, Ability.DEX)));
        assertThat(hardy.abilities().get(Ability.CON)).isEqualTo(quick.abilities().get(Ability.CON) + 2);
        assertThat(hardy.maxHp()).isEqualTo(quick.maxHp() + 5);
    }

    @Test
    void aHeroWithASheetKeepsItsScores() {
        FeatChoices feats = background(Background.SOLDIER, atLevel(4, Feat.ABILITY_SCORE_IMPROVEMENT, Ability.STR, Ability.STR));
        ClassKit kit = ClassKit.load(source, "fighter", 5).with(new HeroChoices(BASE, null, feats));
        assertThat(kit.scores(AbilityScores.of(15, 14, 13, 12, 10, 8))).isEqualTo(BASE);
    }

    @Test
    void aStyleFeatTheStandardBuildHasTooIsHadOnceAndTheBuildTakesAnother() {
        Combatant plain = fighter(5, null, FeatChoices.NONE);
        Combatant defense = fighter(5, null, named(other(Feat.DEFENSE)));
        // The standard fighter has Great Weapon Fighting; a Defense feat is one more, on top of its armor.
        assertThat(defense.ac()).isEqualTo(plain.ac() + 1);
        assertThat(features(defense)).contains("great-weapon-fighting");

        Combatant both = fighter(5, null, named(other(Feat.GREAT_WEAPON_FIGHTING)));
        assertThat(features(both)).containsOnlyOnce("great-weapon-fighting");
        assertThat(both.ac()).as("the build's own style gives way to Defense").isEqualTo(plain.ac() + 1);
    }

    /** A build handed to the kit as it is, without the repair of a genome: its own style gives way all the same. */
    @Test
    void aBuildsOwnStyleThatAFeatGaveAlreadyGivesWayToTheNextThatHelps() {
        ClassKit kit = kit("fighter", 5, named(other(Feat.GREAT_WEAPON_FIGHTING)));
        Loadout greatsword = new Loadout(source.weapon(Gear.GREATSWORD), true, source.armor(Gear.CHAIN_MAIL), false,
                FightingStyle.GREAT_WEAPON);
        Combatant hero = kit.martial("hero", "H", Side.PARTY, new Cell(0, 0), BASE, greatsword);
        assertThat(features(hero)).containsOnlyOnce("great-weapon-fighting");
        assertThat(hero.ac()).as("chain mail 16 and Defense").isEqualTo(17);
    }

    @Test
    void anArcherWithTheArcheryFeatHasDefenseAsWell() {
        Combatant plain = fighter(5, Gear.LONGBOW, FeatChoices.NONE);
        Combatant feat = fighter(5, Gear.LONGBOW, named(other(Feat.ARCHERY)));
        assertThat(feat.attacks().get(0).attackBonus()).isEqualTo(plain.attacks().get(0).attackBonus());
        assertThat(feat.ac()).isEqualTo(plain.ac() + 1);
    }

    /** From level 7 a Champion has a second style: with a style feat it has each style once, and none that helps is lost. */
    @ParameterizedTest
    @ValueSource(ints = {5, 7})
    void aChampionHasNoStyleTwiceAndLosesNone(int level) {
        Combatant plain = fighter(level, null, FeatChoices.NONE);
        for (Feat style : List.of(Feat.DEFENSE, Feat.GREAT_WEAPON_FIGHTING)) {
            Combatant hero = fighter(level, null, named(other(style)));
            assertThat(features(hero)).as(style.code()).containsOnlyOnce("great-weapon-fighting");
            assertThat(hero.ac()).as(style.code()).isEqualTo(plain.ac() + (level < 7 ? 1 : 0));
        }
    }

    @Test
    void theSettledStyleOfAChampionPassesOverWhatAFeatGave() {
        ClassKit kit = kit("fighter", 7, named(other(Feat.DEFENSE)));
        assertThat(kit.featStyles()).containsExactly(FightingStyle.DEFENSE);
        assertThat(kit.settledStyle(source.weapon(Gear.GREATSWORD), true, true)).contains(FightingStyle.GREAT_WEAPON);
        assertThat(kit("fighter", 7, FeatChoices.NONE).settledStyle(source.weapon(Gear.GREATSWORD), true, true))
                .contains(FightingStyle.DEFENSE);
    }

    @Test
    void aBuildThatHasEveryStyleThatHelpsFromFeatsIsRecordedWithNone() {
        MartialCatalog catalog = MartialCatalog.load(source, monsters, 5);
        ClassKit own = catalog.kitFor(BuildClass.FIGHTER)
                .with(choosing(named(other(Feat.DEFENSE), other(Feat.GREAT_WEAPON_FIGHTING))));
        Genome played = Genomes.repair(HeroKits.standard(BuildClass.FIGHTER), catalog.with(BuildClass.FIGHTER, own));
        assertThat(played.fightingStyle()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"fighter", "monk", "wizard"})
    void alertAndSavageAttackerAreAttachedForEveryKindOfClass(String classSlug) {
        FeatChoices feats = background(Background.CRIMINAL, other(Feat.SAVAGE_ATTACKER));
        ClassKit kit = kit(classSlug, 5, feats);
        Cell cell = new Cell(0, 0);
        Combatant hero = kit.isCaster()
                ? kit.caster("hero", "H", Side.PARTY, cell, BASE)
                : kit.martial("hero", "H", Side.PARTY, cell, BASE,
                        new Loadout(source.weapon(Gear.LONGSWORD), false, null, false, null));
        // The background's feat first, then the others in the order named.
        assertThat(features(hero)).containsSubsequence("alert", "savage-attacker");
        assertThat(hero.features()).filteredOn(feature -> "alert".equals(feature.id())).hasSize(1)
                .allSatisfy(feature -> assertThat(feature.swapsInitiative()).isTrue());
    }

    @Test
    void anAlertThatNeverTradesPlacesDoesNot() {
        FeatChoice never = new FeatChoice(Feat.ALERT, FeatChoice.Source.BACKGROUND, null, List.of(), false, null);
        Combatant hero = fighter(5, null, background(Background.CRIMINAL, never));
        assertThat(hero.features()).filteredOn(feature -> "alert".equals(feature.id())).hasSize(1)
                .allSatisfy(feature -> assertThat(feature.swapsInitiative()).isFalse());
    }

    @Test
    void aFeatThatDoesNothingInAFightAttachesNothing() {
        FeatChoices feats = background(Background.SAGE, other(Feat.SKILLED), other(Feat.BOON_OF_TRUESIGHT));
        assertThat(features(fighter(5, null, feats))).isEqualTo(features(fighter(5, null, FeatChoices.NONE)));
    }
}
