package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Replacement;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Routine;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Step;
import org.omnomnom.dnd.sim.domain.content.MonsterSource;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.ActionRow;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.DamageRow;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCompiler;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * An audit of every monster in the seeds: put it next to a target that cannot fall, let the service's policy play one
 * round, and compare the attacks it makes with the attacks its stat block says it makes. The stat block's side is
 * worked out here, from the seed rows and the transcription, without the monster compiler, so a mistake in how the
 * compiler or the policy puts a turn together shows up as a difference.
 */
class MonsterDamageAuditTest {

    private static final String MONSTER = "monster";
    private static final double TOLERANCE = 1e-9;

    static SqliteContentSource source;
    static List<MonsterSource> sources;
    static MonsterCatalog catalog;

    @BeforeAll
    static void load() {
        source = SqliteContentSource.open();
        sources = source.monsterSources();
        catalog = MonsterCatalog.load(source);
    }

    @AfterAll
    static void close() {
        source.close();
    }

    // ---- what the stat block says ---------------------------------------------------------------

    /** One attack of a routine: what it deals at best, and the attacks it may be made with. */
    private record Slot(double damage, List<String> attacks) {}

    private static double mean(DamageRow row) {
        boolean hasDice = row.damageDiceCount() != null && row.damageDiceCount() != 0
                && row.damageDiceSides() != null && row.damageDiceSides() != 0;
        if (!hasDice) {
            return row.damageAvg();
        }
        return row.damageDiceCount() * (row.damageDiceSides() + 1) / 2.0 + (row.damageBonus() != null ? row.damageBonus() : 0);
    }

    /** Average damage of a hit with each at-will attack: the dice it always rolls plus any plain number. */
    private static Map<String, Double> printedAttacks(MonsterSource src) {
        MonsterMechanics m = src.mechanics();
        Map<String, Double> out = new LinkedHashMap<>();
        for (ActionRow a : src.actions()) {
            boolean atWill = a.actionSection().equals("action") && a.attackKind() != null && !m.limitedUse().containsKey(a.actionName());
            if (!atWill) {
                continue;
            }
            List<DamageRow> rows = src.damage().stream()
                    .filter(d -> d.monsterActionID() == a.monsterActionID())
                    .sorted(Comparator.comparingInt(DamageRow::damageIndex))
                    .toList();
            List<Integer> conditional = m.conditionalDamage().getOrDefault(a.actionName(), List.of());
            double total = 0;
            int terms = 0;
            for (int i = 0; i < rows.size(); i++) {
                if (!conditional.contains(i)) {
                    total += mean(rows.get(i));
                    terms++;
                }
            }
            if (m.flatDamage().containsKey(a.actionName())) {
                total += m.flatDamage().get(a.actionName()).amount();
                terms++;
            }
            if (terms > 0) {
                out.put(a.actionName(), total);
            }
        }
        return out;
    }

    private static OptionalDouble strongest(List<String> names, Map<String, Double> attacks) {
        return names.stream().filter(attacks::containsKey).mapToDouble(attacks::get).max();
    }

