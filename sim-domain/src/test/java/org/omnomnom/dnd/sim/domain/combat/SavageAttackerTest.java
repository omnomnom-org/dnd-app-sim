package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.feature.GreatWeaponFightingFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SavageAttackerFeature;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/**
 * Savage Attacker: the weapon's own dice of the first hit of a turn are rolled twice, the second time from a stream of their
 * own, and the higher roll counts. Each number is compared with the streams it has to come from.
 */
class SavageAttackerTest {

    private static final String HERO = "hero";
    private static final String FOE = "foe";
    private static final Dice OWN = Dice.of(1, 12, 3);
    private static final Dice RIDER = Dice.of(1, 6);
    private static final int ATTACKS = 30;

    /** No die of a d20 reaches it: the attacks of the tests that count dice are no Critical Hits. */
    private static final int NEVER = 21;
    private static final AttackProfile AXE = weapon("Greataxe", NEVER);
    private static final String TAG = HERO + ":Greataxe:" + FOE;

    /** A weapon of a hero with a rider of fire: +20 to hit, so that it always does, and a Critical Hit from {@code critRange} on. */
    private static AttackProfile weapon(String name, int critRange) {
        return AttackProfile.builder(name, AttackKind.MELEE, 20, OWN, DamageType.SLASHING)
                .reachFt(5)
                .critRange(critRange)
                .extraDamage(List.of(new ExtraDamage(RIDER, DamageType.FIRE)))
                .wielding(Ability.STR, AttackProfile.Hold.IN_HAND)
                .build();
    }

    private static Combatant attacker(AttackProfile attack, FeatureFactory... features) {
        return new Combatant(Skirmish.spec(HERO, Side.PARTY, 50, at(1, 1)).attacks(List.of(attack)).extraAttacks(1).features(List.of(features)).build());
    }

    /** What the hero dealt with each of so many attacks, each on a turn of its own. */
    private static List<Integer> dealt(Combatant hero, AttackProfile attack, int attacksPerTurn) {
        Combatant foe = Skirmish.foe(FOE, at(2, 1));
        foe.takeDamage(1);
        List<Integer> dealt = new ArrayList<>();
        Skirmish fight = Skirmish.on(Grid.open(8, 8), hero, foe);
        for (int turn = 0; turn < ATTACKS; turn++) {
            hero.features().forEach(Feature::onAnyTurnStart);
            for (int i = 0; i < attacksPerTurn; i++) {
                TurnApi api = fight.turnOf(hero, 30);
                dealt.add(api.attack(foe, attack).orElseThrow());
                foe.heal(1000);
            }
        }
        return dealt;
    }

    /** Whether the next roll of the attack stream hits: everything does but a natural 1. A miss draws no damage die. */
    private static boolean hits(Rng attack) {
        return Dice.rollD20(attack) > 1;
    }

    private static Rng stream(String label) {
        return new LabeledRandom(Skirmish.SEED).stream(label);
    }

    @Test
    void theOwnDiceAreTheBetterOfTwoRollsAndEveryOtherDieIsThePlainOnes() {
        List<Integer> with = dealt(attacker(AXE, SavageAttackerFeature::new), AXE, 1);
        Rng attack = stream(TAG);
        Rng first = stream(TAG + ":dmg");
        Rng again = stream(TAG + ":dmg-again");
        List<Integer> plain = new ArrayList<>();
        List<Integer> better = new ArrayList<>();
        for (int i = 0; i < ATTACKS; i++) {
            if (!hits(attack)) {
                plain.add(0);
                better.add(0);
                continue;
            }
            int own = OWN.roll(first);
            int second = OWN.roll(again);
            int rider = RIDER.roll(first);
            plain.add(own + rider);
            better.add(Math.max(own, second) + rider);
        }

        assertThat(dealt(attacker(AXE), AXE, 1)).isEqualTo(plain);
        assertThat(with).isEqualTo(better).isNotEqualTo(plain);
    }

    @Test
    void theFloorOfGreatWeaponFightingHoldsForTheSecondRollToo() {
        AttackProfile sword = AttackProfile.builder("Greatsword", AttackKind.MELEE, 20, Dice.of(2, 6), DamageType.SLASHING)
                .reachFt(5).critRange(NEVER).wielding(Ability.STR, AttackProfile.Hold.IN_HAND).build();
        String tag = HERO + ":Greatsword:" + FOE;
        Rng attack = stream(tag);
        Rng first = stream(tag + ":dmg");
        Rng again = stream(tag + ":dmg-again");
        List<Integer> expected = new ArrayList<>();
        for (int i = 0; i < ATTACKS; i++) {
            expected.add(hits(attack) ? Math.max(Dice.of(2, 6).roll(first, 3), Dice.of(2, 6).roll(again, 3)) : 0);
        }

        assertThat(dealt(attacker(sword, GreatWeaponFightingFeature::new, SavageAttackerFeature::new), sword, 1)).isEqualTo(expected);
    }

