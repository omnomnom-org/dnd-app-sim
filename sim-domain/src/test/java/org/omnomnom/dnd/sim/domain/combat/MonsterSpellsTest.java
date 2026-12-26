package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile.Casting;
import org.omnomnom.dnd.sim.domain.combat.Rider.Until;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Cost;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Usage;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.ConditionChange;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/** A monster's attacks and save actions that are spells: what the mark adds, to whom the rolls go, and what the log has of a cast. */
class MonsterSpellsTest {

    private static final Grid OPEN = Grid.open(40, 12);
    private static final int SPEED = 30;
    private static final String DRAGON = "dragon";
    private static final String RAYS = "Rays";
    private static final String HOLD = "Hold";
    private static final String BLAST = "Blast";
    private static final String ARROW = "Arrow";
    private static final int EACH = 7;
    private static final int NEVER = -1000;
    private static final int ALWAYS = 1000;

    /** Three rays of 7 Fire damage each that carry 60 ft, cast at level 2. */
    private static final AttackProfile THREE_RAYS = rays(20);

    private static final Rider PARALYZED =
            new Rider(Set.of(Condition.PARALYZED), Until.MINUTE, new RepeatSave(Ability.WIS, 15, true), Limits.NONE, null, false);

    private static AttackProfile rays(int attackBonus) {
        return AttackProfile.builder(RAYS, AttackKind.RANGED, attackBonus, Dice.of(0, 1, EACH), DamageType.FIRE).rangeFt(60)
                .casting(new Casting(SpellMark.at(2), 3)).build();
    }

    /** Paralyzed for a minute as long as the caster concentrates, or a Wisdom save at DC 15. */
    private static SaveAction hold(Cost cost) {
        return new SaveAction(HOLD, cost, new Area.Single(90), Ability.WIS, 15, null, null, List.of(), false, false, new Usage.AtWill(),
                List.of(PARALYZED), null, SpellMark.heldAt(5));
    }

    /** Forty Fire damage in a sphere, half on a Wisdom save at DC 15. */
    private static SaveAction blast(Cost cost) {
        return new SaveAction(BLAST, cost, new Area.Sphere(20, 150), Ability.WIS, 15, Dice.of(0, 1, 40), DamageType.FIRE, List.of(), true, false,
                new Usage.PerDay(1), List.of(), null, SpellMark.at(3));
    }

    private static Combatant dragon(SaveAction... actions) {
        return new Combatant(Skirmish.spec(DRAGON, Side.ENEMY, 300, at(2, 5)).saveActions(List.of(actions)).build());
    }

    private static Combatant hero(String id, int x, int hp, int wisdomSave, Feature... features) {
        return new Combatant(Skirmish.spec(id, Side.PARTY, hp, at(x, 5)).saveBonuses(Map.of(Ability.WIS, wisdomSave))
                .features(List.of(features).stream().map(FeatureFactory::shared).toList()).build());
    }

    private static Combatant hero(String id, int x, int hp) {
        return hero(id, x, hp, 0);
    }

    // ---- an attack that is a spell -------------------------------------------------------------------

    @Test
    void theRollsThatAreLeftGoAtTheFirstOfTheOthersThatStandsAndIsInRange() {
        Combatant target = hero("target", 6, EACH);
        Combatant tooFar = hero("too far", 15, 100);
        Combatant down = hero("down", 7, 5);
        down.takeDamage(5);
        Combatant friend = Skirmish.foe("friend", at(5, 5));
        Combatant next = hero("next", 14, 100);
        Combatant after = hero("after", 8, 100);
        Combatant dragon = dragon();
        Skirmish skirmish = Skirmish.on(OPEN, dragon, target, tooFar, down, friend, next, after);

        assertThat(skirmish.turnOf(dragon, SPEED).attack(target, THREE_RAYS, List.of(target, tooFar, down, friend, next, after))).hasValue(3 * EACH);

        assertThat(target.isConscious()).isFalse();
        assertThat(next.hp()).isEqualTo(100 - 2 * EACH);
        assertThat(List.of(tooFar.hp(), friend.hp(), after.hp())).containsOnly(100);
        assertThat(down.deathFailures()).isZero();
        assertThat(skirmish.of(CombatEvent.SpellCast.class)).containsExactly(new CombatEvent.SpellCast(DRAGON, RAYS, 2, 2, 3 * EACH, 3 * EACH, 0));
        assertThat(skirmish.of(CombatEvent.Attack.class)).as("one cast and no attacks").isEmpty();
    }

