package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.IndomitableFeature;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTraits;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/**
 * The high spells that leave something behind (Sunburst, Weird, Befuddlement), the two words of power that ask no save, and Hold Monster,
 * which goes to more creatures from a higher slot.
 */
class SpellConditionsAndWordsTest {

    private static final Grid OPEN = Grid.open(30, 12);
    private static final int HP = 300;
    private static final int SPEED = 30;
    private static final int ALWAYS = 60;
    private static final int NEVER = -60;

    private static Combatant mage(Spell... spells) {
        return new Combatant(Skirmish.spec("mage", Side.PARTY, HP, at(2, 5)).spellcasting(spellsUpTo9(spells)).build());
    }

    private static SpellcastingSpec spellsUpTo9(Spell... spells) {
        return new SpellcastingSpec(Ability.INT,
                List.of(new SpellcastingSpec.Slot(5, 1), new SpellcastingSpec.Slot(6, 1), new SpellcastingSpec.Slot(7, 1),
                        new SpellcastingSpec.Slot(8, 2), new SpellcastingSpec.Slot(9, 1)),
                List.of(), List.of(spells), false);
    }

    private static CombatantSpec.Builder foeSpec(String id, Cell at, int save) {
        return Skirmish.spec(id, Side.ENEMY, HP, at)
                .saveBonuses(Map.of(Ability.CON, save, Ability.WIS, save, Ability.INT, save, Ability.DEX, save));
    }

    private static Combatant foe(String id, Cell at, int save) {
        return new Combatant(foeSpec(id, at, save).build());
    }

    private static int lost(Combatant c) {
        return HP - c.hp();
    }

    private static void cast(Skirmish skirmish, Combatant mage, Spell spell, Combatant target) {
        assertThat(skirmish.turnOf(mage, SPEED).castSpell(spell, target)).isPresent();
    }

    private static void endTurnOf(Skirmish skirmish, Combatant c, int which) {
        skirmish.effects().endOfTurnOf(c, c.id() + ":" + which);
        skirmish.effects().turnEnds(c);
    }

    private static final Spell WARDING = new Spell("warding", "Warding", 5, Spell.CastingTime.ACTION, 90, true,
            new SpellKind.Control(Ability.WIS, Condition.RESTRAINED, 10, false, null, null));

    // ---- Power Word Kill --------------------------------------------------------------------------

    /** "If the target you choose has 100 Hit Points or fewer, it dies." Temporary Hit Points are none of them. */
    @Test
    void powerWordKillKillsAtAHundredHitPoints() {
        Combatant mage = mage(SpellCatalog.POWER_WORD_KILL);
        Combatant foe = foe("foe", at(10, 5), ALWAYS);
        foe.setHp(100);
        foe.grantTempHp(50);
        Skirmish skirmish = Skirmish.on(OPEN, mage, foe);
        cast(skirmish, mage, SpellCatalog.POWER_WORD_KILL, foe);
        assertThat(foe.dead()).isTrue();
        assertThat(skirmish.of(CombatEvent.SpellCast.class)).extracting(CombatEvent.SpellCast::taken).containsExactly(100);
    }

    /** Above that it is 12d12 Psychic damage, which defenses meet. */
    @ParameterizedTest
    @CsvSource({"NORMAL, 12, 144", "RESISTANT, 6, 72", "IMMUNE, 0, 0"})
    void powerWordKillHurtsAboveAHundred(DamageResponse response, int least, int most) {
        Combatant mage = mage(SpellCatalog.POWER_WORD_KILL);
        Combatant foe = new Combatant(foeSpec("foe", at(10, 5), ALWAYS).damageResponses(Map.of(DamageType.PSYCHIC, response)).build());
        foe.setHp(145);
        cast(Skirmish.on(OPEN, mage, foe), mage, SpellCatalog.POWER_WORD_KILL, foe);
        assertThat(145 - foe.hp()).isBetween(least, most);
    }

    /** The creature resists the damage, at most 72 of it then, so that nothing but the word's kill could end it. */
    @Test
    void powerWordKillSparesACreatureWith101() {
        Combatant mage = mage(SpellCatalog.POWER_WORD_KILL);
        Combatant foe = new Combatant(foeSpec("foe", at(10, 5), ALWAYS)
                .damageResponses(Map.of(DamageType.PSYCHIC, DamageResponse.RESISTANT)).build());
        foe.setHp(101);
        cast(Skirmish.on(OPEN, mage, foe), mage, SpellCatalog.POWER_WORD_KILL, foe);
        assertThat(101 - foe.hp()).isBetween(6, 72);
    }

