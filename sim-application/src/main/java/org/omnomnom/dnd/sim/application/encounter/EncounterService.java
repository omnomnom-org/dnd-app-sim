package org.omnomnom.dnd.sim.application.encounter;

import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.omnomnom.dnd.sim.application.content.ContentCatalogs;
import org.omnomnom.dnd.sim.application.error.SimException.FieldError;
import org.omnomnom.dnd.sim.application.error.UnprocessableException;
import org.omnomnom.dnd.sim.application.evaluation.GenomeInput;
import org.omnomnom.dnd.sim.application.evaluation.GenomeResolver;
import org.omnomnom.dnd.sim.application.execution.SimLimits;
import org.omnomnom.dnd.sim.application.execution.SimulationExecutor;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.event.EventSink;
import org.omnomnom.dnd.sim.domain.content.build.Fillers;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCompiler;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.opt.evaluation.Stats;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;
import org.omnomnom.dnd.sim.domain.opt.report.Engine;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.rng.Seeds;
import org.omnomnom.dnd.sim.domain.scenario.EncounterDifficulty;
import org.omnomnom.dnd.sim.domain.scenario.MapLayout;
import org.omnomnom.dnd.sim.domain.scenario.Maps;
import org.omnomnom.dnd.sim.domain.scenario.PartyScenarios;
import org.omnomnom.dnd.sim.domain.scenario.RetiredScenarios;

/**
 * Simulates an encounter once or many times and reports aggregate statistics, optionally with one run's event log.
 *
 * <p>Run {@code i} is seeded from {@code (seed, scenarioKey, i)} where the key identifies the map and the enemies only,
 * never the party, so two requests with the same seed and enemies but different parties face identical enemy rolls
 * (common random numbers) and can be compared with far fewer runs.
 */
public final class EncounterService {

    /** Enemies are named {@code enemy-0}, {@code enemy-1}, ...; party ids may not take that prefix. */
    static final String ENEMY_ID_PREFIX = "enemy-";

    /** The request field validation errors name when the enemies are at fault. */
    private static final String ENEMIES_FIELD = "enemies";

    /** The request field validation errors name when the scenario id is at fault. */
    private static final String SCENARIO_FIELD = "scenarioId";

    private final ContentCatalogs catalogs;
    private final SimulationExecutor executor;
    private final SimLimits limits;
    private final InstantSource clock;

    public EncounterService(ContentCatalogs catalogs, SimulationExecutor executor) {
        this(catalogs, executor, SimLimits.defaults());
    }

    public EncounterService(ContentCatalogs catalogs, SimulationExecutor executor, SimLimits limits) {
        this(catalogs, executor, limits, InstantSource.system());
    }

    /** @param clock what the time one request has played is measured by */
    public EncounterService(ContentCatalogs catalogs, SimulationExecutor executor, SimLimits limits, InstantSource clock) {
        this.catalogs = catalogs;
        this.executor = executor;
        this.limits = limits;
        this.clock = clock;
    }

    /** Where a fight happens and who the enemies are. */
    private record Arena(String mapId, Grid grid, List<Cell> partyCells, List<MonsterTemplate> plan, List<Cell> enemyCells) {

        String key() {
            StringBuilder sb = new StringBuilder(mapId);
            for (MonsterTemplate t : plan) {
                sb.append('|').append(t.slug());
            }
            return sb.toString();
        }
    }

    /**
     * A party member prepared for repeated instantiation: its factory is finished, so nothing about it depends on the
     * request from here on.
     *
     * @param make puts a fresh combatant of the member on a cell
     * @param genome the genome the answer echoes, for a build without a level
     * @param hero what the answer says of a hero somebody put together
     * @param level the level the member named, else null
     * @param name the name the member was given, else null
     */
    private record Member(String id, Function<Cell, Combatant> make, Genome genome, HeroView hero, Integer level, String name) {}

    /** A fight to be told round by round, with the party as its seed makes it. */
    private record Replay(FightPick pick, List<Member> party) {}

    /** The aggregates of one party member or enemy slot across runs. */
    private static final class Acc {
        final String id;
        String name;
        final Side side;
        final Member member;
        double damage;
        double healing;
        double buffs;
        double denied;
        double hpFrac;
        int survived;
        int standing;

