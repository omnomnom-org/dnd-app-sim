package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.EffectSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Ending;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** The hold of a spell takes .35 of a turn a round from a creature, and the policy casts it where that is worth an action. */
class EntanglePolicyTest {

    private static final int AC = 12;
    private static final Grid FIELD = Grid.open(30, 12);
    private static final int BLOW = 20;
    private static final String BOW = "Bow";
    private static final String ENTANGLE = "Entangle";

    /** Never saves against it, and strikes as hard as the caster shoots. */
    private static Combatant foe(String id, int x) {
        AttackProfile claw = SureBlow.usual(AC, "Claw", AttackKind.MELEE, BLOW, DamageType.SLASHING).reachFt(5).build();
        return new Combatant(CombatantSpec.builder(id, id, Side.ENEMY, 5, AbilityScores.allTens(), AC, 1000)
                .position(new Cell(x, 5)).attacks(List.of(claw)).saveBonuses(Map.of(Ability.STR, -60)).build());
    }

    private static Combatant caster(List<AttackProfile> weapons) {
        return new Combatant(CombatantSpec.builder("druid", "druid", Side.PARTY, 5, AbilityScores.allTens(), AC, 1000)
                .position(new Cell(5, 5)).attacks(weapons)
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(new SpellcastingSpec.Slot(1, 2)), List.of(),
                        List.of(SpellCatalog.ENTANGLE), false))
                .build());
    }

    private static List<String> does(Combatant active, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(active));
        all.addAll(List.of(others));
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(FIELD, all, new LabeledRandom(7))
                .policyFor(c -> c == active ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        List<String> done = new ArrayList<>();
        for (CombatEvent event : log.events()) {
            if (event instanceof CombatEvent.Attack attack && attack.attacker().equals(active.id())) {
                done.add(attack.weapon());
            } else if (event instanceof CombatEvent.SpellCast cast) {
                done.add(cast.spell());
            }
        }
        return done;
    }

    /**
     * Holding one is worth .7 of its blow (two rounds of .35), less than a shot that is as good as that blow; holding two is worth
     * 1.4 of it, more. At a whole turn a round one would be enough, and at much less than .25 two would not be.
     */
    @ParameterizedTest
    @CsvSource({"1, Bow", "2, Entangle"})
    void itIsCastWhenTheHoldIsWorthMoreThanTheShot(int foes, String done) {
        Combatant caster = caster(List.of(SureBlow.usual(AC, BOW, AttackKind.RANGED, BLOW, DamageType.PIERCING).rangeFt(120).build()));
        Combatant[] enemies = foes == 1 ? new Combatant[] {foe("one", 15)} : new Combatant[] {foe("one", 15), foe("two", 16)};

        assertThat(does(caster, enemies)).containsExactly(done);
    }

    /** A second hold takes nothing more from them, however many there are. */
    @Test
    void itIsNotCastOnFoesThatAreRestrainedAlready() {
        Combatant caster = caster(List.of(SureBlow.usual(AC, BOW, AttackKind.RANGED, BLOW, DamageType.PIERCING).rangeFt(120).build()));
        Combatant[] enemies = {foe("one", 15), foe("two", 16), foe("three", 17)};
        for (Combatant foe : enemies) {
            foe.applyEffect(EffectSpec.of("other", "Net", Ending.OPEN, Condition.RESTRAINED));
        }

        assertThat(does(caster, enemies)).containsExactly(BOW);
    }

    /** Whoever casts it is not caught, so the plants may come up around them. */
    @Test
    void itIsCastOnTheFoesAroundTheCaster() {
        Combatant caster = caster(List.of());

        assertThat(does(caster, foe("one", 4), foe("two", 6))).containsExactly(ENTANGLE);
        assertThat(caster.isHeld()).isFalse();
    }
}
