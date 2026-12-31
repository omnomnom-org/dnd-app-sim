package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.util.List;
import java.util.function.IntPredicate;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantTestAccess;
import org.omnomnom.dnd.sim.domain.combat.ExtraDamage;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.OnHitContext;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Advantage;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/** What the barbarian's Frenzy and the paladin's Radiant Strikes add, and what the monk's strikes may deal, by level, compiled from the class tables of the seed. */
class TanksDamageTest {

    private static final int HIGHEST = 20;
    private static final AbilityScores SCORES = AbilityScores.of(16, 12, 14, 10, 10, 14);
    private static final String BARBARIAN = "barbarian";
    private static final String PALADIN = "paladin";
    private static final String FRENZY = "frenzy";

    private static SqliteContentSource source;

    @BeforeAll
    static void open() {
        source = SqliteContentSource.open();
    }

    @AfterAll
    static void close() {
        source.close();
    }

    private static Combatant hero(String slug, String subclass, int level, SecondWeapon second, String weapon) {
        return CharacterCompiler.compile(BuildSpec.builder("T", source.classInfo(slug), level, SCORES, source.weapon(weapon))
                .subclass(subclass).progression(source.progression(slug, level)).secondWeapon(second).build());
    }

    private static Combatant barbarian(String subclass, int level) {
        return hero(BARBARIAN, subclass, level, null, "Greataxe");
    }

    private static List<Integer> levels(IntPredicate with) {
        return IntStream.rangeClosed(1, HIGHEST).filter(with).boxed().toList();
    }

    private static boolean frenzies(Combatant hero) {
        return hero.features().stream().map(Feature::id).anyMatch(FRENZY::equals);
    }

    /** From level 3, for the Berserker alone, whom every barbarian of the simulator is. */
    @Test
    void aBerserkerHasFrenzyFromLevelThree() {
        String berserker = ClassKit.load(source, BARBARIAN, 3).subclass();

        assertThat(levels(level -> frenzies(barbarian(berserker, level)))).isEqualTo(IntStream.rangeClosed(3, HIGHEST).boxed().toList());
        assertThat(levels(level -> frenzies(barbarian(null, level)))).isEmpty();
        assertThat(levels(level -> frenzies(hero(PALADIN, berserker, level, null, "Longsword")))).isEmpty();
    }

    /** "roll a number of d6s equal to your Rage Damage bonus": 2, 3 from level 9, 4 from level 16. */
    @ParameterizedTest
    @CsvSource({"3, 2", "8, 2", "9, 3", "15, 3", "16, 4", "20, 4"})
    void theDiceOfFrenzyGrowWithTheRageBonus(int level, int dice) {
        Combatant hero = barbarian(ClassKit.load(source, BARBARIAN, level).subclass(), level);
        AttackProfile axe = hero.activeAttacks().getFirst();
        hero.features().forEach(f -> f.startAsBonusAction(hero));
        hero.features().forEach(f -> f.outgoingAttack(hero, hero, axe));

        OnHitContext hit = new OnHitContext(hero, hero, axe, false, Advantage.NORMAL, false, false, CombatantTestAccess.freshTurn());

        assertThat(hero.features().stream().filter(f -> f.id().equals(FRENZY)).flatMap(f -> f.onHit(hit).stream()))
                .containsExactly(new ExtraDamage(Dice.of(dice, 6), DamageType.SLASHING));
    }

    private static List<ExtraDamage> strikes(String slug, int level, String weapon) {
        return hero(slug, null, level, null, weapon).activeAttacks().getFirst().extraDamage();
    }

    /** "When you hit a target with an attack roll using a Melee weapon ..., the target takes an extra 1d8 Radiant damage." */
    @Test
    void aPaladinStrikesRadiantlyFromLevelEleven() {
        assertThat(levels(level -> !strikes(PALADIN, level, "Longsword").isEmpty())).isEqualTo(IntStream.rangeClosed(11, HIGHEST).boxed().toList());
        assertThat(strikes(PALADIN, 11, "Longsword")).containsExactly(new ExtraDamage(Dice.of(1, 8), DamageType.RADIANT));
        assertThat(strikes("fighter", 11, "Longsword")).isEmpty();
    }

    /** A javelin that is thrown is still a Melee weapon, and a bow never was one. */
    @Test
    void itIsForAMeleeWeaponThatIsThrownAndNotForABow() {
        WeaponInfo javelin = source.weapon("Javelin");
        Combatant paladin = hero(PALADIN, null, 11, new SecondWeapon(javelin, true), "Longbow");

        assertThat(paladin.activeAttacks().get(0).extraDamage()).as("the bow").isEmpty();
        assertThat(paladin.activeAttacks().get(1).extraDamage()).as("the javelin").hasSize(1);
    }

    /** Empowered Strikes: "your Unarmed Strike ... can deal your choice of Force damage", from 6, and the dagger it throws can not. */
    @Test
    void aMonksUnarmedStrikeMayDealForceFromSix() {
        assertThat(levels(level -> kitOf("monk", level).attacks().getFirst().wielding().orElse() == DamageType.FORCE))
                .isEqualTo(IntStream.rangeClosed(6, HIGHEST).boxed().toList());
        assertThat(kitOf("monk", HIGHEST).attacks()).extracting(AttackProfile::damageType, attack -> attack.wielding().orElse())
                .containsExactly(tuple(DamageType.BLUDGEONING, DamageType.FORCE), tuple(DamageType.PIERCING, null));
        assertThat(kitOf("rogue", HIGHEST).attacks()).isNotEmpty().allMatch(attack -> attack.wielding().orElse() == null);
    }

    private static Combatant kitOf(String slug, int level) {
        Loadout loadout = new Loadout(source.weapon("Shortsword"), false, null, false, null);
        return ClassKit.load(source, slug, level).martial("T", "T", Side.PARTY, new Cell(0, 0), SCORES, loadout);
    }
}