        /** @param member the party member counted, or null for an enemy */
        Acc(String id, Side side, Member member) {
            this.id = id;
            this.side = side;
            this.member = member;
        }

        /** Add one fight's outcome for this member. */
        void add(Combatant c, CombatTally.Counts counts) {
            name = c.name();
            damage += counts.damage;
            healing += counts.healing;
            buffs += counts.buffAssists;
            denied += counts.denied;
            hpFrac += c.isStillStanding() ? (double) c.hp() / c.maxHp() : 0;
            if (!c.dead()) {
                survived++;
            }
            if (c.isStillStanding()) {
                standing++;
            }
        }

        EncounterResult.MemberStats averagedOver(int runs) {
            return new EncounterResult.MemberStats(id, shownName(), side, member == null ? null : member.level(),
                    member == null ? null : member.hero(), member == null ? null : member.genome(), damage / runs, healing / runs,
                    buffs / runs, denied / runs, hpFrac / runs, (double) survived / runs, (double) standing / runs);
        }

        /** The name the member was given; the fights themselves know it by the name of its build. */
        private String shownName() {
            return member != null && member.name() != null ? member.name() : name;
        }
    }

    /** One fight: who took part, what they did, how it ended, and its event log if this run was asked for. */
    private record Fight(List<Combatant> combatants, CombatTally tally, Encounter.RunResult result, Optional<EventLog> events) {}

    /** Wins and round counts summed over the runs. */
    private static final class Totals {
        int wins;
        double rounds;
        double roundsEffective;

        void add(Encounter.RunResult res, int roundCap) {
            boolean won = res.winner() == Side.PARTY;
            if (won) {
                wins++;
            }
            rounds += res.rounds();
            roundsEffective += won ? res.rounds() : roundCap;
        }
    }

    public EncounterResult simulate(EncounterCommand cmd) {
        requireRequestLevel(cmd);
        // A fight that is told round by round is played once more, so it counts as a run.
        SimLimits.require(fightsOf(cmd), limits.encounterRuns(), "runs", "runs per encounter");
        long seed = cmd.seed() != null ? cmd.seed() : Seeds.randomSeed();
        HeroSpellCheck.require(cmd.party(), catalogs);
        HeroFeatCheck.require(cmd.party(), catalogs);
        List<Member> party = resolveParty(cmd, seed);
        List<Integer> levels = party.stream().map(m -> Objects.requireNonNullElse(m.level(), cmd.level())).toList();
        ChallengePicker.Picked picked = ChallengePicker.pick(cmd, levels, catalogs);
        // Enemies that do not fit on the map are laid at what the caller sent.
        String sentAs = cmd.challenge() == null ? ENEMIES_FIELD : "challenge";
        Arena arena = resolveArena(picked.command(), party.size(), sentAs);
        if (party.size() > arena.partyCells().size()) {
            throw new UnprocessableException("over-capacity",
                    "map " + arena.mapId() + " holds " + arena.partyCells().size() + " party members, got " + party.size(), "party");
        }
        if (cmd.story() || !cmd.storyFights().isEmpty()) {
            requireNodesApart(party, arena);
        }
        if (cmd.includeLog() && cmd.logRun() >= cmd.runs()) {
            throw new UnprocessableException("invalid-log-run", "logRun must be below runs", "logRun");
        }
        requireUsablePicks(cmd.storyFights());
        // Each is set up as the request would be with its seed: only the party depends on that.
        List<Replay> replays = cmd.storyFights().stream().map(pick -> new Replay(pick, resolveParty(cmd, pick.seed()))).toList();
        EncounterResult played = executor.call(() -> run(picked.command(), seed, party, arena, replays));
        return played.sized(EncounterDifficulty.of(levels, arena.plan(), catalogs.xpByChallengeRating()), picked.view());
    }

    // ---- request resolution --------------------------------------------------------------------