    @Test
    void withNobodyNamedTheRollsThatAreLeftAreLost() {
        Combatant target = hero("target", 6, EACH);
        Combatant other = hero("other", 7, 100);
        Combatant dragon = dragon();
        Skirmish skirmish = Skirmish.on(OPEN, dragon, target, other);
        assertThat(skirmish.turnOf(dragon, SPEED).attack(target, THREE_RAYS)).hasValue(EACH);
        assertThat(other.hp()).isEqualTo(100);
        assertThat(target.deathFailures()).as("no ray goes at the fallen").isZero();
    }

    /** Whom the spell cannot be aimed at: nothing is spent, rolled or logged, and nobody else gets the rays in that one's place. */
    @ParameterizedTest
    @ValueSource(strings = {"too far", "down", "friend"})
    void aCastThatCannotBeMadeIsNone(String at) {
        Combatant tooFar = hero("too far", 15, 100);
        Combatant down = hero("down", 7, 5);
        down.takeDamage(5);
        Combatant friend = Skirmish.foe("friend", at(5, 5));
        Combatant near = hero("near", 8, 100);
        Combatant dragon = dragon();
        Skirmish skirmish = Skirmish.on(OPEN, dragon, tooFar, down, friend, near);
        TurnApi turn = skirmish.turnOf(dragon, SPEED);
        Combatant aim = List.of(tooFar, down, friend).stream().filter(c -> c.id().equals(at)).findFirst().orElseThrow();

        assertThat(turn.attack(aim, THREE_RAYS, List.of(near))).isEmpty();

        assertThat(turn.resources().action()).isTrue();
        assertThat(skirmish.events()).isEmpty();
        assertThat(near.hp()).isEqualTo(100);
    }

    /**
     * Each ray hits or misses by a roll of its own, one after the other from the stream of the target; with a hero beside the
     * caster each has Disadvantage.
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void eachRayIsARangedAttackWithARollOfItsOwn(boolean beset) {
        List<Integer> damage = new ArrayList<>();
        List<Integer> expected = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            String id = "hero " + i;
            Combatant target = hero(id, 6, 100);
            Combatant dragon = dragon();
            Skirmish skirmish = beset ? Skirmish.on(OPEN, dragon, target, hero("beside", 3, 100)) : Skirmish.on(OPEN, dragon, target);
            // Armor Class 1 against a bonus of -9: a roll of 10 hits.
            damage.add(skirmish.turnOf(dragon, SPEED).attack(target, rays(-9)).orElseThrow());
            Rng d20s = new LabeledRandom(Skirmish.SEED).stream(DRAGON + ":" + RAYS + ":" + id);
            int hits = 0;
            for (int ray = 0; ray < 3; ray++) {
                int d20 = beset ? Math.min(Dice.rollD20(d20s), Dice.rollD20(d20s)) : Dice.rollD20(d20s);
                hits += d20 >= 10 ? 1 : 0;
            }
            expected.add(hits * EACH);
        }
        assertThat(damage).isEqualTo(expected);
        assertThat(damage).contains(EACH, 2 * EACH);
    }

    @Test
    void aCreatureProofAgainstMagicIsMissedWithoutARoll() {
        Combatant target = hero("rakshasa", 6, 100, NEVER, new ProofAgainstMagic());
        Combatant dragon = dragon(blast(Cost.ACTION), hold(Cost.ACTION));
        Skirmish skirmish = Skirmish.on(OPEN, dragon, target);
        assertThat(skirmish.turnOf(dragon, SPEED).attack(target, THREE_RAYS)).hasValue(0);
        assertThat(skirmish.turnOf(dragon, SPEED).useSaveAction(blast(Cost.ACTION), target.position())).hasValue(20);
        assertThat(skirmish.turnOf(dragon, SPEED).useSaveAction(hold(Cost.ACTION), target.position())).hasValue(0);
        assertThat(target.conditionList()).isEmpty();
        String stream = DRAGON + ":" + RAYS + ":rakshasa";
        assertThat(skirmish.ctx().rng().next(stream)).isEqualTo(new LabeledRandom(Skirmish.SEED).next(stream));
    }

    /** In a routine of three attacks it is one of them, and no action that somebody else's magic gives pays for it. */
    @Test
    void itTakesThePlaceOfOneAttack() {
        Combatant target = hero("target", 3, 1000);
        AttackProfile claw = Skirmish.melee("Claw", 5, 1);
        Combatant dragon = new Combatant(Skirmish.spec(DRAGON, Side.ENEMY, 300, at(2, 5)).attacks(List.of(claw)).extraAttacks(2).build());
        Skirmish skirmish = Skirmish.on(OPEN, dragon, target);
        TurnApi turn = TurnActions.begin(dragon, new TurnResources(SPEED, 1), skirmish.resolvers());
        assertThat(turn.attack(target, claw)).isPresent();
        assertThat(turn.attack(target, THREE_RAYS)).isPresent();
        assertThat(turn.attack(target, claw)).isPresent();
        assertThat(turn.attack(target, THREE_RAYS)).as("the extra action of a Haste is for a weapon").isEmpty();
        assertThat(turn.attack(target, claw)).isPresent();
    }

