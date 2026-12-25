package org.omnomnom.dnd.sim.domain.opt.genome;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.content.build.FightingStyle;
import org.omnomnom.dnd.sim.domain.content.build.Fillers;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.testsupport.ReferenceBuilds;

/**
 * The second weapon of every hero, evolved, of the reference builds or a filler: which it is by the class and the main weapon,
 * and its numbers, worked out by hand from the seed. The heroes put their 15 in the score they attack with: 17 with the
 * background (+3), 19 from level 4 (+4), 20 from level 8 at the latest (+5).
 */
class SecondWeaponsTest {

    private static final int[] LEVELS = {5, 17};
    private static final List<Integer> STRENGTH_FIRST = List.of(0, 2, 1, 5, 3, 4);
    private static final List<Integer> DEXTERITY_FIRST = List.of(3, 0, 1, 4, 2, 5);

    static final Map<Integer, MartialCatalog> CATALOGS = new LinkedHashMap<>();
    static final Map<Integer, Map<Role, Fillers.Filler>> FILLERS = new LinkedHashMap<>();

    @BeforeAll
    static void open() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            MonsterCatalog monsters = MonsterCatalog.load(source);
            for (int level : LEVELS) {
                CATALOGS.put(level, MartialCatalog.load(source, monsters, level));
                FILLERS.put(level, Fillers.load(source, level));
            }
        }
    }

    private static Combatant reference(String name, int level) {
        Genome genome = ReferenceBuilds.ALL.stream().filter(b -> b.name().equals(name)).findFirst().orElseThrow().genome();
        return Genomes.build(genome, CATALOGS.get(level), "hero");
    }

    private static Combatant hero(String classSlug, String weapon, boolean shield) {
        BuildClass c = BuildClass.ALL_CLASSES.stream().filter(b -> b.code().equals(classSlug)).findFirst().orElseThrow();
        return Genomes.build(new Genome(c, DEXTERITY_FIRST, weapon, null, shield, !shield, null), CATALOGS.get(5), "hero");
    }

    private static List<String> names(Combatant c) {
        return c.attacks().stream().map(AttackProfile::name).toList();
    }

    /** Proficiency is +3 at level 5 and +6 at level 17; a Champion hits critically on 19 at level 5 and on 18 at 17. */
    @ParameterizedTest
    @CsvSource({
        "fighter, Javelin, 5, 7, 6, 4, PIERCING, 30, 120, 19",
        "fighter, Javelin, 17, 11, 6, 5, PIERCING, 30, 120, 18",
        "barbarian, Handaxe, 5, 7, 6, 4, SLASHING, 20, 60, 20",
        "barbarian, Handaxe, 17, 11, 6, 5, SLASHING, 20, 60, 20",
        "paladin, Javelin, 5, 7, 6, 4, PIERCING, 30, 120, 20",
        "paladin, Javelin, 17, 11, 6, 5, PIERCING, 30, 120, 20",
        // the die is that of Martial Arts, d8 at level 5 and d12 at 17, not the dagger's d4
        "monk, Dagger, 5, 7, 8, 4, PIERCING, 20, 60, 20",
        "monk, Dagger, 17, 11, 12, 5, PIERCING, 20, 60, 20",
    })
    void whoFightsHandToHandHasSomethingToThrow(
            String name, String weapon, int level, int attack, int die, int bonus, DamageType type, int normal, int far, int critsOn) {
        Combatant hero = reference(name, level);
        AttackProfile second = hero.attacks().get(1);

        assertThat(names(hero)).hasSize(2).endsWith(weapon);
        assertThat(second.kind()).isEqualTo(AttackKind.RANGED);
        assertThat(second.isMeleeWeapon()).as("thrown, and a Melee weapon still").isTrue();
        assertThat(second.usesStrength()).isEqualTo(!name.equals("monk"));
        assertThat(second.finesse()).isEqualTo(name.equals("monk"));
        assertThat(second.attackBonus()).isEqualTo(attack);
        assertThat(second.damage()).isEqualTo(Dice.of(1, die, bonus));
        assertThat(second.damageType()).isEqualTo(type);
        assertThat(second.rangeFt()).isEqualTo(normal);
        assertThat(second.rangeLongFt()).isEqualTo(far);
        assertThat(second.critRange() == null ? 20 : second.critRange()).isEqualTo(critsOn);
        assertThat(second.isInHand()).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"5, 7, 4", "17, 11, 5"})
    void aRogueHasAShortbow(int level, int attack, int bonus) {
        Combatant rogue = reference("rogue", level);
        AttackProfile bow = rogue.attacks().get(1);

        assertThat(names(rogue)).containsExactly("Rapier", "Shortbow");
        assertThat(bow.kind()).isEqualTo(AttackKind.RANGED);
        assertThat(bow.isMeleeWeapon()).isFalse();
        assertThat(bow.attackBonus()).isEqualTo(attack);
        assertThat(bow.damage()).isEqualTo(Dice.of(1, 6, bonus));
        assertThat(bow.rangeFt()).isEqualTo(80);
        assertThat(bow.rangeLongFt()).isEqualTo(320);
        assertThat(bow.isInHand()).isFalse();
    }

    /** The bow has Archery's +2, and the blade beside it has not. */
    @ParameterizedTest
    @CsvSource({"5, 7, 4", "17, 11, 5"})
    void anArcherHasAShortsword(int level, int attack, int bonus) {
        Combatant ranger = reference("ranger", level);
        AttackProfile blade = ranger.attacks().get(1);

        assertThat(names(ranger)).containsExactly("Longbow", "Shortsword");
        assertThat(ranger.attacks().get(0).attackBonus()).isEqualTo(attack + 2);
        assertThat(blade.kind()).isEqualTo(AttackKind.MELEE);
        assertThat(blade.reachFt()).isEqualTo(5);
        assertThat(blade.attackBonus()).isEqualTo(attack);
        assertThat(blade.damage()).isEqualTo(Dice.of(1, 6, bonus));
        assertThat(blade.damageType()).isEqualTo(DamageType.PIERCING);
        assertThat(blade.isInHand()).isFalse();
    }

    /** What the class's line of starting equipment has, by whether the main weapon is a Melee weapon or a Ranged one. */
    @ParameterizedTest
    @CsvSource({
        "fighter, Longsword, Javelin", "fighter, Handaxe, Javelin", "fighter, Longbow, Shortsword", "fighter, Shortbow, Shortsword",
        "barbarian, Greatsword, Handaxe", "barbarian, Handaxe, Handaxe",
        "paladin, Greatsword, Javelin", "paladin, Handaxe, Javelin",
        "ranger, Rapier, Longbow", "ranger, Shortbow, Shortsword",
        "rogue, Shortsword, Shortbow", "rogue, Shortbow, Shortsword",
    })
    void theSecondWeaponFollowsFromTheClassAndTheMainWeapon(String classSlug, String main, String second) {
        assertThat(names(hero(classSlug, main, false))).containsExactly(main, second);
    }

    /** Their lines have a greataxe and a longsword for the hand, which are main weapons: who names a bow did not take them. */
    @ParameterizedTest
    @CsvSource({"barbarian, Longbow", "paladin, Shortbow"})
    void aBarbarianOrAPaladinWithABowHasNoSecondWeapon(String classSlug, String bow) {
        assertThat(names(hero(classSlug, bow, false))).containsExactly(bow);
    }

    /**
     * Strength 19 (+4) and Dexterity 13 (+1) at level 5: the longsword is swung with the one and the longbow shot with the
     * other. The shortsword beside the bow has Finesse and takes the better of the two.
     */
    @Test
    void eachWeaponUsesTheAbilityThatIsItsOwn() {
        List<AttackProfile> swordFirst = strong("Longsword").attacks();
        List<AttackProfile> bowFirst = strong("Longbow").attacks();

        assertThat(swordFirst).extracting(AttackProfile::name).containsExactly("Longsword", "Longbow");
        assertThat(swordFirst).extracting(AttackProfile::attackBonus).containsExactly(3 + 4, 3 + 1);
        assertThat(swordFirst).extracting(AttackProfile::damage).containsExactly(Dice.of(1, 8, 4), Dice.of(1, 8, 1));
        assertThat(bowFirst).extracting(AttackProfile::name).containsExactly("Longbow", "Shortsword");
        assertThat(bowFirst).extracting(AttackProfile::attackBonus).containsExactly(3 + 1, 3 + 4);
        assertThat(bowFirst).extracting(AttackProfile::damage).containsExactly(Dice.of(1, 8, 1), Dice.of(1, 6, 4));
    }

    private static Combatant strong(String weapon) {
        return Genomes.build(new Genome(BuildClass.RANGER, STRENGTH_FIRST, weapon, null, false, false, FightingStyle.DEFENSE), CATALOGS.get(5), "hero");
    }

    /** A bow takes two hands, and to take off a shield is an action. A javelin takes one. */
    @Test
    void whoeverHoldsAShieldCarriesNothingThatTakesTwoHands() {
        assertThat(names(hero("ranger", "Rapier", true))).containsExactly("Rapier");
        assertThat(names(hero("fighter", "Longsword", true))).containsExactly("Longsword", "Javelin");
    }

    @Test
    void aBarbarianWithAHandaxeThrowsAnother() {
        List<AttackProfile> attacks = Genomes.build(new Genome(BuildClass.BARBARIAN, STRENGTH_FIRST, "Handaxe", null, true, false, null),
                CATALOGS.get(5), "hero").attacks();

        assertThat(attacks).extracting(AttackProfile::kind).containsExactly(AttackKind.MELEE, AttackKind.RANGED);
        assertThat(attacks).extracting(AttackProfile::isInHand).containsExactly(true, false);
        assertThat(attacks).extracting(AttackProfile::damage).containsOnly(Dice.of(1, 6, 4));
    }

    @Test
    void theFillersCarryTheirsAndACasterHasTheWeaponOfItsPackageAlone() {
        for (int level : LEVELS) {
            Map<Role, List<String>> held = Map.of(Role.TANK, List.of("Longsword", "Javelin"), Role.SUSTAINED_DPS, List.of("Longbow", "Shortsword"),
                    Role.BURST, List.of("Rapier", "Shortbow"));
            for (Role role : Role.values()) {
                Combatant filler = FILLERS.get(level).get(role).make("f", Side.PARTY, new Cell(0, 0));
                assertThat(names(filler)).as("%s at level %d", role.code(), level).hasSize(held.containsKey(role) ? 2 : 1)
                        .containsAll(held.getOrDefault(role, List.of()));
                assertThat(filler.attacks().get(0).isInHand()).isTrue();
            }
        }
    }
}
