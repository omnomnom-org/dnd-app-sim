package org.omnomnom.dnd.sim.domain.content.monster;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Regeneration;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Row;
import org.omnomnom.dnd.sim.domain.content.MonsterSource;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.ActionRow;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.DamageRow;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.MonsterRow;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.SpeedRow;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCompiler.Placement;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterFidelity.Gap;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** The Regeneration trait: Hit Points back at the start of each turn, and what stops it. */
class RegenerationTest {

    private static final String TROLL = "troll";
    private static final String TRAIT = "Regeneration";
    private static final int MAX_HP = 100;

    private static final Regeneration OF_A_TROLL = new Regeneration(15, List.of(DamageType.ACID, DamageType.FIRE));
    private static final Regeneration OF_AN_ONI = new Regeneration(10, List.of());

    // Blows that land on anything but a natural 1 and always deal the same damage.
    private static final AttackProfile BLADE = blow("Blade", 40, DamageType.SLASHING);
    private static final AttackProfile BRAND = blow("Brand", 40, DamageType.FIRE);
    private static final AttackProfile VIAL = blow("Vial", 40, DamageType.ACID);
    private static final AttackProfile FELLING_BLOW = blow("Felling blow", MAX_HP, DamageType.SLASHING);

    private static AttackProfile blow(String name, int damage, DamageType type) {
        return AttackProfile.builder(name, AttackKind.MELEE, 50, Dice.of(0, 1, damage), type).reachFt(5).build();
    }

    private static MonsterMechanics mechanics(Regeneration regeneration) {
        return new MonsterMechanics(List.of(), List.of(), 0, List.of(), Map.of(), Map.of(), Map.of(), Map.of(), regeneration,
                List.of(new Row(MonsterFidelity.SECTION_TRAIT, TRAIT, MonsterMechanics.REGENERATION)));
    }

    private static MonsterSource source(Regeneration regeneration) {
        return new MonsterSource(
                new MonsterRow(TROLL, "Troll", 15, MAX_HP, 18, 13, 20, 7, 9, 7, 5, "Giant"),
                List.of(new ActionRow(1, "action", "Rend", "melee", 7, 10, null, null)),
                List.of(new DamageRow(1, 0, 2, 6, 4, 11, 12)),
                List.of(), List.of(), List.of(new SpeedRow("walk", 30)), mechanics(regeneration));
    }

    /** What happened in a fight: the monster, the log, and the damage of the hero's blow in each round. */
    private record Fight(Combatant monster, EventLog log, List<Integer> dealt) {

        List<Integer> regained() {
            return log.of(CombatEvent.Heal.class).stream().filter(h -> h.source().equals(TROLL)).map(CombatEvent.Heal::amount).toList();
        }

        boolean tookATurn() {
            return log.of(CombatEvent.Turn.class).stream().anyMatch(t -> t.id().equals(TROLL));
        }
    }

    /**
     * A fight in which a hero strikes the monster once in each round with that round's blow (null for none) while the
     * monster and a bystander on its side stand still. The bystander keeps the fight going if the monster drops.
     */
    private static Fight fight(MonsterTemplate template, Condition condition, AttackProfile... blows) {
        Combatant monster = MonsterCompiler.spawn(template, new Placement(TROLL, Side.ENEMY, new Cell(4, 4)));
        if (condition != null) {
            monster.addCondition(condition);
        }
        Combatant hero = new Combatant(CombatantSpec.builder("hero", "Hero", Side.PARTY, 5, AbilityScores.of(16, 14, 14, 10, 10, 10), 18, 500)
                .position(new Cell(5, 4))
                .build());
        Combatant bystander = new Combatant(CombatantSpec.builder("bystander", "Bystander", Side.ENEMY, 1, AbilityScores.of(10, 10, 10, 10, 10, 10), 10, 500)
                .position(new Cell(0, 0))
                .build());
        EventLog log = new EventLog();
        List<Integer> dealt = new ArrayList<>();
        Encounter[] fight = new Encounter[1];
        TurnPolicy strike = api -> {
            AttackProfile blow = blows[fight[0].round() - 1];
            dealt.add(blow == null ? 0 : api.attack(monster, blow).orElse(0));
        };
        fight[0] = Encounter.builder(Grid.open(10, 10), List.of(monster, hero, bystander), new LabeledRandom(11))
                .policyFor(c -> c == hero ? strike : TurnPolicy.IDLE)
                .sink(log)
                .build();
        fight[0].rollInitiative();
        for (int round = 0; round < blows.length; round++) {
            fight[0].runRound();
        }
        return new Fight(monster, log, dealt);
    }