    /** What is taken off the caster's damage rolls is taken off this one too. */
    @Test
    void whatComesOffADamageRollComesOffTheWord() {
        Combatant mage = mage(SpellCatalog.POWER_WORD_KILL);
        mage.effects().apply(EffectSpec.of("dragon", "Giggling", Ending.OPEN)
                .limiting(Limits.NONE.withPenalties(new Limits.Penalties(0, null, false, false, Dice.of(0, 1, 200)))), 0);
        Combatant foe = foe("foe", at(10, 5), ALWAYS);
        foe.setHp(145);
        cast(Skirmish.on(OPEN, mage, foe), mage, SpellCatalog.POWER_WORD_KILL, foe);
        assertThat(foe.hp()).isEqualTo(145);
    }

    /** A hero dies of it outright: no death saves. */
    @Test
    void aHeroDiesOfTheWordWithoutDeathSaves() {
        Combatant mage = new Combatant(foeSpec("mage", at(2, 5), NEVER).spellcasting(spellsUpTo9(SpellCatalog.POWER_WORD_KILL)).build());
        Combatant hero = new Combatant(Skirmish.spec("hero", Side.PARTY, 80, at(10, 5)).build());
        cast(Skirmish.on(OPEN, mage, hero), mage, SpellCatalog.POWER_WORD_KILL, hero);
        assertThat(hero.dead()).isTrue();
    }

    // ---- Power Word Stun --------------------------------------------------------------------------

    /** A Stunned creature keeps its Speed by the seed; one with more than 150 Hit Points loses it instead. */
    @ParameterizedTest
    @CsvSource({"150, true, 30", "151, false, 0"})
    void powerWordStunStunsUpTo150AndHaltsAbove(int hp, boolean stunned, int speed) {
        Combatant mage = mage(SpellCatalog.POWER_WORD_STUN);
        Combatant foe = foe("foe", at(10, 5), ALWAYS);
        foe.setHp(hp);
        cast(Skirmish.on(OPEN, mage, foe), mage, SpellCatalog.POWER_WORD_STUN, foe);
        assertThat(foe.hasCondition(Condition.STUNNED)).isEqualTo(stunned);
        assertThat(Conditions.effectiveSpeedFt(foe)).isEqualTo(speed);
    }

    /** The cast counts whom it reached: nobody, of a creature that cannot be Stunned. */
    @ParameterizedTest
    @CsvSource({"false, 1", "true, 0"})
    void powerWordStunCountsOnlyWhomItStuns(boolean immune, int reached) {
        Combatant mage = mage(SpellCatalog.POWER_WORD_STUN);
        Combatant foe = new Combatant(foeSpec("foe", at(10, 5), ALWAYS)
                .conditionImmunities(immune ? Set.of(Condition.STUNNED) : Set.of()).build());
        foe.setHp(100);
        Skirmish skirmish = Skirmish.on(OPEN, mage, foe);
        cast(skirmish, mage, SpellCatalog.POWER_WORD_STUN, foe);
        assertThat(skirmish.of(CombatEvent.SpellCast.class)).extracting(CombatEvent.SpellCast::targets).containsExactly(reached);
    }

    /** "Speed is 0 until the start of your next turn": the caster's next turn gives it back, the creature's own does not. */
    @Test
    void theHaltLastsUntilTheCastersNextTurn() {
        Combatant mage = mage(SpellCatalog.POWER_WORD_STUN);
        Combatant foe = foe("foe", at(10, 5), ALWAYS);
        Skirmish skirmish = Skirmish.on(OPEN, mage, foe);
        cast(skirmish, mage, SpellCatalog.POWER_WORD_STUN, foe);
        endTurnOf(skirmish, foe, 1);
        int held = Conditions.effectiveSpeedFt(foe);
        skirmish.effects().turnStarts(mage);
        assertThat(List.of(held, Conditions.effectiveSpeedFt(foe))).containsExactly(0, SPEED);
    }

