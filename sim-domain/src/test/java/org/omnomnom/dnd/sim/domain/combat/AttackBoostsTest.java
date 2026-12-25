package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.melee;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.BuffBoost;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTraits;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** What a buff was worth to an attack: the Hit Points it took that would have missed without it. */
class AttackBoostsTest {

    private static final Grid OPEN = Grid.open(40, 12);
    private static final int SPEED = 30;
    private static final int DAMAGE = 7;
    private static final int DIE = 3;
    private static final String HERO = "hero";
    private static final String KNIGHT = "knight";
    private static final AttackProfile SWORD = melee("Sword", 5, DAMAGE);

    private Combatant hero;

    @BeforeEach
    void aHeroThatThePriestHasBlessed() {
        hero = Skirmish.hero(HERO, 100, at(5, 5));
        hero.applyBuff(blessing(DIE));
    }

    private static BuffSpec blessing(int amount) {
        return new BuffSpec("bless", "priest", 10, Dice.of(0, 1, amount), null, 0, false, null, false);
    }

    /** What the hero's first blow at the knight comes to without the die: no natural 1 and no Critical Hit. */
    private static int totalWithoutTheDie() {
        int d20 = Dice.rollD20(new LabeledRandom(Skirmish.SEED).stream(HERO + ":Sword:" + KNIGHT));
        assertThat(d20).isBetween(2, 19);
        return d20 + SWORD.attackBonus();
    }

    /** The knight, whose Armor Class is so much above what the blow comes to without the die. */
    private static CombatantSpec.Builder armored(int missingWithoutTheDie) {
        return Skirmish.spec(KNIGHT, Side.ENEMY, 100, at(6, 5)).ac(totalWithoutTheDie() + missingWithoutTheDie);
    }

    private static BuffBoost blessed(int taken) {
        return new BuffBoost("priest", "bless", HERO, DIE, taken);
    }

    @ParameterizedTest
    @CsvSource({"-1, 7, 0", "0, 7, 0", "1, 7, 7", "3, 7, 7", "4, 0, 0"})
    void aDieIsWorthTheBlowThatItMadeAHitAndNothingOtherwise(int missingWithoutIt, int damage, int worth) {
        Combatant knight = new Combatant(armored(missingWithoutIt).build());
        Skirmish skirmish = Skirmish.on(OPEN, hero, knight);

        assertThat(skirmish.turnOf(hero, SPEED).attack(knight, SWORD)).hasValue(damage);

        // Logged before the attack it helped, whether it hit or not.
        assertThat(skirmish.events()).hasSize(2).first().isEqualTo(blessed(worth));
        assertThat(skirmish.events().get(1)).isInstanceOf(CombatEvent.Attack.class);
    }

    @Test
    void itIsWorthTheHitPointsTakenAndNotTheDamage() {
        Combatant knight = new Combatant(armored(1).build());
        knight.setHp(2);
        knight.grantTempHp(1);
        Skirmish skirmish = Skirmish.on(OPEN, hero, knight);

        skirmish.turnOf(hero, SPEED).attack(knight, SWORD);

        assertThat(skirmish.events()).first().isEqualTo(blessed(3));
    }

    /** A d20 in the critical range hits whatever it comes to. */
    @Test
    void aCriticalHitNeedsNoDie() {
        AttackProfile keen = AttackProfile.builder("Sword", AttackKind.MELEE, 20, Dice.of(0, 1, DAMAGE), DamageType.SLASHING)
                .reachFt(5).critRange(2).build();
        Combatant knight = new Combatant(armored(1).build());
        Skirmish skirmish = Skirmish.on(OPEN, hero, knight);

        assertThat(skirmish.turnOf(hero, SPEED).attack(knight, keen)).isPresent();

        assertThat(skirmish.of(CombatEvent.Attack.class)).extracting(CombatEvent.Attack::crit).containsExactly(true);
        assertThat(skirmish.events()).first().isEqualTo(blessed(0));
    }

    /**
     * A blow at a paralyzed creature close by is a Critical Hit because it hits, and not whatever it comes to: the die that made
     * it hit made it a critical one as well, 7 and 7 again.
     */
    @ParameterizedTest
    @CsvSource({"0, 14, 0", "1, 14, 14", "4, 0, 0"})
    void aDieIsWorthTheWholeOfABlowThatIsCriticalOnlyBecauseItHit(int missingWithoutIt, int damage, int worth) {
        AttackProfile sword = AttackProfile.builder("Sword", AttackKind.MELEE, SWORD.attackBonus(), Dice.of(DAMAGE, 1, 0), DamageType.SLASHING)
                .reachFt(5).build();
        Combatant knight = new Combatant(armored(missingWithoutIt).build());
        knight.addCondition(Condition.PARALYZED);
        Skirmish skirmish = Skirmish.on(OPEN, hero, knight);

        assertThat(skirmish.turnOf(hero, SPEED).attack(knight, sword)).hasValue(damage);

        assertThat(skirmish.of(CombatEvent.Attack.class)).extracting(CombatEvent.Attack::crit).containsExactly(damage > 0);
        assertThat(skirmish.events()).first().isEqualTo(blessed(worth));
    }