    /**
     * What the trait gives back over the fight, worked out from the log alone: at each of the monster's turns, the
     * amount (up to its maximum) unless a blow of a stopping type landed since its last turn.
     */
    private static List<Integer> expected(Fight fight, Regeneration regeneration, Map<String, DamageType> typeOf) {
        List<Integer> regained = new ArrayList<>();
        int hp = MAX_HP;
        boolean stopped = false;
        for (CombatEvent event : fight.log().events()) {
            if (event instanceof CombatEvent.Attack attack && attack.damage() > 0) {
                hp -= attack.damage();
                stopped |= regeneration.stoppedBy().contains(typeOf.get(attack.weapon()));
            } else if (event instanceof CombatEvent.Turn turn && turn.id().equals(TROLL)) {
                int back = stopped ? 0 : Math.min(regeneration.amount(), MAX_HP - hp);
                stopped = false;
                hp += back;
                if (back > 0) {
                    regained.add(back);
                }
            }
        }
        return regained;
    }

    private static final Map<String, DamageType> TYPES = Map.of(
            BLADE.name(), DamageType.SLASHING, BRAND.name(), DamageType.FIRE, VIAL.name(), DamageType.ACID);

    @Test
    void aTrollRegainsHitPointsAtTheStartOfEachOfItsTurns() {
        Fight f = fight(MonsterCompiler.compile(source(OF_A_TROLL)), null, BLADE, BLADE, null, null, null, null, null);
        int lost = f.dealt().stream().mapToInt(Integer::intValue).sum(); // a natural 1 misses, so 40 or 80
        assertThat(lost).isPositive();
        // 15 back a turn until it is whole again: never more than it has lost, and nothing logged once it is whole.
        assertThat(f.regained()).isEqualTo(expected(f, OF_A_TROLL, TYPES));
        assertThat(f.regained()).contains(15).allMatch(back -> back > 0 && back <= 15);
        assertThat(f.regained().stream().mapToInt(Integer::intValue).sum()).isEqualTo(lost);
        assertThat(f.monster().hp()).isEqualTo(MAX_HP);
    }

    @Test
    void fireOrAcidStopsItForTheTrollsNextTurnOnly() {
        for (AttackProfile burn : List.of(BRAND, VIAL)) {
            Fight f = fight(MonsterCompiler.compile(source(OF_A_TROLL)), null, burn, null, null);
            assertThat(f.dealt().get(0)).isEqualTo(40);
            assertThat(f.regained()).isEqualTo(expected(f, OF_A_TROLL, TYPES));
            // Its first turn after the burn gives nothing back; the turns after that do.
            List<CombatEvent> events = f.log().events();
            int burned = indexOf(events, e -> e instanceof CombatEvent.Attack);
            int nextTurn = burned + 1 + indexOf(events.subList(burned + 1, events.size()), RegenerationTest::isTheMonstersTurn);
            assertThat(events.subList(burned, nextTurn)).noneMatch(e -> e instanceof CombatEvent.Heal);
            assertThat(events.subList(nextTurn, events.size())).anyMatch(e -> e instanceof CombatEvent.Heal);
            assertThat(f.monster().hp()).isIn(75, 90);
        }
    }

    private static boolean isTheMonstersTurn(CombatEvent e) {
        return e instanceof CombatEvent.Turn turn && turn.id().equals(TROLL);
    }

