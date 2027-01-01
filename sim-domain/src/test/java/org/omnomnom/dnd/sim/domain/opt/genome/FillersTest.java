package org.omnomnom.dnd.sim.domain.opt.genome;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.build.ClassKit;
import org.omnomnom.dnd.sim.domain.content.build.FightingStyle;
import org.omnomnom.dnd.sim.domain.content.build.Fillers;
import org.omnomnom.dnd.sim.domain.content.build.Loadout;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.content.equipment.ArmorInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/**
 * The reference party's fillers: each is a legal character of its class at its level, built the way an evolved build
 * of the same class and choices is.
 */
class FillersTest {

    private static final int[] LEVELS = {3, 5, 11, 17};

    static final Map<Integer, MartialCatalog> CATALOGS = new LinkedHashMap<>();
    static final Map<Integer, Map<Role, Fillers.Filler>> FILLERS = new LinkedHashMap<>();
    /** The fillers of the longer standard lists, which nobody plays yet. */
    static final Map<Integer, Map<Role, Fillers.Filler>> LONGER = new LinkedHashMap<>();
    static final Map<String, Set<String>> SPELL_LISTS = new HashMap<>();
    static String MAGICAL_DISCOVERIES_TEXT;
    static final Map<String, ClassKit> KITS = new HashMap<>();
    static final Map<String, WeaponInfo> WEAPONS = new HashMap<>();
    static final Map<String, ArmorInfo> ARMORS = new HashMap<>();