    /** A story names each hero by its id and each kind of monster by its slug, so no id may be one of the slugs. */
    private static void requireNodesApart(List<Member> party, Arena arena) {
        Set<String> slugs = arena.plan().stream().map(MonsterTemplate::slug).collect(Collectors.toSet());
        for (int i = 0; i < party.size(); i++) {
            String id = party.get(i).id();
            if (slugs.contains(id)) {
                throw new UnprocessableException("duplicate-id",
                        "with a story, a party member id may not be the slug of a monster in the fight: " + id, partyField(i, "id"));
            }
        }
    }

    /** The fights a request has played: its runs and the ones it has told round by round. */
    private static long fightsOf(EncounterCommand cmd) {
        return (long) cmd.runs() + cmd.storyFights().size();
    }

    /** A run of a story fight is one that a request could have, and no fight is asked for twice. */
    private void requireUsablePicks(List<FightPick> picks) {
        Set<FightPick> asked = new HashSet<>();
        for (int i = 0; i < picks.size(); i++) {
            String field = "storyFights[" + i + "]";
            FightPick pick = picks.get(i);
            SimLimits.require(pick.run(), limits.encounterRuns() - 1L, field + ".run", "the run of a story fight");
            if (!asked.add(pick)) {
                throw new UnprocessableException("duplicate-story-fight",
                        "storyFights asks for the fight with seed " + pick.seed() + " and run " + pick.run() + " twice", field);
            }
        }
    }

    /** A scenario library is picked by the request's level, and a member that names none has that level. */
    private static void requireRequestLevel(EncounterCommand cmd) {
        if (cmd.level() == null && (cmd.scenarioId() != null || !cmd.party().stream().allMatch(EncounterService::namesALevel))) {
            throw new UnprocessableException("missing-level",
                    "level is required with scenarioId and while a party member names none", "level");
        }
    }

    private static boolean namesALevel(PartyMemberSpec spec) {
        return spec instanceof PartyMemberSpec.Hero || (spec instanceof PartyMemberSpec.Filler f && f.level() != null);
    }

    /**
     * The members in order. Gear that does not fit is gathered over all of them, so that one answer names all there is to
     * change; anything else wrong with a member refuses the request at once.
     */
    private List<Member> resolveParty(EncounterCommand cmd, long seed) {
        List<Member> out = new ArrayList<>();
        List<FieldError> gear = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        int builds = 0;
        for (int i = 0; i < cmd.party().size(); i++) {
            PartyMemberSpec spec = cmd.party().get(i);
            if (!(spec instanceof PartyMemberSpec.Filler)) {
                builds++;
            }
            try {
                Member member = memberFor(spec, i, builds, cmd.level(), seed);
                requireUsableId(member.id(), i, ids);
                out.add(member);
            } catch (UnprocessableException refusal) {
                if (!HeroGear.isAboutGear(refusal)) {
                    throw refusal;
                }
                gear.addAll(refusal.errors());
            }
        }
        HeroGear.refuseGathered(gear);
        return out;
    }

    /**
     * The member a spec describes; {@code builds} is how many builds and heroes there are up to and including this one.
     *
     * @param requestLevel the level of a member that names none
     */
    private Member memberFor(PartyMemberSpec spec, int index, int builds, Integer requestLevel, long seed) {
        return switch (spec) {
            case PartyMemberSpec.Build(var id, var genome) ->
                    build(id != null ? id : defaultHeroId(builds), genome, index, catalogs.heroes(requestLevel).martial(), seed);
            case PartyMemberSpec.Hero hero -> hero(hero, hero.id() != null ? hero.id() : defaultHeroId(builds), index);
            case PartyMemberSpec.Filler(var id, var role, var name, var named) ->
                    filler(id != null ? id : "ally-" + role.code() + "-" + index, catalogs.heroes(named != null ? named : requestLevel)
                            .fillers().get(role), named, name);
        };
    }

    private static Member build(String id, GenomeInput input, int index, MartialCatalog catalog, long seed) {
        Genome genome = GenomeResolver.resolve(
                input, catalog, Seeds.seedFrom(seed, "member", index), partyField(index, "genome"));
        Function<Cell, Combatant> make = position -> {
            Combatant built = Genomes.build(genome, catalog, id);
            built.setPosition(position);
            return built;
        };
        return new Member(id, make, genome, null, null, null);
    }

