package org.omnomnom.dnd.sim.application.encounter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.application.content.ContentCatalogs;
import org.omnomnom.dnd.sim.application.error.SimException.FieldError;
import org.omnomnom.dnd.sim.application.error.UnprocessableException;
import org.omnomnom.dnd.sim.domain.content.build.Background;
import org.omnomnom.dnd.sim.domain.content.build.BackgroundChoice;
import org.omnomnom.dnd.sim.domain.content.build.Feat;
import org.omnomnom.dnd.sim.domain.content.build.FeatChoice;
import org.omnomnom.dnd.sim.domain.content.build.FeatChoices;
import org.omnomnom.dnd.sim.domain.content.build.FeatProblem;
import org.omnomnom.dnd.sim.domain.content.build.HeroChoices;
import org.omnomnom.dnd.sim.domain.content.build.ItemChoices;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.HeroKits;

/**
 * Turns the background and feats a person named into those of the domain, and refuses those that cannot be played as
 * they stand, everything wrong with every hero of the party at once, before any hero is built.
 *
 * <p>What is wrong with the species of a hero, which {@link HeroSpeciesCheck} finds, with its magic items, which
 * {@link HeroItemCheck} finds, and with its weapon masteries, which {@link HeroMasteryCheck} finds, is refused in the
 * same list.
 *
 * <p>A name that cannot be read is one fault, and does not hide the others of its entry: what can be read is still held
 * against the rules, and only what the rules would say because of the unread name is left out. Where the party is refused
 * for a species, a background, a feat, an item or a weapon mastery, what is wrong with the gear of its heroes is named in the same
 * refusal.
 */
final class HeroFeatCheck {

    /** How many faults one refusal names. */
    private static final int MOST_NAMED = 10;

    private static final String BACKGROUND_SCORES = "background-scores";
    private static final String FEAT_CHOICE = "feat-choice";
    private static final String CLASS_NOT_OF_HERO = "class-not-of-hero";
    private static final String BACKGROUND = "background";
    private static final String RAISE_OF_BACKGROUND = ".background.raise";
    private static final String SWAP_AUTO = "auto";
    private static final String SWAP_NEVER = "never";
    private static final String CHOICES = "choices";
    private static final String RAISE_OF_FEAT = "choices.raise";

    /**
     * A named feat as far as its names can be read.
     *
     * @param judged of the parts of the entry the rules find fault with, those worth saying
     */
    private record Read(FeatChoice choice, Predicate<String> judged) {}

    private final ContentCatalogs catalogs;
    private final List<FieldError> errors = new ArrayList<>();
    /** What could be read of the background and feats of each hero that names some, by its place in the party. */
    private final Map<Integer, FeatChoices> read = new TreeMap<>();
    /** The items of each hero that names some that have nothing wrong with them, by its place in the party. */
    private final Map<Integer, ItemChoices> worn = new TreeMap<>();
    /** The weapon masteries of each hero that names some that it may have, by its place in the party. */
    private final Map<Integer, Set<String>> mastered = new TreeMap<>();

    private HeroFeatCheck(ContentCatalogs catalogs) {
        this.catalogs = catalogs;
    }

    static void require(List<PartyMemberSpec> party, ContentCatalogs catalogs) {
        HeroFeatCheck check = new HeroFeatCheck(catalogs);
        for (int i = 0; i < party.size(); i++) {
            if (party.get(i) instanceof PartyMemberSpec.Hero hero) {
                check.species(hero, i);
                check.hero(hero, i);
                check.items(hero, i);
                check.masteries(hero, i);
            }
        }
        if (!check.errors.isEmpty()) {
            check.gearOf(party);
        }
        check.refuse();
    }

    /** What is wrong with the gear of the heroes, the first such fault of each, so that one refusal names both. */
    private void gearOf(List<PartyMemberSpec> party) {
        for (int i = 0; i < party.size(); i++) {
            if (party.get(i) instanceof PartyMemberSpec.Hero hero) {
                gear(hero, i);
            }
        }
    }