    // ---- half on a miss, later damage, a burst --------------------------------------------------------

    /** An arrow of 11 Acid damage and 5 more at the end of the target's next turn; a miss splashes for half of the 11. */
    private static AttackProfile arrow(int attackBonus) {
        SpellMark mark = SpellMark.at(3).hurtingLater(new ExtraDamage(Dice.of(0, 1, 5), DamageType.ACID));
        return AttackProfile.builder(ARROW, AttackKind.RANGED, attackBonus, Dice.of(0, 1, 11), DamageType.ACID).rangeFt(90)
                .casting(new Casting(mark, 1, true, null)).build();
    }

    /** A sphere of 11 Acid damage, half on a Wisdom save, and 5 more at the end of the next turn of whoever fails. */
    private static SaveAction sphere() {
        SpellMark mark = SpellMark.at(4).hurtingLater(new ExtraDamage(Dice.of(0, 1, 5), DamageType.ACID));
        return new SaveAction("Sphere", Cost.ACTION, new Area.Sphere(20, 150), Ability.WIS, 15, Dice.of(0, 1, 11), DamageType.ACID,
                List.of(), true, false, new Usage.AtWill(), List.of(), null, mark);
    }

    /** A turn of {@code c} that goes by, as an encounter has it come and go. */
    private static void turn(Skirmish skirmish, Combatant c) {
        skirmish.effects().turnStarts(c);
        skirmish.resolvers().later().comesTo(c);
        skirmish.effects().turnEnds(c);
    }

    private static CombatEvent.AbilityUse later(String ability, int targets, int damage) {
        return new CombatEvent.AbilityUse(DRAGON, ability, CombatEvent.AbilityUse.NO_COST, targets, damage, damage);
    }

    @Test
    void whatItDoesLaterComesOnceAtTheEndOfTheNextTurnOfTheTarget() {
        Combatant target = hero("target", 6, 100);
        Combatant dragon = dragon();
        Skirmish skirmish = Skirmish.on(OPEN, dragon, target);
        skirmish.effects().turnStarts(target); // cast with a legendary action before the end of the turn that is going on
        assertThat(skirmish.turnOf(dragon, SPEED).attack(target, arrow(20))).hasValue(11);
        skirmish.resolvers().later().comesTo(target);
        assertThat(target.hp()).as("not at the end of the turn it was hit in").isEqualTo(89);

        turn(skirmish, dragon);
        assertThat(target.hp()).as("nor of somebody else's").isEqualTo(89);
        turn(skirmish, target);
        turn(skirmish, target);
        assertThat(target.hp()).isEqualTo(84);
        assertThat(skirmish.events()).containsExactly(new CombatEvent.SpellCast(DRAGON, ARROW, 3, 1, 11, 11, 0), later(ARROW, 1, 5));
    }

    @Test
    void anArrowThatMissesDoesHalfAtOnceAndNothingLater() {
        Combatant target = hero("dodger", 6, 100);
        Combatant proof = hero("proof", 7, 100, 0, new ProofAgainstMagic());
        Combatant dragon = dragon();
        Skirmish skirmish = Skirmish.on(OPEN, dragon, target, proof);
        assertThat(skirmish.turnOf(dragon, SPEED).attack(target, arrow(NEVER))).hasValue(5);
        assertThat(skirmish.turnOf(dragon, SPEED).attack(proof, arrow(20))).as("it misses that one by itself").hasValue(5);
        turn(skirmish, target);
        turn(skirmish, proof);
        assertThat(target.hp()).isEqualTo(95);
        assertThat(proof.hp()).isEqualTo(95);
    }

