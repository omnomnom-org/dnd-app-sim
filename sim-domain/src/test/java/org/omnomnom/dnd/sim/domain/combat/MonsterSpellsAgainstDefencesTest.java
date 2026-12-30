package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile.Casting;
import org.omnomnom.dnd.sim.domain.combat.Limits.Compulsion;
import org.omnomnom.dnd.sim.domain.combat.Rider.Until;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Cost;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Usage;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.EvasionFeature;
import org.omnomnom.dnd.sim.domain.content.feature.IndomitableFeature;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/** The spells of monsters against what heroes have on the turns of others: Evasion, Shield and Indomitable. */
class MonsterSpellsAgainstDefencesTest {

    private static final Grid OPEN = Grid.open(40, 12);
    private static final int SPEED = 30;
    private static final int HP = 100;
    private static final String DRAGON = "dragon";
    private static final String HERO = "hero";
    private static final String ARROW = "Arrow";
    private static final int NEVER = -60;
    private static final int ALWAYS = 60;
    private static final int RAY = 7;
    private static final int FIGHTER_LEVEL = 17;

    /** Notes the saves it is asked about. */
    private static final class Asked implements Feature {
        private final List<SavingThrow> saves = new ArrayList<>();

        @Override
        public String id() {
            return "asked";
        }

        @Override
        public Circumstances incomingSave(Combatant self, SavingThrow save) {
            saves.add(save);
            return Circumstances.NONE;
        }
    }

    private static CombatantSpec.Builder spec(int saveBonus, Feature... features) {
        return Skirmish.spec(HERO, Side.PARTY, HP, at(6, 5)).resources(List.of(ResourceSpec.longRest(ResourceIds.INDOMITABLE, 1)))
                .saveBonuses(Map.of(Ability.DEX, saveBonus, Ability.WIS, saveBonus))
                .features(List.of(features).stream().map(FeatureFactory::shared).toList());
    }

    private static Combatant hero(int saveBonus, Feature... features) {
        return new Combatant(spec(saveBonus, features).build());
    }

    private static Combatant dragon(SaveAction... actions) {
        return new Combatant(Skirmish.spec(DRAGON, Side.ENEMY, 300, at(2, 5)).saveActions(List.of(actions)).build());
    }

    private static SpellMark hurtingLater(int damage) {
        return SpellMark.at(4).hurtingLater(new ExtraDamage(Dice.of(0, 1, damage), DamageType.ACID));
    }

    /** A sphere of 40 Acid damage and 21 more at the end of the next turn of whoever fails its save. */
    private static SaveAction sphere(Ability save) {
        return new SaveAction("Sphere", Cost.ACTION, new Area.Sphere(20, 150), save, 15, Dice.of(0, 1, 40), DamageType.ACID,
                List.of(), true, false, new Usage.AtWill(), List.of(), null, hurtingLater(21));
    }

    /** The next turn of {@code c} goes by. */
    private static void nextTurnOf(Skirmish skirmish, Combatant c) {
        skirmish.effects().turnStarts(c);
        skirmish.resolvers().later().comesTo(c);
    }

    // ---- Evasion ---------------------------------------------------------------------------------