    /** The slots of one Multiattack alternative, after the swaps the stat block allows, each at its best. */
    private static List<Slot> slots(Routine routine, List<Replacement> replacements, Map<String, Double> attacks) {
        List<Slot> slots = new ArrayList<>();
        for (Step step : routine.steps()) {
            OptionalDouble best = strongest(step.attacks(), attacks);
            for (int i = 0; best.isPresent() && i < step.count(); i++) {
                slots.add(new Slot(best.getAsDouble(), step.attacks()));
            }
        }
        for (Replacement swap : replacements) {
            OptionalDouble with = strongest(swap.attacks(), attacks);
            if (with.isEmpty()) {
                continue;
            }
            // The monster gives up the attacks that deal the least (or the one the stat block names).
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < slots.size(); i++) {
                if (swap.target() == null || slots.get(i).attacks().contains(swap.target())) {
                    order.add(i);
                }
            }
            order.sort(Comparator.comparingDouble(i -> slots.get(i).damage()));
            int count = swap.target() != null || swap.count() == 0 ? order.size() : Math.min(swap.count(), order.size());
            for (int i : order.subList(0, count)) {
                slots.set(i, new Slot(Math.max(slots.get(i).damage(), with.getAsDouble()), slots.get(i).attacks()));
            }
        }
        return slots;
    }

    /** The most a turn's attacks deal if all of them hit: the best Multiattack alternative, or the best single attack. */
    private static double printedTurn(MonsterSource src, Map<String, Double> attacks) {
        double best = attacks.values().stream().mapToDouble(Double::doubleValue).max().orElse(0);
        for (Routine routine : src.mechanics().routines()) {
            if (routine.condition() == null) {
                double total = slots(routine, src.mechanics().replacements(), attacks).stream().mapToDouble(Slot::damage).sum();
                best = Math.max(best, total);
            }
        }
        return best;
    }

    // ---- what the engine plays -----------------------------------------------------------------

    private record Played(List<String> onItsTurn, int legendary) {}

    private static Played play(MonsterTemplate template) {
        Combatant monster = MonsterCompiler.spawn(template, new MonsterCompiler.Placement(MONSTER, Side.ENEMY, new Cell(4, 4)));
        Combatant target = new Combatant(CombatantSpec.builder("target", "Target", Side.PARTY, 1, AbilityScores.of(10, 10, 10, 10, 10, 10), 10, 1_000_000)
                .position(new Cell(5, 4))
                .build());
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(Grid.open(10, 10), List.of(monster, target), new LabeledRandom(7))
                .policyFor(c -> c == monster ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE)
                .sink(log)
                .build();
        e.rollInitiative();
        e.runRound();
        List<String> onItsTurn = new ArrayList<>();
        boolean itsTurn = false;
        for (CombatEvent event : log.events()) {
            if (event instanceof CombatEvent.Turn turn) {
                itsTurn = turn.id().equals(MONSTER);
            } else if (itsTurn && event instanceof CombatEvent.Attack attack && attack.attacker().equals(MONSTER)) {
                onItsTurn.add(attack.weapon());
            }
        }
        return new Played(onItsTurn, log.of(CombatEvent.Legendary.class).size());
    }

    // ---- the audit -----------------------------------------------------------------------------

    @Test
    void everyMonsterMakesTheAttacksItsStatBlockGivesIt() {
        List<String> differences = new ArrayList<>();
        int audited = 0;
        for (MonsterSource src : sources) {
            Map<String, Double> attacks = printedAttacks(src);
            if (attacks.isEmpty()) {
                continue;
            }
            audited++;
            double printed = printedTurn(src, attacks);
            Played played = play(catalog.require(src.monster().monsterSlug()));
            double dealt = played.onItsTurn().stream().mapToDouble(attacks::get).sum();
            if (Math.abs(dealt - printed) > TOLERANCE) {
                differences.add(src.monster().monsterSlug() + ": stat block " + printed + ", played " + dealt + " " + played.onItsTurn());
            }
        }
        assertThat(audited).isEqualTo(337);
        assertThat(differences).as("monsters whose turn in the engine is not the turn their stat block prints").isEmpty();
    }

    @Test
    void everyAttackDealsWhatItsStatBlockPrints() {
        List<String> differences = new ArrayList<>();
        for (MonsterSource src : sources) {
            Map<String, Double> printed = printedAttacks(src);
            MonsterTemplate t = catalog.require(src.monster().monsterSlug());
            Map<String, Double> compiled = new LinkedHashMap<>();
            t.attacks().forEach(a -> compiled.merge(a.name(), a.averageDamage(), Math::max));
            if (!compiled.equals(printed)) {
                differences.add(t.slug() + ": stat block " + printed + ", compiled " + compiled);
            }
        }
        assertThat(differences).isEmpty();
    }

    @Test
    void aLegendaryCreatureInReachSpendsALegendaryActionAfterAnotherCreaturesTurn() {
        List<String> differences = new ArrayList<>();
        int bosses = 0;
        for (MonsterTemplate t : catalog.all()) {
            int expected = t.legendaryOptions().isEmpty() ? 0 : 1;
            bosses += expected;
            int played = play(t).legendary();
            if (played != expected) {
                differences.add(t.slug() + ": expected " + expected + " legendary attack(s) in the round, played " + played);
            }
        }
        // 32 stat blocks have legendary actions; in 27 of them one of the options is an attack.
        assertThat(bosses).isEqualTo(27);
        assertThat(differences).isEmpty();
    }
}
