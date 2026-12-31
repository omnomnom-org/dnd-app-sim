package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.build.SpeciesSheets;
import org.omnomnom.dnd.sim.domain.content.feature.HellishRebukeFeature;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesOption;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** The spells of a lineage or a legacy in a fight: the free Hold Person, and False Life before the first turn. */
class LineageSpellsFightTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final String HERO = "hero";

    private static CombatantSpec.Builder base() {
        return Skirmish.spec(HERO, Side.PARTY, 50, at(6, 5));
    }

    private static Combatant abyssal() {
        CombatantSpec.Builder caster = base().spellcasting(new SpellcastingSpec(Ability.INT,
                List.of(new SpellcastingSpec.Slot(2, 1)), List.of(), List.of(), false));
        return new Combatant(SpeciesSheets.of(caster, SpeciesOption.ABYSSAL));
    }

    private static boolean holds(Skirmish skirmish, Combatant caster, Combatant foe) {
        return skirmish.turnOf(caster, 30).castSpell(SpellCatalog.HOLD_PERSON, foe, null, false).isPresent();
    }

    @Test
    void theFirstHoldPersonOfALegacyTakesNoSlotAndTheSecondDoes() {
        Combatant caster = abyssal();
        Combatant foe = Skirmish.foe("foe", at(8, 5));
        Skirmish skirmish = Skirmish.on(OPEN, caster, foe);

        assertThat(holds(skirmish, caster, foe)).isTrue();
        assertThat(caster.slotCount(2)).isEqualTo(1);
        assertThat(caster.resourceCount(SpellCatalog.HOLD_PERSON.id())).isZero();
        assertThat(holds(skirmish, caster, foe)).isTrue();
        assertThat(caster.slotCount(2)).isZero();
        assertThat(holds(skirmish, caster, foe)).isFalse();
    }

    /** A caster that put its weapon away for a spell on its own turn has the hand until it attacks with it again. */
    @Test
    void theRebukeOfATieflingWhoPutTheWeaponAwayHasItsHand() {
        Combatant tiefling = new Combatant(base().features(List.of(FeatureFactory.shared(new HellishRebukeFeature(15, true))))
                .resources(List.of(ResourceSpec.longRest(HellishRebukeFeature.ID, 1)))
                .build());
        Combatant foe = Skirmish.foe("foe", at(8, 5));
        Feature rebuke = tiefling.features().getFirst();

        assertThat(rebuke.strikesBack(tiefling, foe, 10)).isEmpty();
        tiefling.stowWeapon();
        assertThat(rebuke.strikesBack(tiefling, foe, 10)).isPresent();
    }

    private static Combatant chthonic() {
        return new Combatant(SpeciesSheets.of(base(), SpeciesOption.CHTHONIC));
    }

    private static EventLog opening(Combatant hero) {
        EventLog log = new EventLog();
        Encounter encounter = Encounter
                .builder(OPEN, List.of(hero, Skirmish.foe("foe", at(12, 5))), new LabeledRandom(Skirmish.SEED))
                .policyFor(c -> TurnPolicy.IDLE)
                .sink(log)
                .build();
        encounter.rollInitiative();
        return log;
    }

    @Test
    void falseLifeIsCastAfterInitiativeAndBeforeTheFirstTurn() {
        Combatant tiefling = chthonic();

        List<CombatEvent> events = opening(tiefling).events();

        assertThat(events).extracting(event -> event.getClass().getSimpleName())
                .containsExactly("Initiative", "SpellCast");
        assertThat(events.getLast()).isEqualTo(new CombatEvent.SpellCast(HERO, "False Life", 1, 1, 0, 0, 0));
        assertThat(tiefling.tempHp()).isBetween(6, 12);
        assertThat(tiefling.resourceCount("false-life")).isZero();
    }

    @Test
    void falseLifeIsCastOnceBetweenLongRests() {
        Combatant tiefling = chthonic();
        opening(tiefling);

        assertThat(opening(tiefling).of(CombatEvent.SpellCast.class)).isEmpty();
        tiefling.longRest();
        assertThat(opening(tiefling).of(CombatEvent.SpellCast.class)).hasSize(1);
    }

    /** As one that was befuddled in the fight before and is not rid of it. */
    @Test
    void aHeroThatIsKeptFromCastingKeepsItsFalseLife() {
        Combatant tiefling = chthonic();
        tiefling.applyEffect(EffectSpec.of("foe", "Befuddlement", Ending.OPEN).limiting(Limits.NONE.barringSpells()));

        assertThat(opening(tiefling).of(CombatEvent.SpellCast.class)).isEmpty();
        assertThat(tiefling.resourceCount("false-life")).isEqualTo(1);
    }

    @Test
    void aHeroThatIsDownCastsNothingBeforeTheFight() {
        Combatant tiefling = chthonic();
        tiefling.takeDamage(tiefling.hp());

        assertThat(opening(tiefling).of(CombatEvent.SpellCast.class)).isEmpty();
        assertThat(tiefling.resourceCount("false-life")).isEqualTo(1);
    }
}
