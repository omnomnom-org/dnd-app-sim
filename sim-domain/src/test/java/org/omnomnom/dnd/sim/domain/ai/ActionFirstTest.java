package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.EffectSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Ending;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.CunningActionFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SteadyAimFeature;
import org.omnomnom.dnd.sim.domain.content.feature.WildShapeFeature;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * What a creature that has its action or a Bonus Action is refused while its action is there: whatever takes the Bonus Action. The
 * same creature without that limit does each of these things. What it asks of its turn it is told as any other creature is.
 */
class ActionFirstTest {

    /** What is tried on a turn, at the creature that stands there; whether it was done. */
    private interface Deed extends BiPredicate<TurnApi, Combatant> {}

    private static Arguments deed(String name, Deed deed) {
        return Arguments.of(name, deed);
    }

    private static Stream<Arguments> deeds() {
        return Stream.of(
                deed("a Quickened cantrip", (api, foe) -> api.castSpell(SpellCatalog.FIRE_BOLT, foe, 0, true).isPresent()),
                deed("a Quickened cantrip whose rays go on", (api, foe) ->
                        api.castSpell(SpellCatalog.FIRE_BOLT, foe, 0, true, List.of(foe)).isPresent()),
                deed("a Quickened spell at a point", (api, foe) ->
                        api.castSpellAt(SpellCatalog.BURNING_HANDS, new Cell(8, 5), 1, true).isPresent()),
                deed("a spell that is a Bonus Action", (api, foe) -> api.castSpell(SpellCatalog.HEX, foe).isPresent()),
                deed("moving a mark", (api, foe) -> {
                    api.self().setConcentratingOn(SpellCatalog.HUNTERS_MARK.id());
                    api.self().setMarkedTarget("gone");
                    return api.moveMark(foe);
                }),
                deed("Steady Aim", (api, foe) -> api.steadyAim()),
                deed("Second Wind", (api, foe) -> api.secondWind().isPresent()),
                deed("a Dash for a Bonus Action", (api, foe) -> api.dashForBonusAction()),
                deed("a Disengage for a Bonus Action", (api, foe) -> api.disengageForBonusAction()),
                deed("taking the form of a Beast", (api, foe) -> api.takeForm()),
                deed("leaving it", (api, foe) -> {
                    api.self().enterForm(beast());
                    return api.leaveForm();
                }));
    }

    private static CombatantSpec beast() {
        return spec("beast", Side.PARTY, new Cell(0, 0)).build();
    }

    private static CombatantSpec.Builder spec(String id, Side side, Cell at) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), 1, 100).position(at);
    }

    /** What is there to choose from is the turn's to say: an action used up is no longer ready, with that limit as without it. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aSaveActionIsReadyUntilItIsUsedUp(boolean oneOfTheTwo) {
        SaveAction roar = new SaveAction("Roar", SaveAction.Cost.ACTION, new Area.Emanation(30), Ability.DEX, 15, Dice.of(0, 1, 5), DamageType.THUNDER,
                List.of(), false, false, new SaveAction.Usage.PerDay(1), List.of(), null, null);
        Combatant hero = new Combatant(spec("hero", Side.PARTY, new Cell(5, 5)).saveActions(List.of(roar)).build());
        Combatant foe = new Combatant(spec("foe", Side.ENEMY, new Cell(6, 5)).build());
        if (oneOfTheTwo) {
            hero.applyEffect(EffectSpec.of("dretch", "Fetid Cloud", Ending.OPEN).limiting(Limits.NONE.withActionOrBonus()));
        }
        List<Boolean> ready = new ArrayList<>();
        Encounter e = Encounter.builder(Grid.open(20, 12), List.of(hero, foe), new LabeledRandom(1)).policyFor(c -> c == foe ? TurnPolicy.IDLE : api -> {
            TurnApi turn = ActionFirst.of(api);
            ready.add(turn != api);
            ready.add(turn.isReady(roar));
            ready.add(turn.useSaveAction(roar, foe.position()).isPresent());
            ready.add(turn.isReady(roar));
        }).build();
        e.rollInitiative();
        e.runRound();

        assertThat(ready).as("with the limit, ready, used, ready again").containsExactly(oneOfTheTwo, true, true, false);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("deeds")
    void whatTakesTheBonusActionIsRefusedWhileTheActionIsThere(String name, Deed deed) {
        for (boolean oneOfTheTwo : new boolean[] {false, true}) {
            Combatant hero = new Combatant(spec("hero", Side.PARTY, new Cell(5, 5))
                    .features(List.of(SteadyAimFeature::new, () -> new CunningActionFeature(true), () -> new WildShapeFeature(beast(), 5)))
                    .spellcasting(new SpellcastingSpec(Ability.CHA, List.of(new SpellcastingSpec.Slot(1, 1)), List.of(SpellCatalog.FIRE_BOLT),
                            List.of(SpellCatalog.HEX, SpellCatalog.HUNTERS_MARK, SpellCatalog.BURNING_HANDS), false))
                    .resources(List.of(ResourceSpec.longRest(ResourceIds.SORCERY, 2), ResourceSpec.longRest(ResourceIds.WILD_SHAPE, 1),
                            ResourceSpec.longRest(ResourceIds.SECOND_WIND, 2))).build());
            Combatant foe = new Combatant(spec("foe", Side.ENEMY, new Cell(8, 5)).build());
            if (oneOfTheTwo) {
                hero.applyEffect(EffectSpec.of("dretch", "Fetid Cloud", Ending.OPEN).limiting(Limits.NONE.withActionOrBonus()));
            }
            List<Boolean> done = new ArrayList<>();
            Encounter e = Encounter.builder(Grid.open(20, 12), List.of(hero, foe), new LabeledRandom(1)).policyFor(c -> c == foe ? TurnPolicy.IDLE : api -> {
                done.add(deed.test(ActionFirst.of(api), foe));
                done.add(api.resources().action());
                done.add(api.resources().bonus());
            }).build();
            e.rollInitiative();
            e.runRound();

            assertThat(done).as("done, the action there, the Bonus Action there").containsExactly(!oneOfTheTwo, true, oneOfTheTwo);
        }
    }
}
