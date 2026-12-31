package org.omnomnom.dnd.sim.application.encounter;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.application.content.ContentCatalogs;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.combat.Aim;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Conditions;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Outlook;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SelfSpell;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.content.build.ClassKit;
import org.omnomnom.dnd.sim.domain.content.build.HeroChoices;
import org.omnomnom.dnd.sim.domain.content.build.SpellList;
import org.omnomnom.dnd.sim.domain.content.build.SpellPicks;
import org.omnomnom.dnd.sim.domain.content.build.SpellRules;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.HeroKits;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.scenario.Scenario;
import org.omnomnom.dnd.sim.domain.scenario.ScenarioLibrary;

/**
 * A hero with any list a person may name still uses its turns. The lists are drawn from what the rules offer and grade as
 * played, and no spell is named here, so the test holds for spells added later.
 */
class SpellPolicyTest {

    private static final int FIGHTS = 3;
    private static final int ROUND_CAP = 50;

    /** Watches the hero's turns: an action left over while a damage spell could still be cast is an idle turn. */
    private static final class Watch implements TurnPolicy {

        private final TurnPolicy played = TacticalPolicy.DEFAULT;
        private final List<String> idle = new ArrayList<>();
        private final String fight;

        Watch(String fight) {
            this.fight = fight;
        }

        @Override
        public void act(TurnApi api) {
            played.act(api);
            Combatant self = api.self();
            if (!self.isConscious() || !Conditions.canAct(self) || !api.resources().action()) {
                return;
            }
            List<Spell> damaging = new ArrayList<>(self.cantrips());
            damaging.addAll(self.spells());
            for (Spell spell : damaging) {
                damageType(spell).ifPresent(type -> castLeftOver(api, spell, type));
            }
        }

        /** A cast that the rules allow spends it; one they refuse changes nothing. */
        private void castLeftOver(TurnApi api, Spell spell, DamageType type) {
            for (Combatant enemy : api.enemies()) {
                if (api.resources().action() && enemy.isConscious() && !enemy.isUnhurtBy(type) && !enemy.isProofAgainstMagic()
                        && api.castSpell(spell, enemy).isPresent()) {
                    idle.add(fight + ": " + spell.id() + " was left at " + enemy.id());
                }
            }
        }

        private static Optional<DamageType> damageType(Spell spell) {
            return switch (spell.kind()) {
                case SpellKind.AttackDamage attack -> Optional.of(attack.damageType());
                case SpellKind.SaveDamage save -> Optional.of(save.damageType());
                default -> Optional.empty();
            };
        }

        @Override
        public void beforeItRuns(TurnApi api) {
            played.beforeItRuns(api);
        }

        @Override
        public double worthOf(Outlook outlook, AttackProfile attack, Combatant target) {
            return played.worthOf(outlook, attack, target);
        }

        @Override
        public List<Combatant> inOrder(Outlook outlook, AttackProfile attack, List<Combatant> opponents) {
            return played.inOrder(outlook, attack, opponents);
        }

        @Override
        public Optional<Aim> bestAim(Outlook outlook, SaveAction action) {
            return played.bestAim(outlook, action);
        }

        @Override
        public double worthOf(Outlook outlook, SelfSpell spell) {
            return played.worthOf(outlook, spell);
        }
    }

    /** A legal entry of as many played spells as the class may have, drawn at random. */
    private static SpellPicks draw(SpellRules rules, Random random) {
        List<SpellRules.Offer> offers = new ArrayList<>(rules.offers().stream()
                .filter(offer -> offer.spell().grade().isPlayed())
                .toList());
        Collections.shuffle(offers, random);
        List<String> cantrips = take(rules, offers, SpellList.CANTRIPS, rules.allowed().cantrips());
        List<String> prepared = take(rules, offers, SpellList.PREPARED, rules.allowed().prepared());
        List<String> discoveries = take(rules, offers.stream()
                .filter(offer -> !prepared.contains(offer.spell().slug()) && !cantrips.contains(offer.spell().slug()))
                .toList(), SpellList.DISCOVERIES, rules.allowed().magicalDiscoveries());
        List<String> arcanum = take(rules, offers, SpellList.ARCANUM, levels(rules).size());
        return new SpellPicks(cantrips, prepared, rules.allowed().magicalDiscoveries() > 0 ? discoveries : null,
                levels(rules).isEmpty() ? null : arcanum);
    }