    /** The stun holds while the save fails, outlives a spell of Concentration, and ends on a success. */
    @Test
    void theStunEndsOnlyByItsSave() {
        Combatant mage = mage(SpellCatalog.POWER_WORD_STUN, WARDING);
        Combatant held = foe("held", at(10, 5), NEVER);
        Combatant other = foe("other", at(11, 5), NEVER);
        held.setHp(100);
        Skirmish skirmish = Skirmish.on(OPEN, mage, held, other);
        cast(skirmish, mage, SpellCatalog.POWER_WORD_STUN, held);
        cast(skirmish, mage, WARDING, other);
        endTurnOf(skirmish, held, 1);
        endTurnOf(skirmish, held, 2);
        assertThat(held.hasCondition(Condition.STUNNED)).isTrue();

        Combatant sturdy = foe("sturdy", at(10, 5), ALWAYS);
        Combatant again = mage(SpellCatalog.POWER_WORD_STUN);
        sturdy.setHp(100);
        Skirmish next = Skirmish.on(OPEN, again, sturdy);
        cast(next, again, SpellCatalog.POWER_WORD_STUN, sturdy);
        endTurnOf(next, sturdy, 1);
        assertThat(sturdy.hasCondition(Condition.STUNNED)).isFalse();
    }

    // ---- Sunburst ---------------------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource({"-60, true, 12, 72", "60, false, 6, 36"})
    void sunburstBlindsWhoFails(int save, boolean blinded, int least, int most) {
        Combatant mage = mage(SpellCatalog.SUNBURST);
        Combatant foe = foe("foe", at(16, 5), save);
        cast(Skirmish.on(OPEN, mage, foe), mage, SpellCatalog.SUNBURST, foe);
        assertThat(foe.hasCondition(Condition.BLINDED)).isEqualTo(blinded);
        assertThat(lost(foe)).isBetween(least, most);
    }

    /** A friend of the caster's who stands in the light saves like anybody else, and is Blinded as anybody else. */
    @ParameterizedTest
    @CsvSource({"-60, true", "60, false"})
    void sunburstBlindsAFriendWhoFails(int save, boolean blinded) {
        Combatant mage = mage(SpellCatalog.SUNBURST);
        Combatant foe = foe("foe", at(16, 5), ALWAYS);
        Combatant friend = new Combatant(Skirmish.spec("friend", Side.PARTY, HP, at(17, 5))
                .saveBonuses(Map.of(Ability.CON, save)).build());
        cast(Skirmish.on(OPEN, mage, foe, friend), mage, SpellCatalog.SUNBURST, foe);
        assertThat(friend.hasCondition(Condition.BLINDED)).isEqualTo(blinded);
    }

    /** It asks for no Concentration, so the next spell that does leaves the blindness where it is. */
    @Test
    void sunburstsBlindnessOutlivesTheNextSpellOfConcentration() {
        Combatant mage = mage(SpellCatalog.SUNBURST, WARDING);
        Combatant foe = foe("foe", at(16, 5), NEVER);
        Combatant other = foe("other", at(18, 1), NEVER);
        Skirmish skirmish = Skirmish.on(OPEN, mage, foe, other);
        cast(skirmish, mage, SpellCatalog.SUNBURST, foe);
        cast(skirmish, mage, WARDING, other);
        endTurnOf(skirmish, foe, 1);
        assertThat(foe.hasCondition(Condition.BLINDED)).isTrue();
    }

    @Test
    void sunburstsBlindnessEndsOnARepeatedSave() {
        Combatant mage = mage(SpellCatalog.SUNBURST);
        Combatant foe = foe("foe", at(16, 5), NEVER);
        Skirmish skirmish = Skirmish.on(OPEN, mage, foe);
        cast(skirmish, mage, SpellCatalog.SUNBURST, foe);
        foe.effects().active().forEach(effect -> assertThat(effect.spec().repeatSave().endsOnSuccess()).isTrue());
        assertThat(foe.effects().active()).isNotEmpty();
        int hp = foe.hp();
        endTurnOf(skirmish, foe, 1);
        assertThat(foe.hp()).isEqualTo(hp);
    }

    // ---- Weird ------------------------------------------------------------------------------------

