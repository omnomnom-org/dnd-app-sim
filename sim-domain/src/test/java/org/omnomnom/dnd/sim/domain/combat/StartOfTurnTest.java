package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.Rider.Until;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * What an effect costs its bearer at the start of each of its turns: the vrock's Spores ("While Poisoned, the target takes 5
 * (1d10) Poison damage at the start of each of its turns"), and the devils' infernal wound ("While wounded, the target loses
 * 5 (1d10) Hit Points at the start of each of its turns").
 */
class StartOfTurnTest {

    private static final Grid OPEN = Grid.open(20, 12);
    private static final String HERO = "hero";
    private static final String DEVIL = "devil";
    private static final String SPORES = "Spores";
    private static final String GLAIVE = "Infernal Glaive";
    private static final String WOUND = "infernal wound";
    private static final int NEVER = -1000;
    private static final int SPEED = 30;

    private static final Rider POISON = new Rider(Set.of(Condition.POISONED), Until.MINUTE, null,
            Limits.NONE.withOngoing(new Limits.Ongoing(flat(7), DamageType.POISON, null)), null, false);
    private static final Rider INFERNAL_WOUND = new Rider(Set.of(), Until.MINUTE, null,
            Limits.NONE.withOngoing(new Limits.Ongoing(flat(7), null, WOUND)).endingOn(Limits.EndedBy.HEALING), null, false);

    private final Combatant devil = Skirmish.foe(DEVIL, at(6, 2), Skirmish.melee("Bite", 5, 3));

    private static Dice flat(int amount) {
        return Dice.of(0, 1, amount);
    }

    private static CombatantSpec.Builder hero(int hp) {
        return Skirmish.spec(HERO, Side.PARTY, hp, at(2, 2)).saveBonuses(Map.of(Ability.CON, NEVER));
    }

    private static CombatEvent.AbilityUse cost(String name, int targets, int damage) {
        return cost(name, targets, damage, damage);
    }

    /** @param taken the Hit Points it lost by it: of the damage only what it had left */
    private static CombatEvent.AbilityUse cost(String name, int targets, int damage, int taken) {
        return new CombatEvent.AbilityUse(DEVIL, name, "none", targets, damage, taken);
    }

    private Skirmish with(Combatant hero, Rider rider, String name) {
        Skirmish skirmish = Skirmish.on(OPEN, hero, devil);
        skirmish.effects().apply(hero, rider.effect(devil, name, hero));
        return skirmish;
    }

    // ---- damage --------------------------------------------------------------------------------------