    /** One that saves takes half now and nothing later; two that fail take it both times, and once for each cast. */
    @Test
    void ofASphereOnlyWhoeverFailsIsHurtLater() {
        Combatant weak = hero("weak", 6, 100, NEVER);
        Combatant strong = hero("strong", 7, 100, ALWAYS);
        Combatant dragon = dragon(sphere());
        Skirmish skirmish = Skirmish.on(OPEN, dragon, weak, strong);
        skirmish.turnOf(dragon, SPEED).useSaveAction(sphere(), weak.position());
        skirmish.turnOf(dragon, SPEED).useSaveAction(sphere(), weak.position());
        assertThat(List.of(weak.hp(), strong.hp())).containsExactly(78, 90);
        turn(skirmish, weak);
        turn(skirmish, strong);
        assertThat(List.of(weak.hp(), strong.hp())).containsExactly(68, 90);
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).containsExactly(later("Sphere", 1, 5), later("Sphere", 1, 5));
    }

    /** It shakes the concentration of whoever takes it, and is a failed death save for one that has dropped; that is no damage dealt. */
    @Test
    void whatComesLaterIsDamageLikeAnyOther() {
        Combatant bard = hero("bard", 6, 100, NEVER);
        Combatant down = hero("down", 7, 11, NEVER);
        Combatant dragon = dragon(sphere());
        Skirmish skirmish = Skirmish.on(OPEN, dragon, bard, down);
        skirmish.turnOf(dragon, SPEED).useSaveAction(sphere(), bard.position());
        assertThat(down.isDying()).isTrue();
        bard.setConcentratingOn("a song");
        AttackProfile heavy = AttackProfile.builder(ARROW, AttackKind.RANGED, 20, Dice.of(0, 1, 0), DamageType.ACID).rangeFt(90)
                .casting(new Casting(SpellMark.at(3).hurtingLater(new ExtraDamage(Dice.of(0, 1, 60), DamageType.ACID)), 1)).build();
        skirmish.turnOf(dragon, SPEED).attack(bard, heavy);
        turn(skirmish, bard);
        turn(skirmish, down);
        assertThat(bard.concentratingOn()).as("a save against DC 30").isNull();
        assertThat(down.deathFailures()).isEqualTo(1);
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).containsExactly(later("Sphere", 1, 5), later(ARROW, 1, 60), later("Sphere", 0, 0));
    }

    /** An arrow for 11 kills one that has 5 Hit Points in all, and what would come later comes to nobody. */
    @Test
    void whatComesLaterDoesNotComeToTheDead() {
        Combatant frail = hero("frail", 6, 5);
        Combatant dragon = dragon();
        Skirmish skirmish = Skirmish.on(OPEN, dragon, frail);
        skirmish.turnOf(dragon, SPEED).attack(frail, arrow(20));
        assertThat(frail.dead()).isTrue();
        turn(skirmish, frail);
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).isEmpty();
        assertThat(skirmish.of(CombatEvent.SpellCast.class)).hasSize(1);
    }

    /** What it does later takes no more than there is left. */
    @Test
    void theLogSaysWhatWasTakenAtOnceAndLater() {
        Combatant target = hero("target", 6, 14);
        Combatant dragon = dragon();
        Skirmish skirmish = Skirmish.on(OPEN, dragon, target);
        skirmish.turnOf(dragon, SPEED).attack(target, arrow(20));
        turn(skirmish, target);
        assertThat(skirmish.events()).containsExactly(new CombatEvent.SpellCast(DRAGON, ARROW, 3, 1, 11, 11, 0), new CombatEvent.Down("target"),
                new CombatEvent.AbilityUse(DRAGON, ARROW, CombatEvent.AbilityUse.NO_COST, 1, 5, 3));
    }

    /** In a fight: the target is hit before its turn, which it loses, and is hurt at the end of it. */
    @Test
    void aTurnThatIsLostEndsAllTheSame() {
        Combatant target = hero("target", 7, 100);
        target.effects().apply(EffectSpec.of("boss", HOLD, Ending.OPEN, Condition.STUNNED), 0);
        EventLog log = roundOfABoss(new LegendaryOption("Arrow", List.of(arrow(20)), 0, false), hero("first", 30, 100), target);
        assertThat(log.events().subList(log.events().size() - 3, log.events().size())).containsExactly(
                new CombatEvent.SpellCast("boss", ARROW, 3, 1, 11, 11, 0, "legendary"), new CombatEvent.ControlDenied("target", "boss"),
                new CombatEvent.AbilityUse("boss", ARROW, CombatEvent.AbilityUse.NO_COST, 1, 5, 5));
        assertThat(target.hp()).isEqualTo(100 - 11 - 5);
    }

    /** A shard that does 6 to one creature and bursts into 9 around it: a Wisdom save, nothing on a success. */
    private static AttackProfile shard(int attackBonus) {
        SaveAction burst = new SaveAction("Shard", Cost.NOTHING, new Area.Sphere(5, 60), Ability.WIS, 15, Dice.of(0, 1, 9), DamageType.COLD,
                List.of(), false, false, new Usage.AtWill(), List.of(), null, SpellMark.at(1));
        return AttackProfile.builder("Shard", AttackKind.RANGED, attackBonus, Dice.of(0, 1, 6), DamageType.PIERCING).rangeFt(60)
                .casting(new Casting(SpellMark.at(1), 1, false, burst)).build();
    }

    /** The target and whoever is within 5 ft of it, the fallen among them; one event has all of it, and one what a friend took. */
    @Test
    void aShardBurstsHitOrMiss() {
        Combatant target = hero("target", 6, 100, NEVER);
        Combatant beside = hero("beside", 7, 100, NEVER);
        Combatant strong = hero("strong", 5, 100, ALWAYS);
        Combatant beyond = hero("beyond", 8, 100, NEVER);
        Combatant down = hero("down", 7, 20, NEVER);
        down.takeDamage(20);
        Combatant friend = Skirmish.foe("friend", at(6, 6));
        Combatant dragon = dragon();
        Skirmish skirmish = Skirmish.on(OPEN, dragon, target, beside, strong, beyond, down, friend);

        assertThat(skirmish.turnOf(dragon, SPEED).attack(target, shard(20))).hasValue(6 + 9 + 9);
        assertThat(List.of(target.hp(), beside.hp(), strong.hp(), beyond.hp(), friend.hp())).containsExactly(85, 91, 100, 100, 91);
        assertThat(down.deathFailures()).isEqualTo(1);
        assertThat(skirmish.turnOf(dragon, SPEED).attack(target, shard(NEVER))).hasValue(9 + 9);
        assertThat(skirmish.of(CombatEvent.SpellCast.class)).containsExactly(
                new CombatEvent.SpellCast(DRAGON, "Shard", 1, 2, 24, 24, 0), new CombatEvent.SpellCast(DRAGON, "Shard", 1, 2, 18, 18, 0));
        assertThat(skirmish.of(CombatEvent.CaughtFriends.class)).containsExactly(
                new CombatEvent.CaughtFriends(DRAGON, "Shard", 1, 9, 9), new CombatEvent.CaughtFriends(DRAGON, "Shard", 1, 9, 9));
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).isEmpty();
    }

    /** The attack comes first: one that it drops lies in the burst, which is a failed death save for it and hurts whoever stood by. */
    @Test
    void theBurstComesAfterTheAttack() {
        Combatant target = hero("target", 6, 20, NEVER);
        target.setHp(6);
        Combatant beside = hero("beside", 7, 100, NEVER);
        Combatant dragon = dragon();
        Skirmish skirmish = Skirmish.on(OPEN, dragon, target, beside);
        assertThat(skirmish.turnOf(dragon, SPEED).attack(target, shard(20))).hasValue(6 + 9);
        assertThat(target.deathFailures()).isEqualTo(1);
        assertThat(skirmish.events()).last().isEqualTo(new CombatEvent.SpellCast(DRAGON, "Shard", 1, 2, 15, 15, 0));
    }

    // ---- a save action that is a spell ---------------------------------------------------------------

    /** What the save against it is, and the one that is repeated at the end of the victim's turns. */
    @Test
    void itsSavesAreAgainstMagic() {
        AsksAboutSaves asked = new AsksAboutSaves();
        Combatant target = hero("target", 6, 100, NEVER, asked);
        SaveAction spell = hold(Cost.ACTION);
        SaveAction gaze = new SaveAction("Gaze", Cost.ACTION, spell.area(), Ability.WIS, 15, null, null, List.of(), false, false, spell.usage(),
                List.of(PARALYZED), null, null);
        Combatant dragon = dragon(spell, gaze);
        Skirmish skirmish = Skirmish.on(OPEN, dragon, target);
        skirmish.turnOf(dragon, SPEED).useSaveAction(spell, target.position());
        skirmish.effects().endOfTurnOf(target, "tick");
        assertThat(asked.magical).containsExactly(true, true);
        asked.magical.clear();
        skirmish.effects().end(target, effect -> true, ConditionChange.ENDED);
        skirmish.turnOf(dragon, SPEED).useSaveAction(gaze, target.position());
        skirmish.effects().endOfTurnOf(target, "tick");
        assertThat(asked.magical).containsExactly(false, false);
    }

    /** Of two that are caught one saves; it is a target of neither figure, unless it takes half. The fallen are in neither. */
    @Test
    void oneCastIsOneEventAfterEverythingItDid() {
        Combatant weak = hero("weak", 7, 30, NEVER);
        Combatant strong = hero("strong", 8, 100, ALWAYS);
        Combatant dragon = dragon(blast(Cost.ACTION), hold(Cost.ACTION));
        Skirmish skirmish = Skirmish.on(OPEN, dragon, weak, strong);
        assertThat(skirmish.turnOf(dragon, SPEED).useSaveAction(blast(Cost.ACTION), weak.position())).hasValue(60);
        assertThat(skirmish.events()).containsExactly(
                new CombatEvent.Down("weak"), new CombatEvent.SpellCast(DRAGON, BLAST, 3, 2, 60, 50, 0));
        skirmish.turnOf(dragon, SPEED).useSaveAction(hold(Cost.ACTION), strong.position());
        assertThat(skirmish.events()).last().isEqualTo(new CombatEvent.SpellCast(DRAGON, HOLD, 5, 0, 0, 0, 0));
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).isEmpty();
    }

    /** Of a spell for two creatures: one for each aim, in that order, none twice, and none by an aim that is not allowed or left over. */
    @Test
    void aSpellForSeveralCreaturesHasAnAimForEach() {
        SaveAction holdTwo = new SaveAction(HOLD, Cost.ACTION, new Area.Single(90, 2), Ability.WIS, 15, null, null, List.of(), false, false,
                new Usage.AtWill(), List.of(PARALYZED), null, SpellMark.heldAt(6));
        Combatant one = hero("one", 6, 100, NEVER);
        Combatant two = hero("two", 7, 100, NEVER);
        Combatant three = hero("three", 8, 100, NEVER);
        Combatant beyond = hero("beyond", 30, 100, NEVER);
        Combatant dragon = dragon(holdTwo, blast(Cost.ACTION));
        Skirmish skirmish = Skirmish.on(OPEN, dragon, one, two, three, beyond);
        TurnApi turn = skirmish.turnOf(dragon, SPEED);
        assertThat(turn.saveActionVictims(holdTwo, List.of(three.position(), one.position(), two.position()))).containsExactly(three, one);
        assertThat(turn.saveActionVictims(holdTwo, List.of(beyond.position(), two.position(), two.position()))).containsExactly(two);
        assertThat(turn.saveActionVictims(blast(Cost.ACTION), List.of(one.position(), beyond.position()))).as("an area has one aim").containsExactly(one, two, three);
        assertThat(turn.useSaveAction(holdTwo, List.of(beyond.position()))).isEmpty();
        turn.useSaveAction(holdTwo, List.of(three.position(), one.position()));
        assertThat(skirmish.events()).last().isEqualTo(new CombatEvent.SpellCast(DRAGON, HOLD, 6, 2, 0, 0, 0));
        assertThat(two.conditionList()).isEmpty();
        assertThatThrownBy(() -> new Area.Single(60, 0)).hasMessageContaining("one or more");
    }

    // ---- concentration -------------------------------------------------------------------------------

    @Test
    void whatItHoldsLastsAsLongAsTheCasterConcentrates() {
        Combatant one = hero("one", 6, 100, NEVER);
        Combatant two = hero("two", 7, 100, NEVER);
        Combatant dragon = dragon(hold(Cost.ACTION));
        Skirmish skirmish = Skirmish.on(OPEN, dragon, one, two);
        skirmish.turnOf(dragon, SPEED).useSaveAction(hold(Cost.ACTION), one.position());
        assertThat(dragon.concentratingOn()).isEqualTo(HOLD);
        assertThat(skirmish.events()).containsExactly(
                ConditionChange.gained("one", Condition.PARALYZED, DRAGON, HOLD), new CombatEvent.SpellCast(DRAGON, HOLD, 5, 1, 0, 0, 0));

        // The next one ends the first.
        skirmish.turnOf(dragon, SPEED).useSaveAction(hold(Cost.ACTION), two.position());
        assertThat(one.conditionList()).isEmpty();
        assertThat(two.conditionList()).containsExactly(Condition.PARALYZED);
        assertThat(skirmish.events().subList(2, 6)).containsExactly(
                new CombatEvent.ConcentrationBroken(DRAGON), ConditionChange.lost("one", Condition.PARALYZED, DRAGON, ConditionChange.ENDED),
                ConditionChange.gained("two", Condition.PARALYZED, DRAGON, HOLD), new CombatEvent.SpellCast(DRAGON, HOLD, 5, 1, 0, 0, 0));

        // A blow of which no roll of a d20 saves the concentration.
        skirmish.applier().deal(two, dragon, Damage.of(DamageType.FIRE, 100));
        assertThat(dragon.concentratingOn()).isNull();
        assertThat(two.conditionList()).isEmpty();
    }

    @Test
    void withNobodyHeldItIsNotConcentrating() {
        Combatant one = hero("one", 6, 100, NEVER);
        Combatant strong = hero("strong", 7, 100, ALWAYS);
        Combatant dragon = dragon(hold(Cost.ACTION));
        Skirmish skirmish = Skirmish.on(OPEN, dragon, one, strong);
        skirmish.turnOf(dragon, SPEED).useSaveAction(hold(Cost.ACTION), strong.position());
        assertThat(dragon.concentratingOn()).as("the only one saved").isNull();
        skirmish.turnOf(dragon, SPEED).useSaveAction(hold(Cost.ACTION), one.position());
        skirmish.applier().deal(dragon, one, Damage.of(DamageType.FIRE, 500));
        assertThat(one.dead()).isTrue();
        assertThat(dragon.concentratingOn()).as("the only one held is dead").isNull();
        assertThat(skirmish.of(CombatEvent.ConcentrationBroken.class)).isEmpty();
    }

    @Test
    void aSpellWithoutConcentrationLeavesTheOtherAlone() {
        Combatant one = hero("one", 7, 100, NEVER);
        Combatant dragon = dragon(hold(Cost.ACTION), blast(Cost.ACTION));
        Skirmish skirmish = Skirmish.on(OPEN, dragon, one);
        skirmish.turnOf(dragon, SPEED).useSaveAction(hold(Cost.ACTION), one.position());
        skirmish.turnOf(dragon, SPEED).attack(one, THREE_RAYS);
        skirmish.turnOf(dragon, SPEED).useSaveAction(blast(Cost.ACTION), one.position());
        assertThat(dragon.concentratingOn()).isEqualTo(HOLD);
        assertThat(one.conditionList()).containsExactly(Condition.PARALYZED);
    }

    // ---- with a legendary action ---------------------------------------------------------------------

    private static EventLog roundOfABoss(LegendaryOption option, Combatant... heroes) {
        Combatant boss = new Combatant(CombatantSpec.builder("boss", "Boss", Side.ENEMY, 1, AbilityScores.of(10, 100, 10, 10, 10, 10), 10, 300)
                .legendaryActions(1).legendaryOptions(List.of(option)).position(at(2, 5)).build());
        List<Combatant> all = new ArrayList<>(List.of(boss));
        all.addAll(List.of(heroes));
        EventLog log = new EventLog();
        Encounter.builder(OPEN, all, new LabeledRandom(Skirmish.SEED)).sink(log).build().runRound();
        return log;
    }

    /** The nearest is dropped by the first ray, and the others go at the next nearest, whatever the order of the roster. */
    @Test
    void aLegendaryCastSaysWhatItCostAndIsNoLegendaryAttack() {
        Combatant far = hero("far", 12, 100);
        Combatant near = hero("near", 7, EACH);
        Combatant next = hero("next", 9, 100);
        EventLog log = roundOfABoss(new LegendaryOption("Fiery Rays", List.of(THREE_RAYS), 0, false), far, near, next);
        assertThat(log.of(CombatEvent.SpellCast.class)).containsExactly(new CombatEvent.SpellCast("boss", RAYS, 2, 2, 3 * EACH, 3 * EACH, 0, "legendary"));
        assertThat(log.of(CombatEvent.Legendary.class)).isEmpty();
        assertThat(next.hp()).isEqualTo(100 - 2 * EACH);
        assertThat(far.hp()).isEqualTo(100);
    }

    @Test
    void soDoesALegendarySaveActionThatIsASpell() {
        EventLog log = roundOfABoss(LegendaryOption.of(blast(Cost.LEGENDARY), false), hero("hero", 7, 100, NEVER));
        assertThat(log.of(CombatEvent.SpellCast.class)).containsExactly(new CombatEvent.SpellCast("boss", BLAST, 3, 1, 40, 40, 0, "legendary"));
        assertThat(log.of(CombatEvent.AbilityUse.class)).isEmpty();
    }

    /** One option that holds two of three: the first that it does something new to, so another two the next time. */
    @Test
    void aLegendarySpellForSeveralGoesAtThoseItDoesSomethingNewTo() {
        SaveAction holdTwo = new SaveAction(HOLD, Cost.LEGENDARY, new Area.Single(90, 2), Ability.WIS, 15, null, null, List.of(), false, false,
                new Usage.AtWill(), List.of(PARALYZED), null, SpellMark.at(6));
        Combatant one = hero("one", 6, 100, NEVER);
        one.effects().apply(EffectSpec.of("boss", HOLD, Ending.OPEN, Condition.PARALYZED), 0);
        EventLog log = roundOfABoss(LegendaryOption.of(holdTwo, false), one, hero("two", 7, 100, NEVER), hero("three", 8, 100, NEVER),
                hero("four", 9, 100, NEVER));
        assertThat(log.of(ConditionChange.class)).containsExactly(
                ConditionChange.gained("two", Condition.PARALYZED, "boss", HOLD), ConditionChange.gained("three", Condition.PARALYZED, "boss", HOLD));
    }

    // ---- what cannot be a spell ----------------------------------------------------------------------

    @Test
    void aSpellHasALevelAndASpellAttackARange() {
        SpellMark second = SpellMark.at(2);
        assertThatThrownBy(() -> SpellMark.at(0)).hasMessageContaining("level 1 or higher");
        assertThatThrownBy(() -> new Casting(second, 0)).hasMessageContaining("at least one attack roll");
        assertThatThrownBy(() -> new Casting(null, 1)).hasMessageContaining("marked as a spell");
        SpellMark held = SpellMark.heldAt(2);
        assertThatThrownBy(() -> new Casting(held, 1)).hasMessageContaining("needs concentration");
        SaveAction noSpell = blast(Cost.NOTHING).cast(null);
        assertThatThrownBy(() -> new Casting(second, 1, false, noSpell)).hasMessageContaining("a part of the spell");
        AttackProfile.Builder touch = AttackProfile.builder("Touch", AttackKind.MELEE, 5, Dice.of(1, 6, 0), DamageType.NECROTIC)
                .casting(new Casting(second, 1));
        assertThatThrownBy(touch::build).hasMessageContaining("ranged attack with a range");
    }

    /** One hit of every roll, so that three rays of 7 are worth 21. */
    @Test
    void itsAverageIsThatOfAllItsRolls() {
        assertThat(THREE_RAYS.averageDamage()).isEqualTo(3.0 * EACH);
        assertThat(THREE_RAYS.averageDamageTo(hero("hero", 3, 10))).isEqualTo(3.0 * EACH);
        Cell cell = at(3, 5);
        Combatant salamander = new Combatant(Skirmish.spec("salamander", Side.PARTY, 10, cell)
                .damageResponses(Map.of(DamageType.FIRE, DamageResponse.IMMUNE)).build());
        assertThat(THREE_RAYS.averageDamageTo(salamander)).isZero();
    }

    /** Spells do nothing to it that a save or an attack roll would decide. */
    private static final class ProofAgainstMagic implements Feature {
        @Override
        public String id() {
            return "proof";
        }

        @Override
        public boolean isProofAgainstMagic() {
            return true;
        }
    }

    /** Notes of every save its bearer makes whether magic forces it. */
    private static final class AsksAboutSaves implements Feature {
        private final List<Boolean> magical = new ArrayList<>();

        @Override
        public String id() {
            return "asks";
        }

        @Override
        public Circumstances incomingSave(Combatant self, SavingThrow save) {
            magical.add(save.magical());
            return Circumstances.NONE;
        }
    }
}
