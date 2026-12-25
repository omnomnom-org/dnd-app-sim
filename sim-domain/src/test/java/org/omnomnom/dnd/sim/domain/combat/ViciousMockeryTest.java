package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.melee;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.build.SpellCatalog;
import org.omnomnom.dnd.sim.domain.content.feature.SteadyAimFeature;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTraits;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/**
 * What Vicious Mockery does to a creature that fails its save: Disadvantage on the next attack roll it makes before the end
 * of its next turn. Each rule is asked with eight weapons, so of eight streams ({@link Faces}).
 */
class ViciousMockeryTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final int SPEED = 30;
    private static final int TIMES = 8;
    private static final String OGRE = "ogre";

    private final Combatant bard = new Combatant(Skirmish.spec("bard", Side.PARTY, 1000, at(2, 5))
            .spellcasting(new SpellcastingSpec(Ability.CHA, List.of(new SpellcastingSpec.Slot(2, 1)),
                    List.of(SpellCatalog.VICIOUS_MOCKERY), List.of(SpellCatalog.HOLD_PERSON), false)).build());

    private static CombatantSpec.Builder ogreSpec(int wisdomSave) {
        return Skirmish.spec(OGRE, Side.ENEMY, 10_000, at(3, 5)).saveBonuses(Map.of(Ability.WIS, wisdomSave, Ability.DEX, 0))
                .extraAttacks(1).features(List.of(SteadyAimFeature::new));
    }

    private static Combatant ogreThatFails() {
        return new Combatant(ogreSpec(-1000).build());
    }

    private void mock(Skirmish skirmish, Combatant target) {
        assertThat(skirmish.turnOf(bard, SPEED).castSpell(SpellCatalog.VICIOUS_MOCKERY, target)).isPresent();
        skirmish.effects().turnEnds(bard);
    }

    private static Faces faces(String weapon) {
        return Faces.of(OGRE + ":" + weapon + ":bard");
    }

    private static List<Integer> rolled(Skirmish skirmish) {
        return skirmish.of(CombatEvent.Attack.class).stream().map(CombatEvent.Attack::d20).toList();
    }

    @Test
    void theNextAttackRollOfACreatureThatFailedHasDisadvantageAndOnlyThatOne() {
        Combatant ogre = ogreThatFails();
        Skirmish skirmish = Skirmish.on(OPEN, bard, ogre);
        List<Integer> expected = new ArrayList<>();
        List<Integer> plain = new ArrayList<>();
        for (int i = 0; i < TIMES; i++) {
            mock(skirmish, ogre);
            TurnApi turn = skirmish.turnOf(ogre, SPEED);
            assertThat(turn.attack(bard, melee("First " + i, 5, 0))).isPresent();
            assertThat(turn.attack(bard, melee("Second " + i, 5, 0))).isPresent();
            skirmish.effects().turnEnds(ogre);
            expected.add(faces("First " + i).withDisadvantage());
            expected.add(faces("Second " + i).plain());
            plain.add(faces("First " + i).plain());
            plain.add(faces("Second " + i).plain());
        }
        assertThat(rolled(skirmish)).containsExactlyElementsOf(expected).isNotEqualTo(plain);
        assertThat(ogre.hp()).as("it took the damage too").isLessThan(ogre.maxHp());
    }

    @Test
    void aCreatureThatSavedTakesNothingAndIsNotHindered() {
        Combatant ogre = new Combatant(ogreSpec(1000).build());
        Skirmish skirmish = Skirmish.on(OPEN, bard, ogre);
        List<Integer> expected = new ArrayList<>();
        for (int i = 0; i < TIMES; i++) {
            mock(skirmish, ogre);
            assertThat(skirmish.turnOf(ogre, SPEED).attack(bard, melee("Club " + i, 5, 0))).isPresent();
            expected.add(faces("Club " + i).plain());
        }
        assertThat(rolled(skirmish)).containsExactlyElementsOf(expected);
        assertThat(ogre.hp()).isEqualTo(ogre.maxHp());
    }

    /** Its words hurt no creature immune to Psychic damage, and hinder it all the same. */
    @Test
    void aCreatureImmuneToTheDamageIsHindered() {
        Combatant ogre = new Combatant(ogreSpec(-1000).damageResponses(Map.of(DamageType.PSYCHIC, DamageResponse.IMMUNE)).build());
        Skirmish skirmish = Skirmish.on(OPEN, bard, ogre);
        mock(skirmish, ogre);
        assertThat(ogre.hp()).isEqualTo(ogre.maxHp());
        assertThat(ogre.effects().active()).hasSize(1);
    }

    /**
     * Disadvantage on one attack roll is not worth a use of a Legendary Resistance: a cantrip does not wear a dragon down. The
     * use is still there for the spell that would hold it.
     */
    @Test
    void noLegendaryResistanceIsSpentOnIt() {
        Combatant dragon = new Combatant(ogreSpec(-1000).features(List.of(() -> new MonsterTraits.LegendaryResistance(1))).build());
        Skirmish skirmish = Skirmish.on(OPEN, bard, dragon);
        mock(skirmish, dragon);
        assertThat(dragon.hp()).isLessThan(dragon.maxHp());
        assertThat(dragon.effects().active()).hasSize(1);
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).isEmpty();
        assertThat(skirmish.turnOf(bard, SPEED).castSpell(SpellCatalog.HOLD_PERSON, dragon, 2, false)).isPresent();
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).extracting(CombatEvent.AbilityUse::ability).containsExactly("Legendary Resistance");
        assertThat(dragon.hasCondition(Condition.PARALYZED)).isFalse();
    }

    /** An attack it makes as a Reaction before its turn uses it up: the first of its turn is then a plain roll. */
    @Test
    void anOpportunityAttackUsesItUp() {
        Combatant ogre = ogreThatFails();
        Skirmish skirmish = Skirmish.on(OPEN, bard, ogre);
        List<Integer> expected = new ArrayList<>();
        for (int i = 0; i < TIMES; i++) {
            mock(skirmish, ogre);
            assertThat(skirmish.resolvers().weapons().resolve(ogre, bard, melee("Reaction " + i, 5, 0), WeaponAttackResolver.Source.OPPORTUNITY))
                    .isPresent();
            assertThat(ogre.effects().active()).isEmpty();
            assertThat(skirmish.turnOf(ogre, SPEED).attack(bard, melee("Club " + i, 5, 0))).isPresent();
            skirmish.effects().turnEnds(ogre);
            expected.add(faces("Club " + i).plain());
        }
        assertThat(rolled(skirmish)).containsExactlyElementsOf(expected);
    }

    /** It lasts through the turns of others and the start of the creature's own, to the end of it, whether or not it acts. */
    @Test
    void itIsGoneAtTheEndOfTheCreaturesNextTurnAndNotBefore() {
        Combatant ogre = ogreThatFails();
        Combatant other = Skirmish.hero("other", 40, at(5, 5));
        Skirmish skirmish = Skirmish.on(OPEN, bard, ogre, other);
        mock(skirmish, ogre);
        skirmish.effects().turnStarts(other);
        skirmish.effects().turnEnds(other);
        skirmish.effects().turnStarts(ogre);
        assertThat(ogre.effects().active()).hasSize(1);

        skirmish.effects().turnEnds(ogre);

        assertThat(ogre.effects().active()).isEmpty();
    }

    /** A saving throw is no attack roll. */
    @Test
    void aSaveDoesNotUseItUp() {
        Combatant ogre = ogreThatFails();
        Skirmish skirmish = Skirmish.on(OPEN, bard, ogre);
        mock(skirmish, ogre);
        new Rolls(skirmish.ctx()).save("a save", ogre, SavingThrow.against(Ability.DEX, 10), "tag");
        assertThat(ogre.effects().active()).hasSize(1);
    }

    /** Mocked, and it takes aim: a plain roll, which uses up the one and the other. */
    @Test
    void withAnAdvantagePendingTooTheRollIsPlainAndBothAreUsedUp() {
        Combatant ogre = ogreThatFails();
        Skirmish skirmish = Skirmish.on(OPEN, bard, ogre);
        List<Integer> expected = new ArrayList<>();
        for (int i = 0; i < TIMES; i++) {
            mock(skirmish, ogre);
            TurnApi turn = skirmish.turnOf(ogre, SPEED);
            assertThat(turn.steadyAim()).isTrue();
            for (String weapon : List.of("First " + i, "Second " + i)) {
                assertThat(turn.attack(bard, melee(weapon, 5, 0))).isPresent();
                expected.add(faces(weapon).plain());
            }
            skirmish.effects().turnEnds(ogre);
        }
        assertThat(rolled(skirmish)).containsExactlyElementsOf(expected);
    }

    @Test
    void aCreatureThatTheDamageDropsIsNotHindered() {
        Combatant ogre = ogreThatFails();
        ogre.setHp(1);
        mock(Skirmish.on(OPEN, bard, ogre), ogre);
        assertThat(ogre.isDying()).isTrue();
        assertThat(ogre.effects().active()).isEmpty();
    }
}