    private Member hero(PartyMemberSpec.Hero spec, String id, int index) {
        HeroResolver.Resolved resolved =
                HeroResolver.resolve(spec, id, "party[" + index + "]", catalogs.heroes(spec.level()).martial());
        return new Member(id, resolved.make(), null, resolved.view(), spec.level(), spec.name());
    }

    private static Member filler(String id, Fillers.Filler filler, Integer level, String name) {
        return new Member(id, position -> filler.make(id, Side.PARTY, position), null, null, level, name);
    }

    /** The request path of a field of party member {@code index}, as reported in validation errors. */
    private static String partyField(int index, String field) {
        return "party[" + index + "]." + field;
    }

    private static String defaultHeroId(int builds) {
        return builds == 1 ? "hero" : "hero-" + builds;
    }

    private static void requireUsableId(String id, int index, Set<String> taken) {
        if (id.startsWith(ENEMY_ID_PREFIX)) {
            throw new UnprocessableException("reserved-id", "party member ids may not start with '" + ENEMY_ID_PREFIX
                    + "', which names the enemies", partyField(index, "id"));
        }
        if (!taken.add(id)) {
            throw new UnprocessableException("duplicate-id", "duplicate party member id: " + id, partyField(index, "id"));
        }
    }

    private Arena resolveArena(EncounterCommand cmd, int partySize, String enemiesSentAs) {
        boolean hasEnemies = cmd.enemies() != null && !cmd.enemies().isEmpty();
        if (hasEnemies == (cmd.scenarioId() != null)) {
            throw new UnprocessableException("invalid-enemy-spec", "give exactly one of enemies or scenarioId", ENEMIES_FIELD);
        }
        if (cmd.scenarioId() != null) {
            return libraryArena(cmd, partySize);
        }
        MapLayout map = mapFor(cmd.mapId(), partySize);
        List<MonsterTemplate> plan = cmd.enemies().stream()
                .flatMap(g -> Collections.nCopies(Math.max(0, g.count()), templateFor(g)).stream())
                .toList();
        if (plan.size() > map.enemyStarts().size()) {
            throw new UnprocessableException("over-capacity",
                    "map " + map.id() + " holds " + map.enemyStarts().size() + " enemies, got " + plan.size(), enemiesSentAs);
        }
        return new Arena(map.id(), map.grid(), map.partyStarts(), plan, map.enemyStarts().subList(0, plan.size()));
    }

    /** The map asked for, else the open field for a lone hero and the party field for a group. */
    private static MapLayout mapFor(String mapId, int partySize) {
        if (mapId != null) {
            return mapById(mapId);
        }
        return partySize == 1 ? Maps.OPEN_FIELD : Maps.PARTY_FIELD;
    }

    private MonsterTemplate templateFor(EncounterCommand.EnemyGroup group) {
        MonsterTemplate template = catalogs.monsters().find(group.monsterSlug());
        if (template == null) {
            throw new UnprocessableException("unknown-monster", "unknown monster: " + group.monsterSlug(), ENEMIES_FIELD);
        }
        if (template.attacks().isEmpty()) {
            throw new UnprocessableException("monster-has-no-attacks", group.monsterSlug() + " has no usable attack", ENEMIES_FIELD);
        }
        return template;
    }

    private static MapLayout mapById(String id) {
        try {
            return Maps.byId(id);
        } catch (IllegalArgumentException e) {
            throw new UnprocessableException("unknown-map", "unknown map: " + id, "map");
        }
    }

    /**
     * A scenario from the party library as it is sized for this party, else from the hero's solo library, else
     * unknown: retired, if it is an id that a library had once.
     */
    private Arena libraryArena(EncounterCommand cmd, int partySize) {
        ContentCatalogs.LevelContent level = catalogs.level(cmd.level());
        String wanted = cmd.scenarioId();
        Optional<Arena> party = PartyScenarios.load(catalogs.monsters(), catalogs.xpByChallengeRating(), partySize, cmd.level()).stream()
                .filter(s -> s.id().equals(wanted))
                .findFirst()
                .map(s -> {
                    requireMap(cmd.mapId(), Maps.PARTY_FIELD.id());
                    return new Arena(Maps.PARTY_FIELD.id(), s.grid(), s.partyCells(), s.plan(), s.enemyCells());
                });
        return party.or(() -> soloLibraryArena(cmd, level)).orElseThrow(() -> noSuchScenario(wanted, cmd.level(), partySize));
    }