    /** The path of a member of the party in the request. */
    private static String memberScope(int place) {
        return "party[" + place + "]";
    }

    private void species(PartyMemberSpec.Hero hero, int place) {
        String scope = memberScope(place);
        Stream.concat(
                        HeroSpeciesCheck.read(hero, scope).faults().stream(),
                        HeroSpeciesCheck.cantripFaults(hero, scope,
                                        catalogs.heroes(hero.level()).martial().kitFor(hero.genome().classSlug()).spellRules()::spell)
                                .stream())
                .forEach(error -> add(error.code(), error.field(), error.message()));
    }

    private void items(PartyMemberSpec.Hero hero, int place) {
        HeroItemCheck.Read items = HeroItemCheck.read(
                hero, memberScope(place), catalogs, read.getOrDefault(place, FeatChoices.NONE));
        worn.put(place, items.sound());
        items.faults().forEach(error -> add(error.code(), error.field(), error.message()));
    }

    private void masteries(PartyMemberSpec.Hero hero, int place) {
        HeroMasteryCheck.Read masteries = HeroMasteryCheck.read(
                hero, memberScope(place), catalogs, worn.getOrDefault(place, ItemChoices.NONE));
        mastered.put(place, masteries.sound());
        masteries.faults().forEach(error -> add(error.code(), error.field(), error.message()));
    }

    private void gear(PartyMemberSpec.Hero hero, int place) {
        String scope = memberScope(place);
        HeroResolver.Picked known = new HeroResolver.Picked(
                read.getOrDefault(place, FeatChoices.NONE), worn.getOrDefault(place, ItemChoices.NONE),
                mastered.getOrDefault(place, Set.of()));
        try {
            HeroResolver.played(hero, scope, catalogs.heroes(hero.level()).martial(), () -> known);
        } catch (UnprocessableException refused) {
            refused.errors().forEach(error -> add(error.code(), error.field(), error.message()));
        }
    }

    /** What was named, as the domain holds it; only for a hero whose names {@link #require} has let through. */
    static FeatChoices choicesOf(PartyMemberSpec.Hero hero) {
        if (!hero.namesFeats()) {
            return FeatChoices.NONE;
        }
        PartyMemberSpec.BackgroundPick background = hero.background();
        BackgroundChoice chosen = background == null
                ? null
                : new BackgroundChoice(Background.bySlug(background.slug()).orElseThrow(), abilities(background.raise()));
        return new FeatChoices(chosen, hero.feats().stream()
                .map(pick -> choice(pick, Feat.bySlug(pick.feat()).orElseThrow(), source(pick.from()).orElseThrow()))
                .toList());
    }

    private static FeatChoice choice(PartyMemberSpec.FeatPick pick, Feat feat, FeatChoice.Source from) {
        Boolean swap = pick.swap() == null ? null : !SWAP_NEVER.equals(pick.swap());
        return new FeatChoice(feat, from, pick.level(), abilities(pick.raise()), swap, pick.list());
    }

    private static List<Ability> abilities(List<String> codes) {
        return codes.stream().map(Ability::fromCode).toList();
    }

    private static Optional<FeatChoice.Source> source(String code) {
        return Arrays.stream(FeatChoice.Source.values()).filter(source -> source.code().equals(code)).findFirst();
    }

    // ---- one hero ----------------------------------------------------------------------------------

