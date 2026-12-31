package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * What a creature does while its thorns lie. Moonbeam does its damage at once and may take their place; it is worth 16.5 on two that
 * stand together, less 3 for the slot. A bow is expected to deal six tenths of its damage.
 */
class ThornsHeldTest {

    private static final int AC = 12;
    private static final Grid FIELD = Grid.open(34, 12);
    private static final Cell PAIR = new Cell(15, 5);
    private static final Cell FAR = new Cell(28, 5);
    private static final String BOW = "Bow";

    /** What the druid holds from its first turn. */
    enum Held {
        THORNS, PLANTS, A_PERSON, A_BLESSING;

        private Spell spell() {
            return switch (this) {
                case THORNS -> SpellCatalog.SPIKE_GROWTH;
                case PLANTS -> SpellCatalog.ENTANGLE;
                case A_PERSON -> SpellCatalog.HOLD_PERSON;
                case A_BLESSING -> SpellCatalog.BLESS;
            };
        }

        private boolean cast(TurnApi turn, Combatant held, Combatant friend) {
            return switch (this) {
                case THORNS -> turn.castSpellAt(spell(), FAR, 2, false).isPresent();
                case PLANTS -> turn.castSpellAt(spell(), PAIR, 2, false).isPresent();
                case A_PERSON -> turn.castSpell(spell(), held, 2, false).isPresent();
                case A_BLESSING -> turn.castSpell(spell(), friend, 2, false).isPresent();
            };
        }
    }

    private static CombatantSpec.Builder creature(String id, Side side, Cell at, AttackProfile attack) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), AC, 1000).position(at).attacks(List.of(attack));
    }

    private static Combatant foe(String id, Cell at) {
        AttackProfile claw = SureBlow.usual(AC, "Claw", AttackKind.MELEE, 20, DamageType.SLASHING).reachFt(5).build();
        return new Combatant(creature(id, Side.ENEMY, at, claw)
                .abilities(new AbilityScores(10, 10, 10, 10, 1, 10))
                .creatureType("humanoid")
                .build());
    }

    private static Combatant druid(Spell first, Spell second, int bowDamage) {
        AttackProfile bow = SureBlow.usual(AC, BOW, AttackKind.RANGED, bowDamage, DamageType.PIERCING).rangeFt(120).build();
        return new Combatant(creature("druid", Side.PARTY, new Cell(5, 5), bow)
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(new SpellcastingSpec.Slot(2, 3)), List.of(),
                        List.of(first, second), false))
                .build());
    }

    @ParameterizedTest
    @CsvSource({
        "THORNS, 5, Moonbeam",
        "THORNS, 30, Bow",
        "PLANTS, 1, Bow",
        "A_PERSON, 1, Bow",
        "A_BLESSING, 1, Bow"
    })
    void moonbeamTakesThePlaceOfThornsOnlyWhereItIsWorthMore(Held held, int bowDamage, String done) {
        assertThat(castsOrShoots(held, SpellCatalog.MOONBEAM, bowDamage)).containsExactly(done);
    }

    /** A hold would be worth far more than the bow, and it would end the thorns: only damage done at once takes their place. */
    @Test
    void aHoldDoesNotTakeThePlaceOfThorns() {
        assertThat(castsOrShoots(Held.THORNS, SpellCatalog.HOLD_PERSON, 1)).containsExactly(BOW);
    }

    /**
     * What the druid does in the turn after the one it spends on what it holds. The thorns are lifted in that turn exactly if it casts
     * Moonbeam.
     */
    private static List<String> castsOrShoots(Held held, Spell other, int bowDamage) {
        Combatant druid = druid(held.spell(), other, bowDamage);
        Combatant first = foe("first", PAIR);
        Combatant second = foe("second", new Cell(16, 5));
        Combatant third = foe("third", FAR);
        Combatant friend = new Combatant(creature("friend", Side.PARTY, new Cell(4, 5),
                SureBlow.usual(AC, "Sword", AttackKind.MELEE, 1, DamageType.SLASHING).reachFt(5).build()).build());
        List<String> did = new ArrayList<>();
        boolean[] holds = {false};
        TurnPolicy policy = turn -> {
            if (holds[0]) {
                TacticalPolicy.DEFAULT.act(turn);
            } else {
                holds[0] = held.cast(turn, first, friend);
            }
        };
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(FIELD, List.of(druid, friend, first, second, third), new LabeledRandom(7))
                .policyFor(c -> c == druid ? policy : TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        assertThat(druid.concentratingOn()).isEqualTo(held.spell().id());
        int before = log.events().size();
        fight.runRound();
        for (CombatEvent event : log.events().subList(before, log.events().size())) {
            if (event instanceof CombatEvent.Attack attack && attack.attacker().equals("druid")) {
                did.add(attack.weapon());
            } else if (event instanceof CombatEvent.SpellCast cast && cast.caster().equals("druid")) {
                did.add(cast.spell());
            }
        }
        assertThat(log.events().stream().anyMatch(CombatEvent.GroundLifted.class::isInstance)).isEqualTo(did.contains("Moonbeam"));
        return did;
    }
}
