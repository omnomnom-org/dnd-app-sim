package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.build.SpeciesSheets;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesOption;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.core.Size;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** The goliath's gifts that come with a hit: Fire's Burn with spells, Frost's Chill and Hill's Tumble. */
class GiftsOfAHitTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final int SPEED = 30;
    private static final String HERO = "hero";
    private static final String FOE = "foe";
    private static final int USES = 3;
    private static final AttackProfile BLADE = Skirmish.melee("Blade", 5, 5);
    private static final AttackProfile BOW = Skirmish.ranged("Bow", 5);

    /** Two beams of 7 Force, rolled against an Armor Class of 1. */
    private static final Spell BEAMS = new Spell("beams", "Beams", 0, Spell.CastingTime.ACTION, 120, false,
            SpellKind.AttackDamage.of((slot, level) -> Dice.of(0, 1, 7), DamageType.FORCE).withRays(2));

    private static CombatantSpec.Builder base() {
        return Skirmish.spec(HERO, Side.PARTY, 50, at(6, 5)).attacks(List.of(BLADE, BOW));
    }

    private static Combatant goliath(SpeciesOption gift) {
        return new Combatant(SpeciesSheets.of(base(), gift));
    }

    private static Combatant mage(SpeciesOption gift) {
        CombatantSpec.Builder mage = base().abilities(AbilityScores.of(10, 10, 10, 30, 10, 10))
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(), List.of(), List.of(BEAMS), false));
        return new Combatant(SpeciesSheets.of(mage, gift));
    }

    private static Combatant foe() {
        return Skirmish.foe(FOE, at(5, 5));
    }

    /** A foe that does not stand beside the caster, whose rolls are then plain ones. */
    private static Combatant farFoe() {
        return Skirmish.foe(FOE, at(12, 5));
    }

    private static Combatant foeOf(Size size) {
        return new Combatant(Skirmish.spec(FOE, Side.ENEMY, 100, at(5, 5)).size(size).build());
    }

    private static Combatant foeWithA(DamageType type, DamageResponse response) {
        return new Combatant(Skirmish.spec(FOE, Side.ENEMY, 100, at(5, 5)).damageResponses(Map.of(type, response)).build());
    }

    private static int uses(Combatant hero) {
        return hero.resourceCount(ResourceIds.GIANT_ANCESTRY);
    }

    private static Skirmish hit(Combatant hero, Combatant foe, AttackProfile attack) {
        Skirmish skirmish = Skirmish.on(OPEN, hero, foe);
        skirmish.turnOf(hero, SPEED).attack(foe, attack);
        return skirmish;
    }

    private static Skirmish cast(Combatant mage, Combatant foe, long seed) {
        Skirmish skirmish = Skirmish.seeded(seed, OPEN, mage, foe);
        skirmish.turnOf(mage, SPEED).castSpell(BEAMS, foe, 0, false, List.of());
        return skirmish;
    }

    private static boolean rolls(long seed, String label, int face) {
        return Dice.rollDie(new LabeledRandom(seed).stream(label), 20) == face;
    }

    private static long seedWhereTheRays(int face) {
        String label = HERO + ":beams:" + FOE + ":atk:";
        return LongStream.range(0, 100_000).filter(seed -> rolls(seed, label + 0, face) && rolls(seed, label + 1, face))
                .findFirst().orElseThrow();
    }

    // ---- Fire's Burn and Frost's Chill ---------------------------------------------------------

    @Test
    void everyBeamThatHitsBurnsWithDiceOfItsOwn() {
        Combatant goliath = mage(SpeciesOption.FIRES_BURN);
        Combatant foe = farFoe();
        long seed = seedWhereTheRays(10);
        String label = HERO + ":beams:" + FOE + ":gift:";
        int burnt = Dice.rollDie(new LabeledRandom(seed).stream(label + 0), 10)
                + Dice.rollDie(new LabeledRandom(seed).stream(label + 1), 10);

        cast(goliath, foe, seed);

        assertThat(foe.maxHp() - foe.hp()).isEqualTo(14 + burnt);
        assertThat(uses(goliath)).isEqualTo(USES - 2);
    }

    @Test
    void aBeamThatIsACritBurnsTwice() {
        long seed = seedWhereTheRays(20);
        Combatant foe = farFoe();
        String label = HERO + ":beams:" + FOE + ":gift:";
        int burnt = 0;
        for (int ray = 0; ray < 2; ray++) {
            var stream = new LabeledRandom(seed).stream(label + ray);
            burnt += Dice.rollDie(stream, 10) + Dice.rollDie(stream, 10);
        }

        cast(mage(SpeciesOption.FIRES_BURN), foe, seed);

        // the 7 of a beam has no die
        assertThat(foe.maxHp() - foe.hp()).isEqualTo(14 + burnt);
    }

    @Test
    void aBeamThatMissesSpendsNoUse() {
        Combatant goliath = mage(SpeciesOption.FIRES_BURN);
        Combatant foe = farFoe();

        cast(goliath, foe, seedWhereTheRays(1));

        assertThat(foe.hp()).isEqualTo(foe.maxHp());
        assertThat(uses(goliath)).isEqualTo(USES);
    }

    @Test
    void aHitThatChillsDealsColdAndSlowsUntilTheGoliathsNextTurn() {
        Combatant goliath = goliath(SpeciesOption.FROSTS_CHILL);
        Combatant foe = foe();
        var damage = new LabeledRandom(Skirmish.SEED).stream(HERO + ":Blade:" + FOE + ":dmg");

        Skirmish skirmish = hit(goliath, foe, BLADE);

        assertThat(foe.maxHp() - foe.hp()).isEqualTo(5 + Dice.rollDie(damage, 6));
        assertThat(Conditions.effectiveSpeedFt(foe)).isEqualTo(20);
        skirmish.effects().turnStarts(foe);
        assertThat(Conditions.effectiveSpeedFt(foe)).isEqualTo(20);
        skirmish.effects().turnStarts(goliath);
        assertThat(Conditions.effectiveSpeedFt(foe)).isEqualTo(30);
    }

    @Test
    void twoChillsSlowNoMoreThanOne() {
        Combatant goliath = goliath(SpeciesOption.FROSTS_CHILL);
        Combatant foe = foe();

        hit(goliath, foe, BLADE);
        hit(goliath, foe, BLADE);

        assertThat(uses(goliath)).isEqualTo(USES - 2);
        assertThat(Conditions.effectiveSpeedFt(foe)).isEqualTo(20);
    }

    @Test
    void aChillingBeamSlowsToo() {
        Combatant foe = foe();

        cast(mage(SpeciesOption.FROSTS_CHILL), foe, Skirmish.SEED);

        assertThat(Conditions.effectiveSpeedFt(foe)).isEqualTo(20);
    }

    @Test
    void noChillWithoutAUseAndNoneOnATargetThatTheColdCannotHurt() {
        Combatant goliath = goliath(SpeciesOption.FROSTS_CHILL);
        Combatant immune = foeWithA(DamageType.COLD, DamageResponse.IMMUNE);

        hit(goliath, immune, BLADE);
        assertThat(Conditions.effectiveSpeedFt(immune)).isEqualTo(30);
        assertThat(uses(goliath)).isEqualTo(USES);

        goliath.spendResource(ResourceIds.GIANT_ANCESTRY, USES);
        Combatant foe = foe();
        hit(goliath, foe, BLADE);
        assertThat(Conditions.effectiveSpeedFt(foe)).isEqualTo(30);
        assertThat(foe.maxHp() - foe.hp()).isEqualTo(5);
    }

    // ---- Hill's Tumble -------------------------------------------------------------------------

    private static Combatant twoAttacks(SpeciesOption gift) {
        return new Combatant(SpeciesSheets.of(base().extraAttacks(1), gift));
    }

    @ParameterizedTest
    @CsvSource({"MEDIUM, true", "LARGE, true", "HUGE, false"})
    void aHitThatCanBeFollowedUpKnocksALargeOrSmallerCreatureProne(Size size, boolean falls) {
        Combatant goliath = twoAttacks(SpeciesOption.HILLS_TUMBLE);
        Combatant foe = foeOf(size);

        hit(goliath, foe, BLADE);

        assertThat(foe.hasCondition(Condition.PRONE)).isEqualTo(falls);
        assertThat(uses(goliath)).isEqualTo(falls ? USES - 1 : USES);
    }

    @Test
    void theLastAttackOfATurnKnocksNobodyDownWithoutAFriendBesideIt() {
        Combatant goliath = goliath(SpeciesOption.HILLS_TUMBLE);
        Combatant foe = foe();

        hit(goliath, foe, BLADE);

        assertThat(foe.hasCondition(Condition.PRONE)).isFalse();
        assertThat(uses(goliath)).isEqualTo(USES);
    }

    @Test
    void theLastAttackOfATurnKnocksDownWhenAFriendStandsBesideTheTarget() {
        Combatant goliath = goliath(SpeciesOption.HILLS_TUMBLE);
        Combatant foe = foe();
        Combatant friend = Skirmish.hero("friend", 20, at(4, 5));

        Skirmish.on(OPEN, goliath, friend, foe).turnOf(goliath, SPEED).attack(foe, BLADE);

        assertThat(foe.hasCondition(Condition.PRONE)).isTrue();
    }

    @Test
    void theLastAttackOfAnActionKnocksDownWithAnActionSurgeStillToCome() {
        Combatant goliath = new Combatant(SpeciesSheets.of(
                base().resources(List.of(new ResourceSpec(ResourceIds.ACTION_SURGE, 1, Recharge.FULL, Recharge.FULL))),
                SpeciesOption.HILLS_TUMBLE));
        Combatant foe = foe();

        hit(goliath, foe, BLADE);

        assertThat(goliath.resourceCount(ResourceIds.ACTION_SURGE)).isOne();
        assertThat(foe.hasCondition(Condition.PRONE)).isTrue();
        assertThat(uses(goliath)).isEqualTo(USES - 1);
    }

    @Test
    void anArrowKnocksNobodyDown() {
        Combatant goliath = twoAttacks(SpeciesOption.HILLS_TUMBLE);
        Combatant foe = foe();

        hit(goliath, foe, BOW);

        assertThat(foe.hasCondition(Condition.PRONE)).isFalse();
        assertThat(uses(goliath)).isEqualTo(USES);
    }

    @Test
    void aBladeThatDoesNotHurtKnocksNobodyDown() {
        Combatant goliath = twoAttacks(SpeciesOption.HILLS_TUMBLE);
        Combatant foe = foeWithA(DamageType.SLASHING, DamageResponse.IMMUNE);

        hit(goliath, foe, BLADE);

        assertThat(foe.hasCondition(Condition.PRONE)).isFalse();
        assertThat(uses(goliath)).isEqualTo(USES);
    }

    @Test
    void noUseIsSpentOnACreatureThatLiesAlreadyOrCannot() {
        Combatant goliath = twoAttacks(SpeciesOption.HILLS_TUMBLE);
        Combatant foe = foe();
        hit(goliath, foe, BLADE);
        hit(goliath, foe, BLADE);
        assertThat(uses(goliath)).isEqualTo(USES - 1);

        Combatant steady = new Combatant(
                Skirmish.spec(FOE, Side.ENEMY, 100, at(5, 5)).conditionImmunities(java.util.Set.of(Condition.PRONE)).build());
        hit(goliath, steady, BLADE);
        assertThat(uses(goliath)).isEqualTo(USES - 1);
    }

    @ParameterizedTest
    @EnumSource(names = {"HILLS_TUMBLE", "FROSTS_CHILL", "FIRES_BURN"})
    void theGiftsRestInTheFormOfABeast(SpeciesOption gift) {
        Combatant goliath = twoAttacks(gift);
        goliath.enterForm(Skirmish.spec("cat", Side.PARTY, 20, at(1, 1)).build());
        Combatant foe = foe();
        foe.setHp(50);

        hit(goliath, foe, BLADE);

        assertThat(foe.hp()).isEqualTo(45);
        assertThat(uses(goliath)).isEqualTo(USES);
        assertThat(foe.hasCondition(Condition.PRONE)).isFalse();
    }

    @Test
    void anOpportunityAttackKnocksDownOnlyWithAFriendBeside() {
        Combatant alone = twoAttacks(SpeciesOption.HILLS_TUMBLE);
        Combatant foe = foe();
        Skirmish skirmish = Skirmish.on(OPEN, alone, foe);
        skirmish.resolvers().weapons().blow(alone, foe, BLADE, WeaponAttackResolver.Source.OPPORTUNITY);
        assertThat(foe.hasCondition(Condition.PRONE)).isFalse();

        Combatant friend = Skirmish.hero("friend", 20, at(4, 5));
        Combatant other = foe();
        Skirmish.on(OPEN, alone, friend, other).resolvers().weapons()
                .blow(alone, other, BLADE, WeaponAttackResolver.Source.OPPORTUNITY);
        assertThat(other.hasCondition(Condition.PRONE)).isTrue();
    }
}
