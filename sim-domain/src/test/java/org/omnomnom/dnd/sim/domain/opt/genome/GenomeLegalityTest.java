package org.omnomnom.dnd.sim.domain.opt.genome;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.content.ClassTraining;
import org.omnomnom.dnd.sim.domain.content.build.FightingStyle;
import org.omnomnom.dnd.sim.domain.content.equipment.ArmorInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponProperty;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * No genome an operator returns, and no hero a genome compiles to, holds armor, a shield or a weapon its class cannot
 * use by the seed's proficiencies, or a fighting style its class does not have or that does nothing for it. The check
 * here is written apart from the repair step it checks.
 */
class GenomeLegalityTest {

    static final Map<Integer, MartialCatalog> CATALOGS = new LinkedHashMap<>();

    @BeforeAll
    static void open() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            MonsterCatalog monsters = MonsterCatalog.load(source);
            for (int level : new int[] {3, 17}) {
                CATALOGS.put(level, MartialCatalog.load(source, monsters, level));
            }
        }
    }

    private static final List<Integer> IDENTITY = List.of(0, 1, 2, 3, 4, 5);

    /** Everything wrong with a genome for its class, in words; empty for a legal genome. Casters carry a fixed package. */
    static List<String> violations(Genome g, MartialCatalog catalog) {
        List<String> out = new ArrayList<>();
        if (g.classSlug().isCaster()) {
            return out;
        }
        ClassTraining training = catalog.classByName(g.classSlug()).training();
        WeaponInfo weapon = catalog.weaponByName(g.weaponName());
        if (!training.weaponCategories().contains(weapon.category()) && !training.weapons().contains(weapon.name())) {
            out.add("weapon " + weapon.name());
        }
        if (g.armorName() != null && !training.armor().contains(catalog.armorByName(g.armorName()).category())) {
            out.add("armor " + g.armorName());
        }
        if (g.shield() && !training.armor().contains(ArmorInfo.Category.SHIELD)) {
            out.add("shield");
        }
        if (g.shield() && weapon.has(WeaponProperty.TWO_HANDED)) {
            out.add("shield with a two-handed weapon");
        }
        if (g.shield() && g.twoHanded()) {
            out.add("shield with a weapon held in two hands");
        }
        if (g.twoHanded() && !weapon.has(WeaponProperty.TWO_HANDED) && weapon.versatileDiceCount() == null) {
            out.add("one-handed weapon held in two hands");
        }
        if ((g.classSlug() == BuildClass.BARBARIAN || g.classSlug() == BuildClass.MONK) && g.armorName() != null) {
            out.add("armor on a class that fights unarmored");
        }
        styleViolation(g, weapon).ifPresent(out::add);
        return out;
    }

    /**
     * What is wrong with the genome's fighting style, if anything. Fighter, paladin and ranger have the feature at
     * every level a catalog is loaded for; a style must do something for the weapon and armor it comes with.
     */
    private static Optional<String> styleViolation(Genome g, WeaponInfo weapon) {
        boolean hasFeature = List.of(BuildClass.FIGHTER, BuildClass.PALADIN, BuildClass.RANGER).contains(g.classSlug());
        FightingStyle style = g.fightingStyle();
        if (!hasFeature) {
            return style == null ? Optional.empty() : Optional.of("style on a class without the feature");
        }
        if (style == null) {
            return Optional.of("no style on a class with the feature");
        }
        boolean heldInTwoHands = weapon.has(WeaponProperty.TWO_HANDED) || (g.twoHanded() && weapon.versatileDiceCount() != null);
        boolean useful = switch (style) {
            case ARCHERY -> weapon.range() == AttackKind.RANGED;
            case DEFENSE -> g.armorName() != null;
            case GREAT_WEAPON -> weapon.range() == AttackKind.MELEE && heldInTwoHands;
            case TWO_WEAPON -> false;
        };
        return useful ? Optional.empty() : Optional.of("style " + style.code() + " that does nothing");
    }

    private static void assertLegal(Genome g, MartialCatalog catalog, String how) {
        assertThat(violations(g, catalog)).as("%s: %s", how, Genomes.key(g)).isEmpty();
    }

    /** What the seed says each martial class may use, restated here so a change in the seed or its reading shows. */
    @Test
    void theTrainingTheCheckRestsOnIsTheSeeds() {
        MartialCatalog catalog = CATALOGS.get(3);
        ClassTraining rogue = catalog.classByName(BuildClass.ROGUE).training();
        assertThat(rogue.armor()).containsExactly(ArmorInfo.Category.LIGHT);
        assertThat(rogue.weaponCategories()).containsExactly(WeaponInfo.Category.SIMPLE);
        assertThat(rogue.weapons()).containsExactlyInAnyOrder("Longsword", "Rapier", "Scimitar", "Shortsword", "Whip", "Hand Crossbow");
        ClassTraining ranger = catalog.classByName(BuildClass.RANGER).training();
        assertThat(ranger.armor()).containsExactlyInAnyOrder(ArmorInfo.Category.LIGHT, ArmorInfo.Category.MEDIUM, ArmorInfo.Category.SHIELD);
        assertThat(catalog.classByName(BuildClass.MONK).training().armor()).isEmpty();
        assertThat(catalog.classByName(BuildClass.FIGHTER).training().armor()).hasSize(4);
    }

    @Test
    void repairPutsARogueInArmorAndWeaponsItMayUse() {
        MartialCatalog catalog = CATALOGS.get(3);
        Genome illegal = new Genome(BuildClass.ROGUE, IDENTITY, "Longbow", "Chain Mail", true, false, FightingStyle.ARCHERY);
        assertThat(violations(illegal, catalog)).containsExactlyInAnyOrder("weapon Longbow", "armor Chain Mail", "shield",
                "shield with a two-handed weapon", "style on a class without the feature");
        Genome repaired = Genomes.repair(illegal, catalog);
        assertThat(repaired.weaponName()).isEqualTo("Shortbow"); // the catalog's first ranged weapon a rogue is proficient with
        assertThat(repaired.armorName()).isEqualTo("Studded Leather Armor");
        assertThat(repaired.shield()).isFalse();
        // A melee weapon gives way to a melee weapon.
        assertThat(Genomes.repair(new Genome(BuildClass.ROGUE, IDENTITY, "Greataxe", null, false, true, null), catalog).weaponName())
                .isEqualTo("Longsword");
        assertThat(Genomes.repair(new Genome(BuildClass.ROGUE, IDENTITY, "Rapier", null, false, false, null), catalog).weaponName())
                .isEqualTo("Rapier");
    }

    @Test
    void repairTakesHeavyArmorOffARangerAndLeavesItsShield() {
        MartialCatalog catalog = CATALOGS.get(3);
        for (String heavy : List.of("Chain Mail", "Splint Armor", "Plate Armor")) {
            Genome repaired = Genomes.repair(new Genome(BuildClass.RANGER, IDENTITY, "Rapier", heavy, true, false, null), catalog);
            assertThat(repaired.armorName()).as(heavy).isEqualTo("Studded Leather Armor");
            assertThat(repaired.shield()).isTrue();
        }
        Genome medium = Genomes.repair(new Genome(BuildClass.RANGER, IDENTITY, "Rapier", "Breastplate", true, false, null), catalog);
        assertThat(medium.armorName()).isEqualTo("Breastplate");
    }

    @Test
    void fightersAndPaladinsMayWearEveryArmorOfTheCatalog() {
        MartialCatalog catalog = CATALOGS.get(3);
        assertThat(catalog.armors()).extracting(ArmorInfo::name).containsExactly(
                "Studded Leather Armor", "Chain Shirt", "Breastplate", "Chain Mail", "Splint Armor", "Plate Armor");
        for (ArmorInfo armor : catalog.armors()) {
            for (BuildClass c : List.of(BuildClass.FIGHTER, BuildClass.PALADIN)) {
                Genome g = Genomes.repair(new Genome(c, IDENTITY, "Longsword", armor.name(), true, false, null), catalog);
                assertThat(g.armorName()).isEqualTo(armor.name());
                assertThat(g.shield()).isTrue();
            }
        }
    }

    @Test
    void aMonkAndABarbarianWearNoArmorAndAMonkCarriesNoShield() {
        MartialCatalog catalog = CATALOGS.get(3);
        Genome monk = Genomes.repair(new Genome(BuildClass.MONK, IDENTITY, "Greataxe", "Plate Armor", true, false, null), catalog);
        assertThat(monk.armorName()).isNull();
        assertThat(monk.shield()).isFalse();
        Genome barbarian = Genomes.repair(new Genome(BuildClass.BARBARIAN, IDENTITY, "Longsword", "Breastplate", true, false, null), catalog);
        assertThat(barbarian.armorName()).isNull();
        assertThat(barbarian.shield()).isTrue(); // a barbarian is trained with shields
    }

    @Test
    void repairingTwiceChangesNothingAndRepairIsTheSameEveryTime() {
        MartialCatalog catalog = CATALOGS.get(3);
        LabeledRandom random = new LabeledRandom(77);
        for (int i = 0; i < 2_000; i++) {
            Genome raw = rawGenome(catalog, random, i);
            Genome once = Genomes.repair(raw, catalog);
            assertThat(Genomes.repair(once, catalog)).isEqualTo(once);
            assertThat(Genomes.repair(raw, catalog)).isEqualTo(once);
        }
    }

    /** A genome with every gene drawn freely, legal or not, as a caller might hand one in. */
    private static Genome rawGenome(MartialCatalog catalog, LabeledRandom random, int i) {
        var rng = random.stream("raw:" + i);
        BuildClass c = BuildClass.ALL_CLASSES.get((int) (rng.next() * BuildClass.ALL_CLASSES.size()));
        String weapon = catalog.weapons().get((int) (rng.next() * catalog.weapons().size())).name();
        int armorIndex = (int) (rng.next() * (catalog.armors().size() + 1));
        String armor = armorIndex == catalog.armors().size() ? null : catalog.armors().get(armorIndex).name();
        FightingStyle[] styles = FightingStyle.values();
        int styleIndex = (int) (rng.next() * (styles.length + 1));
        FightingStyle style = styleIndex == styles.length ? null : styles[styleIndex];
        return new Genome(c, IDENTITY, weapon, armor, rng.next() < 0.5, rng.next() < 0.5, style);
    }

    @Test
    void noRandomGenomeAndNoGenomeHandedInIsIllegalAfterRepair() {
        int checked = 0;
        for (MartialCatalog catalog : CATALOGS.values()) {
            LabeledRandom random = new LabeledRandom(2024 + catalog.level());
            for (int i = 0; i < 20_000; i++) {
                assertLegal(Genomes.randomGenome(catalog, random, "random:" + i, null), catalog, "random");
                assertLegal(Genomes.repair(rawGenome(catalog, random, i), catalog), catalog, "handed in");
                checked += 2;
            }
        }
        assertThat(checked).isEqualTo(80_000);
    }

    @Test
    void noChainOfOperatorsLeavesAnIllegalGenome() {
        int checked = 0;
        for (MartialCatalog catalog : CATALOGS.values()) {
            LabeledRandom random = new LabeledRandom(4242 + catalog.level());
            for (int chain = 0; chain < 1_000; chain++) {
                Genome a = Genomes.randomGenome(catalog, random, "a:" + chain, null);
                Genome b = Genomes.randomGenome(catalog, random, "b:" + chain, null);
                for (int step = 0; step < 30; step++) {
                    String label = chain + ":" + step;
                    a = Genomes.mutate(a, catalog, random, "m:" + label, null);
                    assertLegal(a, catalog, "mutate");
                    b = Genomes.crossover(a, b, catalog, random, "x:" + label);
                    assertLegal(b, catalog, "crossover");
                    checked += 2;
                }
            }
        }
        assertThat(checked).isEqualTo(120_000);
    }

    /** A class change is the operator that used to leave armor behind: every class to every class, with every armor. */
    @Test
    void aChangeOfClassNeverCarriesIllegalGearAlong() {
        MartialCatalog catalog = CATALOGS.get(3);
        for (BuildClass from : BuildClass.MARTIAL_CLASSES) {
            for (WeaponInfo weapon : catalog.weapons()) {
                for (boolean shield : new boolean[] {false, true}) {
                    Genome before = Genomes.repair(new Genome(from, IDENTITY, weapon.name(), null, shield, false, null), catalog);
                    for (BuildClass to : BuildClass.MARTIAL_CLASSES) {
                        Genome changed = Genomes.repair(new Genome(to, before.abilityAssignment(), before.weaponName(), before.armorName(),
                                before.shield(), before.twoHanded(), before.fightingStyle()), catalog);
                        assertLegal(changed, catalog, from.code() + " to " + to.code());
                    }
                }
            }
        }
    }

    /** The hero a genome compiles to wears what the repaired genome says: its Armor Class is that armor's. */
    @Test
    void theCompiledHeroWearsTheArmorOfTheRepairedGenome() {
        MartialCatalog catalog = CATALOGS.get(3);
        LabeledRandom random = new LabeledRandom(9);
        int armored = 0;
        for (int i = 0; i < 3_000; i++) {
            Genome raw = rawGenome(catalog, random, i);
            if (raw.classSlug().isCaster() || raw.classSlug() == BuildClass.MONK || raw.classSlug() == BuildClass.BARBARIAN) {
                continue;
            }
            Genome g = Genomes.repair(raw, catalog);
            Combatant hero = Genomes.build(raw, catalog, "hero");
            ArmorInfo armor = catalog.armorByName(g.armorName());
            int dex = Genomes.abilitiesAt(g, catalog).modifier(Ability.DEX);
            int expected = armor.baseAc() + armor.dexBonus(dex) + (g.shield() ? 2 : 0) + (g.fightingStyle() == FightingStyle.DEFENSE ? 1 : 0);
            assertThat(hero.ac()).as(Genomes.key(g)).isEqualTo(expected);
            armored++;
        }
        assertThat(armored).isGreaterThan(500);
    }
}