    @Test
    void aCriticalHitRollsAllItsDiceTwice() {
        AttackProfile keen = weapon("Greataxe", 2);
        Rng first = stream(TAG + ":dmg");
        Rng again = stream(TAG + ":dmg-again");
        Rng attack = stream(TAG);
        List<Integer> expected = new ArrayList<>();
        for (int i = 0; i < ATTACKS; i++) {
            if (!hits(attack)) {
                expected.add(0);
                continue;
            }
            int own = OWN.roll(first) + OWN.withoutBonus().roll(first);
            int second = OWN.roll(again) + OWN.withoutBonus().roll(again);
            int rider = RIDER.roll(first) + RIDER.roll(first);
            expected.add(Math.max(own, second) + rider);
        }

        assertThat(dealt(attacker(keen, SavageAttackerFeature::new), keen, 1)).isEqualTo(expected);
    }

    @Test
    void onlyTheFirstHitOfATurnIsRolledTwice() {
        Rng attack = stream(TAG);
        Rng first = stream(TAG + ":dmg");
        Rng again = stream(TAG + ":dmg-again");
        List<Integer> expected = new ArrayList<>();
        for (int i = 0; i < ATTACKS; i++) {
            boolean used = false;
            for (int blow = 0; blow < 2; blow++) {
                if (!hits(attack)) {
                    expected.add(0);
                    continue;
                }
                int own = OWN.roll(first);
                if (!used) {
                    own = Math.max(own, OWN.roll(again));
                    used = true;
                }
                expected.add(own + RIDER.roll(first));
            }
        }

        assertThat(dealt(attacker(AXE, SavageAttackerFeature::new), AXE, 2)).isEqualTo(expected);
    }

    /** The hero strikes one foe twice on its turn, and the other with an opportunity attack as it walks away on its own. */
    @Test
    void anOpportunityAttackOnAnothersTurnIsAFirstHitOfItsOwn() {
        Combatant hero = new Combatant(CombatantSpec.builder(HERO, HERO, Side.PARTY, 5,
                        AbilityScores.of(10, 60, 10, 10, 10, 10), 16, 90)
                .position(at(5, 5)).attacks(List.of(AXE)).extraAttacks(1).features(List.of(SavageAttackerFeature::new)).build());
        Combatant stays = Skirmish.foe("stays", at(5, 4));
        Combatant goes = Skirmish.foe(FOE, at(5, 6));
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(Grid.open(24, 12), List.of(hero, stays, goes), new LabeledRandom(Skirmish.SEED))
                .policyFor(c -> api -> {
                    if (c == hero) {
                        api.attack(stays, AXE);
                        api.attack(stays, AXE);
                    } else if (c == goes) {
                        api.move(Skirmish.route(at(5, 6), at(5, 7), at(5, 8)));
                    }
                })
                .sink(log).build();
        fight.rollInitiative();
        fight.runRound();

        assertThat(log.of(CombatEvent.Attack.class)).extracting(CombatEvent.Attack::hit).containsExactly(true, true);
        assertThat(log.of(CombatEvent.Opportunity.class)).extracting(CombatEvent.Opportunity::hit).containsExactly(true);
        Rng first = stream(HERO + ":Greataxe:stays:dmg");
        Rng again = stream(HERO + ":Greataxe:stays:dmg-again");
        int own = OWN.roll(first);
        int onItsTurn = Math.max(own, OWN.roll(again)) + RIDER.roll(first);
        int then = OWN.roll(first) + RIDER.roll(first);
        assertThat(log.of(CombatEvent.Attack.class)).extracting(CombatEvent.Attack::damage).containsExactly(onItsTurn, then);
        Rng walking = stream(TAG + ":dmg");
        int walked = OWN.roll(walking);
        int onTheOthersTurn = Math.max(walked, OWN.roll(stream(TAG + ":dmg-again"))) + RIDER.roll(walking);
        assertThat(log.of(CombatEvent.Opportunity.class)).extracting(CombatEvent.Opportunity::damage).containsExactly(onTheOthersTurn);
    }

    /** An Unarmed Strike, a spell attack, a stat block's attack and a Beast's attacks are no weapon: they do what they do without the feat. */
    private static List<AttackProfile> noWeapons() {
        AttackProfile unarmed = weapon(WeaponInfo.UNARMED_STRIKE, NEVER);
        AttackProfile bolt = AttackProfile.builder("Fire Bolt", AttackKind.RANGED, 20, OWN, DamageType.FIRE)
                .rangeFt(120).wielding(Ability.STR, AttackProfile.Hold.IN_HAND)
                .casting(new AttackProfile.Casting(SpellMark.at(1), 1)).build();
        AttackProfile claw = AttackProfile.builder("Claw", AttackKind.MELEE, 20, OWN, DamageType.SLASHING).reachFt(5).build();
        return List.of(unarmed, bolt, claw);
    }

    @ParameterizedTest
    @MethodSource("noWeapons")
    void whatIsNoWeaponIsRolledOnce(AttackProfile attack) {
        assertThat(dealt(attacker(attack, SavageAttackerFeature::new), attack, 1)).isEqualTo(dealt(attacker(attack), attack, 1));
    }

    @Test
    void aBeastsAttacksAreRolledOnce() {
        CombatantSpec beast = Skirmish.spec("beast", Side.PARTY, 30, at(1, 1)).attacks(List.of(AXE)).build();
        Combatant druid = attacker(AXE, SavageAttackerFeature::new);
        druid.enterForm(beast);
        Combatant plain = attacker(AXE);
        plain.enterForm(beast);

        assertThat(dealt(druid, AXE, 1)).isEqualTo(dealt(plain, AXE, 1));
    }
}