    @BeforeAll
    static void open() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            MonsterCatalog monsters = MonsterCatalog.load(source);
            for (int level : LEVELS) {
                CATALOGS.put(level, MartialCatalog.load(source, monsters, level, HeroHabits.RULES_25));
                FILLERS.put(level, Fillers.load(source, level, HeroHabits.RULES_25));
                LONGER.put(level, Fillers.load(source, level, HeroHabits.RULES_26));
            }
            MAGICAL_DISCOVERIES_TEXT = source.featureText("lore-magical-discoveries");
            for (String slug : List.of("fighter", "ranger", "rogue", "cleric", "wizard", "bard", "monk", "barbarian")) {
                SPELL_LISTS.put(slug, source.spellList(slug));
                KITS.put(slug, ClassKit.load(source, slug, 5));
            }
            for (String name : List.of("Longsword", "Longbow", "Rapier", "Greataxe")) {
                WEAPONS.put(name, source.weapon(name));
            }
            for (String name : List.of("Chain Mail", "Plate Armor", "Studded Leather Armor", "Breastplate")) {
                ARMORS.put(name, source.armor(name));
            }
        }
    }

    private static Combatant filler(Role role, int level) {
        return FILLERS.get(level).get(role).make("f", Side.PARTY, new Cell(0, 0));
    }

    private static Combatant longer(Role role, int level) {
        return LONGER.get(level).get(role).make("f", Side.PARTY, new Cell(0, 0));
    }

    private static List<String> ids(List<Spell> spells) {
        return spells.stream().map(Spell::id).toList();
    }

    private static AttackProfile weapon(Combatant c) {
        return c.attacks().get(0);
    }

    // ---- the defects the level 3 investigation found ------------------------------------------------------------

    /** The fighter filler was built without its class table: one attack a turn at every level. */
    @Test
    void theTankHasItsExtraAttacks() {
        assertThat(filler(Role.TANK, 3).extraAttacks()).isZero();
        assertThat(filler(Role.TANK, 5).extraAttacks()).isEqualTo(1);
        assertThat(filler(Role.TANK, 11).extraAttacks()).isEqualTo(2);
        assertThat(filler(Role.TANK, 17).extraAttacks()).isEqualTo(2);
        assertThat(filler(Role.SUSTAINED_DPS, 5).extraAttacks()).isEqualTo(1);
        assertThat(filler(Role.BURST, 5).extraAttacks()).isZero();
    }

    /** At level 3 the wizard has slots of levels 1 and 2 only: it now has a spell for each and none it cannot cast. */
    @Test
    void theCastersHoldTheSpellsTheirLevelCanCast() {
        assertThat(ids(filler(Role.CONTROLLER, 3).spells())).containsExactly("burning-hands", "scorching-ray", "hold-person", "shield");
        assertThat(ids(filler(Role.CONTROLLER, 5).spells()))
                .containsExactly("burning-hands", "scorching-ray", "fireball", "hold-person", "hypnotic-pattern", "shield");
        assertThat(ids(filler(Role.BUFFER, 3).spells())).containsExactly("cure-wounds", "healing-word", "hold-person");
        assertThat(ids(filler(Role.BUFFER, 5).spells())).containsExactly("cure-wounds", "healing-word", "hold-person", "hypnotic-pattern");
        assertThat(ids(filler(Role.BUFFER, 5).cantrips())).containsExactly("starry-wisp", "vicious-mockery");
        // From the level of the Lore bard's Magical Discoveries (6) the buffer has Bless and Haste again.
        assertThat(ids(filler(Role.BUFFER, 11).spells()))
                .containsExactly("cure-wounds", "healing-word", "hold-person", "hypnotic-pattern", "bless", "haste");
        assertThat(ids(filler(Role.HEALER, 3).spells())).containsExactly("cure-wounds", "healing-word", "guiding-bolt");
        for (int level : LEVELS) {
            for (Role role : List.of(Role.HEALER, Role.CONTROLLER, Role.BUFFER)) {
                for (Combatant caster : List.of(filler(role, level), longer(role, level))) {
                    int highest = caster.spec().spellcasting().slots().stream().mapToInt(SpellcastingSpec.Slot::level).max()
                            .orElseThrow();
                    assertThat(caster.spells()).as("%s at level %d", role.code(), level).isNotEmpty()
                            .allMatch(spell -> spell.level() <= highest);
                }
            }
        }
    }

    @Test
    void theCastersOfTheLongerListsHoldTheirNewSpellsAfterTheOldOnes() {
        assertThat(ids(longer(Role.CONTROLLER, 5).spells())).containsExactly(
                "burning-hands", "scorching-ray", "fireball", "hold-person", "hypnotic-pattern", "shield", "mind-spike");
        assertThat(ids(longer(Role.BUFFER, 5).spells()))
                .containsExactly("cure-wounds", "healing-word", "hold-person", "hypnotic-pattern", "mass-healing-word");
        assertThat(ids(longer(Role.HEALER, 5).spells())).endsWith("mass-healing-word");
    }

    // ---- legality ---------------------------------------------------------------------------------------------

    /**
     * No filler casts a spell the seed does not give its class: every spell is on the class's list, but for the two
     * the Lore bard learns with Magical Discoveries (level 6), which the seed's text lets it take from the cleric,
     * druid or wizard list.
     */
    @Test
    void everyFillerSpellIsOneTheSeedGivesItsClass() {
        int checked = 0;
        for (int level : LEVELS) {
            for (Role role : Role.values()) {
                for (Fillers.Filler f : List.of(FILLERS.get(level).get(role), LONGER.get(level).get(role))) {
                    Combatant c = f.make("f", Side.PARTY, new Cell(0, 0));
                    Set<String> classList = SPELL_LISTS.get(f.classSlug());
                    List<String> held = new ArrayList<>(ids(c.cantrips()));
                    held.addAll(ids(c.spells()));
                    List<String> offList = held.stream().filter(id -> !classList.contains(id)).toList();
                    if (role == Role.BUFFER && level >= 6) {
                        assertThat(offList).as("the bard at level %d", level).containsExactly("bless", "haste");
                        assertThat(SPELL_LISTS.get("cleric")).contains("bless");
                        assertThat(SPELL_LISTS.get("wizard")).contains("haste");
                    } else {
                        assertThat(offList).as("%s at level %d", role.code(), level).isEmpty();
                    }
                    checked += held.size();
                }
            }
        }
        assertThat(checked).isGreaterThan(80);
        assertThat(MAGICAL_DISCOVERIES_TEXT)
                .contains("You learn two spells of your choice. These spells can come from the Cleric, Druid, or Wizard spell list");
        assertThat(SPELL_LISTS.get("bard")).contains("cure-wounds", "healing-word", "starry-wisp").doesNotContain("bless", "haste");
    }

    /** The kit that assembles fillers and evolved builds refuses gear the class may not use, so no filler can hold any. */
    @Test
    void theKitRefusesGearTheClassMayNotUse() {
        AbilityScores scores = AbilityScores.of(15, 14, 13, 12, 10, 8);
        Cell origin = new Cell(0, 0);
        ClassKit rogue = KITS.get("rogue");
        Loadout chainMail = new Loadout(WEAPONS.get("Rapier"), false, ARMORS.get("Chain Mail"), false, null);
        assertThatThrownBy(() -> rogue.martial("r", "r", Side.PARTY, origin, scores, chainMail))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Chain Mail");
        Loadout shield = new Loadout(WEAPONS.get("Rapier"), false, ARMORS.get("Studded Leather Armor"), true, null);
        assertThatThrownBy(() -> rogue.martial("r", "r", Side.PARTY, origin, scores, shield))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("shield");
        Loadout longbow = new Loadout(WEAPONS.get("Longbow"), false, ARMORS.get("Studded Leather Armor"), false, null);
        assertThatThrownBy(() -> rogue.martial("r", "r", Side.PARTY, origin, scores, longbow))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Longbow");
        Loadout plate = new Loadout(WEAPONS.get("Longbow"), false, ARMORS.get("Plate Armor"), false, null);
        ClassKit ranger = KITS.get("ranger");
        assertThatThrownBy(() -> ranger.martial("r", "r", Side.PARTY, origin, scores, plate))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Plate Armor");
        // What the class may use is built.
        Loadout legal = new Loadout(WEAPONS.get("Rapier"), false, ARMORS.get("Studded Leather Armor"), false, null);
        assertThat(rogue.martial("r", "r", Side.PARTY, origin, scores, legal).ac()).isEqualTo(12 + 2);
        // A caster is not built as a martial, nor a martial as a caster.
        ClassKit wizard = KITS.get("wizard");
        assertThatThrownBy(() -> wizard.martial("w", "w", Side.PARTY, origin, scores, legal)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> rogue.caster("r", "r", Side.PARTY, origin, scores)).isInstanceOf(IllegalArgumentException.class);
    }

    /** A class without the Fighting Style feature gets nothing from a style in its loadout. */
    @Test
    void aStyleIsIgnoredForAClassWithoutTheFeature() {
        AbilityScores scores = AbilityScores.of(15, 14, 13, 12, 10, 8);
        Loadout styled = new Loadout(WEAPONS.get("Rapier"), false, ARMORS.get("Studded Leather Armor"), false, FightingStyle.DEFENSE);
        assertThat(KITS.get("rogue").martial("r", "r", Side.PARTY, new Cell(0, 0), scores, styled).ac()).isEqualTo(12 + 2);
        assertThat(KITS.get("ranger").martial("r", "r", Side.PARTY, new Cell(0, 0), scores, styled).ac()).isEqualTo(12 + 2 + 1);
    }

    // ---- sections 1 to 4, for the fillers -------------------------------------------------------------------------

    /**
     * The tank at level 17 by hand: Strength 20, Constitution 20 (see {@code HeroScoresTest}). Attack +5 +6; longsword
     * 1d8 + 5 in one hand; plate 18 + shield 2 + Defense 1; Hit Points 10 + 5 + 16 x 11; a Champion's critical hit on 18.
     * Its armor is what its level can pay for: chain mail (16) at 3, splint (17) at 5, plate (18) at 11 and 17.
     */
    @Test
    void theTankIsAChampionInTheHeaviestArmorItsLevelAffords() {
        Combatant tank = filler(Role.TANK, 17);
        assertThat(weapon(tank).attackBonus()).isEqualTo(11);
        assertThat(weapon(tank).damage()).isEqualTo(Dice.of(1, 8, 5));
        assertThat(tank.ac()).isEqualTo(18 + 2 + 1);
        assertThat(tank.maxHp()).isEqualTo(191);
        assertThat(weapon(tank).critRangeOrDefault()).isEqualTo(18);
        assertThat(tank.speedFt()).isEqualTo(30);
        assertThat(filler(Role.TANK, 3).ac()).isEqualTo(16 + 2 + 1);
        assertThat(filler(Role.TANK, 5).ac()).isEqualTo(17 + 2 + 1);
        assertThat(filler(Role.TANK, 11).ac()).isEqualTo(18 + 2 + 1);
        assertThat(weapon(filler(Role.TANK, 3)).critRangeOrDefault()).isEqualTo(19);
        for (int level : LEVELS) {
            assertThat(filler(Role.TANK, level).speedFt()).isEqualTo(30);
        }
    }

    /**
     * The healer (cleric: light and medium armor, Dexterity 10) wears scale mail (14) at levels 3 and 5 and half plate
     * (15) from 11, with its shield; the bard, light armor only, studded leather (12 + Dexterity). The ranger at level
     * 3 (Dexterity 17, +3) is better off in scale mail (14 + 2) than in studded leather (15); from level 5 it is not.
     */
    @Test
    void theCastersWearWhatTheirClassAndLevelAllow() {
        assertThat(filler(Role.HEALER, 3).ac()).isEqualTo(14 + 2);
        assertThat(filler(Role.HEALER, 5).ac()).isEqualTo(14 + 2);
        assertThat(filler(Role.SUSTAINED_DPS, 3).ac()).isEqualTo(14 + 2);
        assertThat(filler(Role.SUSTAINED_DPS, 5).ac()).isEqualTo(12 + 4);
        assertThat(filler(Role.HEALER, 11).ac()).isEqualTo(15 + 2);
        assertThat(filler(Role.HEALER, 17).ac()).isEqualTo(15 + 2);
        // Dexterity 14 +1 (background) = 15 at level 3.
        assertThat(filler(Role.BUFFER, 3).ac()).isEqualTo(12 + 2);
    }

    /** The ranger at level 11: Dexterity 20; longbow +5 +4 +2 (Archery), 1d8 + 5; studded leather 12 + 5. */
    @Test
    void theRangerShootsWithArchery() {
        Combatant ranger = filler(Role.SUSTAINED_DPS, 11);
        assertThat(weapon(ranger).attackBonus()).isEqualTo(11);
        assertThat(weapon(ranger).damage()).isEqualTo(Dice.of(1, 8, 5));
        assertThat(ranger.ac()).isEqualTo(17);
    }

    /** The bard is proficient with simple weapons only: a light crossbow, not the rapier it carried. */
    @Test
    void theBardCarriesAWeaponItIsProficientWith() {
        assertThat(weapon(filler(Role.BUFFER, 3)).name()).isEqualTo("Light Crossbow");
        assertThat(weapon(filler(Role.BURST, 3)).name()).isEqualTo("Rapier");
    }

    // ---- the same path as an evolved build ------------------------------------------------------------------------

    private record Twin(Role role, Genome genome) {}

    /** Each filler's class, array and gear as a genome; the armor is left to the rule, as it is for the filler. */
    private static final List<Twin> TWINS = List.of(
            new Twin(Role.TANK, new Genome(BuildClass.FIGHTER, List.of(0, 2, 1, 4, 3, 5), "Longsword", null, true, false,
                    FightingStyle.DEFENSE)),
            new Twin(Role.SUSTAINED_DPS, new Genome(BuildClass.RANGER, List.of(4, 0, 1, 5, 2, 3), "Longbow", null, false, true,
                    FightingStyle.ARCHERY)),
            new Twin(Role.BURST, new Genome(BuildClass.ROGUE, List.of(4, 0, 2, 3, 1, 5), "Rapier", null, false, false, null)),
            new Twin(Role.HEALER, new Genome(BuildClass.CLERIC, List.of(2, 4, 1, 5, 0, 3), "Rapier", null, false, false, null)),
            new Twin(Role.CONTROLLER, new Genome(BuildClass.WIZARD, List.of(5, 2, 1, 0, 3, 4), "Rapier", null, false, false, null)),
            new Twin(Role.BUFFER, new Genome(BuildClass.BARD, List.of(5, 1, 2, 4, 3, 0), "Rapier", null, false, false, null)));

    /** A filler is, number for number, the hero the genome of its class, array and gear compiles to; only its name differs. */
    @Test
    void everyFillerEqualsTheEvolvedBuildOfItsClassAndChoices() {
        for (int level : LEVELS) {
            for (Twin twin : TWINS) {
                Combatant f = filler(twin.role(), level);
                Combatant evolved = Genomes.build(twin.genome(), CATALOGS.get(level), "f");
                String what = twin.role().code() + " at level " + level;
                assertThat(f.abilities()).as(what).isEqualTo(evolved.abilities());
                assertThat(f.ac()).as(what).isEqualTo(evolved.ac());
                assertThat(f.maxHp()).as(what).isEqualTo(evolved.maxHp());
                assertThat(f.speedFt()).as(what).isEqualTo(evolved.speedFt());
                assertThat(f.attacks()).as(what).isEqualTo(evolved.attacks());
                assertThat(f.extraAttacks()).as(what).isEqualTo(evolved.extraAttacks());
                assertThat(f.features().stream().map(Feature::id).toList()).as(what)
                        .isEqualTo(evolved.features().stream().map(Feature::id).toList());
                assertThat(f.spec().resources()).as(what).isEqualTo(evolved.spec().resources());
                assertThat(f.spec().saveProficiencies()).as(what).isEqualTo(evolved.spec().saveProficiencies());
                assertThat(ids(f.cantrips())).as(what).isEqualTo(ids(evolved.cantrips()));
                assertThat(ids(f.spells())).as(what).isEqualTo(ids(evolved.spells()));
                if (f.spec().spellcasting() != null) {
                    assertThat(f.spec().spellcasting().slots()).as(what).isEqualTo(evolved.spec().spellcasting().slots());
                    assertThat(f.spellSaveDc()).as(what).isEqualTo(evolved.spellSaveDc());
                }
            }
        }
    }
}
