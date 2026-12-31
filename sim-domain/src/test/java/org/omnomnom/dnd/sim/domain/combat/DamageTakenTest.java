package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.foe;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.melee;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.route;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTraits;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/** What the events say the damage took away, beside what it was: the Hit Points a creature lost, temporary ones included. */
class DamageTakenTest {

    private static final Grid OPEN = Grid.open(40, 12);
    private static final int SPEED = 30;
    private static final int BLOW = 30;
    private static final AttackProfile MAUL = melee("Maul", 5, BLOW);

    /** Everybody in it fails the save (DC 10 against -20), and the damage is 30 to each. */
    private static final Spell BLAST = new Spell("blast", "Blast", 1, Spell.CastingTime.ACTION, 60, false,
            SpellKind.SaveDamage.of(Ability.DEX, (slot, level) -> Dice.of(0, 1, BLOW), DamageType.FIRE, SpellKind.OnSuccess.HALF).over(new Area.Sphere(20, 60)));
    /** Three rays of 30 at one creature after the other. */
    private static final Spell RAYS = new Spell("rays", "Rays", 1, Spell.CastingTime.ACTION, 60, false,
            SpellKind.AttackDamage.of((slot, level) -> Dice.of(0, 1, BLOW), DamageType.FIRE).withRays(3));

    private static CombatantSpec.Builder victim(String id, int hp, int x) {
        return Skirmish.spec(id, Side.ENEMY, hp, at(x, 5)).saveBonuses(Map.of(Ability.DEX, -20));
    }