    /**
     * The knight's Armor Class is met without the die, but a parry of +2 would have turned that blow: with the die the blow
     * is beyond the parry. It kills the knight, who could not have parried afterwards.
     */
    @ParameterizedTest
    @CsvSource({"0, 100, 7", "-1, 100, 7", "-2, 100, 0", "0, 5, 5"})
    void aDieThatCarriesABlowPastAParryMadeItAHit(int missingWithoutIt, int hp, int worth) {
        Combatant knight = new Combatant(armored(missingWithoutIt)
                .features(List.of(() -> new MonsterTraits.Parries(new Parry("Parry", 2, null)))).build());
        knight.setHp(hp);
        Skirmish skirmish = Skirmish.on(OPEN, hero, knight);

        assertThat(skirmish.turnOf(hero, SPEED).attack(knight, SWORD)).hasValue(DAMAGE);

        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).as("no parry").isEmpty();
        assertThat(skirmish.events()).first().isEqualTo(blessed(worth));
    }

    @Test
    void aBlowThatIsParriedAllTheSameIsWorthNothing() {
        Combatant knight = new Combatant(armored(0).features(List.of(() -> new MonsterTraits.Parries(new Parry("Parry", 4, null)))).build());
        Skirmish skirmish = Skirmish.on(OPEN, hero, knight);

        assertThat(skirmish.turnOf(hero, SPEED).attack(knight, SWORD)).hasValue(0);

        assertThat(skirmish.events()).hasSize(3).startsWith(blessed(0), CombatEvent.AbilityUse.harmless(KNIGHT, "Parry", "reaction"));
    }

    /** With two dice, each counts for itself: the smaller was not needed, the greater was. */
    @Test
    void eachOfTwoDiceIsJudgedWithTheOtherInPlace() {
        hero.applyBuff(new BuffSpec("song", "bard", 10, Dice.of(0, 1, 1), null, 0, false, null, false));
        Combatant knight = new Combatant(armored(DIE).build());
        Skirmish skirmish = Skirmish.on(OPEN, hero, knight);

        skirmish.turnOf(hero, SPEED).attack(knight, SWORD);

        assertThat(skirmish.of(BuffBoost.class)).containsExactly(blessed(DAMAGE), new BuffBoost("bard", "song", HERO, 1, 0));
    }

    /** Two rays that hit only with the die: each is worth what it took, and is logged before what it caused. */
    @Test
    void everyRayOfASpellIsJudgedForItself() {
        Spell rays = new Spell("rays", "Rays", 0, Spell.CastingTime.ACTION, 60, false,
                SpellKind.AttackDamage.of((slot, level) -> Dice.of(0, 1, DAMAGE), DamageType.FIRE).withRays(2));
        Combatant mage = new Combatant(Skirmish.spec("mage", Side.PARTY, 40, at(2, 5))
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(), List.of(rays), List.of(), false)).build());
        mage.applyBuff(blessing(100));
        Combatant frail = new Combatant(Skirmish.spec("frail", Side.ENEMY, 4, at(10, 5)).ac(60).build());
        Combatant sturdy = new Combatant(Skirmish.spec("sturdy", Side.ENEMY, 50, at(11, 5)).ac(60).build());
        Skirmish skirmish = Skirmish.on(OPEN, mage, frail, sturdy);

        assertThat(skirmish.turnOf(mage, SPEED).castSpell(rays, frail, null, false, List.of(sturdy))).hasValue(2 * DAMAGE);

        assertThat(skirmish.events()).containsExactly(
                new BuffBoost("priest", "bless", "mage", 100, 4),
                new CombatEvent.Down("frail"),
                new BuffBoost("priest", "bless", "mage", 100, DAMAGE),
                new CombatEvent.SpellCast("mage", "Rays", 0, 2, 2 * DAMAGE, 4 + DAMAGE, 0));
    }

    /** By how much the Armor Class is above what the ray comes to without the die: at 0 it hits by itself, above 3 it misses. */
    @ParameterizedTest
    @CsvSource({"-5, 7, 0", "0, 7, 0", "1, 7, 7", "3, 7, 7", "4, 0, 0"})
    void aRayIsWorthTheDieFromTheArmorClassOnThatItWouldHaveMissed(int missingWithoutIt, int damage, int worth) {
        Spell bolt = new Spell("bolt", "Bolt", 0, Spell.CastingTime.ACTION, 60, false,
                SpellKind.AttackDamage.of((slot, level) -> Dice.of(0, 1, DAMAGE), DamageType.FIRE));
        Combatant mage = new Combatant(Skirmish.spec("mage", Side.PARTY, 40, at(2, 5))
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(), List.of(bolt), List.of(), false)).build());
        mage.applyBuff(blessing(DIE));
        int d20 = Dice.rollD20(new LabeledRandom(Skirmish.SEED).stream("mage:bolt:target:atk:0"));
        assertThat(d20).isBetween(2, 19);
        Combatant target = new Combatant(Skirmish.spec("target", Side.ENEMY, 50, at(10, 5))
                .ac(d20 + mage.spellAttackBonus() + missingWithoutIt).build());
        Skirmish skirmish = Skirmish.on(OPEN, mage, target);

        assertThat(skirmish.turnOf(mage, SPEED).castSpell(bolt, target)).hasValue(damage);

        assertThat(skirmish.events()).first().isEqualTo(new BuffBoost("priest", "bless", "mage", DIE, worth));
    }

    /** The attack that Haste gives is worth what it took, whatever it would have been without Haste: there would be none. */
    @ParameterizedTest
    @CsvSource({"1, 100, 7", "1, 9, 2", "80, 100, 0"})
    void theAttackOfAHasteIsWorthWhatItTook(int ac, int hp, int worth) {
        Combatant quick = Skirmish.hero("quick", 100, at(5, 5));
        quick.applyBuff(new BuffSpec("haste", "bard", 10, null, null, 2, true, null, false));
        Combatant target = new Combatant(Skirmish.spec("target", Side.ENEMY, 100, at(6, 5)).ac(ac).build());
        target.setHp(hp);
        Skirmish skirmish = Skirmish.on(OPEN, quick, target);
        TurnApi turn = TurnActions.begin(quick, new TurnResources(SPEED, 1), skirmish.resolvers());

        turn.attack(target, SWORD);
        assertThat(skirmish.of(BuffBoost.class)).as("the Attack action is its own").isEmpty();
        turn.attack(target, SWORD);

        assertThat(skirmish.of(BuffBoost.class)).hasSize(1);
        assertThat(skirmish.events()).last().isEqualTo(new BuffBoost("bard", "haste", "quick", 1, worth));
    }

    /**
     * The knight is stone for a while, which halves the blow: that half is what the die was worth. The attacker is Poisoned, so that it
     * rolls once against it and not twice.
     */
    @Test
    void aDieIsWorthWhatStoneLeavesOfTheBlow() {
        Combatant knight = new Combatant(armored(1).build());
        Skirmish skirmish = Skirmish.on(OPEN, hero, knight);
        hero.addCondition(Condition.POISONED);
        skirmish.effects().apply(knight, EffectSpec.of("gorgon", "Petrifying Breath", new Ending.Rounds(3), Condition.PETRIFIED));

        assertThat(skirmish.turnOf(hero, SPEED).attack(knight, SWORD)).hasValue(DAMAGE / 2);

        assertThat(skirmish.of(BuffBoost.class)).containsExactly(blessed(DAMAGE / 2));
        assertThat(knight.hp()).isEqualTo(100 - DAMAGE / 2);
    }

    /** The blow kills what bursts, the burst downs the bard, and with the bard its Haste ends: the blow was a gift of Haste. */
    @Test
    void theAttackOfAHasteCountsThoughItEndedTheHaste() {
        SaveAction burst = new SaveAction("Death Burst", SaveAction.Cost.NOTHING, new Area.Emanation(5), Ability.DEX, 30,
                Dice.of(0, 1, 30), DamageType.FIRE, List.of(), true, false, new SaveAction.Usage.AtWill(), List.of(), null, null);
        Combatant mephit = new Combatant(Skirmish.spec("mephit", Side.ENEMY, 2 * DAMAGE, at(6, 5)).diesAtZero(true)
                .features(List.of(() -> new MonsterTraits.DeathBurst(burst))).build());
        Combatant quick = Skirmish.hero("quick", 100, at(5, 5));
        Combatant bard = Skirmish.hero("bard", 10, at(7, 5));
        bard.setConcentratingOn("haste");
        quick.applyBuff(new BuffSpec("haste", "bard", 10, null, null, 2, true, "bard", false));
        Skirmish skirmish = Skirmish.on(OPEN, quick, bard, mephit);
        TurnApi turn = TurnActions.begin(quick, new TurnResources(SPEED, 1), skirmish.resolvers());

        turn.attack(mephit, SWORD);
        assertThat(turn.attack(mephit, SWORD)).hasValue(DAMAGE);

        assertThat(bard.isConscious()).isFalse();
        assertThat(quick.hasBuff("haste")).isFalse();
        assertThat(skirmish.of(BuffBoost.class)).containsExactly(new BuffBoost("bard", "haste", "quick", 1, DAMAGE));
    }
}
