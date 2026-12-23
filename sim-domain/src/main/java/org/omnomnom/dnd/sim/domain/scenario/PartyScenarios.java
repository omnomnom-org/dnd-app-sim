package org.omnomnom.dnd.sim.domain.scenario;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.content.build.Fillers;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.core.Tiers;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/**
 * The reference-party harness: party-scaled encounters and party assembly with the hero substituted into its role
 * slot. Encounter sizing scales with the party and is tuned to be hard but winnable, not matched to the exact XP
 * budget (a party-harness v1 choice).
 */
public final class PartyScenarios {

    private PartyScenarios() {}

    /**
     * The difficulties of a party's library, the same at every level. At Low the reference party wins nearly
     * everything, which the rules intend and which tells no build from another. The set is the one knob when a
     * library stops telling builds apart; see docs/scenarios.md.
     */
    public static final List<Difficulty> DIFFICULTIES = List.of(Difficulty.MODERATE, Difficulty.HIGH);

    private static final MapLayout MAP = Maps.PARTY_FIELD;

    /** Enemy group: {@code perMember} scales with party size, {@code count} is fixed (for example a lone boss). */
    private record Group(String slug, int perMember, int count) {}

    private record Spec(String id, List<Group> enemies) {}

    private static Group perMember(String slug, int n) {
        return new Group(slug, n, 0);
    }

    private static Group fixed(String slug, int n) {
        return new Group(slug, 0, n);
    }

    // Level 5: hordes of weak foes so allies take real damage and a healer has work to do.
    private static final List<Spec> LEVEL_5 = List.of(
            new Spec("horde", List.of(perMember(MonsterSlugs.GOBLIN_WARRIOR, 5))),
            new Spec("mixed", List.of(perMember("bugbear-warrior", 2), perMember(MonsterSlugs.GOBLIN_WARRIOR, 2))));

    // Level 11: a legendary dragon boss with fixed adds, and a pack of CR-5 brutes.
    private static final List<Spec> LEVEL_11 = List.of(
            new Spec("boss-young-dragon", List.of(fixed("young-red-dragon", 1), fixed(MonsterSlugs.WINTER_WOLF, 2))),
            new Spec("troll-pack", List.of(perMember(MonsterSlugs.TROLL, 1))));

    // Level 17: an adult dragon boss and a fire-giant pack.
    private static final List<Spec> LEVEL_17 = List.of(
            new Spec("boss-adult-dragon", List.of(fixed("adult-red-dragon", 1), fixed(MonsterSlugs.TROLL, 2))),
            new Spec("giant-pack", List.of(fixed("fire-giant", 1), perMember(MonsterSlugs.TROLL, 1))));

    private static List<Spec> specsForLevel(int level) {
        return Tiers.pick(level, LEVEL_5, Tiers.from(11, LEVEL_11), Tiers.from(17, LEVEL_17));
    }

    /** An enemy group of a party encounter: {@code perMember} scales with party size, {@code count} is fixed. */
    public record GroupDescription(String monsterSlug, int perMember, int count) {}

    /** The authored shape of a party encounter, before it is scaled to a party size. */
    public record Description(String id, List<GroupDescription> enemies) {}

    /** The party encounters authored for a hero level (nearest checkpoint at or below). */
    public static List<Description> describe(int level) {
        return specsForLevel(level).stream()
                .map(spec -> new Description(spec.id(),
                        spec.enemies().stream().map(g -> new GroupDescription(g.slug(), g.perMember(), g.count())).toList()))
                .toList();
    }

    /** Party scenarios for a party of {@code partySize} at {@code level} (nearest checkpoint at or below). */
    public static List<PartyScenario> load(MonsterCatalog monsters, int partySize, int level) {
        List<PartyScenario> out = new ArrayList<>();
        for (Spec spec : specsForLevel(level)) {
            List<MonsterTemplate> plan = new ArrayList<>();
            for (Group group : spec.enemies()) {
                MonsterTemplate template = monsters.find(group.slug());
                if (template == null) {
                    throw new IllegalArgumentException("party scenario " + spec.id() + ": monster not found: " + group.slug());
                }
                int n = group.perMember() * partySize + group.count();
                for (int i = 0; i < n; i++) {
                    plan.add(template);
                }
            }
            int size = Math.min(plan.size(), MAP.enemyStarts().size());
            out.add(new PartyScenario(spec.id(), partySize, MAP.grid(), MAP.partyStarts(), plan.subList(0, size), MAP.enemyStarts().subList(0, size)));
        }
        return List.copyOf(out);
    }

    /**
     * Assemble a party: the hero fills the slot for {@code heroRole} (or the template's flex slot if the template
     * lacks that role), and fillers fill the rest with ids {@code ally-<role>-<index>}.
     */
    public static List<Combatant> assemble(
            Map<Role, Fillers.Filler> fillers, PartyTemplate template, Combatant hero, Role heroRole, List<Cell> partyCells) {
        Role heroSlot = template.roles().contains(heroRole) ? heroRole : template.flex();
        List<Combatant> party = new ArrayList<>();
        boolean heroPlaced = false;
        for (int i = 0; i < template.roles().size(); i++) {
            Role role = template.roles().get(i);
            // A template with more slots than the map has party cells would put two creatures on the last cell, and
            // the fight would be refused when it is built. No template is that large: six roles at most, six cells.
            Cell position = partyCells.get(Math.min(i, partyCells.size() - 1));
            // The hero takes the first slot matching its role; duplicate role slots are filled normally.
            if (role == heroSlot && !heroPlaced) {
                hero.setPosition(position);
                party.add(hero);
                heroPlaced = true;
            } else {
                Fillers.Filler filler = fillers.get(role);
                if (filler == null) {
                    throw new IllegalArgumentException("no filler for role " + role.code());
                }
                party.add(filler.make("ally-" + role.code() + "-" + i, Side.PARTY, position));
            }
        }
        return party;
    }
}
