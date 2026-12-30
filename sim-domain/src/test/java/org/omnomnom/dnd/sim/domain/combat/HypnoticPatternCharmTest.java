package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.AbilityUse;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.ConditionChange;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.AuraOfProtectionFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RageFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SelfRestorationFeature;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * Whoever fails its save against Hypnotic Pattern is Charmed, and the rest hangs on that: what rids a creature of Charmed, or keeps it
 * off, lets it act again. The wizard aims at the ogre, and the hero beside the ogre is caught with it.
 */
class HypnoticPatternCharmTest {

    private static final Grid OPEN = Grid.open(40, 12);
    private static final String WIZARD = "wizard";
    private static final String OGRE = "ogre";
    private static final String HERO = "hero";
    private static final String PALADIN = "paladin";
    private static final int SPEED = 30;
    private static final int NEVER = -1000;

    private static Combatant wizard(int dexterity) {
        SpellcastingSpec casting = new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(3, 4)), List.of(),
                List.of(SpellCatalog.HYPNOTIC_PATTERN), false);
        return new Combatant(Skirmish.spec(WIZARD, Side.PARTY, 60, at(2, 5)).abilities(dexterity(dexterity)).spellcasting(casting).build());
    }

    private static AbilityScores dexterity(int score) {
        return AbilityScores.of(10, score, 10, 10, 10, 10);
    }

    /** It never makes a Wisdom save. */
    private static CombatantSpec.Builder spec(String id, Side side, int dexterity, Cell at) {
        return Skirmish.spec(id, side, 200, at).abilities(dexterity(dexterity)).saveBonuses(Map.of(Ability.WIS, NEVER));
    }

    private static Combatant ogre() {
        return new Combatant(spec(OGRE, Side.ENEMY, 1, at(15, 5)).build());
    }

    private static Combatant hero(int dexterity, Feature... features) {
        return new Combatant(spec(HERO, Side.PARTY, dexterity, at(14, 5))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.RAGE, 1)))
                .features(Arrays.stream(features).map(FeatureFactory::shared).toList())
                .build());
    }

    private static Combatant paladin(int dexterity, Cell at) {
        return new Combatant(spec(PALADIN, Side.PARTY, dexterity, at)
                .features(List.of(() -> new AuraOfProtectionFeature(Set.of(Condition.CHARMED))))
                .build());
    }

    private static void cast(Skirmish skirmish, Combatant wizard, Combatant at) {
        assertThat(skirmish.turnOf(wizard, SPEED).castSpell(SpellCatalog.HYPNOTIC_PATTERN, at)).isPresent();
    }

    /** The wizard casts at the ogre on its first turn, and nobody does anything else but what {@code others} says. */
    private static Encounter encounter(EventLog log, Combatant wizard, Combatant ogre, Function<Combatant, TurnPolicy> others,
            Combatant... more) {
        Combatant[] all = new Combatant[more.length + 2];
        all[0] = wizard;
        all[1] = ogre;
        System.arraycopy(more, 0, all, 2, more.length);
        boolean[] cast = {false};
        TurnPolicy once = api -> {
            if (!cast[0]) {
                cast[0] = true;
                api.castSpell(SpellCatalog.HYPNOTIC_PATTERN, ogre);
            }
        };
        return Encounter.builder(OPEN, List.of(all), new LabeledRandom(Skirmish.SEED))
                .policyFor(c -> c == wizard ? once : others.apply(c)).sink(log).build();
    }

    @Test
    void whoFailsIsCharmedAndSoIncapacitatedAndDamageEndsBoth() {
        Combatant wizard = wizard(10);
        Combatant ogre = ogre();
        Skirmish skirmish = Skirmish.on(OPEN, wizard, ogre);
        cast(skirmish, wizard, ogre);

        assertThat(skirmish.events()).hasSize(3).startsWith(
                ConditionChange.gained(OGRE, Condition.CHARMED, WIZARD, "Hypnotic Pattern"),
                ConditionChange.gained(OGRE, Condition.INCAPACITATED, WIZARD, "Hypnotic Pattern"));
        assertThat(skirmish.of(CombatEvent.SpellCast.class)).extracting(CombatEvent.SpellCast::targets).containsExactly(1);

        skirmish.applier().deal(wizard, ogre, Damage.of(DamageType.FORCE, 1));

        assertThat(skirmish.of(ConditionChange.class)).filteredOn(change -> !change.applied()).containsExactly(
                ConditionChange.lost(OGRE, Condition.CHARMED, WIZARD, ConditionChange.DAMAGE),
                ConditionChange.lost(OGRE, Condition.INCAPACITATED, WIZARD, ConditionChange.DAMAGE));
        assertThat(wizard.concentratingOn()).isNull();
    }

    /** The monk acts before the wizard, so that the turn it loses is that of the second round, at the end of which it is rid of it. */
    @Test
    void aMonkLosesOneTurnAndTakesTheCharmOff() {
        EventLog log = new EventLog();
        Combatant ogre = ogre();
        Combatant monk = hero(160, new SelfRestorationFeature());
        Encounter fight = encounter(log, wizard(100), ogre, c -> TurnPolicy.IDLE, monk);

        fight.runRound();
        fight.runRound();

        assertThat(log.of(CombatEvent.Turn.class)).filteredOn(turn -> turn.id().equals(HERO))
                .extracting(CombatEvent.Turn::round).containsExactly(1);
        assertThat(log.of(AbilityUse.class)).containsExactly(AbilityUse.harmless(HERO, "Self-Restoration", AbilityUse.NO_COST));
        assertThat(log.of(ConditionChange.class)).filteredOn(change -> !change.applied()).containsExactly(
                ConditionChange.lost(HERO, Condition.CHARMED, WIZARD, ConditionChange.ENDED),
                ConditionChange.lost(HERO, Condition.INCAPACITATED, WIZARD, ConditionChange.ENDED));
        // The ogre's lost turns are the wizard's doing; the one of its own side is nobody's.
        assertThat(log.of(CombatEvent.ControlDenied.class)).extracting(CombatEvent.ControlDenied::victim).containsOnly(OGRE);
        assertThat(Conditions.canAct(ogre)).isFalse();
    }

    /** The Devotion aura: "has no effect on that ally while there", and nothing of its coming and going is an event. */
    @Test
    void anAuraThatComesLaterSuspendsItForAsLongAsItReaches() {
        Combatant wizard = wizard(10);
        Combatant ogre = ogre();
        Combatant hero = hero(10);
        Combatant paladin = paladin(10, at(30, 5));
        Skirmish skirmish = Skirmish.on(OPEN, wizard, ogre, hero, paladin);
        cast(skirmish, wizard, ogre);
        int events = skirmish.events().size();
        assertThat(Conditions.canAct(hero)).isFalse();
        assertThat(Conditions.effectiveSpeedFt(hero)).isZero();

        paladin.setPosition(at(16, 5));
        assertThat(Conditions.canAct(hero)).isTrue();
        assertThat(Conditions.effectiveSpeedFt(hero)).isEqualTo(SPEED);
        assertThat(hero.heldUntilDamaged()).isFalse();
        assertThat(wizard.concentratingOn()).isEqualTo("hypnotic-pattern");

        hero.setPosition(at(12, 5));
        assertThat(Conditions.canAct(hero)).isFalse();

        hero.setPosition(at(14, 5));
        assertThat(Conditions.canAct(hero)).isTrue();
        paladin.setHp(0);
        assertThat(Conditions.canAct(hero)).isFalse();
        assertThat(skirmish.events()).hasSize(events);
    }

    /** Held only where the walk ends: stopping on the way could leave it on the cell of an ally. */
    @Test
    void whoWalksOutOfTheAuraArrivesAndIsHeldThere() {
        Combatant wizard = wizard(10);
        Combatant ogre = ogre();
        Combatant hero = hero(10);
        Combatant paladin = paladin(10, at(30, 5));
        Skirmish skirmish = Skirmish.on(OPEN, wizard, ogre, hero, paladin);
        cast(skirmish, wizard, ogre);
        paladin.setPosition(at(16, 5));
        TurnApi turn = skirmish.turnOf(hero, SPEED);

        turn.move(Skirmish.route(at(14, 5), at(13, 5), at(12, 5), at(11, 5)));

        assertThat(hero.position()).isEqualTo(at(11, 5));
        assertThat(Conditions.canAct(hero)).isFalse();
        turn.move(Skirmish.route(at(11, 5), at(10, 5)));
        assertThat(hero.position()).isEqualTo(at(11, 5));
    }

    /** An encounter in which the paladin walks to the hero in the first round and one cell away again in the second. */
    private static Encounter comingAndGoing(EventLog log, Combatant hero, Combatant paladin, TurnPolicy ofTheHero) {
        int[] walks = {0};
        TurnPolicy walking = api -> {
            walks[0]++;
            api.move(walks[0] == 1
                    ? Skirmish.route(at(20, 5), at(19, 5), at(18, 5), at(17, 5), at(16, 5))
                    : Skirmish.route(at(16, 5), at(17, 5)));
        };
        return encounter(log, wizard(160), ogre(), c -> {
            if (c == paladin) {
                return walking;
            }
            return c == hero ? ofTheHero : TurnPolicy.IDLE;
        }, hero, paladin);
    }

    @Test
    void whatItConcentratesOnEndsAsSoonAsTheAuraHasLeftIt() {
        EventLog log = new EventLog();
        Combatant hero = hero(100);
        Combatant paladin = paladin(60, at(20, 5));
        Encounter fight = comingAndGoing(log, hero, paladin, TurnPolicy.IDLE);
        fight.runRound();
        assertThat(Conditions.canAct(hero)).isTrue();
        hero.setMarkedTarget(PALADIN);
        hero.setConcentratingOn("mark");

        fight.runRound();

        List<CombatEvent> events = log.events();
        CombatEvent lastMove = log.of(CombatEvent.Move.class).getLast();
        assertThat(events.get(events.lastIndexOf(lastMove) + 1)).isEqualTo(new CombatEvent.ConcentrationBroken(HERO));
    }

    @Test
    void itsRageEndsAsSoonAsTheAuraHasLeftIt() {
        EventLog log = new EventLog();
        RageFeature rage = new RageFeature(2, false);
        Combatant hero = hero(100, rage);
        Combatant paladin = paladin(60, at(20, 5));
        Encounter fight = comingAndGoing(log, hero, paladin, TurnApi::startLastingFeature);
        fight.runRound();
        assertThat(rage.isRaging()).isFalse();
        fight.runRound();

        assertThat(hero.resourceCount(ResourceIds.RAGE)).as("it raged in the second round").isZero();
        assertThat(rage.isRaging()).isFalse();
    }

    @Test
    void aMindlessRageKeepsItOff() {
        RageFeature rage = new RageFeature(2, false, true);
        Combatant wizard = wizard(10);
        Combatant ogre = ogre();
        Combatant raging = hero(10, rage);
        Skirmish skirmish = Skirmish.on(OPEN, wizard, ogre, raging);
        assertThat(skirmish.turnOf(raging, SPEED).startLastingFeature()).isTrue();
        cast(skirmish, wizard, ogre);
        assertThat(Conditions.canAct(raging)).isTrue();
        assertThat(skirmish.of(ConditionChange.class)).extracting(ConditionChange::target).containsOnly(OGRE);
    }

    @Test
    void aMindlessBarbarianThatIsHeldCannotStartItsRageAndOneThatIsSuspendedCanAndIsRidOfIt() {
        Combatant wizard = wizard(10);
        Combatant ogre = ogre();
        Combatant hero = hero(10, new RageFeature(2, false, true));
        Combatant paladin = paladin(10, at(30, 5));
        Skirmish skirmish = Skirmish.on(OPEN, wizard, ogre, hero, paladin);
        cast(skirmish, wizard, ogre);

        assertThat(skirmish.turnOf(hero, SPEED).startLastingFeature()).isFalse();
        assertThat(hero.resourceCount(ResourceIds.RAGE)).isOne();

        paladin.setPosition(at(16, 5));
        assertThat(skirmish.turnOf(hero, SPEED).startLastingFeature()).isTrue();
        paladin.setPosition(at(30, 5));

        assertThat(Conditions.canAct(hero)).isTrue();
        assertThat(hero.conditionList()).isEmpty();
    }
}
