package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.content.feature.RageFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RelentlessRageFeature;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTraits;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/** Relentless Rage: a raging barbarian of level 11 that would drop to 0 Hit Points has 22 after a Constitution save. */
class RelentlessRageTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final int SPEED = 30;
    private static final int ALWAYS = 200;
    private static final int NEVER = -200;
    private static final int MAX = 100;
    private static final String HERO = "hero";
    private static final CombatEvent.AbilityUse RELENTLESS = CombatEvent.AbilityUse.harmless(HERO, "Relentless Rage", "none");

    private final RageFeature rage = new RageFeature(3, false);
    private final List<SavingThrow> asked = new ArrayList<>();

    /** Notes the saves it is asked about. */
    private final class Asked implements Feature {
        @Override
        public String id() {
            return "asked";
        }

        @Override
        public Circumstances incomingSave(Combatant self, SavingThrow save) {
            asked.add(save);
            return Circumstances.NONE;
        }
    }

    private Combatant barbarian(int hp, int save, boolean raging) {
        Combatant barbarian = new Combatant(Skirmish.spec(HERO, Side.PARTY, MAX, at(6, 5)).saveBonuses(Map.of(Ability.CON, save))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.RAGE, 5),
                        new ResourceSpec(ResourceIds.RELENTLESS_RAGE, ResourceIds.RELENTLESS_RAGE_USES, Recharge.FULL, Recharge.FULL)))
                .features(List.of(() -> rage, () -> new RelentlessRageFeature(11), Asked::new)).build());
        barbarian.setHp(hp);
        if (raging) {
            rage.startAsBonusAction(barbarian);
        }
        return barbarian;
    }

    /** One blow of cold, which Rage does not halve. */
    private static Skirmish struck(Combatant barbarian, int damage) {
        AttackProfile fist = AttackProfile.builder("Fist", AttackKind.MELEE, 20, Dice.of(0, 1, damage), DamageType.COLD).build();
        Combatant giant = Skirmish.foe("giant", at(5, 5), fist);
        Skirmish skirmish = Skirmish.on(OPEN, barbarian, giant);
        assertThat(skirmish.turnOf(giant, SPEED).attack(barbarian, fist)).hasValue(damage);
        return skirmish;
    }

    /** What it took and what it has then add up: the blow leaves it one Hit Point, from which it rises to 22. */
    @Test
    void itStandsAtTwiceItsLevel() {
        Combatant barbarian = barbarian(10, ALWAYS, true);
        Skirmish skirmish = struck(barbarian, 30);
        assertThat(barbarian.hp()).isEqualTo(22);
        assertThat(rage.isRaging()).isTrue();
        List<CombatEvent> events = new ArrayList<>(skirmish.events());
        assertThat(events).hasSize(3).endsWith(RELENTLESS, new CombatEvent.Heal(HERO, HERO, 21));
        assertThat(skirmish.of(CombatEvent.Attack.class)).extracting(CombatEvent.Attack::damage, CombatEvent.Attack::taken)
                .containsExactly(tuple(30, 9));
    }

    @Test
    void aFailedSaveDropsIt() {
        Combatant barbarian = barbarian(10, NEVER, true);
        Skirmish skirmish = struck(barbarian, 30);
        assertThat(barbarian.isDying()).isTrue();
        assertThat(rage.isRaging()).isFalse();
        assertThat(skirmish.events()).endsWith(RELENTLESS, new CombatEvent.Down(HERO));
    }

    /** "Each time you use this feature after the first, the DC increases by 5. When you finish a Short or Long Rest, the DC resets to 10." */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void theDcRisesByFiveUntilARest(boolean shortRest) {
        Combatant barbarian = barbarian(10, ALWAYS, true);
        for (int blow = 0; blow < 3; blow++) {
            struck(barbarian, 60);
            barbarian.setHp(10);
        }
        if (shortRest) {
            barbarian.shortRest();
        } else {
            barbarian.longRest();
        }
        barbarian.setHp(10);
        rage.startAsBonusAction(barbarian);
        struck(barbarian, 60);
        assertThat(asked).extracting(SavingThrow::ability, SavingThrow::dc).containsExactly(
                tuple(Ability.CON, 10), tuple(Ability.CON, 15),
                tuple(Ability.CON, 20), tuple(Ability.CON, 10));
    }

    @Test
    void withoutItsRageAndWhileItStaysUpItIsAskedNothing() {
        Combatant calm = barbarian(10, ALWAYS, false);
        assertThat(struck(calm, 30).of(CombatEvent.Down.class)).hasSize(1);
        Combatant raging = barbarian(31, ALWAYS, true);
        assertThat(struck(raging, 30).of(CombatEvent.AbilityUse.class)).isEmpty();
        assertThat(raging.hp()).isEqualTo(1);
        assertThat(asked).isEmpty();
        assertThat(raging.resourceSpent(ResourceIds.RELENTLESS_RAGE)).isZero();
    }

    /** "and don't die outright": what is left of the damage at 0 Hit Points comes to its Hit Point maximum. */
    @ParameterizedTest
    @CsvSource({"10, 0, 200, true", "10, 0, 110, true", "10, 0, 109, false", "10, 5, 115, true", "10, 5, 114, false"})
    void whatKillsOutrightKills(int hp, int temporary, int damage, boolean dies) {
        Combatant barbarian = barbarian(hp, ALWAYS, true);
        barbarian.grantTempHp(temporary);
        Skirmish skirmish = struck(barbarian, damage);
        assertThat(barbarian.dead()).isEqualTo(dies);
        assertThat(barbarian.hp()).isEqualTo(dies ? 0 : 22);
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).hasSize(dies ? 0 : 1);
    }

    /** Hit Points that a wound costs it are no damage, and never kill outright; and what keeps it from healing does not hold it down. */
    @ParameterizedTest
    @CsvSource({"9, 1, 0", "10, 22, 1", "500, 22, 1"})
    void aWoundThatWouldDropItIsStoodAgainstToo(int lost, int left, int uses) {
        Combatant barbarian = barbarian(10, ALWAYS, true);
        barbarian.applyEffect(EffectSpec.of("devil", "Sting", Ending.OPEN).limiting(Limits.NONE.withoutHealing()));
        Skirmish skirmish = Skirmish.on(OPEN, barbarian);
        assertThat(skirmish.applier().drain(barbarian, barbarian, lost).taken()).isEqualTo(9);
        assertThat(barbarian.hp()).isEqualTo(left);
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).hasSize(uses);
    }

    /** "If damage reduces the zombie to 0 Hit Points": a wound that costs it Hit Points is no damage. */
    @Test
    void aZombieIsAskedOnlyOfDamage() {
        Combatant zombie = new Combatant(Skirmish.spec("zombie", Side.ENEMY, 22, at(6, 5)).diesAtZero(true)
                .saveBonuses(Map.of(Ability.CON, ALWAYS)).features(List.of(MonsterTraits.UndeadFortitude::new)).build());
        Skirmish skirmish = Skirmish.on(OPEN, zombie);
        skirmish.applier().drain(zombie, zombie, 30);
        assertThat(zombie.dead()).isTrue();
    }

    @Test
    void theDamageOfABreathIsStoodAgainstToo() {
        Combatant barbarian = barbarian(10, ALWAYS, true);
        Skirmish skirmish = Skirmish.on(OPEN, barbarian);
        assertThat(skirmish.applier().deal(barbarian, barbarian, Damage.of(DamageType.COLD, 40))).isEqualTo(new Dealt(40, 9));
        assertThat(barbarian.hp()).isEqualTo(22);
    }
}
