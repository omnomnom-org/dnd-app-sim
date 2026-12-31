package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.route;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.DeflectAttacksFeature;
import org.omnomnom.dnd.sim.domain.content.feature.UncannyDodgeFeature;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** What a rogue and a monk do with their Reaction about a hit: Uncanny Dodge and Deflect Attacks. */
class HitReactionsTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final int SPEED = 30;
    private static final int HP = 100;
    private static final String ROGUE = "rogue";
    /** The first d10 of a monk of this name is a 6. */
    private static final String MONK = "adept";
    private static final String OGRE = "ogre";
    private static final CombatEvent.AbilityUse DODGED = CombatEvent.AbilityUse.harmless(ROGUE, "Uncanny Dodge", "reaction");
    private static final CombatEvent.AbilityUse DEFLECTED = CombatEvent.AbilityUse.harmless(MONK, "Deflect Attacks", "reaction");

    private static Combatant aRogue(int hp, UnaryOperator<CombatantSpec.Builder> more) {
        return new Combatant(more.apply(Skirmish.spec(ROGUE, Side.PARTY, hp, at(6, 5)).attacks(List.of(Skirmish.melee("Rapier", 5, 4)))
                .features(List.of(UncannyDodgeFeature::new))).build());
    }

    private static Combatant aRogue() {
        return aRogue(HP, b -> b);
    }

    /** A monk of level 3 with a Dexterity of 16, or one of level 13. */
    private static Combatant aMonk(boolean deflectsEnergy) {
        return new Combatant(CombatantSpec.builder(MONK, MONK, Side.PARTY, 3, AbilityScores.of(10, 16, 10, 10, 10, 10), 1, HP).position(at(6, 5))
                .features(List.of(() -> new DeflectAttacksFeature(3, deflectsEnergy))).build());
    }

    private static Combatant anOgre(AttackProfile... attacks) {
        return Skirmish.foe(OGRE, at(5, 5), attacks);
    }

    /** One blow of the ogre's, on a turn of its own. */
    private static int blow(Skirmish skirmish, Combatant target, AttackProfile attack) {
        Combatant ogre = skirmish.ctx().roster().find(OGRE).orElseThrow();
        return skirmish.turnOf(ogre, SPEED).attack(target, attack).orElseThrow();
    }

    // ---- Uncanny Dodge -------------------------------------------------------------------------

    /** "halve the attack's damage against you (round down)": 17 is 8, and the use comes before the attack in the log. */
    @ParameterizedTest
    @CsvSource({"17, 8", "16, 8", "1, 0"})
    void aRogueTakesHalfOfTheFirstHit(int damage, int taken) {
        Combatant rogue = aRogue();
        AttackProfile club = Skirmish.melee("Club", 5, damage);
        Skirmish skirmish = Skirmish.on(OPEN, rogue, anOgre(club));

        assertThat(blow(skirmish, rogue, club)).isEqualTo(taken);

        assertThat(rogue.hp()).isEqualTo(HP - taken);
        assertThat(skirmish.events()).first().isEqualTo(DODGED);
        assertThat(skirmish.of(CombatEvent.Attack.class)).extracting(CombatEvent.Attack::hit, CombatEvent.Attack::damage, CombatEvent.Attack::taken)
                .containsExactly(tuple(true, taken, taken));
    }

    /**
     * The whole of the attack is halved once: 7 slashing and 5 fire are 12, and half of that 6, not 3 and 2. What a
     * Reaction takes off comes before the target's Vulnerability, as before its Resistance.
     */
    @Test
    void theAttackIsHalvedAsAWholeBeforeTheDefensesOfItsTarget() {
        AttackProfile brand = AttackProfile.builder("Brand", AttackKind.MELEE, 20, Dice.of(0, 1, 7), DamageType.SLASHING)
                .extraDamage(List.of(new ExtraDamage(Dice.of(0, 1, 5), DamageType.FIRE))).build();
        Combatant rogue = aRogue();
        assertThat(blow(Skirmish.on(OPEN, rogue, anOgre(brand)), rogue, brand)).isEqualTo(6);

        AttackProfile club = Skirmish.melee("Club", 5, 15);
        Combatant vulnerable = aRogue(HP, b -> b.damageResponses(Map.of(DamageType.SLASHING, DamageResponse.VULNERABLE)));
        assertThat(blow(Skirmish.on(OPEN, vulnerable, anOgre(club)), vulnerable, club)).as("half of 15 is 7, then twice").isEqualTo(14);
        Combatant immune = aRogue(HP, b -> b.damageResponses(Map.of(DamageType.SLASHING, DamageResponse.IMMUNE)));
        Skirmish harmless = Skirmish.on(OPEN, immune, anOgre(club));
        assertThat(blow(harmless, immune, club)).isZero();
        assertThat(harmless.ctx().reactions().available(immune)).as("nothing to halve").isTrue();
    }

    @Test
    void itDodgesOnceARoundAndAgainFromTheStartOfItsTurn() {
        Combatant rogue = aRogue();
        AttackProfile club = Skirmish.melee("Club", 5, 10);
        Skirmish skirmish = Skirmish.on(OPEN, rogue, anOgre(club));
        int first = blow(skirmish, rogue, club);
        int second = blow(skirmish, rogue, club);
        skirmish.ctx().reactions().startTurnOf(rogue);
        assertThat(List.of(first, second, blow(skirmish, rogue, club))).containsExactly(5, 10, 5);
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).containsExactly(DODGED, DODGED);
    }

    /** One Reaction a round, whichever comes first: who walks away from a rogue that has dodged is safe from it, and sees that. */
    @Test
    void whoHasDodgedMakesNoOpportunityAttackAndTheOtherWayRound() {
        Combatant rogue = aRogue();
        AttackProfile club = Skirmish.melee("Club", 5, 10);
        Combatant ogre = anOgre(club);
        Skirmish skirmish = Skirmish.on(OPEN, rogue, ogre);
        TurnApi turn = skirmish.turnOf(ogre, SPEED);
        assertThat(turn.threats()).hasSize(1);
        turn.attack(rogue, club);
        assertThat(turn.threats()).isEmpty();
        turn.move(route(at(5, 5), at(4, 5)));
        assertThat(skirmish.of(CombatEvent.Opportunity.class)).isEmpty();

        Combatant striking = aRogue();
        Combatant leaving = anOgre(Skirmish.melee("Pike", 10, 10));
        Skirmish second = Skirmish.on(OPEN, striking, leaving);
        TurnApi away = second.turnOf(leaving, SPEED);
        away.move(route(at(5, 5), at(4, 5)));
        assertThat(second.of(CombatEvent.Opportunity.class)).hasSize(1);
        assertThat(away.attack(striking, leaving.attacks().get(0))).as("it has struck already").hasValue(10);
    }

    @ParameterizedTest
    @EnumSource(value = Condition.class, names = {"INCAPACITATED", "STUNNED", "BLINDED"})
    void itDodgesOnlyWhatItSeesWhileItCanReact(Condition condition) {
        Combatant rogue = aRogue();
        rogue.addCondition(condition);
        AttackProfile club = Skirmish.melee("Club", 5, 10);
        Skirmish skirmish = Skirmish.on(OPEN, rogue, anOgre(club));
        assertThat(blow(skirmish, rogue, club)).isEqualTo(10);
        assertThat(skirmish.ctx().reactions().available(rogue)).isTrue();
    }

    @Test
    void itDodgesNoInvisibleAttackerAndNothingUnderAnEffectThatTakesItsReactions() {
        AttackProfile club = Skirmish.melee("Club", 5, 10);
        Combatant rogue = aRogue();
        Combatant unseen = anOgre(club);
        unseen.addCondition(Condition.INVISIBLE);
        assertThat(blow(Skirmish.on(OPEN, rogue, unseen), rogue, club)).isEqualTo(10);

        Combatant slowed = aRogue();
        slowed.applyEffect(EffectSpec.of(OGRE, "Slime", Ending.OPEN).limiting(Limits.NONE.withoutReactions()));
        assertThat(blow(Skirmish.on(OPEN, slowed, anOgre(club)), slowed, club)).isEqualTo(10);
    }

    /** The damage that is left decides what follows: 17 would down a rogue with 9 Hit Points, and 8 leave it 1. */
    @Test
    void whoDodgesTheBlowThatWouldHaveDownedItStands() {
        Combatant rogue = aRogue(9, b -> b);
        AttackProfile club = Skirmish.melee("Club", 5, 17);
        Skirmish skirmish = Skirmish.on(OPEN, rogue, anOgre(club));
        blow(skirmish, rogue, club);
        assertThat(rogue.hp()).isEqualTo(1);
        assertThat(skirmish.of(CombatEvent.Down.class)).isEmpty();
    }

    @Test
    void aCriticalHitIsHalvedLikeAnother() {
        Combatant rogue = aRogue();
        AttackProfile club = AttackProfile.builder("Club", AttackKind.MELEE, 20, Dice.of(1, 1, 9), DamageType.SLASHING).critRange(2).build();
        assertThat(blow(Skirmish.on(OPEN, rogue, anOgre(club)), rogue, club)).as("2 and 9 are 11").isEqualTo(5);
    }

    @Test
    void aMissCostsItNoReactionAndAnAreaIsNoAttackRoll() {
        Combatant rogue = aRogue(HP, b -> b.damageResponses(Map.of()));
        AttackProfile wide = AttackProfile.builder("Wide", AttackKind.MELEE, -40, Dice.of(0, 1, 10), DamageType.SLASHING).build();
        Combatant ogre = anOgre(wide);
        Skirmish skirmish = Skirmish.on(OPEN, rogue, ogre);
        assertThat(blow(skirmish, rogue, wide)).isZero();
        assertThat(skirmish.ctx().reactions().available(rogue)).isTrue();

        assertThat(skirmish.applier().deal(ogre, rogue, Damage.of(DamageType.SLASHING, 10)).damage()).isEqualTo(10);
        assertThat(skirmish.ctx().reactions().available(rogue)).isTrue();
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).isEmpty();
    }

    /** Every attack roll asks, whatever it is made as. */
    @ParameterizedTest
    @EnumSource(value = WeaponAttackResolver.Source.class, names = {"OPPORTUNITY", "LEGENDARY"})
    void anAttackOutsideTheAttackersTurnIsDodgedToo(WeaponAttackResolver.Source source) {
        Combatant rogue = aRogue();
        AttackProfile club = Skirmish.melee("Club", 5, 17);
        Combatant ogre = anOgre(club);
        Skirmish skirmish = Skirmish.on(OPEN, rogue, ogre);
        assertThat(skirmish.resolvers().weapons().resolve(ogre, rogue, club, source)).contains(new Dealt(8, 8));
        assertThat(skirmish.events()).containsExactly(DODGED);
    }

    /** Of the three rays of a spell, all of which hit, the first is dodged. */
    @Test
    void aSpellAttackIsDodgedToo() {
        Spell rays = new Spell("beams", "Beams", 0, Spell.CastingTime.ACTION, 60, false,
                SpellKind.AttackDamage.of((slot, level) -> Dice.of(0, 1, 9), DamageType.FIRE).withRays(3));
        Combatant mage = new Combatant(Skirmish.spec("mage", Side.ENEMY, HP, at(2, 5)).abilities(AbilityScores.of(10, 10, 10, 30, 10, 10))
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(), List.of(rays), List.of(), false)).build());
        Combatant rogue = aRogue();
        Skirmish skirmish = Skirmish.on(OPEN, rogue, mage);
        assertThat(skirmish.turnOf(mage, SPEED).castSpell(rays, rogue, null, false)).hasValue(4 + 9 + 9);
        assertThat(skirmish.events()).hasSize(2).first().isEqualTo(DODGED);
    }

    // ---- Deflect Attacks -----------------------------------------------------------------------

    private static int firstDeflection() {
        return Dice.rollDie(new LabeledRandom(Skirmish.SEED).stream(MONK + ":deflect"), 10);
    }

    /** "1d10 plus your Dexterity modifier and Monk level": a 6 at level 3 with +3 is 12. It never gives Hit Points. */
    @ParameterizedTest
    @CsvSource({"17, 5", "12, 0", "5, 0"})
    void aMonkOfLevel3TakesItsRollOffTheDamage(int damage, int taken) {
        assertThat(firstDeflection()).isEqualTo(6);
        Combatant monk = aMonk(false);
        AttackProfile club = Skirmish.melee("Club", 5, damage);
        Skirmish skirmish = Skirmish.on(OPEN, monk, anOgre(club));

        assertThat(blow(skirmish, monk, club)).isEqualTo(taken);

        assertThat(monk.hp()).isEqualTo(HP - taken);
        assertThat(skirmish.events()).first().isEqualTo(DEFLECTED);
        assertThat(blow(skirmish, monk, club)).as("once a round").isEqualTo(damage);
    }

    /** From 13 on it deflects any damage. Before that fire goes by it, but fire that comes with a blow is part of the total. */
    @Test
    void whatItDeflectsDependsOnTheDamageAndItsLevel() {
        AttackProfile touch = AttackProfile.builder("Touch", AttackKind.MELEE, 20, Dice.of(0, 1, 20), DamageType.FIRE).build();
        AttackProfile brand = AttackProfile.builder("Brand", AttackKind.MELEE, 20, Dice.of(0, 1, 1), DamageType.BLUDGEONING)
                .extraDamage(List.of(new ExtraDamage(Dice.of(0, 1, 19), DamageType.FIRE))).build();
        Combatant three = aMonk(false);
        Skirmish young = Skirmish.on(OPEN, three, anOgre(touch, brand));
        assertThat(blow(young, three, touch)).isEqualTo(20);
        assertThat(blow(young, three, brand)).as("the reaction was still there").isEqualTo(8);

        Combatant thirteen = aMonk(true);
        assertThat(blow(Skirmish.on(OPEN, thirteen, anOgre(touch)), thirteen, touch)).isEqualTo(8);
    }

    /** The seed asks for sight in Uncanny Dodge and not here. */
    @Test
    void aBlindedMonkDeflectsAllTheSame() {
        Combatant monk = aMonk(false);
        monk.addCondition(Condition.BLINDED);
        AttackProfile club = Skirmish.melee("Club", 5, 17);
        assertThat(blow(Skirmish.on(OPEN, monk, anOgre(club)), monk, club)).isEqualTo(5);
    }

    /** A hit of which no damage is left is a hit: what else it does comes upon the monk. */
    @Test
    void whatElseTheHitDoesIsNotDeflected() {
        AttackProfile club = AttackProfile.builder("Club", AttackKind.MELEE, 20, Dice.of(0, 1, 5), DamageType.BLUDGEONING)
                .onHit(Rider.of(Condition.PRONE, Rider.Until.OPEN)).build();
        Combatant monk = aMonk(false);
        Skirmish skirmish = Skirmish.on(OPEN, monk, anOgre(club));
        assertThat(blow(skirmish, monk, club)).isZero();
        assertThat(monk.hasCondition(Condition.PRONE)).isTrue();
        assertThat(skirmish.of(CombatEvent.Attack.class)).extracting(CombatEvent.Attack::hit).containsExactly(true);
    }

    /** And so is an opportunity attack, against a monk that walks away and deflects it and against whoever nothing can hurt. A miss is none. */
    @ParameterizedTest
    @CsvSource({"true, 20, true", "false, 20, true", "false, -40, false"})
    void anOpportunityAttackThatDoesNothingHasHit(boolean deflected, int bonus, boolean hit) {
        AttackProfile club = AttackProfile.builder("Club", AttackKind.MELEE, bonus, Dice.of(0, 1, 5), DamageType.BLUDGEONING).build();
        Combatant walker = deflected ? aMonk(false)
                : new Combatant(Skirmish.spec("walker", Side.PARTY, HP, at(6, 5)).damageResponses(Map.of(DamageType.BLUDGEONING, DamageResponse.IMMUNE)).build());
        Skirmish skirmish = Skirmish.on(OPEN, walker, anOgre(club));
        skirmish.turnOf(walker, SPEED).move(route(at(6, 5), at(7, 5)));
        assertThat(skirmish.of(CombatEvent.Opportunity.class)).containsExactly(new CombatEvent.Opportunity("ogre", walker.id(), hit, 0, 0));
    }

    /** Its features hear of the damage it takes, and of none when nothing is left of the hit. */
    @ParameterizedTest
    @CsvSource({"12, false", "13, true"})
    void aHitDeflectedWholeIsNoDamage(int damage, boolean heardOf) {
        List<DamageType> heard = new ArrayList<>();
        Feature listening = new Feature() {
            @Override
            public String id() {
                return "listening";
            }

            @Override
            public void onDamageTaken(Combatant self, DamageType type, int amount) {
                heard.add(type);
            }
        };
        Combatant monk = new Combatant(aMonk(false).spec().toBuilder()
                .features(List.of(() -> new DeflectAttacksFeature(3, false), () -> listening)).build());
        AttackProfile club = Skirmish.melee("Club", 5, damage);
        blow(Skirmish.on(OPEN, monk, anOgre(club)), monk, club);
        assertThat(heard).isEqualTo(heardOf ? List.of(DamageType.SLASHING) : List.of());
    }

    /** The d10 is drawn when the monk deflects and not otherwise, so what it is not asked about changes no later roll. */
    @ParameterizedTest
    @ValueSource(ints = {0, 1, 3})
    void nothingIsRolledForAHitItDoesNotDeflect(int others) {
        AttackProfile touch = AttackProfile.builder("Touch", AttackKind.MELEE, 20, Dice.of(0, 1, 2), DamageType.FIRE).build();
        AttackProfile club = Skirmish.melee("Club", 5, 17);
        Combatant monk = aMonk(false);
        Skirmish skirmish = Skirmish.on(OPEN, monk, anOgre(touch, club));
        for (int hit = 0; hit < others; hit++) {
            blow(skirmish, monk, touch);
        }
        assertThat(blow(skirmish, monk, club)).isEqualTo(5);
    }
}