    /** "Each creature of your choice": no friend of the caster's is in it. */
    @Test
    void weirdSparesTheCastersFriends() {
        Combatant mage = mage(SpellCatalog.WEIRD);
        Combatant foe = foe("foe", at(16, 5), NEVER);
        Combatant friend = new Combatant(Skirmish.spec("friend", Side.PARTY, HP, at(17, 5)).build());
        cast(Skirmish.on(OPEN, mage, foe, friend), mage, SpellCatalog.WEIRD, foe);
        assertThat(List.of(lost(friend) > 0, friend.hasCondition(Condition.FRIGHTENED))).containsExactly(false, false);
        assertThat(lost(foe)).isBetween(10, 100);
    }

    /** "On a failed save, it takes 5d10 Psychic damage": each time, halved by whoever resists it, and never on a success. */
    @ParameterizedTest
    @CsvSource({"NORMAL, 5, 50", "RESISTANT, 2, 25"})
    void eachFailedRepeatOfWeirdHurts(DamageResponse response, int least, int most) {
        Combatant mage = mage(SpellCatalog.WEIRD);
        Combatant foe = new Combatant(foeSpec("foe", at(16, 5), NEVER).damageResponses(Map.of(DamageType.PSYCHIC, response)).build());
        Skirmish skirmish = Skirmish.on(OPEN, mage, foe);
        cast(skirmish, mage, SpellCatalog.WEIRD, foe);
        List<Integer> taken = new ArrayList<>();
        for (int turn = 1; turn <= 3; turn++) {
            int before = foe.hp();
            endTurnOf(skirmish, foe, turn);
            taken.add(before - foe.hp());
        }
        assertThat(taken).hasSize(3).allSatisfy(hurt -> assertThat(hurt).isBetween(least, most));
        assertThat(foe.hasCondition(Condition.FRIGHTENED)).isTrue();
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).extracting(CombatEvent.AbilityUse::ability)
                .containsExactly("Weird", "Weird", "Weird");
    }

    /** The spell ends on who saves, and costs nothing then. */
    @Test
    void whoSavesAgainstWeirdAgainIsFreeAndUnhurt() {
        Combatant mage = mage(SpellCatalog.WEIRD);
        Combatant foe = foe("foe", at(16, 5), ALWAYS);
        Skirmish skirmish = Skirmish.on(OPEN, mage, foe);
        SpellKind.SaveDamage weird = (SpellKind.SaveDamage) SpellCatalog.WEIRD.kind();
        skirmish.effects().apply(foe, Riders.leftBy(mage, SpellCatalog.WEIRD, weird));
        int hp = foe.hp();
        endTurnOf(skirmish, foe, 1);
        assertThat(List.of(foe.hasCondition(Condition.FRIGHTENED), foe.hp() == hp)).containsExactly(false, true);
    }

    /** Weird asks for Concentration: the next spell that does ends the fear. */
    @Test
    void weirdsFearEndsWithTheConcentration() {
        Combatant mage = mage(SpellCatalog.WEIRD, WARDING);
        Combatant foe = foe("foe", at(16, 5), NEVER);
        Combatant other = foe("other", at(18, 1), NEVER);
        Skirmish skirmish = Skirmish.on(OPEN, mage, foe, other);
        cast(skirmish, mage, SpellCatalog.WEIRD, foe);
        boolean frightened = foe.hasCondition(Condition.FRIGHTENED);
        cast(skirmish, mage, WARDING, other);
        assertThat(List.of(frightened, foe.hasCondition(Condition.FRIGHTENED))).containsExactly(true, false);
    }

    /** Who drops to 0 Hit Points by the cast is not frightened and repeats nothing. */
    @Test
    void whoFallsToTheCastKeepsNothingOfIt() {
        Combatant mage = mage(SpellCatalog.WEIRD);
        Combatant foe = foe("foe", at(16, 5), NEVER);
        foe.setHp(5);
        cast(Skirmish.on(OPEN, mage, foe), mage, SpellCatalog.WEIRD, foe);
        assertThat(foe.effects().active()).isEmpty();
    }

    /** A failure that costs the condition is worth a Legendary Resistance, whatever the damage. */
    @Test
    void aLegendaryCreatureResistsSunburstForItsBlindness() {
        Combatant mage = mage(SpellCatalog.SUNBURST);
        Combatant boss = new Combatant(foeSpec("boss", at(16, 5), NEVER)
                .features(List.of(() -> new MonsterTraits.LegendaryResistance(1))).build());
        cast(Skirmish.on(OPEN, mage, boss), mage, SpellCatalog.SUNBURST, boss);
        assertThat(boss.hasCondition(Condition.BLINDED)).isFalse();
        assertThat(lost(boss)).isBetween(6, 36);
    }

    /** Who cannot be Frightened has nothing to shake off, and pays nothing for failing to. */
    @Test
    void whoCannotBeFrightenedRepeatsNothing() {
        Combatant mage = mage(SpellCatalog.WEIRD);
        Combatant foe = new Combatant(foeSpec("foe", at(16, 5), NEVER).conditionImmunities(Set.of(Condition.FRIGHTENED)).build());
        Skirmish skirmish = Skirmish.on(OPEN, mage, foe);
        cast(skirmish, mage, SpellCatalog.WEIRD, foe);
        int hp = foe.hp();
        endTurnOf(skirmish, foe, 1);
        assertThat(foe.hp()).isEqualTo(hp);
    }

    /**
     * What a failure of a repeated save costs in damage is at stake in it: 27 on the average is more than a quarter of 100 Hit
     * Points, not of 120, and halved by whoever resists it.
     */
    @ParameterizedTest
    @CsvSource({"100, NORMAL, true", "120, NORMAL, false", "100, RESISTANT, false"})
    void theDamageOfAFailedRepeatIsAtStakeInTheSave(int left, DamageResponse response, boolean rerolls) {
        Combatant mage = mage(SpellCatalog.WEIRD);
        Combatant hero = new Combatant(foeSpec("hero", at(16, 5), NEVER)
                .damageResponses(Map.of(DamageType.PSYCHIC, response))
                .features(List.of(() -> new IndomitableFeature(17)))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.INDOMITABLE, 1))).build());
        hero.setHp(left);
        Skirmish skirmish = Skirmish.on(OPEN, mage, hero);
        skirmish.effects().apply(hero, EffectSpec.of("mage", "Gnawing", Ending.OPEN).repeating(
                new RepeatSave(Ability.WIS, 30, true, true).costing(new RepeatSave.Toll(Dice.of(5, 10), DamageType.PSYCHIC))));
        endTurnOf(skirmish, hero, 1);
        assertThat(hero.resourceCount(ResourceIds.INDOMITABLE)).isEqualTo(rerolls ? 0 : 1);
    }

    /**
     * Every save that a turn ends with is made before anything is paid for failing one: what a failure costs may drop the creature,
     * which then fails the saves of Dexterity without rolling.
     */
    @Test
    void theSavesOfATurnAreAllMadeBeforeAFailureIsPaidFor() {
        Combatant hero = new Combatant(Skirmish.spec("hero", Side.PARTY, 80, at(16, 5))
                .saveBonuses(Map.of(Ability.WIS, NEVER, Ability.DEX, ALWAYS)).build());
        hero.setHp(5);
        Skirmish skirmish = Skirmish.on(OPEN, mage(), hero);
        skirmish.effects().apply(hero, EffectSpec.of("mage", "Gnawing", Ending.OPEN).repeating(
                new RepeatSave(Ability.WIS, 30, true, true).costing(new RepeatSave.Toll(Dice.of(5, 10), DamageType.PSYCHIC))));
        skirmish.effects().apply(hero, EffectSpec.of("mage", "Rooted", Ending.OPEN, Condition.RESTRAINED)
                .repeating(new RepeatSave(Ability.DEX, 10, true, true)));
        endTurnOf(skirmish, hero, 1);
        assertThat(List.of(hero.hp() == 0, hero.hasCondition(Condition.RESTRAINED))).containsExactly(true, false);
    }

    /** Weird's fear is at stake in the repeated save as in the first one. */
    @Test
    void theRepeatedSaveAgainstWeirdIsWorthARerollForTheFear() {
        Combatant mage = mage(SpellCatalog.WEIRD);
        Combatant boss = new Combatant(foeSpec("boss", at(16, 5), NEVER)
                .features(List.of(() -> new MonsterTraits.LegendaryResistance(2))).build());
        Skirmish skirmish = Skirmish.on(OPEN, mage, boss);
        SpellKind.SaveDamage weird = (SpellKind.SaveDamage) SpellCatalog.WEIRD.kind();
        skirmish.effects().apply(boss, Riders.leftBy(mage, SpellCatalog.WEIRD, weird));
        endTurnOf(skirmish, boss, 1);
        assertThat(List.of(boss.hasCondition(Condition.FRIGHTENED), boss.hp() == HP)).containsExactly(false, true);
    }

    // ---- Befuddlement -----------------------------------------------------------------------------

    private static final Spell BOLT = SpellCatalog.FIRE_BOLT;

    private static Combatant befuddled(int save) {
        Combatant mage = mage(SpellCatalog.BEFUDDLEMENT);
        Combatant caster = new Combatant(foeSpec("caster", at(16, 5), save).spellcasting(spellsUpTo9(BOLT, SpellCatalog.HOLD_PERSON))
                .build());
        cast(Skirmish.on(OPEN, mage, caster), mage, SpellCatalog.BEFUDDLEMENT, caster);
        return caster;
    }

    /** "Can't cast spells": on a failure, and on a success not. No condition comes with it. */
    @ParameterizedTest
    @CsvSource({"-60, false", "60, true"})
    void befuddlementBarsSpells(int save, boolean casts) {
        Combatant caster = befuddled(save);
        assertThat(caster.canCastSpells()).isEqualTo(casts);
        assertThat(caster.isBarredFromSpells()).isEqualTo(!casts);
    }

    @Test
    void theBefuddledCannotCastAtAll() {
        Combatant caster = befuddled(NEVER);
        Combatant hero = new Combatant(Skirmish.spec("hero", Side.PARTY, HP, at(20, 5)).build());
        Skirmish skirmish = Skirmish.on(OPEN, caster, hero);
        assertThat(List.of(skirmish.turnOf(caster, SPEED).castSpell(BOLT, hero).isPresent(),
                skirmish.turnOf(caster, SPEED).castSpell(SpellCatalog.HOLD_PERSON, hero).isPresent())).containsExactly(false, false);
    }

    /** An attack that is a spell is one the creature has not, while it is barred; a weapon stays. */
    @Test
    void theBefuddledHaveNoAttackThatIsASpell() {
        AttackProfile zap = AttackProfile.builder("Zap", AttackKind.RANGED, 5, Skirmish.ranged("Bow", 5).damage(), DamageType.FIRE)
                .rangeFt(90).casting(new AttackProfile.Casting(SpellMark.at(1), 1)).build();
        Combatant foe = new Combatant(foeSpec("foe", at(10, 5), NEVER).attacks(List.of(Skirmish.ranged("Bow", 5), zap)).build());
        foe.effects().apply(EffectSpec.of("mage", "Befuddlement", Ending.OPEN).limiting(Limits.NONE.barringSpells()), 0);
        assertThat(foe.activeAttacks()).extracting(AttackProfile::name).containsExactly("Bow");
    }

    // ---- Hold Monster -----------------------------------------------------------------------------

    /** One creature from a level 5 slot, one more for each level above, each within the spell's range of the caster. */
    @ParameterizedTest
    @CsvSource({"5, 1", "6, 2", "7, 3"})
    void holdMonsterHoldsOneMoreForEachSlotAbove5(int slot, int held) {
        Combatant mage = mage(SpellCatalog.HOLD_MONSTER);
        List<Combatant> foes = List.of(foe("a", at(10, 5), NEVER), foe("b", at(10, 8), NEVER), foe("c", at(16, 1), NEVER),
                foe("far", at(29, 11), NEVER));
        List<Combatant> all = new ArrayList<>(List.of(mage));
        all.addAll(foes);
        Skirmish.on(OPEN, all.toArray(Combatant[]::new)).turnOf(mage, SPEED)
                .castSpell(SpellCatalog.HOLD_MONSTER, foes.getFirst(), slot, false, foes);
        assertThat(foes.stream().filter(c -> c.hasCondition(Condition.PARALYZED))).containsExactlyElementsOf(foes.subList(0, held));
    }

    @Test
    void aControlSpellWithAnAreaHasNoFurtherTargets() {
        SpellKind.Control area = new SpellKind.Control(Ability.WIS, Condition.PARALYZED, 10, true, new Area.Sphere(10, 60), null);
        assertThatIllegalArgumentException().isThrownBy(() -> area.oneMoreAbove(5));
    }
}