    private static Combatant mage() {
        return new Combatant(Skirmish.spec("mage", Side.PARTY, 40, at(2, 5)).abilities(AbilityScores.of(10, 10, 10, 30, 10, 10))
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(1, 3)), List.of(), List.of(BLAST, RAYS), false))
                .build());
    }

    @ParameterizedTest
    @CsvSource({"4, 0, 4", "4, 3, 7", "4, 40, 30", "29, 1, 30", "30, 0, 30", "31, 0, 30", "100, 10, 30"})
    void aBlowTakesNoMoreThanTheTargetHas(int hp, int tempHp, int taken) {
        Combatant attacker = Skirmish.hero("hero", 40, at(5, 5));
        Combatant target = new Combatant(victim("target", 100, 6).build());
        target.setHp(hp);
        target.grantTempHp(tempHp);
        Skirmish skirmish = Skirmish.on(OPEN, attacker, target);

        assertThat(skirmish.turnOf(attacker, SPEED).attack(target, MAUL)).as("what a policy is told").hasValue(BLOW);

        assertThat(skirmish.of(CombatEvent.Attack.class))
                .extracting(CombatEvent.Attack::damage, CombatEvent.Attack::taken).containsExactly(tuple(BLOW, taken));
        assertThat(hp + tempHp - target.hp() - target.tempHp()).isEqualTo(taken);
    }

    @ParameterizedTest
    @CsvSource({"RESISTANT, 100, 15, 15", "RESISTANT, 4, 15, 4", "VULNERABLE, 100, 60, 60", "VULNERABLE, 40, 60, 40", "IMMUNE, 100, 0, 0"})
    void theTargetsDefensesComeFirst(DamageResponse response, int hp, int damage, int taken) {
        Combatant attacker = Skirmish.hero("hero", 40, at(5, 5));
        Combatant target = new Combatant(victim("target", hp, 6).damageResponses(Map.of(DamageType.SLASHING, response)).build());
        Skirmish skirmish = Skirmish.on(OPEN, attacker, target);

        skirmish.turnOf(attacker, SPEED).attack(target, MAUL);

        assertThat(skirmish.of(CombatEvent.Attack.class))
                .extracting(CombatEvent.Attack::damage, CombatEvent.Attack::taken).containsExactly(tuple(damage, taken));
    }

    @Test
    void aMissTakesNothing() {
        Combatant attacker = Skirmish.hero("hero", 40, at(5, 5));
        Combatant target = new Combatant(victim("target", 100, 6).ac(60).build());
        Skirmish skirmish = Skirmish.on(OPEN, attacker, target);

        skirmish.turnOf(attacker, SPEED).attack(target, MAUL);

        CombatEvent.Attack miss = skirmish.of(CombatEvent.Attack.class).get(0);
        assertThat(miss.hit()).isFalse();
        assertThat(List.of(miss.damage(), miss.taken())).containsOnly(0);
    }

    @Test
    void aSpellOnThreeCreaturesTakesWhatEachOfThemLoses() {
        Combatant mage = mage();
        Combatant frail = new Combatant(victim("frail", 4, 10).build());
        Combatant warded = new Combatant(victim("warded", 10, 11).build());
        warded.grantTempHp(5);
        Combatant sturdy = new Combatant(victim("sturdy", 100, 12).build());
        Skirmish skirmish = Skirmish.on(OPEN, mage, frail, warded, sturdy);

        assertThat(skirmish.turnOf(mage, SPEED).castSpell(BLAST, frail, 1, false)).hasValue(3 * BLOW);

        assertThat(skirmish.of(CombatEvent.SpellCast.class)).containsExactly(
                new CombatEvent.SpellCast("mage", "Blast", 1, 3, 3 * BLOW, 4 + 15 + BLOW, 0));
    }

    @Test
    void theRaysOfASpellTakeWhatEachOfThemDoes() {
        Combatant mage = mage();
        Combatant first = new Combatant(victim("first", 4, 10).build());
        Combatant second = new Combatant(victim("second", BLOW + 1, 11).build());
        Skirmish skirmish = Skirmish.on(OPEN, mage, first, second);

        skirmish.turnOf(mage, SPEED).castSpell(RAYS, first, 1, false, List.of(second));

        assertThat(second.isConscious()).isFalse();
        assertThat(skirmish.of(CombatEvent.SpellCast.class)).containsExactly(
                new CombatEvent.SpellCast("mage", "Rays", 1, 2, 3 * BLOW, 4 + BLOW + 1, 0));
    }

    /** Whom an area catches at 0 Hit Points loses none: what it takes is in neither figure. */
    @Test
    void theFallenLoseNothing() {
        Combatant mage = mage();
        Combatant fallen = new Combatant(victim("fallen", 50, 10).build());
        fallen.takeDamage(50);
        Combatant standing = new Combatant(victim("standing", 50, 11).build());
        Skirmish skirmish = Skirmish.on(OPEN, mage, fallen, standing);

        skirmish.turnOf(mage, SPEED).castSpell(BLAST, standing, 1, false);

        assertThat(fallen.deathFailures()).isEqualTo(1);
        assertThat(skirmish.of(CombatEvent.SpellCast.class)).containsExactly(new CombatEvent.SpellCast("mage", "Blast", 1, 1, BLOW, BLOW, 0));
    }

    @Test
    void anOpportunityAttackTakesNoMoreThanTheMoverHas() {
        Combatant mover = Skirmish.hero("mover", 100, at(6, 5));
        mover.setHp(4);
        Skirmish skirmish = Skirmish.on(OPEN, mover, foe("guard", at(5, 5), MAUL));

        skirmish.turnOf(mover, SPEED).move(route(at(6, 5), at(7, 5)));

        assertThat(skirmish.of(CombatEvent.Opportunity.class)).containsExactly(new CombatEvent.Opportunity("guard", "mover", true, BLOW, 4));
    }

    // ---- what comes at the start of a turn, and stone --------------------------------------------------

    /**
     * 30 Poison damage at the start of its turn, or 30 Hit Points lost: the damage is what is left of it after the defenses, and it takes
     * the temporary Hit Points first. What a creature loses without damage passes them, and what it had is all it was dealt.
     */
    @ParameterizedTest
    @CsvSource({"POISON, 100, 10, 30, 30", "POISON, 4, 3, 30, 7", "POISON, 0, 0, 0, 0", ", 100, 10, 30, 30", ", 4, 3, 4, 4"})
    void whatAnEffectCostsAtTheStartOfATurnTakesNoMoreThanItsBearerHas(DamageType type, int hp, int tempHp, int damage, int taken) {
        Combatant devil = foe("devil", at(6, 5));
        Combatant hero = Skirmish.hero("hero", 200, at(5, 5));
        hero.setHp(hp);
        hero.grantTempHp(tempHp);
        Skirmish skirmish = Skirmish.on(OPEN, hero, devil);
        skirmish.effects().apply(hero, EffectSpec.of("devil", "Spores", Ending.OPEN)
                .limiting(Limits.NONE.withOngoing(new Limits.Ongoing(Dice.of(0, 1, BLOW), type, null))));

        skirmish.resolvers().startOfTurn().comesTo(hero);

        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).containsExactly(
                new CombatEvent.AbilityUse("devil", "Spores", "none", hp > 0 ? 1 : 0, damage, taken));
        assertThat(hp + tempHp - hero.hp() - hero.tempHp()).isEqualTo(taken);
        assertThat(hero.tempHp()).isEqualTo(type == null ? tempHp : Math.max(0, tempHp - BLOW));
    }

    /** No monster of the seed has an aura that hurts at the start of a turn; one that did would say what it took like a breath. */
    @ParameterizedTest
    @CsvSource({"100, 0, 30", "4, 3, 7"})
    void anAuraTakesNoMoreThanWhoeverStartsItsTurnThereHas(int hp, int tempHp, int taken) {
        SaveAction heat = new SaveAction("Heat", SaveAction.Cost.NOTHING, new Area.Emanation(10), Ability.DEX, 30, Dice.of(0, 1, BLOW), DamageType.FIRE,
                List.of(), true, false, new SaveAction.Usage.AtWill(), List.of(), null, null);
        Combatant elemental = new Combatant(victim("elemental", 100, 6).features(List.of(() -> new MonsterTraits.Emanates(heat, false))).build());
        Combatant hero = Skirmish.hero("hero", 100, at(5, 5));
        hero.setHp(hp);
        hero.grantTempHp(tempHp);
        Skirmish skirmish = Skirmish.on(OPEN, hero, elemental);

        skirmish.resolvers().startOfTurn().comesTo(hero);

        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).containsExactly(
                new CombatEvent.AbilityUse("elemental", "Heat", "none", 1, BLOW, taken));
    }

    private static EffectSpec stone(Ending ending) {
        return EffectSpec.of("gorgon", "Petrifying Breath", ending, Condition.PETRIFIED);
    }

    /** Stone halves the 30, and then it takes what is there. Nothing hits an area's stone twice: it is one of nobody's targets. */
    @ParameterizedTest
    @CsvSource({"100, 0, 15", "4, 3, 7"})
    void anAreaTakesFromACreatureOfStoneWhatItsResistanceLeaves(int hp, int tempHp, int taken) {
        Combatant mage = mage();
        Combatant statue = new Combatant(victim("statue", 100, 10).build());
        statue.setHp(hp);
        statue.grantTempHp(tempHp);
        Combatant standing = new Combatant(victim("standing", 100, 11).build());
        Skirmish skirmish = Skirmish.on(OPEN, mage, statue, standing);
        skirmish.effects().apply(statue, stone(Ending.OPEN));

        skirmish.turnOf(mage, SPEED).castSpell(BLAST, standing, 1, false);

        assertThat(skirmish.of(CombatEvent.SpellCast.class)).containsExactly(
                new CombatEvent.SpellCast("mage", "Blast", 1, 1, BLOW + BLOW / 2, BLOW + taken, 0));
        assertThat(hp + tempHp - statue.hp() - statue.tempHp()).isEqualTo(taken);
    }

    /** Whoever will be flesh again is still attacked, and stone is what it is until then. */
    @ParameterizedTest
    @CsvSource({"100, 15", "4, 4"})
    void aBlowAtACreatureThatIsStoneForAWhileIsHalvedToo(int hp, int taken) {
        Combatant attacker = Skirmish.hero("hero", 40, at(5, 5));
        Combatant statue = new Combatant(victim("statue", 100, 6).build());
        statue.setHp(hp);
        Skirmish skirmish = Skirmish.on(OPEN, attacker, statue);
        skirmish.effects().apply(statue, stone(new Ending.Rounds(3)));

        skirmish.turnOf(attacker, SPEED).attack(statue, MAUL);

        assertThat(skirmish.of(CombatEvent.Attack.class))
                .extracting(CombatEvent.Attack::damage, CombatEvent.Attack::taken).containsExactly(tuple(BLOW / 2, taken));
    }

    /** Nobody who reads a log has an exception to learn: no kind of event tells the damage without what it took. */
    @Test
    void everyEventWithADamageHasWhatItTookBesideIt() {
        List<List<String>> withADamage = Arrays.stream(CombatEvent.class.getPermittedSubclasses())
                .map(kind -> Arrays.stream(kind.getRecordComponents()).map(RecordComponent::getName).toList())
                .filter(names -> names.contains("damage")).toList();
        assertThat(withADamage).hasSize(6).allMatch(names -> names.contains("taken"));
    }

    /** An attack between other creatures' turns: 30 damage and what it took, and nothing of either when it misses. */
    @ParameterizedTest
    @CsvSource({"10, 100, 0, 30, 30", "10, 4, 0, 30, 4", "10, 20, 5, 30, 25", "60, 100, 0, 0, 0"})
    void aLegendaryAttackTakesNoMoreThanTheTargetHas(int ac, int hp, int tempHp, int damage, int taken) {
        Combatant boss = new Combatant(victim("boss", 300, 6).attacks(List.of(MAUL)).legendaryActions(1)
                .legendaryOptions(List.of(new LegendaryOption("Maul", List.of(MAUL), 0, false))).build());
        Combatant hero = new Combatant(Skirmish.spec("hero", Side.PARTY, 100, at(5, 5)).ac(ac).build());
        hero.setHp(hp);
        hero.grantTempHp(tempHp);
        Skirmish skirmish = Skirmish.on(OPEN, hero, boss);

        new LegendaryActions(skirmish.ctx(), skirmish.resolvers(), c -> TurnPolicy.IDLE).takeAfterTurnOf(hero, List.of(hero, boss));

        assertThat(skirmish.of(CombatEvent.Legendary.class)).containsExactly(new CombatEvent.Legendary("boss", "hero", damage, taken));
        assertThat(hp + tempHp - hero.hp() - hero.tempHp()).isEqualTo(taken);
    }

    /** What a parry with a counterattack logs is the counterattack's, not that of the blow it turned. */
    @Test
    void aRiposteTakesNoMoreThanTheAttackerHas() {
        Combatant attacker = Skirmish.hero("hero", 100, at(5, 5));
        attacker.setHp(4);
        Combatant pirate = new Combatant(victim("pirate", 100, 6).ac(21).attacks(List.of(MAUL))
                .features(List.of(() -> new MonsterTraits.Parries(new Parry("Riposte", 40, MAUL)))).build());
        Skirmish skirmish = Skirmish.on(OPEN, attacker, pirate);

        assertThat(skirmish.turnOf(attacker, SPEED).attack(pirate, MAUL)).hasValue(0);

        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).containsExactly(
                new CombatEvent.AbilityUse("pirate", "Riposte", "reaction", 1, BLOW, 4));
    }
}
