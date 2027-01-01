package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.combat.spell.CastingWays;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponProperty;
import org.omnomnom.dnd.sim.domain.content.item.ItemShelf;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/** Which heroes have both their hands full, and for which of their spells that matters. */
class HeroHandsTest {

    private static final HeroHabits FREE_HANDS = new HeroHabits(false, false, true, false, false, false, false, false);
    /** Of the spells below, those with a Somatic component and no Material one, and those with a Material one. */
    private static final List<String> SOMATIC_ONLY = List.of("cure-wounds", "shield", "sacred-flame", "starry-wisp", "fire-bolt");
    private static final List<String> MATERIAL = List.of("bless", "hold-person");

    private static SqliteContentSource source;
    private static ItemShelf shelf;

    @BeforeAll
    static void load() {
        source = SqliteContentSource.open();
        shelf = new ItemShelf(source.items());
    }

    @AfterAll
    static void close() {
        source.close();
    }

    private static Combatant martial(String classSlug, WeaponInfo weapon, boolean shield, HeroHabits habits) {
        return ClassKit.load(source, classSlug, 5, habits).martial("h", "Hero", Side.PARTY, new Cell(0, 0), AbilityScores.allTens(),
                new Loadout(weapon, weapon.has(WeaponProperty.TWO_HANDED), null, shield, null));
    }

    private static Combatant caster(String classSlug, List<String> picks, ItemChoice... items) {
        ClassKit kit = ClassKit.load(source, classSlug, 5, FREE_HANDS)
                .with(new HeroChoices(null, new SpellPicks(null, picks, null), null, null, new ItemChoices(List.of(items))));
        return kit.caster("h", "Hero", Side.PARTY, new Cell(0, 0), AbilityScores.allTens());
    }

    /** The spells of this hero's that a full hand stands in the way of, in the order of its own lists. */
    private static List<String> needingAHand(Combatant hero) {
        CastingWays.FullHands full = fullHands(hero);
        if (full == null) {
            return List.of();
        }
        List<Spell> spells = new ArrayList<>(hero.cantrips());
        spells.addAll(hero.spells());
        return spells.stream().map(Spell::id).filter(full.spellsNeedingAHand()::contains).toList();
    }

    private static CastingWays.FullHands fullHands(Combatant hero) {
        CastingWays ways = hero.spec().spellcasting().ways();
        return ways == null ? null : ways.fullHands();
    }

    private static ItemChoice item(String slug) {
        ItemShelf.Named named = shelf.find(slug).orElseThrow();
        return new ItemChoice(named.item(), named.kind(), null, null);
    }

    private static List<String> knownOf(Combatant hero, List<String> ids) {
        List<Spell> spells = new ArrayList<>(hero.cantrips());
        spells.addAll(hero.spells());
        return spells.stream().map(Spell::id).filter(ids::contains).toList();
    }

    /** A Holy Symbol may be borne on the Shield, and the hand with it then serves a Material component. */
    @Test
    void aClericsSymbolOnTheShieldServesItsMaterialSpells() {
        Combatant cleric = caster("cleric", List.of("bless", "cure-wounds", "hold-person"));

        assertThat(knownOf(cleric, MATERIAL)).isNotEmpty();
        assertThat(needingAHand(cleric)).isNotEmpty().containsExactlyElementsOf(knownOf(cleric, SOMATIC_ONLY));
        assertThat(fullHands(cleric).weapon()).isEqualTo("Mace");
    }

    @Test
    void aPaladinsSymbolDoesTheSame() {
        Combatant paladin = martial("paladin", source.weapon("Longsword"), true, FREE_HANDS);

        assertThat(knownOf(paladin, SOMATIC_ONLY)).isNotEmpty();
        assertThat(needingAHand(paladin)).containsExactlyElementsOf(knownOf(paladin, SOMATIC_ONLY));
    }

    /** A magic Shield worn as an item is in a hand like the one of the loadout. */
    @Test
    void aMagicShieldAloneFillsTheOtherHand() {
        Combatant paladin = ClassKit.load(source, "paladin", 5, FREE_HANDS)
                .with(new HeroChoices(null, null, null, null, new ItemChoices(List.of(item("shield-1")))))
                .martial("h", "Hero", Side.PARTY, new Cell(0, 0), AbilityScores.allTens(),
                        new Loadout(source.weapon("Longsword"), false, null, false, null));

        assertThat(fullHands(paladin)).isNotNull().extracting(CastingWays.FullHands::weapon).isEqualTo("Longsword");
        assertThat(needingAHand(paladin)).isNotEmpty().containsExactlyElementsOf(knownOf(paladin, SOMATIC_ONLY));
    }

    /**
     * A Druidic Focus is something to hold: with mace and Shield no hand is left for it. The Shield here is a magic one, which
     * takes its hand as any Shield does.
     */
    @Test
    void aDruidsFocusNeedsAHandOfItsOwn() {
        Combatant druid = caster("druid", List.of("cure-wounds", "moonbeam", "healing-word"), item("shield-1"));

        assertThat(needingAHand(druid)).contains("cure-wounds", "moonbeam").doesNotContain("healing-word");
    }

    /** The one spell the engine plays for a ranger is spoken: full hands stand in the way of nothing. */
    @Test
    void aRangersMarkAsksForNoHand() {
        Combatant ranger = martial("ranger", source.weapon("Longsword"), true,
                new HeroHabits(false, true, true, false, false, false, false, false));

        assertThat(knownOf(ranger, List.of("hunters-mark"))).isNotEmpty();
        assertThat(fullHands(ranger)).isNull();
    }

    /** One hand is free: with a two-handed weapon, or without a Shield. */
    @ParameterizedTest
    @CsvSource({"paladin, Greatsword, false", "paladin, Longsword, false"})
    void whoHasAHandFreeCastsAsEver(String classSlug, String weapon, boolean shield) {
        Combatant hero = martial(classSlug, source.weapon(weapon), shield,
                new HeroHabits(false, true, true, false, false, false, false, false));

        assertThat(fullHands(hero)).isNull();
    }

    /** A hero with no weapon has the hand that would hold one. */
    @Test
    void whoStrikesUnarmedHasAHandFree() {
        WeaponInfo fist = new WeaponInfo(WeaponInfo.UNARMED_STRIKE, WeaponInfo.Category.SIMPLE, AttackKind.MELEE, 1, 1,
                DamageType.BLUDGEONING, EnumSet.noneOf(WeaponProperty.class), null, null, null, null);

        assertThat(fullHands(martial("paladin", fist, true, FREE_HANDS))).isNull();
    }

    /** Dagger, quarterstaff or crossbow and an empty hand beside it. */
    @ParameterizedTest
    @ValueSource(strings = {"bard", "sorcerer", "warlock", "wizard", "druid"})
    void aCasterWithOneWeaponAndAnEmptyHandCastsAsEver(String classSlug) {
        assertThat(fullHands(caster(classSlug, List.of()))).isNull();
    }

    @Test
    void aMonkHasNoSpellsForAHandToStandInTheWayOf() {
        assertThat(martial("monk", source.weapon("Shortsword"), false, FREE_HANDS).spec().spellcasting()).isNull();
    }

    @Test
    void onlyTheHeroOfTheNewRulesHasHandsToCount() {
        Combatant old = martial("paladin", source.weapon("Longsword"), true, HeroHabits.RULES_25);
        Combatant paladin = martial("paladin", source.weapon("Longsword"), true, HeroHabits.RULES_26);

        assertThat(old.spec().spellcasting().ways()).isNull();
        assertThat(paladin.spec().spellcasting().ways()).isNotNull();
    }
}
