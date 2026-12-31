package org.omnomnom.dnd.sim.application.encounter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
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
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.HeroKits;

/**
 * Turns the background and feats a person named into those of the domain, and refuses those that cannot be played as
 * they stand, everything wrong with every hero of the party at once, before any hero is built.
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

    private final ContentCatalogs catalogs;
    private final List<FieldError> errors = new ArrayList<>();

    private HeroFeatCheck(ContentCatalogs catalogs) {
        this.catalogs = catalogs;
    }

    static void require(List<PartyMemberSpec> party, ContentCatalogs catalogs) {
        HeroFeatCheck check = new HeroFeatCheck(catalogs);
        for (int i = 0; i < party.size(); i++) {
            if (party.get(i) instanceof PartyMemberSpec.Hero hero) {
                check.hero(hero, "party[" + i + "]");
            }
        }
        check.refuse();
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

    private void hero(PartyMemberSpec.Hero hero, String scope) {
        BuildClass own = hero.genome().classSlug();
        if (!hero.namesFeats() || own == null || !buildable(hero, own)) {
            // A hero that cannot be built at all is refused for that when it is built.
            return;
        }
        BackgroundChoice background = hero.background() == null ? null : background(hero.background(), scope);
        boolean backgroundLost = hero.background() != null && background == null;
        List<FeatChoice> known = new ArrayList<>();
        // Where each of the known feats stands in the request.
        List<Integer> at = new ArrayList<>();
        for (int j = 0; j < hero.feats().size(); j++) {
            Optional<FeatChoice> entry = entry(hero.feats().get(j), own, scope + ".feats[" + j + "]");
            // The feats of a background nobody knows cannot be held against it.
            if (entry.isPresent() && !(backgroundLost && entry.get().from() == FeatChoice.Source.BACKGROUND)) {
                known.add(entry.get());
                at.add(j);
            }
        }
        HeroChoices choices =
                new HeroChoices(hero.abilityScores(), null, new FeatChoices(background, known), hero.baseScores());
        List<Integer> assignment = hero.genome().abilityAssignment() != null
                ? hero.genome().abilityAssignment()
                : HeroResolver.buildFor(own, hero.role(), scope).abilityAssignment();
        catalogs.heroes(hero.level()).martial().kitFor(own).featRules()
                .problems(choices, Genomes.abilitiesFrom(assignment), hero.genome().fightingStyle())
                .forEach(problem -> add(problem.code(), path(scope, problem, at), problem.text()));
    }

    /**
     * Whether the hero has a build and one set of scores to start from: a role its class offers, an assignment that is
     * one, and no scores of its own creation beside other scores.
     */
    private static boolean buildable(PartyMemberSpec.Hero hero, BuildClass own) {
        List<Integer> assignment = hero.genome().abilityAssignment();
        boolean assigns = assignment == null || assignment.stream().distinct().count() == Ability.values().length;
        boolean twice = hero.baseScores() != null && (hero.abilityScores() != null || assignment != null);
        return assigns && !twice && (hero.role() == null || HeroKits.forRole(own, hero.role()).isPresent());
    }

    private static String path(String scope, FeatProblem problem, List<Integer> at) {
        if (problem.feat() == FeatProblem.BACKGROUND) {
            return scope + "." + BACKGROUND + "." + problem.part();
        }
        String entry = scope + ".feats[" + at.get(problem.feat()) + "]";
        return problem.part().isEmpty() ? entry : entry + "." + problem.part();
    }

    /** The background, if every name of it is known; else null, with what is wrong added. */
    private BackgroundChoice background(PartyMemberSpec.BackgroundPick pick, String scope) {
        Optional<Background> background = Background.bySlug(pick.slug());
        if (background.isEmpty()) {
            add("unknown-background", scope + ".background.slug", "there is no background \"" + pick.slug()
                    + "\" here; leave background out and give its feat as from \"other\"");
            return null;
        }
        if (!allAbilities(pick.raise(), BACKGROUND_SCORES, scope + RAISE_OF_BACKGROUND)) {
            return null;
        }
        return new BackgroundChoice(background.get(), abilities(pick.raise()));
    }

    /** One named feat, if every name of it is known and it says where it is from; else empty, with what is wrong added. */
    private Optional<FeatChoice> entry(PartyMemberSpec.FeatPick pick, BuildClass own, String path) {
        Optional<Feat> feat = Feat.bySlug(pick.feat());
        Optional<FeatChoice.Source> from = source(pick.from());
        int before = errors.size();
        if (feat.isEmpty()) {
            add("unknown-feat", path + ".feat",
                    "there is no feat \"" + pick.feat() + "\" here; GET /api/v1/content/feats lists them");
        }
        if (from.isEmpty()) {
            add("feat-source", path + ".from", "from is class, background or other");
        } else if (pick.ofClass() != null) {
            checkClass(pick.ofClass(), from.get(), own, path + ".class");
        }
        allAbilities(pick.raise(), FEAT_CHOICE, path + ".choices.raise");
        if (pick.swap() != null && !SWAP_AUTO.equals(pick.swap()) && !SWAP_NEVER.equals(pick.swap())) {
            add(FEAT_CHOICE, path + ".choices.swap", "swap is auto or never");
        }
        // A list that is full takes no more faults, so the names are asked again.
        boolean sound = errors.size() == before && feat.isPresent() && from.isPresent();
        return sound && allKnown(pick.raise()) ? Optional.of(choice(pick, feat.get(), from.get())) : Optional.empty();
    }

    private void checkClass(String named, FeatChoice.Source from, BuildClass own, String path) {
        if (from != FeatChoice.Source.CLASS) {
            add(CLASS_NOT_OF_HERO, path, "only a feat from class has a class; leave class out");
        } else if (!own.code().equals(named)) {
            add(CLASS_NOT_OF_HERO, path, named + " is not a class of this hero");
        }
    }

    private boolean allAbilities(List<String> codes, String code, String path) {
        codes.stream().filter(name -> !isAbility(name)).findFirst().ifPresent(name -> add(code, path,
                "there is no ability \"" + name + "\"; the abilities are str, dex, con, int, wis and cha"));
        return allKnown(codes);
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