    private static UnprocessableException noSuchScenario(String wanted, int level, int partySize) {
        if (RetiredScenarios.isRetired(wanted)) {
            return new UnprocessableException("retired-scenario", "scenario " + wanted + " was retired: it is in no library any more."
                    + " GET /api/v1/content/scenarios lists the present ids of a level and party size; the monsters of"
                    + " an old scenario can still be sent as enemies", SCENARIO_FIELD);
        }
        return new UnprocessableException("unknown-scenario",
                "unknown scenario at level " + level + " for a party of " + partySize + ": " + wanted, SCENARIO_FIELD);
    }

    private static Optional<Arena> soloLibraryArena(EncounterCommand cmd, ContentCatalogs.LevelContent level) {
        return level.martial().scenarios().stream()
                .filter(s -> s.id().equals(cmd.scenarioId()))
                .findFirst()
                .map(s -> {
                    requireMap(cmd.mapId(), s.mapId());
                    return new Arena(s.mapId(), s.grid(), Maps.byId(s.mapId()).partyStarts(), s.plan(), s.enemyCells());
                });
    }

    private static void requireMap(String requested, String actual) {
        if (requested != null && !requested.equals(actual)) {
            throw new UnprocessableException("map-mismatch", "scenario is played on " + actual + ", not " + requested, "map");
        }
    }

    // ---- the simulation ------------------------------------------------------------------------

    private EncounterResult run(EncounterCommand cmd, long seed, List<Member> party, Arena arena, List<Replay> replays) {
        Map<String, Acc> accs = accumulators(party, arena);
        Totals totals = new Totals();
        Optional<StoryBook> book = cmd.story() ? Optional.of(new StoryBook(nodes(party, arena), seed)) : Optional.empty();
        EncounterResult.CombatLog log = null;
        // Counted from here, on the worker: the time a request waits in the queue is not its own.
        Instant deadline = clock.instant().plusSeconds(limits.encounterSeconds());
        for (int i = 0; i < cmd.runs(); i++) {
            requireTimeLeft(deadline, fightsOf(cmd), i);
            Fight fight = fight(cmd, seed, party, arena, i, book);
            totals.add(fight.result(), cmd.roundCap());
            for (Combatant c : fight.combatants()) {
                accs.get(c.id()).add(c, fight.tally().counts(c.id()));
            }
            int run = i;
            Encounter.RunResult res = fight.result();
            log = fight.events()
                    .map(events -> new EncounterResult.CombatLog(run, res.rounds(), res.winner(), events.events()))
                    .orElse(log);
        }

        int runs = cmd.runs();
        List<EncounterResult.MemberStats> members = accs.values().stream().map(a -> a.averagedOver(runs)).toList();
        return new EncounterResult(seed, cmd.level(), arena.mapId(), runs, cmd.roundCap(), Stats.wilsonInterval(totals.wins, runs),
                totals.rounds / runs, totals.roundsEffective / runs, members, log, Engine.current())
                .telling(book.map(StoryBook::story).orElse(null), replayed(cmd, replays, arena, deadline));
    }

    /** The fights asked for round by round, played again; null when none was asked for. */
    private List<ToldFight> replayed(EncounterCommand cmd, List<Replay> replays, Arena arena, Instant deadline) {
        List<ToldFight> told = new ArrayList<>(replays.size());
        for (Replay replay : replays) {
            requireTimeLeft(deadline, fightsOf(cmd), (long) cmd.runs() + told.size());
            told.add(replayed(replay, arena, cmd.roundCap()));
        }
        return replays.isEmpty() ? null : List.copyOf(told);
    }

