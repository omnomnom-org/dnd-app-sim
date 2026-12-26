package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** A spell that a monster casts on itself: Invisibility, which its bearer's own deeds end. */
class SelfSpellTest {

    private static final Grid OPEN = Grid.open(40, 12);
    private static final int SPEED = 30;
    private static final String DRAGON = "dragon";
    private static final String HERO = "hero";
    private static final String UNSEEN = "Invisibility";
    private static final AttackProfile CLAW = Skirmish.melee("Claw", 10, 9);

    private static final Rider INVISIBLE = new Rider(
            Set.of(Condition.INVISIBLE), Until.OPEN, null, Limits.NONE.endingOn(Limits.EndedBy.OWN_DEED), null, true);
    private static final SelfSpell INVISIBILITY = new SelfSpell(UNSEEN, SpellMark.heldAt(2), INVISIBLE);
    private static final CombatEvent CAST = new CombatEvent.SpellCast(DRAGON, UNSEEN, 2, 1, 0, 0, 0, "legendary");
    private static final CombatEvent SEEN_AGAIN = ConditionChange.lost(DRAGON, Condition.INVISIBLE, DRAGON, ConditionChange.ENDED);

    private static final SaveAction BREATH = cone("Breath", null);
    private static final SaveAction BOLT = cone("Bolt", SpellMark.at(3));

    /** Ten Lightning damage in a cone, half on a Wisdom save; a spell or, without a mark, a breath. */
    private static SaveAction cone(String name, SpellMark mark) {
        return new SaveAction(name, Cost.ACTION, new Area.Cone(60), Ability.WIS, 15, Dice.of(0, 1, 10), DamageType.LIGHTNING, List.of(), true,
                false, new Usage.AtWill(), List.of(), null, mark);
    }

    private static CombatantSpec.Builder dragonSpec() {
        return CombatantSpec.builder(DRAGON, DRAGON, Side.ENEMY, 1, AbilityScores.of(10, 100, 10, 10, 10, 10), 10, 300).position(at(2, 5))
                .attacks(List.of(CLAW)).saveActions(List.of(BREATH, BOLT)).saveBonuses(Map.of(Ability.CON, 9));
    }

    private static CombatantSpec.Builder heroSpec(String id, int x) {
        return Skirmish.spec(id, Side.PARTY, 100, at(x, 5));
    }

    /** The dragon, just Invisible by its own spell, beside a hero. */
    private static final class Hidden {
        private final Combatant dragon = new Combatant(dragonSpec().build());
        private final Combatant hero;
        private final Skirmish skirmish;

        Hidden(CombatantSpec.Builder hero) {
            this.hero = new Combatant(hero.build());
            this.skirmish = Skirmish.on(OPEN, dragon, this.hero);
            skirmish.resolvers().monsterSpells().castOnItself(dragon, INVISIBILITY, Cost.LEGENDARY);
            assertThat(skirmish.events()).containsExactly(ConditionChange.gained(DRAGON, Condition.INVISIBLE, DRAGON, UNSEEN), CAST);
            assertThat(dragon.concentratingOn()).isEqualTo(UNSEEN);
        }

        void assertSeen(boolean seen) {
            assertThat(dragon.hasCondition(Condition.INVISIBLE)).isEqualTo(!seen);
            assertThat(dragon.concentratingOn()).isEqualTo(seen ? null : UNSEEN);
            assertThat(skirmish.events().contains(SEEN_AGAIN)).isEqualTo(seen);
            assertThat(skirmish.of(CombatEvent.ConcentrationBroken.class)).as("the spell is over, its concentration was not broken").isEmpty();
        }
    }

    // ---- what ends it --------------------------------------------------------------------------------

