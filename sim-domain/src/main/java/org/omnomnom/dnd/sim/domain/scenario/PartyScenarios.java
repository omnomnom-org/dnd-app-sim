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
import org.omnomnom.dnd.sim.domain.grid.Cell;

/**
 * The reference-party harness: the encounters a party is tested against at a level, and party assembly with the hero
 * substituted into its role slot.
 *
 * <p>No encounter is written by hand. {@link EncounterRule} sizes each from the XP budget of the party, that is the
 * budget of one character of the level asked times the party size ({@link XpBudget}), and takes its monsters from the
 * {@link MonsterRoster}: a pack, a swarm and a leader with followers, each at several difficulties. The same id is the same
 * kind of fight for every party size, sized for that party; where a budget crosses a challenge rating, parties of
 * different sizes meet different monsters under one id.
 */
public final class PartyScenarios {

    private PartyScenarios() {}

    private static final List<Difficulty> USUAL = List.of(Difficulty.MODERATE, Difficulty.HIGH);

    private static final MapLayout MAP = Maps.PARTY_FIELD;

    /**
     * The difficulties of a party's library at a level: Moderate and High, at level 5 High only, at level 17 Moderate
     * only. At Low the reference party wins nearly everything, which the rules intend and which tells no build from
     * another.
     *
     * <p>The two exceptions are a correction by level. It names levels and difficulties, never a shape or a monster.
     * The budget for each character at which parties won 60 of 100 fights, all shapes together, was, measured on a trial
     * build that also had rules planned for later:
     *
     * <pre>
     * level    Moderate     High    won 60 of 100 at
     *   3           225      400      270   between the two
     *   5           750    1,100    1,275   above High
     *  11         2,900    4,100    3,810   between the two
     *  17         7,200   11,700    6,500   below Moderate
     * </pre>
     *
     * <p>So the pair brackets the heroes at levels 3 and 11 and misses them at 5 and 17. The set of a level is the one
     * knob when a library stops telling builds apart; see docs/scenarios.md.
     */
    public static List<Difficulty> difficulties(int level) {
        return switch (level) {
            case 5 -> List.of(Difficulty.HIGH);
            case 17 -> List.of(Difficulty.MODERATE);
            default -> USUAL;
        };
    }

    /**
     * The party scenarios of a level for a party of {@code partySize}, built for that level and that size and no
     * other. A scenario the rule cannot make for a size is absent from its list (it happens for a party of one only).
     *
     * @param xpByCr XP by challenge rating value, from the content source
     */
    public static List<PartyScenario> load(MonsterCatalog monsters, Map<Double, Integer> xpByCr, int partySize, int level) {
        MonsterRoster roster = MonsterRoster.load(monsters, xpByCr);
        List<PartyScenario> out = new ArrayList<>();
        for (EncounterRule.Plan plan : EncounterRule.partyLibrary(roster, level, partySize, difficulties(level))) {
            List<MonsterTemplate> enemies = plan.monsters();
            if (enemies.size() > MAP.enemyStarts().size()) {
                throw new IllegalArgumentException("party scenario " + plan.id() + ": " + enemies.size() + " enemies but only "
                        + MAP.enemyStarts().size() + " start cells");
            }
            out.add(new PartyScenario(plan.id(), level, plan.difficulty(), plan.shape(), partySize, plan.budget(), plan.xp(), MAP.grid(),
                    MAP.partyStarts(), enemies, MAP.enemyStarts().subList(0, enemies.size())));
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