    private void hero(PartyMemberSpec.Hero hero, int place) {
        String scope = memberScope(place);
        BuildClass own = hero.genome().classSlug();
        if (!hero.namesFeats() || own == null || !buildable(hero, own)) {
            // A hero that cannot be built at all is refused for that when it is built.
            return;
        }
        BackgroundChoice background = hero.background() == null ? null : background(hero.background(), scope);
        // A feat from a place nobody can read is not judged by that place: the place is refused once, for itself.
        Set<FeatChoice.Source> lost = EnumSet.noneOf(FeatChoice.Source.class);
        if (hero.background() != null && background == null) {
            lost.add(FeatChoice.Source.BACKGROUND);
        }
        if (HeroSpeciesCheck.isUnknown(hero)) {
            lost.add(FeatChoice.Source.SPECIES);
        }
        List<FeatChoice> known = new ArrayList<>();
        // What is worth saying of each of the known feats, and where it stands in the request.
        List<Predicate<String>> judged = new ArrayList<>();
        List<Integer> at = new ArrayList<>();
        for (int j = 0; j < hero.feats().size(); j++) {
            Optional<Read> entry = entry(hero.feats().get(j), own, lost, scope + ".feats[" + j + "]");
            if (entry.isPresent()) {
                known.add(entry.get().choice());
                judged.add(entry.get().judged());
                at.add(j);
            }
        }
        FeatChoices feats = new FeatChoices(background, known);
        read.put(place, feats);
        boolean raiseRead = hero.background() == null || allKnown(hero.background().raise());
        catalogs.heroes(hero.level()).martial().kitFor(own).featRules()
                .problems(new HeroChoices(hero.abilityScores(), null, feats, null, ItemChoices.NONE,
                                HeroSpeciesCheck.choiceOf(hero)), scores(hero, own, scope),
                        hero.genome().fightingStyle())
                .stream()
                .filter(problem -> problem.feat() == FeatProblem.BACKGROUND
                        ? raiseRead
                        : judged.get(problem.feat()).test(problem.part()))
                .forEach(problem -> add(problem.code(), path(scope, problem, at), problem.text()));
    }

    /** The scores the hero starts from: those it was created with, else its own assignment or that of its role's build. */
    static AbilityScores scores(PartyMemberSpec.Hero hero, BuildClass own, String scope) {
        if (hero.baseScores() != null) {
            return hero.baseScores();
        }
        List<Integer> assignment = hero.genome().abilityAssignment() != null
                ? hero.genome().abilityAssignment()
                : HeroResolver.buildFor(own, hero.role(), scope).abilityAssignment();
        return Genomes.abilitiesFrom(assignment);
    }

    /**
     * Whether the hero has a build and one set of scores to start from: a role its class offers, an assignment that is
     * one, and no scores of its own creation beside other scores.
     */
    private static boolean buildable(PartyMemberSpec.Hero hero, BuildClass own) {
        List<Integer> assignment = hero.genome().abilityAssignment();
        boolean assigns = assignment == null || assignment.stream().distinct().count() == Ability.values().length;
        return assigns && !namesScoresTwice(hero) && (hero.role() == null || HeroKits.forRole(own, hero.role()).isPresent());
    }

    /** Whether the hero has scores of its own creation beside other scores, which is refused when it is built. */
    static boolean namesScoresTwice(PartyMemberSpec.Hero hero) {
        return hero.baseScores() != null
                && (hero.abilityScores() != null || hero.genome().abilityAssignment() != null);
    }

    private static String path(String scope, FeatProblem problem, List<Integer> at) {
        if (problem.feat() == FeatProblem.BACKGROUND) {
            return scope + "." + BACKGROUND + "." + problem.part();
        }
        String entry = scope + ".feats[" + at.get(problem.feat()) + "]";
        return problem.part().isEmpty() ? entry : entry + "." + problem.part();
    }

    /** The background with the names of it that are known, or null for one nobody knows; what is wrong is added. */
    private BackgroundChoice background(PartyMemberSpec.BackgroundPick pick, String scope) {
        Optional<Background> background = Background.bySlug(pick.slug());
        if (background.isEmpty()) {
            add("unknown-background", scope + ".background.slug", "there is no background \"" + pick.slug()
                    + "\" here; leave background out and give its feat as from \"other\"");
            return null;
        }
        allAbilities(pick.raise(), BACKGROUND_SCORES, scope + RAISE_OF_BACKGROUND);
        return new BackgroundChoice(background.get(), known(pick.raise()));
    }