    /** "you instead take no damage if you succeed on the saving throw and only half damage if you fail": of both parts of it. */
    @ParameterizedTest
    @CsvSource({"DEX, true, false, 20, 10", "DEX, true, true, 0, 0", "WIS, true, false, 40, 21", "WIS, true, true, 20, 0",
            "DEX, false, false, 40, 21", "DEX, false, true, 20, 0"})
    void whoEvadesTakesHalfOfBothPartsOnAFailureAndNoneOnASuccess(Ability save, boolean evades, boolean succeeds, int atOnce, int later) {
        Combatant hero = evades ? hero(succeeds ? ALWAYS : NEVER, new EvasionFeature()) : hero(succeeds ? ALWAYS : NEVER);
        Combatant dragon = dragon(sphere(save));
        Skirmish skirmish = Skirmish.on(OPEN, hero, dragon);

        assertThat(skirmish.turnOf(dragon, SPEED).useSaveAction(sphere(save), hero.position())).hasValue(atOnce);
        nextTurnOf(skirmish, hero);

        assertThat(hero.hp()).isEqualTo(HP - atOnce - later);
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).extracting(CombatEvent.AbilityUse::damage)
                .isEqualTo(later == 0 ? List.of() : List.of(later));
    }

    /**
     * A sphere that a success avoids altogether is no "Dexterity saving throw to take only half damage": who evades and fails takes all
     * of both parts, and knows it.
     */
    @ParameterizedTest
    @CsvSource({"false, 61", "true, 0"})
    void evasionIsNothingAgainstASphereThatASuccessAvoids(boolean succeeds, int taken) {
        SaveAction sphere = new SaveAction("Sphere", Cost.ACTION, new Area.Sphere(20, 150), Ability.DEX, 15, Dice.of(0, 1, 40), DamageType.ACID,
                List.of(), false, false, new Usage.AtWill(), List.of(), null, hurtingLater(21));
        Asked asked = new Asked();
        Combatant hero = hero(succeeds ? ALWAYS : NEVER, asked, new EvasionFeature());
        Combatant dragon = dragon(sphere);
        Skirmish skirmish = Skirmish.on(OPEN, hero, dragon);
        skirmish.turnOf(dragon, SPEED).useSaveAction(sphere, hero.position());
        nextTurnOf(skirmish, hero);
        assertThat(hero.hp()).isEqualTo(HP - taken);
        assertThat(asked.saves).containsExactly(SavingThrow.against(Ability.DEX, 15).ofMagic(true).withDamageAtStake(61));
    }

    /** What is left of the later damage is then what the creature's defenses make of it: 21, 10, 5. */
    @Test
    void itsDefensesHalveWhatIsLeftOfTheLaterDamage() {
        Combatant hero = new Combatant(spec(NEVER, new EvasionFeature()).damageResponses(Map.of(DamageType.ACID, DamageResponse.RESISTANT)).build());
        Combatant dragon = dragon(sphere(Ability.DEX));
        Skirmish skirmish = Skirmish.on(OPEN, hero, dragon);
        skirmish.turnOf(dragon, SPEED).useSaveAction(sphere(Ability.DEX), hero.position());
        assertThat(hero.hp()).isEqualTo(HP - 10);
        nextTurnOf(skirmish, hero);
        assertThat(hero.hp()).isEqualTo(HP - 15);
    }

    /** One that was Incapacitated when the sphere burst evades none of it, also when it is free by the end of its turn, and the other way round. */
    @ParameterizedTest
    @CsvSource({"true, 61", "false, 30"})
    void whetherItEvadesIsSettledAsItSaves(boolean incapacitatedThen, int taken) {
        Combatant hero = hero(NEVER, new EvasionFeature());
        Combatant dragon = dragon(sphere(Ability.DEX));
        Skirmish skirmish = Skirmish.on(OPEN, hero, dragon);
        if (incapacitatedThen) {
            hero.addCondition(Condition.INCAPACITATED);
        }
        skirmish.turnOf(dragon, SPEED).useSaveAction(sphere(Ability.DEX), hero.position());
        if (incapacitatedThen) {
            hero.removeCondition(Condition.INCAPACITATED);
        } else {
            hero.addCondition(Condition.INCAPACITATED);
        }
        nextTurnOf(skirmish, hero);
        assertThat(hero.hp()).isEqualTo(HP - taken);
    }

    /** A shard that does 6 and bursts into 9 on a Dexterity save that avoids it all: that is no save for half, so Evasion does nothing for it. */
    private static AttackProfile shard(int attackBonus) {
        SaveAction burst = new SaveAction("Shard", Cost.NOTHING, new Area.Sphere(5, 60), Ability.DEX, 15, Dice.of(0, 1, 9), DamageType.COLD,
                List.of(), false, false, new Usage.AtWill(), List.of(), null, SpellMark.at(1));
        return AttackProfile.builder("Shard", AttackKind.RANGED, attackBonus, Dice.of(0, 1, 6), DamageType.PIERCING).rangeFt(60)
                .casting(new Casting(SpellMark.at(1), 1, false, burst)).build();
    }

    @ParameterizedTest
    @CsvSource({"true, 6", "false, 15"})
    void theBurstOfAShardIsAvoidedOrNot(boolean succeeds, int taken) {
        Combatant hero = hero(succeeds ? ALWAYS : NEVER, new EvasionFeature());
        Combatant dragon = dragon();
        assertThat(Skirmish.on(OPEN, hero, dragon).turnOf(dragon, SPEED).attack(hero, shard(20))).hasValue(taken);
    }

    // ---- what is at stake, and Indomitable -------------------------------------------------------

    /** All that a failure brings: 40 now and 21 later, half of each for who evades, and what a resistance leaves of either. */
    @ParameterizedTest
    @CsvSource({"DEX, false, false, 61", "DEX, true, false, 30", "WIS, true, false, 61", "DEX, true, true, 15", "DEX, false, true, 30"})
    void whatComesLaterIsAtStakeToo(Ability save, boolean evades, boolean resists, int atStake) {
        Asked asked = new Asked();
        CombatantSpec.Builder spec = evades ? spec(ALWAYS, asked, new EvasionFeature()) : spec(ALWAYS, asked);
        Combatant hero = new Combatant(spec.damageResponses(resists ? Map.of(DamageType.ACID, DamageResponse.RESISTANT) : Map.of()).build());
        Combatant dragon = dragon(sphere(save));
        Skirmish.on(OPEN, hero, dragon).turnOf(dragon, SPEED).useSaveAction(sphere(save), hero.position());
        assertThat(asked.saves).containsExactly(SavingThrow.against(save, 15).ofMagic(true).withDamageAtStake(atStake));
    }

    /** At 200 Hit Points a fighter bears a quarter, 50: the 40 of the sphere by themselves, and not the 61 that it comes to. */
    @ParameterizedTest
    @CsvSource({"21, 0", "10, 1"})
    void aFighterRollsAgainForWhatComesToMuchInTheEnd(int later, int left) {
        SaveAction sphere = new SaveAction("Sphere", Cost.ACTION, new Area.Sphere(20, 150), Ability.DEX, 15, Dice.of(0, 1, 40), DamageType.ACID,
                List.of(), true, false, new Usage.AtWill(), List.of(), null, hurtingLater(later));
        Combatant fighter = new Combatant(Skirmish.spec(HERO, Side.PARTY, 200, at(6, 5)).saveBonuses(Map.of(Ability.DEX, NEVER))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.INDOMITABLE, 1)))
                .features(List.of(FeatureFactory.shared(new IndomitableFeature(FIGHTER_LEVEL)))).build());
        Combatant dragon = dragon(sphere);
        Skirmish.on(OPEN, fighter, dragon).turnOf(dragon, SPEED).useSaveAction(sphere, fighter.position());
        assertThat(fighter.resourceCount(ResourceIds.INDOMITABLE)).isEqualTo(left);
    }

    private static SaveAction spellWith(Rider onFail) {
        return new SaveAction("Word", Cost.ACTION, new Area.Single(60), Ability.WIS, 15, null, null, List.of(), false, false, new Usage.AtWill(),
                List.of(onFail), null, SpellMark.at(2));
    }

    /**
     * Command gives no condition and takes the next turn, and whoever is sent away is out of the fight for a while: a fighter rolls again
     * for both. Not for a Speed that is 10 ft less, nor for a die off its damage rolls.
     */
    @ParameterizedTest
    @ValueSource(strings = {"grovel", "away", "slower", "weaker"})
    void aFighterRollsAgainForATurnAtStake(String what) {
        Limits limits = switch (what) {
            case "grovel" -> Limits.NONE.compelling(Compulsion.GROVEL);
            case "away" -> Limits.NONE.sendingAway();
            case "slower" -> Limits.NONE.withSpeed(new Limits.Speed.Slower(10));
            default -> Limits.NONE.withPenalties(new Limits.Penalties(0, null, false, false, Dice.of(1, 6)));
        };
        boolean worthIt = Set.of("grovel", "away").contains(what);
        SaveAction word = spellWith(new Rider(Set.of(), Until.END_OF_TARGET_TURN, null, limits, null, false));
        Combatant fighter = hero(NEVER, new IndomitableFeature(FIGHTER_LEVEL));
        Combatant dragon = dragon(word);
        Skirmish skirmish = Skirmish.on(OPEN, fighter, dragon);
        assertThat(skirmish.turnOf(dragon, SPEED).useSaveAction(word, fighter.position())).isPresent();
        assertThat(fighter.resourceCount(ResourceIds.INDOMITABLE)).isEqualTo(worthIt ? 0 : 1);
    }

    // ---- Shield ----------------------------------------------------------------------------------

    private static final CombatEvent.SpellCast SHIELD = new CombatEvent.SpellCast(HERO, "Shield", 1, 1, 0, 0, 0);

    /** A mage with Shield and one slot, of this Armor Class. */
    private static Combatant mage(String id, int ac) {
        return new Combatant(Skirmish.spec(id, Side.PARTY, HP, at(6, 5)).ac(ac).saveBonuses(Map.of(Ability.DEX, NEVER))
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(1, 1)), List.of(), List.of(SpellCatalog.SHIELD), false))
                .build());
    }

    /** What the first roll of the dragon's spell comes to at +20 against the hero. */
    private static int totalOf(String spell) {
        int d20 = Dice.rollD20(new LabeledRandom(Skirmish.SEED).stream(DRAGON + ":" + spell + ":" + HERO));
        assertThat(d20).isBetween(2, 19);
        return d20 + 20;
    }

    /**
     * Three rays, each with a roll of its own. The Shield goes up against the first that hits and that it turns, and stands against
     * the rays after it: of those only one that hits an Armor Class 5 higher gets through.
     */
    @Test
    void aShieldPutUpAgainstOneRayStandsAgainstTheOthers() {
        AttackProfile rays = AttackProfile.builder("Rays", AttackKind.RANGED, 0, Dice.of(0, 1, RAY), DamageType.FIRE).rangeFt(60)
                .casting(new Casting(SpellMark.at(2), 3)).build();
        int ac = 8;
        int turnedAfterTheFirst = 0;
        for (int i = 0; i < 30; i++) {
            Combatant mage = mage("mage " + i, ac);
            Combatant dragon = dragon();
            Skirmish skirmish = Skirmish.on(OPEN, mage, dragon);
            Rng d20s = new LabeledRandom(Skirmish.SEED).stream(DRAGON + ":Rays:" + mage.id());
            boolean up = false;
            int through = 0;
            for (int ray = 0; ray < 3; ray++) {
                int d20 = Dice.rollD20(d20s);
                boolean turns = d20 >= ac && d20 < ac + 5;
                turnedAfterTheFirst += up && turns ? 1 : 0;
                up |= turns;
                through += d20 >= ac && !turns ? 1 : 0;
            }

            assertThat(skirmish.turnOf(dragon, SPEED).attack(mage, rays)).hasValue(through * RAY);

            assertThat(mage.slotCount(1)).isEqualTo(up ? 0 : 1);
            assertThat(mage.effectiveAc()).isEqualTo(up ? ac + 5 : ac);
            assertThat(skirmish.of(CombatEvent.SpellCast.class)).extracting(CombatEvent.SpellCast::spell)
                    .isEqualTo(up ? List.of("Shield", "Rays") : List.of("Rays"));
        }
        assertThat(turnedAfterTheFirst).isPositive();
    }

    /** "On a miss, the arrow splashes the target with acid for half as much of the initial damage only": 5 of 11 and nothing of the 21. */
    @ParameterizedTest
    @CsvSource({"0, 5, 0", "5, 11, 21"})
    void anArrowThatAShieldTurnsDoesHalfAndNothingLater(int over, int atOnce, int later) {
        AttackProfile arrow = AttackProfile.builder(ARROW, AttackKind.RANGED, 20, Dice.of(0, 1, 11), DamageType.ACID).rangeFt(90)
                .casting(new Casting(hurtingLater(21), 1, true, null)).build();
        Combatant mage = mage(HERO, totalOf(ARROW) - over);
        Combatant dragon = dragon();
        Skirmish skirmish = Skirmish.on(OPEN, mage, dragon);

        assertThat(skirmish.turnOf(dragon, SPEED).attack(mage, arrow)).hasValue(atOnce);
        nextTurnOf(skirmish, mage);

        assertThat(mage.hp()).isEqualTo(HP - atOnce - later);
        assertThat(skirmish.of(CombatEvent.SpellCast.class)).filteredOn(SHIELD::equals).hasSize(later == 0 ? 1 : 0);
    }

    /** "Hit or miss, the shard then explodes": the Shield keeps the 6 off and not the 9. */
    @Test
    void aShardThatAShieldTurnsBurstsAllTheSame() {
        Combatant mage = mage(HERO, totalOf("Shard"));
        Combatant dragon = dragon();
        Skirmish skirmish = Skirmish.on(OPEN, mage, dragon);
        assertThat(skirmish.turnOf(dragon, SPEED).attack(mage, shard(20))).hasValue(9);
        assertThat(skirmish.of(CombatEvent.SpellCast.class)).first().isEqualTo(SHIELD);
    }
}