    private static int indexOf(List<CombatEvent> events, Predicate<CombatEvent> test) {
        for (int i = 0; i < events.size(); i++) {
            if (test.test(events.get(i))) {
                return i;
            }
        }
        throw new AssertionError("no such event");
    }

    @Test
    void regenerationThatNothingStopsIsNotStoppedByFire() {
        Fight f = fight(MonsterCompiler.compile(source(OF_AN_ONI)), null, BRAND, BRAND, BRAND);
        assertThat(f.dealt()).containsExactly(40, 40, 40);
        assertThat(f.regained()).isEqualTo(expected(f, OF_AN_ONI, TYPES));
        assertThat(f.regained()).isNotEmpty().containsOnly(10);
    }

    @Test
    void itRegeneratesOnATurnItCannotAct() {
        Fight f = fight(MonsterCompiler.compile(source(OF_A_TROLL)), Condition.STUNNED, BLADE, null);
        assertThat(f.dealt().get(0)).isEqualTo(40);
        assertThat(f.tookATurn()).isFalse();
        assertThat(f.regained()).isNotEmpty().containsOnly(15);
    }

    @Test
    void aTrollAtZeroHitPointsStaysDown() {
        // The stat block has a dropped troll rise unless it was burned. Here a creature at 0 Hit Points is out of the
        // fight, and the trait gives nothing back.
        Fight f = fight(MonsterCompiler.compile(source(OF_A_TROLL)), null, FELLING_BLOW, null);
        assertThat(f.dealt().get(0)).isEqualTo(MAX_HP);
        assertThat(f.log().of(CombatEvent.Down.class)).extracting(CombatEvent.Down::id).containsExactly(TROLL);
        assertThat(f.regained()).isEmpty();
        assertThat(f.monster().hp()).isLessThanOrEqualTo(1); // 1 only on a natural 20 on its death save
    }

    @Test
    void theReferenceEnginesTrollDoesNotRegenerate() {
        MonsterTemplate legacy = MonsterCompiler.compileLegacy(source(OF_A_TROLL));
        assertThat(legacy.features()).isEmpty();
        Fight f = fight(legacy, null, BLADE, null, null);
        assertThat(f.regained()).isEmpty();
        assertThat(f.monster().hp()).isEqualTo(MAX_HP - 40);
    }

    @Test
    void theTraitIsPlayedRatherThanListedAsMissing() {
        MonsterTemplate troll = MonsterCompiler.compile(source(OF_A_TROLL));
        assertThat(troll.features()).hasSize(1);
        assertThat(troll.fidelity().gaps()).isEmpty();

        // A Regeneration trait whose text was not transcribed is still a gap.
        MonsterTemplate unread = MonsterCompiler.compile(source(null));
        assertThat(unread.features()).isEmpty();
        assertThat(unread.fidelity().gaps()).containsExactly(new Gap(MonsterFidelity.SECTION_TRAIT, TRAIT));
    }

    @Test
    void eachTrollKeepsItsOwnCount() {
        // Two trolls from one template: burning one does not stop the other.
        MonsterTemplate template = MonsterCompiler.compile(source(OF_A_TROLL));
        Combatant burned = MonsterCompiler.spawn(template, new Placement("burned", Side.ENEMY, new Cell(0, 0)));
        Combatant other = MonsterCompiler.spawn(template, new Placement("other", Side.ENEMY, new Cell(1, 0)));
        burned.noteDamage(DamageType.FIRE, 5);
        assertThat(burned.features().get(0).startOfTurnHealing(burned)).isZero();
        assertThat(other.features().get(0).startOfTurnHealing(other)).isEqualTo(15);
        // The turn after, the burned one regenerates again.
        assertThat(burned.features().get(0).startOfTurnHealing(burned)).isEqualTo(15);
        assertThat(burned.features().get(0).id()).isEqualTo("regeneration");
    }
}
