package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** Where the attack rolls of a spell go when it has several, and that no spell but a heal is cast at the fallen. */
class SpellAttacksTest {

    private static final Grid OPEN = Grid.open(40, 12);
    private static final int SPEED = 30;
    private static final int EACH = 7;
    private static final int RAYS = 3;
    private static final String MAGE = "mage";

    /** Three rays of 7 damage each that carry 60 ft, for a slot of level 2. */
    private static final Spell THREE_RAYS = new Spell("rays", "Rays", 2, Spell.CastingTime.ACTION, 60, false,
            SpellKind.AttackDamage.of((slot, level) -> Dice.of(0, 1, EACH), DamageType.FIRE).withRays(RAYS));

    /** Its attack bonus of 13 misses Armor Class 1 on a natural 1 only, and none comes up in these tests. */
    private static Combatant aMage() {
        return new Combatant(Skirmish.spec(MAGE, Side.PARTY, 40, at(2, 5)).abilities(AbilityScores.of(10, 10, 10, 30, 10, 10))
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(2, 3)), List.of(),
                        List.of(THREE_RAYS), false)).build());
    }

    private static Combatant foe(String id, int x, int hp) {
        return new Combatant(Skirmish.spec(id, Side.ENEMY, hp, at(x, 5)).build());
    }

    private static CombatEvent.SpellCast cast(Skirmish skirmish) {
        assertThat(skirmish.of(CombatEvent.SpellCast.class)).hasSize(1);
        return skirmish.of(CombatEvent.SpellCast.class).get(0);
    }

    @Test
    void theRaysThatAreLeftGoAtTheFirstOfTheOthersThatStandsAndIsInRange() {
        Combatant target = foe("target", 6, EACH);
        Combatant tooFar = foe("too far", 15, 100);
        Combatant down = foe("down", 7, 5);
        down.takeDamage(5);
        Combatant ally = Skirmish.hero("ally", 100, at(5, 5));
        Combatant next = foe("next", 14, 100);
        Combatant after = foe("after", 8, 100);
        Combatant mage = aMage();
        Skirmish skirmish = Skirmish.on(OPEN, mage, target, tooFar, down, ally, next, after);

        assertThat(skirmish.turnOf(mage, SPEED).castSpell(THREE_RAYS, target, 2, false, List.of(target, tooFar, down, ally, next, after)))
                .hasValue(RAYS * EACH);

        assertThat(target.isConscious()).isFalse();
        assertThat(next.hp()).isEqualTo(100 - 2 * EACH);
        assertThat(List.of(tooFar.hp(), ally.hp(), after.hp())).containsOnly(100);
        assertThat(down.deathFailures()).isZero();
        assertThat(cast(skirmish)).isEqualTo(new CombatEvent.SpellCast(MAGE, "Rays", 2, 2, RAYS * EACH, RAYS * EACH, 0));
    }

    /** The first ray drops one, the second the next, and the third goes at the one after that. */
    @Test
    void eachRayFindsATargetThatStands() {
        Combatant one = foe("first", 6, EACH);
        Combatant two = foe("second", 7, EACH);
        Combatant three = foe("third", 8, 100);
        Combatant mage = aMage();
        Skirmish skirmish = Skirmish.on(OPEN, mage, one, two, three);

        skirmish.turnOf(mage, SPEED).castSpell(THREE_RAYS, one, 2, false, List.of(two, three));

        assertThat(one.isConscious() || two.isConscious()).isFalse();
        assertThat(three.hp()).isEqualTo(100 - EACH);
        assertThat(cast(skirmish).targets()).isEqualTo(RAYS);
    }

    @Test
    void whileTheTargetStandsEveryRayGoesAtIt() {
        Combatant target = foe("target", 6, 100);
        Combatant other = foe("other", 7, 100);
        Combatant mage = aMage();
        Skirmish skirmish = Skirmish.on(OPEN, mage, target, other);

        skirmish.turnOf(mage, SPEED).castSpell(THREE_RAYS, target, 2, false, List.of(other));

        assertThat(target.hp()).isEqualTo(100 - RAYS * EACH);
        assertThat(other.hp()).isEqualTo(100);
        assertThat(cast(skirmish).targets()).isEqualTo(1);
    }

    @Test
    void withNobodyNamedTheRaysThatAreLeftAreLost() {
        Combatant target = foe("target", 6, EACH);
        Combatant other = foe("other", 7, 100);
        Combatant mage = aMage();
        Skirmish skirmish = Skirmish.on(OPEN, mage, target, other);

        assertThat(skirmish.turnOf(mage, SPEED).castSpell(THREE_RAYS, target)).hasValue(EACH);

        assertThat(other.hp()).isEqualTo(100);
        assertThat(target.dead()).as("no ray goes at the fallen").isFalse();
        assertThat(target.deathFailures()).isZero();
    }

    /** A ray that goes on to another creature is rolled from that creature's stream, under the number it has in the cast. */
    @Test
    void theStreamOfARayNamesWhomItGoesAt() {
        Combatant target = foe("target", 6, EACH);
        Combatant next = foe("next", 7, 100);
        Combatant mage = aMage();
        Skirmish skirmish = Skirmish.on(OPEN, mage, target, next);

        skirmish.turnOf(mage, SPEED).castSpell(THREE_RAYS, target, 2, false, List.of(next));

        for (String drawn : List.of("mage:rays:target:atk:0", "mage:rays:next:atk:1", "mage:rays:next:atk:2")) {
            LabeledRandom secondDraw = new LabeledRandom(Skirmish.SEED);
            secondDraw.next(drawn);
            assertThat(skirmish.ctx().rng().next(drawn)).as(drawn).isEqualTo(secondDraw.next(drawn));
        }
        for (String untouched : List.of("mage:rays:target:atk:1", "mage:rays:next:atk:0")) {
            assertThat(skirmish.ctx().rng().next(untouched)).as(untouched).isEqualTo(new LabeledRandom(Skirmish.SEED).next(untouched));
        }
    }

    /** What is aimed at an enemy; a heal is meant for the fallen. */
    private enum Aimed {
        ATTACK(SpellCatalog.FIRE_BOLT),
        SAVE(SpellCatalog.SACRED_FLAME),
        AREA(SpellCatalog.FIREBALL),
        CONTROL(SpellCatalog.HOLD_PERSON);

        private final Spell spell;

        Aimed(Spell spell) {
            this.spell = spell;
        }
    }

    @ParameterizedTest
    @EnumSource(Aimed.class)
    void aSpellAtAFallenCreatureIsRefusedAndSpendsNothing(Aimed aimed) {
        Combatant down = foe("down", 6, 5);
        down.takeDamage(5);
        Combatant mage = new Combatant(Skirmish.spec(MAGE, Side.PARTY, 40, at(2, 5)).spellcasting(new SpellcastingSpec(
                Ability.INT, List.of(new SpellcastingSpec.Slot(3, 1)), List.of(), List.of(aimed.spell), false)).build());
        Skirmish skirmish = Skirmish.on(OPEN, mage, down, foe("up", 7, 100));
        TurnApi turn = skirmish.turnOf(mage, SPEED);

        assertThat(turn.castSpell(aimed.spell, down, aimed.spell.level() == 0 ? 0 : 3, false)).isEmpty();

        assertThat(turn.resources().action()).isTrue();
        assertThat(mage.slotCount(3)).isEqualTo(1);
        assertThat(skirmish.events()).isEmpty();
        assertThat(down.deathFailures()).isZero();
    }

    @Test
    void aHealIsCastOnTheFallen() {
        Combatant ally = Skirmish.hero("ally", 40, at(3, 5));
        ally.takeDamage(40);
        Combatant mage = new Combatant(Skirmish.spec(MAGE, Side.PARTY, 40, at(2, 5)).spellcasting(new SpellcastingSpec(
                Ability.WIS, List.of(new SpellcastingSpec.Slot(1, 1)), List.of(), List.of(SpellCatalog.CURE_WOUNDS), false)).build());

        assertThat(Skirmish.on(OPEN, mage, ally).turnOf(mage, SPEED).castSpell(SpellCatalog.CURE_WOUNDS, ally)).isPresent();

        assertThat(ally.isConscious()).isTrue();
    }
}
