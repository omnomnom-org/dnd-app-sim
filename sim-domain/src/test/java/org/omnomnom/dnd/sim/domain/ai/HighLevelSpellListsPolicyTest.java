package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/**
 * A caster with any list of spells plays a fight: the policy casts what is on it, in a slot that holds it, and each damage spell of
 * level 4 and up is cast by a caster that has nothing else to spend a slot on. It stands until the policy test over the lists that
 * people pick takes its place, which builds these casters from a class and its list.
 */
class HighLevelSpellListsPolicyTest {

    private static final Grid FIELD = Grid.open(30, 20);
    private static final int CASTER_LEVEL = 17;
    private static final int ROUNDS = 10;
    private static final int RANDOM_LISTS = 60;
    private static final List<Integer> SLOTS = List.of(4, 3, 3, 3, 3, 2, 2, 1, 1);
    private static final List<Spell> NEW = List.of(SpellCatalog.VITRIOLIC_SPHERE, SpellCatalog.BLIGHT, SpellCatalog.ICE_STORM,
            SpellCatalog.CONE_OF_COLD, SpellCatalog.FLAME_STRIKE, SpellCatalog.CHAIN_LIGHTNING, SpellCatalog.DISINTEGRATE,
            SpellCatalog.CIRCLE_OF_DEATH, SpellCatalog.HARM, SpellCatalog.FINGER_OF_DEATH, SpellCatalog.FIRE_STORM,
            SpellCatalog.METEOR_SWARM);
    private static final List<Spell> OLD = List.of(SpellCatalog.BURNING_HANDS, SpellCatalog.SCORCHING_RAY, SpellCatalog.FIREBALL,
            SpellCatalog.HOLD_PERSON, SpellCatalog.HYPNOTIC_PATTERN, SpellCatalog.GUIDING_BOLT, SpellCatalog.CURE_WOUNDS);
    private static final List<DamageType> PROOFS = List.of(DamageType.FIRE, DamageType.COLD, DamageType.NECROTIC, DamageType.ACID,
            DamageType.RADIANT, DamageType.LIGHTNING);

    private static List<SpellcastingSpec.Slot> slots() {
        return IntStream.range(0, SLOTS.size()).mapToObj(i -> new SpellcastingSpec.Slot(i + 1, SLOTS.get(i))).toList();
    }

    private static CombatantSpec.Builder caster(List<Spell> spells) {
        return CombatantSpec.builder("caster", "caster", Side.PARTY, CASTER_LEVEL, AbilityScores.of(10, 14, 14, 20, 20, 10), 17, 120)
                .position(new Cell(4, 10))
                .spellcasting(new SpellcastingSpec(Ability.INT, slots(), List.of(SpellCatalog.FIRE_BOLT), spells, false));
    }

    private static AttackProfile claw() {
        return AttackProfile.builder("Claw", AttackKind.MELEE, 7, Dice.of(2, 6, 4), DamageType.SLASHING).reachFt(5).build();
    }

    private static CombatantSpec.Builder ogre(String id, Cell at) {
        return CombatantSpec.builder(id, id, Side.ENEMY, 9, AbilityScores.of(18, 10, 16, 8, 8, 8), 14, 150)
                .position(at).attacks(List.of(claw()));
    }

    private static CombatantSpec.Builder guard() {
        return CombatantSpec.builder("guard", "guard", Side.PARTY, CASTER_LEVEL, AbilityScores.of(20, 12, 16, 8, 10, 8), 20, 180)
                .position(new Cell(12, 10)).attacks(List.of(claw()));
    }

    private static List<CombatEvent> fight(long seed, List<Spell> spells, List<CombatantSpec.Builder> foes) {
        Combatant caster = new Combatant(caster(spells).build());
        List<Combatant> all = new ArrayList<>(List.of(caster, new Combatant(guard().build())));
        foes.forEach(foe -> all.add(new Combatant(foe.build())));
        EventLog log = new EventLog();
        Encounter.builder(FIELD, all, new LabeledRandom(seed)).policyFor(c -> TacticalPolicy.DEFAULT).sink(log).build().run(ROUNDS);
        return log.events();
    }

    private static List<CombatEvent.SpellCast> castsOfTheCaster(List<CombatEvent> events) {
        return events.stream().filter(CombatEvent.SpellCast.class::isInstance).map(CombatEvent.SpellCast.class::cast)
                .filter(cast -> cast.caster().equals("caster")).toList();
    }

    static Stream<Spell> newSpells() {
        return NEW.stream();
    }

    @ParameterizedTest
    @MethodSource("newSpells")
    void aCasterWithNothingElseCastsIt(Spell spell) {
        List<CombatEvent> events = fight(11, List.of(spell),
                List.of(ogre("one", new Cell(14, 10)), ogre("two", new Cell(15, 10)), ogre("three", new Cell(15, 11))));
        assertThat(castsOfTheCaster(events)).filteredOn(cast -> cast.spell().equals(spell.name())).isNotEmpty()
                .allSatisfy(cast -> assertThat(cast.slotLevel()).isGreaterThanOrEqualTo(spell.level()));
    }

    private static int draw(Rng rng, int below) {
        return (int) (rng.next() * below);
    }

    private static List<Spell> randomList(Rng rng) {
        List<Spell> from = new ArrayList<>(NEW);
        from.addAll(OLD);
        int size = 1 + draw(rng, 6);
        List<Spell> list = new ArrayList<>();
        while (list.size() < size) {
            list.add(from.remove(draw(rng, from.size())));
        }
        return list;
    }

    private static List<CombatantSpec.Builder> randomFoes(Rng rng) {
        return IntStream.range(0, 1 + draw(rng, 4)).mapToObj(i -> {
            CombatantSpec.Builder foe = ogre("foe" + i, new Cell(13 + draw(rng, 10), 6 + i * 2))
                    .damageResponses(Map.of(PROOFS.get(draw(rng, PROOFS.size())), DamageResponse.IMMUNE));
            return draw(rng, 4) == 0 ? foe.creatureType("plant") : foe.creatureType("humanoid");
        }).toList();
    }

    @Test
    void anyListIsPlayedWithinItsSlots() {
        List<String> wrong = new ArrayList<>();
        int casts = 0;
        for (int seed = 0; seed < RANDOM_LISTS; seed++) {
            Rng rng = new LabeledRandom(seed).stream("list");
            List<Spell> spells = randomList(rng);
            Map<String, Integer> levels = Stream.concat(spells.stream(), Stream.of(SpellCatalog.FIRE_BOLT))
                    .collect(Collectors.toMap(Spell::name, Spell::level));
            int[] spent = new int[SLOTS.size() + 1];
            for (CombatEvent.SpellCast cast : castsOfTheCaster(fight(seed, spells, randomFoes(rng)))) {
                casts++;
                Integer level = levels.get(cast.spell());
                if (level == null || level > 0 && (cast.slotLevel() < level || ++spent[cast.slotLevel()] > SLOTS.get(cast.slotLevel() - 1))) {
                    wrong.add(seed + ": " + cast);
                }
            }
        }
        assertThat(wrong).isEmpty();
        assertThat(casts).isGreaterThan(RANDOM_LISTS);
    }
}
