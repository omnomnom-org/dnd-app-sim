package org.omnomnom.dnd.sim.domain.opt.genome;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.content.ClassTraining;
import org.omnomnom.dnd.sim.domain.content.build.Fillers;
import org.omnomnom.dnd.sim.domain.content.build.MageArmor;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/** The fixed packages casters are built from, checked against what the seed lets each class use. */
class CasterPackagesTest {

    private static final int[] LEVELS = {3, 5, 11, 17};
    private static final List<Integer> CASTING_STAT_FIRST = List.of(5, 2, 1, 0, 3, 4);

    static final Map<Integer, MartialCatalog> CATALOGS = new LinkedHashMap<>();
    static final Map<Integer, Map<Role, Fillers.Filler>> FILLERS = new LinkedHashMap<>();
    static final Map<String, Set<String>> SPELL_LISTS = new HashMap<>();

    @BeforeAll
    static void open() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            MonsterCatalog monsters = MonsterCatalog.load(source);
            for (int level : LEVELS) {
                CATALOGS.put(level, MartialCatalog.load(source, monsters, level));
                FILLERS.put(level, Fillers.load(source, level));
            }
            for (BuildClass c : BuildClass.ALL_CLASSES) {
                SPELL_LISTS.put(c.code(), source.spellList(c.code()));
            }
        }
    }

    private static Combatant hero(BuildClass c, List<Integer> assignment, int level) {
        MartialCatalog catalog = CATALOGS.get(level);
        return Genomes.build(new Genome(c, assignment, "Rapier", null, false, false, null), catalog, "hero");
    }

    // ---- armor, shield and weapon -------------------------------------------------------------------------------

    @Test
    void everyPackageWearsAndWieldsWhatItsClassMayUse() {
        for (int level : LEVELS) {
            for (BuildClass c : BuildClass.CASTER_CLASSES) {
                CasterPackage pkg = CATALOGS.get(level).casterPackageFor(c);
                ClassTraining training = CATALOGS.get(level).classByName(c).training();
                assertThat(training.isProficientWith(pkg.weapon())).as("%s weapon %s", c.code(), pkg.weapon().name()).isTrue();
                if (pkg.armor() != null) {
                    assertThat(training.canWear(pkg.armor())).as("%s armor %s", c.code(), pkg.armor().name()).isTrue();
                }
                if (pkg.shield()) {
                    assertThat(training.canUseShield()).as("%s shield", c.code()).isTrue();
                }
            }
        }
    }

    /** A bard is proficient with simple weapons only, so it carries a dagger, not the rapier it used to. */
    @Test
    void theBardCarriesASimpleWeapon() {
        assertThat(CATALOGS.get(3).casterPackageFor(BuildClass.BARD).weapon().name()).isEqualTo("Dagger");
        // Dexterity 14 +1 from the background (+2), proficiency +2 at level 3.
        Combatant bard = hero(BuildClass.BARD, List.of(5, 1, 2, 4, 3, 0), 3);
        assertThat(bard.attacks().get(0).name()).isEqualTo("Dagger");
        assertThat(bard.attacks().get(0).attackBonus()).isEqualTo(2 + 2);
        Combatant filler = FILLERS.get(3).get(Role.BUFFER).make("f", Side.PARTY, new Cell(0, 0));
        assertThat(filler.attacks().get(0).name()).isEqualTo("Dagger");
    }

    // ---- Mage Armor ---------------------------------------------------------------------------------------------

    /**
     * The seed has Mage Armor on the sorcerer's and the wizard's list and on no other, and a package has the spell
     * exactly when its class does. Both of those packages wear no armor; armor would rule the spell out when the hero
     * is compiled.
     */
    @Test
    void onlyAClassWithMageArmorOnItsListHasIt() {
        for (BuildClass c : BuildClass.CASTER_CLASSES) {
            boolean onList = SPELL_LISTS.get(c.code()).contains(MageArmor.SPELL_ID);
            assertThat(onList).as(c.code()).isEqualTo(c == BuildClass.WIZARD || c == BuildClass.SORCERER);
            for (int level : LEVELS) {
                CasterPackage pkg = CATALOGS.get(level).casterPackageFor(c);
                assertThat(pkg.mageArmor()).as("%s at %d", c.code(), level).isEqualTo(onList);
                if (onList) {
                    assertThat(pkg.armor()).as("%s at %d", c.code(), level).isNull();
                }
            }
        }
    }

    /** A wizard with Dexterity 13 (+1): Armor Class 13 + 1, and one level 1 slot of its four already spent. */
    @Test
    void aWizardStartsTheFightInMageArmorWithOneSlotSpent() {
        for (int level : LEVELS) {
            Combatant wizard = hero(BuildClass.WIZARD, CASTING_STAT_FIRST, level);
            assertThat(wizard.abilities().dex()).isEqualTo(13);
            assertThat(wizard.ac()).as("level %d", level).isEqualTo(14);
            assertThat(wizard.slotCount(1)).as("level %d", level).isEqualTo(3);
            assertThat(wizard.slotCount(2)).as("level %d", level).isEqualTo(level == 3 ? 2 : 3);
        }
    }

    @Test
    void theWizardFillerHasMageArmorToo() {
        // Dexterity 14 (+2) at levels 3 and 5.
        Combatant filler = FILLERS.get(5).get(Role.CONTROLLER).make("f", Side.PARTY, new Cell(0, 0));
        assertThat(filler.ac()).isEqualTo(13 + 2);
        assertThat(filler.slotCount(1)).isEqualTo(3);
    }

    /**
     * A Draconic sorcerer has 10 + Dexterity + Charisma. With Charisma 17 or more that is at least Mage Armor's 13 +
     * Dexterity, and it keeps its slot; a sorcerer that put its lowest score in Charisma casts the spell.
     */
    @Test
    void aSorcererCastsMageArmorOnlyWhenDraconicResilienceIsWorse() {
        // Charisma 15 +2 = 17 (+3), Dexterity 13 (+1) at level 3.
        Combatant charismatic = hero(BuildClass.SORCERER, List.of(5, 2, 1, 4, 3, 0), 3);
        assertThat(charismatic.ac()).isEqualTo(10 + 1 + 3);
        assertThat(charismatic.slotCount(1)).isEqualTo(4);
        // Charisma 8 (-1), Dexterity 13 (+1): Draconic Resilience gives 10, Mage Armor 14.
        Combatant dull = hero(BuildClass.SORCERER, List.of(0, 2, 1, 4, 3, 5), 3);
        assertThat(dull.abilities().cha()).isEqualTo(8);
        assertThat(dull.ac()).isEqualTo(13 + 1);
        assertThat(dull.slotCount(1)).isEqualTo(3);
    }

    @Test
    void castersInArmorKeepEverySlot() {
        assertThat(hero(BuildClass.CLERIC, CASTING_STAT_FIRST, 5).slotCount(1)).isEqualTo(4);
        assertThat(hero(BuildClass.BARD, CASTING_STAT_FIRST, 5).slotCount(1)).isEqualTo(4);
        assertThat(hero(BuildClass.DRUID, CASTING_STAT_FIRST, 5).slotCount(1)).isEqualTo(4);
    }
}