    /** The roll that gives it away is still made by somebody unseen: the d20 is the better of two. */
    @Test
    void itLastsForTheAttackRollThatEndsIt() {
        List<Integer> unseen = new ArrayList<>();
        List<Integer> seen = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            Hidden hidden = new Hidden(heroSpec("h" + i, 3));
            hidden.skirmish.turnOf(hidden.dragon, SPEED).attack(hidden.hero, CLAW);
            hidden.assertSeen(true);
            unseen.add(hidden.skirmish.of(CombatEvent.Attack.class).getFirst().d20());

            Combatant hero = new Combatant(heroSpec("h" + i, 3).build());
            Combatant dragon = new Combatant(dragonSpec().build());
            Skirmish plain = Skirmish.on(OPEN, dragon, hero);
            plain.turnOf(dragon, SPEED).attack(hero, CLAW);
            seen.add(plain.of(CombatEvent.Attack.class).getFirst().d20());
        }
        assertThat(IntStream.range(0, 12).allMatch(i -> unseen.get(i) >= seen.get(i))).isTrue();
        assertThat(unseen).isNotEqualTo(seen);
    }

    @Test
    void aMissEndsItToo() {
        Hidden hidden = new Hidden(heroSpec(HERO, 3));
        AttackProfile hopeless = AttackProfile.builder("Tail", AttackKind.MELEE, -100, Dice.of(0, 1, 9), DamageType.SLASHING).reachFt(10).build();
        assertThat(hidden.skirmish.turnOf(hidden.dragon, SPEED).attack(hidden.hero, hopeless)).hasValue(0);
        hidden.assertSeen(true);
    }

    @Test
    void walkingAndDashingDoNot() {
        Hidden hidden = new Hidden(heroSpec(HERO, 3));
        TurnApi turn = hidden.skirmish.turnOf(hidden.dragon, SPEED);
        assertThat(turn.dash()).isTrue();
        turn.move(Skirmish.route(at(2, 5), at(1, 5), at(0, 5)));
        hidden.assertSeen(false);
    }

    /** A breath ends it when it deals damage; a spell always does, also when it does nothing to anybody. */
    @Test
    void aBreathEndsItWhenItHurtsAndASpellWhateverItDoes() {
        CombatantSpec.Builder proof = heroSpec(HERO, 3).damageResponses(Map.of(DamageType.LIGHTNING, DamageResponse.IMMUNE));

        Hidden harmless = new Hidden(proof);
        assertThat(harmless.skirmish.turnOf(harmless.dragon, SPEED).useSaveAction(BREATH, at(3, 5))).hasValue(0);
        harmless.assertSeen(false);
        Hidden felt = new Hidden(heroSpec(HERO, 3));
        assertThat(felt.skirmish.turnOf(felt.dragon, SPEED).useSaveAction(BREATH, at(3, 5)).orElseThrow()).isPositive();
        felt.assertSeen(true);
        Hidden cast = new Hidden(proof);
        assertThat(cast.skirmish.turnOf(cast.dragon, SPEED).useSaveAction(BOLT, at(3, 5))).hasValue(0);
        cast.assertSeen(true);
    }

    /** Damage that it deals to itself, or that another deals, is no deed of its. */
    @Test
    void damageToItEndsItOnlyByItsConcentration() {
        Hidden hidden = new Hidden(heroSpec(HERO, 3));
        hidden.skirmish.applier().deal(hidden.dragon, hidden.dragon, Damage.of(DamageType.FIRE, 1));
        assertThat(hidden.dragon.hasCondition(Condition.INVISIBLE)).isTrue();
        hidden.skirmish.applier().deal(hidden.hero, hidden.dragon, Damage.of(DamageType.FIRE, 250));
        assertThat(hidden.dragon.hasCondition(Condition.INVISIBLE)).isFalse();
        assertThat(hidden.skirmish.of(CombatEvent.ConcentrationBroken.class)).containsExactly(new CombatEvent.ConcentrationBroken(DRAGON));
    }

    /** A creature concentrates on one thing at a time; and what is cast upon oneself again is there afresh, not gone. */
    @Test
    void castingItEndsWhatItsCasterConcentratedOn() {
        Hidden hidden = new Hidden(heroSpec(HERO, 3));
        hidden.hero.effects().apply(EffectSpec.of(DRAGON, "Hold", Ending.OPEN, Condition.PARALYZED).heldBy(DRAGON), 0);
        hidden.skirmish.resolvers().monsterSpells().castOnItself(hidden.dragon, INVISIBILITY, Cost.LEGENDARY);
        assertThat(hidden.hero.hasCondition(Condition.PARALYZED)).isFalse();
        assertThat(hidden.dragon.hasCondition(Condition.INVISIBLE)).isTrue();
        assertThat(hidden.dragon.concentratingOn()).isEqualTo(UNSEEN);
    }

    // ---- with the action -----------------------------------------------------------------------------

    @Test
    void itTakesTheActionAndIsLoggedAsACast() {
        Combatant dragon = new Combatant(dragonSpec().selfSpells(List.of(INVISIBILITY)).build());
        Skirmish skirmish = Skirmish.on(OPEN, dragon, new Combatant(heroSpec(HERO, 3).build()));
        TurnApi turn = skirmish.turnOf(dragon, SPEED);

        assertThat(turn.castOnItself(INVISIBILITY)).isTrue();
        assertThat(turn.resources().action()).isFalse();
        assertThat(dragon.hasCondition(Condition.INVISIBLE)).isTrue();
        assertThat(skirmish.of(CombatEvent.SpellCast.class)).containsExactly(new CombatEvent.SpellCast(DRAGON, UNSEEN, 2, 1, 0, 0, 0, null));
        assertThat(turn.castOnItself(INVISIBILITY)).as("without an action").isFalse();
        assertThat(skirmish.of(CombatEvent.SpellCast.class)).hasSize(1);
    }

    @Test
    void nobodyCastsWhatItDoesNotHaveOrWhenItCannotAct() {
        Combatant without = new Combatant(dragonSpec().build());
        assertThat(Skirmish.on(OPEN, without).turnOf(without, SPEED).castOnItself(INVISIBILITY)).isFalse();

        Combatant stunned = new Combatant(dragonSpec().selfSpells(List.of(INVISIBILITY)).build());
        stunned.addCondition(Condition.STUNNED);
        assertThat(Skirmish.on(OPEN, stunned).turnOf(stunned, SPEED).castOnItself(INVISIBILITY)).isFalse();
        assertThat(stunned.hasCondition(Condition.INVISIBLE)).isFalse();
    }

    // ---- as a legendary option -----------------------------------------------------------------------

    private static EventLog round(LegendaryOption first, LegendaryOption second, int heroX) {
        Combatant boss = new Combatant(dragonSpec().legendaryActions(3).legendaryOptions(List.of(first, second)).build());
        EventLog log = new EventLog();
        List<Combatant> all = List.of(boss, new Combatant(heroSpec("one", heroX).build()), new Combatant(heroSpec("two", heroX + 1).build()));
        Encounter.builder(OPEN, all, new LabeledRandom(Skirmish.SEED)).sink(log).build().runRound();
        return log;
    }

    /** It is no attack and does no damage, so it comes when there is nothing to strike; and not again while the boss is unseen. */
    @Test
    void aBossThatHasNobodyInReachCastsItOnce() {
        LegendaryOption cloaked = LegendaryOption.of("Cloaked Flight", INVISIBILITY, false);
        LegendaryOption rend = new LegendaryOption("Tail Swipe", List.of(CLAW), 0, false);
        assertThat(round(cloaked, rend, 30).of(CombatEvent.SpellCast.class)).containsExactly((CombatEvent.SpellCast) CAST);

        EventLog near = round(cloaked, rend, 3);
        assertThat(near.of(CombatEvent.Legendary.class)).hasSize(2);
        assertThat(near.of(CombatEvent.SpellCast.class)).isEmpty();
    }

    // ---- what cannot be ------------------------------------------------------------------------------

    private enum Kind { ATTACK_AND_SPELL, SAVE_AND_SPELL, NOTHING, SPELL_AFTER_A_MOVE }

    @ParameterizedTest
    @EnumSource
    void anOptionIsOneOfTheThree(Kind kind) {
        List<AttackProfile> attacks = kind == Kind.ATTACK_AND_SPELL ? List.of(CLAW) : List.of();
        SaveAction save = kind == Kind.SAVE_AND_SPELL ? new SaveAction("Cone", Cost.LEGENDARY, new Area.Cone(60), Ability.WIS, 15, Dice.of(0, 1, 10),
                DamageType.LIGHTNING, List.of(), true, false, new Usage.AtWill(), List.of(), null, null) : null;
        SelfSpell spell = kind == Kind.NOTHING ? null : INVISIBILITY;
        int moveFt = kind == Kind.SPELL_AFTER_A_MOVE ? 20 : 0;
        assertThatThrownBy(() -> new LegendaryOption("option", attacks, moveFt, false, save, spell, true)).hasMessageStartingWith("a legendary option");
    }

    @Test
    void aSpellOnItselfComesToItsCasterAndIsNotSavedAgainst() {
        Rider onAnother = Rider.of(Condition.INVISIBLE, Until.OPEN);
        SpellMark mark = SpellMark.heldAt(2);
        assertThatThrownBy(() -> new SelfSpell(UNSEEN, mark, onAnother)).hasMessageContaining("its own caster");
        Rider saved = INVISIBLE.after(new Rider.Save(Ability.WIS, 15));
        assertThatThrownBy(() -> new SelfSpell(UNSEEN, mark, saved)).hasMessageContaining("without a save");
        assertThatThrownBy(() -> new SelfSpell(UNSEEN, null, INVISIBLE)).hasMessageContaining("marked");
    }
}
