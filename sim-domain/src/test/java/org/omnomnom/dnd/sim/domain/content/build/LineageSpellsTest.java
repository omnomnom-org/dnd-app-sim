package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.content.feature.FalseLifeFeature;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.species.Species;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesChoice;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesOption;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.content.spell.SpellEntry;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.HeroKits;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;

/** The spells of a lineage or a legacy on the hero that a kit builds. */
class LineageSpellsTest {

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

    private static Combatant standard(String classSlug, int level, SpeciesChoice species) {
        MartialCatalog catalog = MartialCatalog.load(source, monsters, level);
        BuildClass c = BuildClass.fromCode(classSlug);
        MartialCatalog own = catalog.with(c, catalog.kitFor(c).with(new HeroChoices(null, null, null, null, null, species)));
        return Genomes.build(HeroKits.standard(c), own, "hero");
    }

    private static SpeciesChoice chosen(SpeciesOption option) {
        return new SpeciesChoice(option.species(), option);
    }

    private static List<SpellEntry> wizardCantrips() {
        return ClassKit.load(source, "fighter", 1).spellRules().wizardCantrips();
    }

    private static SpeciesChoice highElf(String cantrip) {
        SpellEntry named = wizardCantrips().stream().filter(entry -> entry.slug().equals(cantrip)).findFirst().orElseThrow();
        return chosen(SpeciesOption.HIGH_ELF).withCantrip(named);
    }

    private static List<String> cantrips(Combatant hero) {
        return hero.cantrips().stream().map(Spell::id).toList();
    }

    private static List<String> spells(Combatant hero) {
        return hero.spells().stream().map(Spell::id).toList();
    }

    private static List<String> and(List<String> held, String brought) {
        List<String> all = new ArrayList<>(held);
        all.add(brought);
        return all;
    }

    @ParameterizedTest
    @CsvSource({"INFERNAL, fire-bolt", "ABYSSAL, poison-spray"})
    void aCasterHasTheCantripOfTheLegacyAmongItsOwn(SpeciesOption legacy, String cantrip) {
        Combatant plain = standard("cleric", 1, null);
        Combatant tiefling = standard("cleric", 1, chosen(legacy));

        assertThat(cantrips(plain)).isNotEmpty().doesNotContain(cantrip);
        assertThat(cantrips(tiefling)).containsExactlyElementsOf(and(cantrips(plain), cantrip));
    }

    @Test
    void aCantripThatTheHeroHasAlreadyIsNotGivenTwice() {
        Combatant plain = standard("wizard", 5, null);

        assertThat(cantrips(plain)).contains("fire-bolt");
        assertThat(cantrips(standard("wizard", 5, chosen(SpeciesOption.INFERNAL)))).isEqualTo(cantrips(plain));
    }

    @ParameterizedTest
    @CsvSource({"fighter, INFERNAL", "barbarian, ABYSSAL", "rogue, INFERNAL"})
    void aHeroWithoutSpellsIsNotGivenTheCantrip(String classSlug, SpeciesOption legacy) {
        Combatant tiefling = standard(classSlug, 5, chosen(legacy));

        assertThat(cantrips(tiefling)).isEmpty();
        assertThat(spells(tiefling)).isEmpty();
        assertThat(tiefling.resourceCount("hold-person")).isZero();
    }

    @ParameterizedTest
    @CsvSource({"paladin", "ranger"})
    void aPaladinAndARangerCastTheCantripToo(String classSlug) {
        assertThat(cantrips(standard(classSlug, 5, chosen(SpeciesOption.INFERNAL)))).contains("fire-bolt");
    }

    @Test
    void anAbyssalCasterHoldsHoldPersonFromLevel5WithOneCastingWithoutASlot() {
        Combatant four = standard("wizard", 4, chosen(SpeciesOption.ABYSSAL));
        Combatant five = standard("wizard", 5, chosen(SpeciesOption.ABYSSAL));

        assertThat(four.resourceCount("hold-person")).isZero();
        assertThat(five.resourceCount("hold-person")).isEqualTo(1);
        assertThat(spells(five)).containsOnlyOnce("hold-person");
        assertThat(spells(standard("wizard", 4, chosen(SpeciesOption.ABYSSAL))))
                .containsExactlyElementsOf(spells(standard("wizard", 4, null)));
    }

    @Test
    void aHighElfCasterHasTheNamedCantrip() {
        Combatant plain = standard("cleric", 1, null);

        assertThat(cantrips(standard("cleric", 1, highElf("ray-of-frost"))))
                .containsExactlyElementsOf(and(cantrips(plain), "ray-of-frost"));
        assertThat(cantrips(standard("cleric", 1, chosen(SpeciesOption.HIGH_ELF)))).isEqualTo(cantrips(plain));
        assertThat(cantrips(standard("cleric", 1, highElf("mage-hand")))).isEqualTo(cantrips(plain));
        assertThat(cantrips(standard("fighter", 1, highElf("ray-of-frost")))).isEmpty();
    }

    @Test
    void everyWizardCantripThatIsPlayedCanBeCast() {
        List<SpellEntry> played = wizardCantrips().stream().filter(entry -> entry.grade().isPlayed()).toList();

        assertThat(played).extracting(SpellEntry::slug).isNotEmpty().contains("fire-bolt", "ray-of-frost")
                .allSatisfy(slug -> assertThat(SpellCatalog.byId(slug).level()).isZero());
    }

    /** Poison Spray is the legacy's alone: a wizard or a druid cannot name it, and the optimizer does not pick it. */
    @Test
    void poisonSprayStandsInNoCatalogOfSpellsToPickFrom() {
        assertThatThrownBy(() -> SpellCatalog.byId("poison-spray")).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource({"2, 0", "3, 1", "20, 1"})
    void aChthonicTieflingHasFalseLifeFromLevel3WhateverItsClass(int level, int uses) {
        for (String classSlug : List.of("fighter", "wizard")) {
            Combatant tiefling = standard(classSlug, level, chosen(SpeciesOption.CHTHONIC));

            assertThat(tiefling.resourceCount(FalseLifeFeature.ID)).as(classSlug).isEqualTo(uses);
            assertThat(tiefling.features().stream().map(Feature::id).filter(FalseLifeFeature.ID::equals))
                    .as(classSlug).hasSize(uses);
        }
    }

    @Test
    void nobodyElseHasFalseLife() {
        for (Species species : List.of(Species.ORC, Species.DWARF)) {
            assertThat(standard("wizard", 5, new SpeciesChoice(species, null)).resourceCount(FalseLifeFeature.ID)).isZero();
        }
        assertThat(standard("wizard", 5, chosen(SpeciesOption.INFERNAL)).resourceCount(FalseLifeFeature.ID)).isZero();
    }
}