    /**
     * One named feat as far as it can be read; empty for a feat nobody knows. Without a place it is judged by its choices
     * only, and so is the feat of a background or of a species nobody knows.
     *
     * @param lost the places of which nobody knows which they are
     */
    private Optional<Read> entry(PartyMemberSpec.FeatPick pick, BuildClass own, Set<FeatChoice.Source> lost, String path) {
        Optional<Feat> feat = Feat.bySlug(pick.feat());
        Optional<FeatChoice.Source> from = source(pick.from());
        if (feat.isEmpty()) {
            add("unknown-feat", path + ".feat",
                    "there is no feat \"" + pick.feat() + "\" here; GET /api/v1/content/feats lists them");
        }
        if (from.isEmpty()) {
            add("feat-source", path + ".from", "from is class, background, species or other");
        } else if (pick.ofClass() != null) {
            checkClass(pick.ofClass(), from.get(), own, path + ".class");
        }
        allAbilities(pick.raise(), FEAT_CHOICE, path + "." + RAISE_OF_FEAT);
        boolean badSwap = pick.swap() != null && !SWAP_AUTO.equals(pick.swap()) && !SWAP_NEVER.equals(pick.swap());
        // Of a feat without a swap the rules say that it has none, whatever the word.
        boolean unreadSwap = badSwap && feat.filter(known -> known != Feat.ALERT).isEmpty();
        if (unreadSwap) {
            add(FEAT_CHOICE, path + ".choices.swap", "swap is auto or never");
        }
        if (feat.isEmpty()) {
            return Optional.empty();
        }
        boolean placed = from.filter(source -> !lost.contains(source)).isPresent();
        boolean raiseRead = allKnown(pick.raise());
        Predicate<String> judged = part -> (placed || part.startsWith(CHOICES)) && (raiseRead || !RAISE_OF_FEAT.equals(part));
        Boolean swap = pick.swap() == null || unreadSwap ? null : !SWAP_NEVER.equals(pick.swap());
        FeatChoice.Source source = placed ? from.get() : FeatChoice.Source.OTHER;
        return Optional.of(new Read(
                new FeatChoice(feat.get(), source, pick.level(), known(pick.raise()), swap, pick.list()), judged));
    }

    private void checkClass(String named, FeatChoice.Source from, BuildClass own, String path) {
        if (from != FeatChoice.Source.CLASS) {
            add(CLASS_NOT_OF_HERO, path, "only a feat from class has a class; leave class out");
        } else if (!own.code().equals(named)) {
            add(CLASS_NOT_OF_HERO, path, named + " is not a class of this hero");
        }
    }

    private void allAbilities(List<String> codes, String code, String path) {
        codes.stream().filter(name -> !isAbility(name)).findFirst().ifPresent(name -> add(code, path,
                "there is no ability \"" + name + "\"; the abilities are str, dex, con, int, wis and cha"));
    }

    private static List<Ability> known(List<String> codes) {
        return abilities(codes.stream().filter(HeroFeatCheck::isAbility).toList());
    }

    private static boolean allKnown(List<String> codes) {
        return codes.stream().allMatch(HeroFeatCheck::isAbility);
    }

    private static boolean isAbility(String code) {
        return Arrays.stream(Ability.values()).anyMatch(ability -> ability.code().equals(code));
    }

    private void add(String code, String field, String text) {
        if (errors.size() < MOST_NAMED) {
            errors.add(new FieldError(field, text, code));
        }
    }

    private void refuse() {
        if (!errors.isEmpty()) {
            throw new UnprocessableException(errors.getFirst().code(), errors.getFirst().message(), errors);
        }
    }
}