    private static List<Integer> levels(SpellRules rules) {
        return Objects.requireNonNullElse(rules.allowed().mysticArcanum(), List.of());
    }

    /** The first offers the rules take into that list, one after the other. */
    private static List<String> take(SpellRules rules, List<SpellRules.Offer> offers, SpellList list, int most) {
        List<String> taken = new ArrayList<>();
        for (SpellRules.Offer offer : offers) {
            if (taken.size() == most) {
                break;
            }
            taken.add(offer.spell().slug());
            SpellPicks trial = switch (list) {
                case CANTRIPS -> new SpellPicks(taken, null, null);
                case PREPARED -> new SpellPicks(null, taken, null);
                case DISCOVERIES -> new SpellPicks(null, null, taken);
                case ARCANUM -> new SpellPicks(null, null, null, taken);
            };
            if (!offer.lists().contains(list) || !rules.problems(trial).isEmpty()) {
                taken.removeLast();
            }
        }
        return taken;
    }

    @Test
    void aHeroWithAnyLegalListOfPlayedSpellsLeavesNoDamageSpellUncastOnItsTurn() {
        ContentCatalogs catalogs;
        try (SqliteContentSource source = SqliteContentSource.open()) {
            catalogs = ContentCatalogs.load(source);
        }
        Random random = new Random(20261231L);
        List<String> idle = new ArrayList<>();
        int casts = 0;
        int drawn = 0;
        for (int level : new int[] {1, 5, 11, 17, 20}) {
            MartialCatalog martial = catalogs.heroes(level).martial();
            // The libraries are of levels 3, 5, 11 and 17.
            List<Scenario> scenarios = ScenarioLibrary.load(
                    catalogs.monsters(), catalogs.xpByChallengeRating(), Math.clamp(level, 3, 17));
            for (BuildClass c : BuildClass.values()) {
                ClassKit kit = martial.kitFor(c);
                SpellRules rules = kit.spellRules();
                if (!rules.casts()) {
                    continue;
                }
                for (int i = 0; i < FIGHTS; i++) {
                    SpellPicks picks = draw(rules, random);
                    assertThat(rules.problems(picks)).isEmpty();
                    drawn += picks.prepared().size();
                    Scenario scenario = scenarios.get(random.nextInt(scenarios.size()));
                    Watch watch = new Watch(c.code() + " " + level + " " + picks + " in " + scenario.id());
                    casts += fight(martial.with(c, kit.with(new HeroChoices(null, picks))), c, scenario, watch);
                    idle.addAll(watch.idle);
                }
            }
        }

        assertThat(drawn).isGreaterThan(300);
        assertThat(casts).isGreaterThan(200);
        assertThat(idle).isEmpty();
    }

    /** One fight of the hero against the scenario; the number of spells it cast. */
    private static int fight(MartialCatalog catalog, BuildClass c, Scenario scenario, Watch watch) {
        Combatant hero = Genomes.build(Genomes.repair(HeroKits.standard(c), catalog), catalog, "hero");
        hero.setPosition(scenario.heroStart());
        List<Combatant> all = new ArrayList<>();
        all.add(hero);
        all.addAll(scenario.spawnEnemies());
        List<CombatEvent> events = new ArrayList<>();
        Encounter.builder(scenario.grid(), all, new LabeledRandom(scenario.id().hashCode()))
                .policyFor(who -> who == hero ? watch : TacticalPolicy.DEFAULT)
                .sink(events::add)
                .build()
                .run(ROUND_CAP);
        return (int) events.stream()
                .filter(e -> e instanceof CombatEvent.SpellCast(String caster, var spell, var slot, var targets, var damage,
                        var taken, var healing, var cost) && "hero".equals(caster))
                .count();
    }
}