    @Test
    void poisonHurtsAtTheStartOfEachTurnOfTheOneThatHasIt() {
        Combatant hero = new Combatant(hero(40).build());
        Skirmish skirmish = with(hero, POISON, SPORES);
        skirmish.resolvers().startOfTurn().comesTo(devil);
        assertThat(hero.hp()).isEqualTo(40);
        skirmish.resolvers().startOfTurn().comesTo(hero);
        skirmish.resolvers().startOfTurn().comesTo(hero);
        assertThat(hero.hp()).isEqualTo(26);
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).containsExactly(cost(SPORES, 1, 7), cost(SPORES, 1, 7));
    }

    @Test
    void itIsRolledFromAStreamOfItsOwn() {
        Combatant hero = new Combatant(hero(400).build());
        Rider rolled = new Rider(Set.of(Condition.POISONED), Until.MINUTE, null,
                Limits.NONE.withOngoing(new Limits.Ongoing(Dice.of(6, 6), DamageType.POISON, null)), null, false);
        with(hero, rolled, SPORES).resolvers().startOfTurn().comesTo(hero);
        int expected = Dice.of(6, 6).roll(new LabeledRandom(Skirmish.SEED).stream("devil:Spores:ongoing:hero"));
        assertThat(hero.maxHp() - hero.hp()).isEqualTo(expected);
    }

    /** It is damage like any other: a resistance halves it, Temporary Hit Points go first, and it asks for concentration. */
    @Test
    void whatHelpsAgainstDamageHelpsAgainstIt() {
        Combatant dwarf = new Combatant(hero(40).damageResponses(Map.of(DamageType.POISON, DamageResponse.RESISTANT)).build());
        dwarf.grantTempHp(2);
        dwarf.setConcentratingOn("bless");
        dwarf.applyEffect(EffectSpec.of(HERO, "Bless", Ending.OPEN, Condition.DEAFENED).heldBy(HERO));
        Skirmish skirmish = with(dwarf, POISON, SPORES);
        skirmish.resolvers().startOfTurn().comesTo(dwarf);
        assertThat(dwarf.tempHp()).isZero();
        assertThat(dwarf.hp()).isEqualTo(39);
        assertThat(dwarf.concentratingOn()).isNull();
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).containsExactly(cost(SPORES, 1, 3));
    }

    @Test
    void aCreatureThatCannotBePoisonedTakesNothingOfIt() {
        Combatant golem = new Combatant(hero(40).conditionImmunities(Set.of(Condition.POISONED)).build());
        Skirmish skirmish = with(golem, POISON, SPORES);
        skirmish.resolvers().startOfTurn().comesTo(golem);
        assertThat(golem.effects().active()).isEmpty();
        assertThat(golem.hp()).isEqualTo(40);
        assertThat(skirmish.events()).isEmpty();
    }

    /** Not in the seed; the 2024 rule on effects of one name: only the most potent one applies. */
    @Test
    void ofTwoOfOneNameOnlyTheStrongerHurtsAndTwoOfDifferentNamesBothDo() {
        Combatant hero = new Combatant(hero(40).build());
        Combatant other = Skirmish.foe("other", at(7, 2));
        Rider stronger = new Rider(Set.of(Condition.POISONED), Until.MINUTE, null,
                Limits.NONE.withOngoing(new Limits.Ongoing(flat(9), DamageType.POISON, null)), null, false);
        Skirmish skirmish = Skirmish.on(OPEN, hero, devil, other);
        skirmish.effects().apply(hero, POISON.effect(devil, SPORES, hero));
        skirmish.effects().apply(hero, stronger.effect(other, SPORES, hero));
        skirmish.resolvers().startOfTurn().comesTo(hero);
        assertThat(hero.hp()).isEqualTo(31);

        skirmish.effects().apply(hero, POISON.effect(devil, "Bite", hero));
        skirmish.resolvers().startOfTurn().comesTo(hero);
        assertThat(hero.hp()).isEqualTo(15);
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).extracting(CombatEvent.AbilityUse::source, CombatEvent.AbilityUse::ability)
                .containsExactly(tuple("other", SPORES), tuple("other", SPORES), tuple(DEVIL, "Bite"));
    }

    // ---- losing Hit Points ---------------------------------------------------------------------------

    /** "Loses Hit Points" is no damage: nothing that helps against damage helps, and nothing that damage does happens. */
    @Test
    void aWoundTakesHitPointsPastEveryDefence() {
        Combatant hero = new Combatant(hero(40).damageResponses(Map.of(DamageType.NECROTIC, DamageResponse.IMMUNE)).build());
        hero.grantTempHp(10);
        hero.setConcentratingOn("bless");
        hero.applyEffect(EffectSpec.of(HERO, "Bless", Ending.OPEN, Condition.DEAFENED).heldBy(HERO));
        Skirmish skirmish = with(hero, INFERNAL_WOUND, GLAIVE);
        skirmish.effects().apply(hero, EffectSpec.of(DEVIL, "Sleep", Ending.OPEN, Condition.CHARMED).limiting(Limits.NONE.endingOnDamage()));
        skirmish.resolvers().startOfTurn().comesTo(hero);
        assertThat(hero.hp()).isEqualTo(33);
        assertThat(hero.tempHp()).isEqualTo(10);
        assertThat(hero.concentratingOn()).isEqualTo("bless");
        assertThat(hero.hasCondition(Condition.CHARMED)).isTrue();
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).containsExactly(cost(GLAIVE, 1, 7));
    }

    @Test
    void aCreatureWithAWoundGetsNoSecondOneAndMakesNoSaveAgainstIt() {
        Combatant hero = new Combatant(hero(40).build());
        AttackProfile glaive = AttackProfile.builder(GLAIVE, AttackKind.MELEE, 20, flat(1), DamageType.SLASHING).reachFt(30)
                .onHit(INFERNAL_WOUND.after(new Rider.Save(Ability.CON, 12))).build();
        Combatant bearded = new Combatant(Skirmish.spec("warden", Side.ENEMY, 50, at(4, 2)).attacks(List.of(glaive)).extraAttacks(2).build());
        Skirmish skirmish = Skirmish.on(OPEN, hero, devil, bearded);
        skirmish.effects().apply(hero, INFERNAL_WOUND.effect(devil, "Infernal Tail", hero));

        TurnApi turn = skirmish.turnOf(bearded, SPEED);
        assertThat(turn.attack(hero, glaive)).hasValue(1);
        String save = "warden:Infernal Glaive:rider:hero:save";
        assertThat(skirmish.ctx().rng().next(save)).isEqualTo(new LabeledRandom(Skirmish.SEED).next(save));
        assertThat(hero.effects().active()).singleElement().matches(wound -> wound.spec().source().equals(DEVIL));

        skirmish.effects().healByMagic(hero, hero, 5);
        assertThat(hero.effects().active()).isEmpty();
        assertThat(turn.attack(hero, glaive)).hasValue(1);
        assertThat(hero.effects().active()).singleElement().matches(wound -> wound.spec().source().equals("warden"));
    }

    /** "The wound closes ... after a spell restores Hit Points to the target." */
    @Test
    void aSpellThatHealsClosesTheWoundAndNothingElseDoes() {
        SpellcastingSpec casting = new SpellcastingSpec(
                Ability.WIS, List.of(new SpellcastingSpec.Slot(1, 4)), List.of(), List.of(SpellCatalog.CURE_WOUNDS), false);
        Combatant hero = new Combatant(hero(40).spellcasting(casting)
                .resources(List.of(ResourceSpec.longRest(ResourceIds.LAY_ON_HANDS, 5))).build());
        Skirmish skirmish = with(hero, INFERNAL_WOUND, GLAIVE);
        TurnApi turn = skirmish.turnOf(hero, SPEED);
        assertThat(turn.castSpell(SpellCatalog.CURE_WOUNDS, hero)).as("it restores nothing to a creature that lacks nothing").isPresent();
        assertThat(hero.effects().active()).hasSize(1);

        skirmish.resolvers().startOfTurn().comesTo(hero);
        assertThat(turn.layOnHands(hero)).hasValue(5);
        assertThat(hero.effects().active()).as("no spell").hasSize(1);
        assertThat(skirmish.turnOf(hero, SPEED).castSpell(SpellCatalog.CURE_WOUNDS, hero)).isPresent();
        assertThat(hero.effects().active()).isEmpty();
    }

    @Test
    void whatWaitsForAnAttackRollCannotCostAnythingAsWell() {
        Limits waiting = Limits.NONE.withNextAttack(Limits.NextAttack.OWN_WITH_DISADVANTAGE);
        Limits.Ongoing ongoing = new Limits.Ongoing(flat(1), null, null);
        assertThatThrownBy(() -> waiting.withOngoing(ongoing)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Limits.Ongoing(null, DamageType.ACID, null)).isInstanceOf(NullPointerException.class);
    }

    /** A Legendary Resistance is for conditions and for what keeps a creature from acting. */
    @Test
    void whatItCostsIsSomethingButNoLimitOfItsTurns() {
        assertThat(INFERNAL_WOUND.limits().doSomething()).isTrue();
        assertThat(INFERNAL_WOUND.limits().limitTurns()).isFalse();
        assertThat(INFERNAL_WOUND.burden().weighsMoreThanARoll()).isFalse();
        assertThat(POISON.burden().weighsMoreThanARoll()).isTrue();
    }

    // ---- in a turn -----------------------------------------------------------------------------------

    /** A fight of a creature with an effect on it and somebody who does nothing: the rounds of it, without any policy. */
    private EventLog fight(Combatant hero, Rider rider, int rounds, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(hero, devil));
        all.addAll(List.of(others));
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(OPEN, all, new LabeledRandom(3)).sink(log).build();
        fight.rollInitiative();
        hero.applyEffect(rider.effect(devil, SPORES, hero));
        for (int round = 0; round < rounds; round++) {
            fight.runRound();
        }
        return log;
    }

    /** It had Hit Points when its turn started: no death save on this turn, and no action either. */
    @Test
    void aCreatureThatDropsFromItDoesNothingOnThatTurnAndMakesItsDeathSaveOnTheNext() {
        for (Rider rider : List.of(POISON, INFERNAL_WOUND)) {
            Combatant hero = new Combatant(hero(5).build());
            EventLog log = fight(hero, rider, 1, Skirmish.hero("friend", 20, at(3, 3)));
            assertThat(log.of(CombatEvent.Down.class)).containsExactly(new CombatEvent.Down(HERO));
            assertThat(log.of(CombatEvent.DeathSave.class)).isEmpty();
            assertThat(log.of(CombatEvent.Turn.class)).extracting(CombatEvent.Turn::id).contains(DEVIL).doesNotContain(HERO);
        }
        Combatant wounded = new Combatant(hero(5).build());
        EventLog log = fight(wounded, INFERNAL_WOUND, 2, Skirmish.hero("friend", 20, at(3, 3)));
        assertThat(log.of(CombatEvent.DeathSave.class)).as("one that is down has no Hit Points to lose").hasSize(1);
        assertThat(log.of(CombatEvent.AbilityUse.class)).hasSize(1);
    }

    /** Nobody's control has cost it a turn that its own wounds have ended. */
    @Test
    void aCreatureThatDropsFromItWhileItIsParalyzedHasNoTurnLeftToBeDenied() {
        Rider venom = new Rider(Set.of(Condition.POISONED, Condition.PARALYZED), Until.MINUTE, null, POISON.limits(), null, false);
        EventLog lives = fight(new Combatant(hero(50).build()), venom, 1);
        assertThat(lives.of(CombatEvent.ControlDenied.class)).containsExactly(new CombatEvent.ControlDenied(HERO, DEVIL));
        EventLog drops = fight(new Combatant(hero(5).build()), venom, 1, Skirmish.hero("friend", 20, at(3, 3)));
        assertThat(drops.of(CombatEvent.Down.class)).containsExactly(new CombatEvent.Down(HERO));
        assertThat(drops.of(CombatEvent.ControlDenied.class)).isEmpty();
    }

    @Test
    void damageAtZeroHitPointsIsAFailedDeathSaveBesideTheOneThatIsRolled() {
        Combatant hero = new Combatant(hero(50).build());
        hero.setHp(0);
        EventLog log = fight(hero, POISON, 1, Skirmish.hero("friend", 20, at(3, 3)));
        assertThat(log.of(CombatEvent.AbilityUse.class)).containsExactly(cost(SPORES, 0, 0));
        assertThat(log.of(CombatEvent.DeathSave.class)).hasSize(2).first().isEqualTo(CombatEvent.DeathSave.failedByDamage(HERO));
    }

    @Test
    void theThirdFailureKillsAndNothingIsRolledForTheDead() {
        Combatant hero = new Combatant(hero(50).build());
        hero.setHp(0);
        hero.setDeathFailures(2);
        EventLog log = fight(hero, POISON, 1, Skirmish.hero("friend", 20, at(3, 3)));
        assertThat(hero.dead()).isTrue();
        assertThat(log.of(CombatEvent.DeathSave.class)).containsExactly(CombatEvent.DeathSave.failedByDamage(HERO));
        assertThat(log.of(CombatEvent.Death.class)).containsExactly(new CombatEvent.Death(HERO));
    }

    /** Of two poisons the first one kills: the other one has nobody left to hurt, and nothing of it is logged. */
    @Test
    void whatIsLeftOfTheTurnsCostsComesUponNobodyOnceTheFirstHasKilled() {
        Combatant hero = new Combatant(hero(50).build());
        Skirmish skirmish = with(hero, POISON, SPORES);
        skirmish.effects().apply(hero, POISON.effect(devil, "Bite", hero));
        hero.setHp(0);
        hero.setDeathFailures(2);
        skirmish.resolvers().startOfTurn().comesTo(hero);
        assertThat(hero.dead()).isTrue();
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).containsExactly(cost(SPORES, 0, 0));
    }

    /** 15 Hit Points at the start of each of its turns. */
    private record Regenerating() implements Feature {

        @Override
        public String id() {
            return "regenerating";
        }

        @Override
        public int startOfTurnHealing(Combatant self) {
            return 15;
        }
    }

    /** "Before anything else of the turn": a monster that it brings to 0 Hit Points is dead and regains nothing. */
    @Test
    void itComesBeforeRegenerationAndAfterWhatEndsAtTheStartOfTheTurn() {
        Combatant troll = new Combatant(hero(5).diesAtZero(true).features(List.of(Regenerating::new)).build());
        EventLog log = fight(troll, INFERNAL_WOUND, 1, Skirmish.hero("friend", 20, at(3, 3)));
        assertThat(troll.dead()).isTrue();
        assertThat(log.of(CombatEvent.Heal.class)).isEmpty();
        assertThat(log.of(CombatEvent.Death.class)).containsExactly(new CombatEvent.Death(HERO));

        Rider over = new Rider(Set.of(Condition.POISONED), Until.START_OF_TARGET_TURN, null, POISON.limits(), null, false);
        Combatant hero = new Combatant(hero(50).build());
        fight(hero, over, 1);
        assertThat(hero.hp()).isEqualTo(50);
    }

    /** The horned devil's tail is a save action: it hurts whoever has a wound already, and gives no second one. */
    @Test
    void anActionThatWoundsStillHurtsTheWounded() {
        SaveAction tail = new SaveAction("Infernal Tail", SaveAction.Cost.ACTION, new Area.Single(30), Ability.CON, 17, flat(10), DamageType.NECROTIC,
                List.of(), false, false, new SaveAction.Usage.AtWill(), List.of(INFERNAL_WOUND), null, null);
        Combatant horned = new Combatant(Skirmish.spec(DEVIL, Side.ENEMY, 100, at(6, 2)).saveActions(List.of(tail)).build());
        Combatant hero = new Combatant(hero(50).build());
        Skirmish skirmish = Skirmish.on(OPEN, hero, horned);
        for (int hp : new int[] {40, 30}) {
            assertThat(skirmish.turnOf(horned, SPEED).useSaveAction(tail, hero.position())).hasValue(10);
            assertThat(hero.hp()).isEqualTo(hp);
            assertThat(hero.effects().active()).hasSize(1);
        }
    }
}