    private static ToldFight replayed(Replay replay, Arena arena, int roundCap) {
        List<Combatant> combatants = spawn(replay.party(), arena);
        ToldFightWatch watch = new ToldFightWatch(combatants);
        Encounter.RunResult res = play(arena, combatants, replay.pick(), roundCap, watch);
        Map<String, String> nodes = nodes(replay.party(), arena);
        Map<String, String> names = new HashMap<>();
        replay.party().stream().filter(m -> m.name() != null).forEach(m -> names.put(m.id(), m.name()));
        return watch.told(replay.pick(), res.rounds(), new ToldFight.Outcome(res.winner(), StoryBook.step(combatants, res.winner())),
                c -> new ToldFight.Creature(names.getOrDefault(c.id(), c.name()), nodes.get(c.id()), c.side()));
    }

    /** The node of each combatant: a party member's own id, and the slug of an enemy's monster. */
    private static Map<String, String> nodes(List<Member> party, Arena arena) {
        Map<String, String> nodes = new LinkedHashMap<>();
        party.forEach(m -> nodes.put(m.id(), m.id()));
        for (int n = 0; n < arena.plan().size(); n++) {
            nodes.put(ENEMY_ID_PREFIX + n, arena.plan().get(n).slug());
        }
        return nodes;
    }

    /** An answer counts every run it was asked for, so a request that has played too long gets none. */
    private void requireTimeLeft(Instant deadline, long runs, long played) {
        if (clock.instant().isAfter(deadline)) {
            throw new UnprocessableException("too-expensive", limits.encounterSeconds() + " seconds were not enough for " + runs
                    + " runs (" + played + " played); ask for fewer", "runs");
        }
    }

    /** One accumulator per party member, then per enemy slot, in that order. */
    private static Map<String, Acc> accumulators(List<Member> party, Arena arena) {
        Map<String, Acc> accs = new LinkedHashMap<>();
        party.forEach(m -> accs.put(m.id(), new Acc(m.id(), Side.PARTY, m)));
        for (int n = 0; n < arena.plan().size(); n++) {
            accs.put(ENEMY_ID_PREFIX + n, new Acc(ENEMY_ID_PREFIX + n, Side.ENEMY, null));
        }
        return accs;
    }

    private static Fight fight(
            EncounterCommand cmd, long seed, List<Member> party, Arena arena, int runIndex, Optional<StoryBook> book) {
        List<Combatant> combatants = spawn(party, arena);
        CombatTally tally = new CombatTally();
        Optional<EventLog> events = cmd.includeLog() && runIndex == cmd.logRun() ? Optional.of(new EventLog()) : Optional.empty();
        EventSink sink = events.<EventSink>map(log -> e -> {
            tally.accept(e);
            log.accept(e);
        }).orElse(tally);
        Optional<StoryWatch> watch = book.map(b -> b.open(combatants, sink));
        Encounter.RunResult res = play(arena, combatants, new FightPick(seed, runIndex), cmd.roundCap(),
                watch.<EventSink>map(heard -> heard).orElse(sink));
        watch.ifPresent(heard -> book.orElseThrow().close(heard, combatants, res));
        return new Fight(combatants, tally, res, events);
    }

    /** Fight the run that {@code pick} names, which decides every die of it. */
    private static Encounter.RunResult play(
            Arena arena, List<Combatant> combatants, FightPick pick, int roundCap, EventSink sink) {
        return Encounter.builder(arena.grid(), combatants,
                        new LabeledRandom(Seeds.seedFrom("encounter", pick.seed(), arena.key(), pick.run())))
                .policyFor(c -> TacticalPolicy.DEFAULT)
                .sink(sink)
                .build()
                .run(roundCap);
    }

    /** Fresh combatants for one fight: the party in order, then the enemies. */
    private static List<Combatant> spawn(List<Member> party, Arena arena) {
        List<Combatant> combatants = new ArrayList<>();
        for (int p = 0; p < party.size(); p++) {
            combatants.add(party.get(p).make().apply(arena.partyCells().get(p)));
        }
        for (int n = 0; n < arena.plan().size(); n++) {
            combatants.add(MonsterCompiler.spawn(arena.plan().get(n),
                    new MonsterCompiler.Placement(ENEMY_ID_PREFIX + n, Side.ENEMY, arena.enemyCells().get(n))));
        }
        return combatants;
    }
}
