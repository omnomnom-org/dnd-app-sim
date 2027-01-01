package org.omnomnom.dnd.sim.application.encounter;

import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.omnomnom.dnd.sim.application.error.UnprocessableException;
import org.omnomnom.dnd.sim.application.evaluation.GenomeInput;
import org.omnomnom.dnd.sim.application.evaluation.GenomeResolver;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.content.build.FeatChoices;
import org.omnomnom.dnd.sim.domain.content.build.HeroChoices;
import org.omnomnom.dnd.sim.domain.content.build.HeroFidelity;
import org.omnomnom.dnd.sim.domain.content.build.ItemChoices;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.content.build.SpellPicks;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.HeroKits;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;

/**
 * Builds a hero somebody put together. A field left out is filled from the build of the role, else from the standard
 * build of the class; armor is chosen by the rule for the hero's own scores. Nothing is drawn at random, and what was
 * named is played as named or the request is refused.
 *
 * <p>What is laid on a hero is laid on in one order, which whatever is added here keeps. Of it, several classes do not
 * exist yet. A species is laid on the compiled hero and changes no score.
 * <ol>
 * <li>class and level (later several classes);
 * <li>each field left empty: the person's, else the role's, else the standard build's;
 * <li>scores: those of a sheet, or the person's own at creation, or the class's array; a sheet is final, and steps
 * 4 to 6 are then skipped;
 * <li>the background's +2 and +1;
 * <li>feats, slot by slot, each up to its maximum (20, a boon 30);
 * <li>Primal Champion, Body and Mind (+4, at most 25);
 * <li>items: first those that raise a score, then those that set it;
 * <li>armor by the rule from the scores after step 7, or an item that is armor;
 * <li>weapon, shield, grip and style: what the rules would change of the person's is refused;
 * <li>spells: those of the class, those always prepared, those chosen;
 * <li>compilation, with the sums of the items, in both compilers;
 * <li>features are added in the order class, subclass, feats, items, species, rows. Their order decides the dice.
 * </ol>
 */
final class HeroResolver {

    private static final String TWO_ABILITY_SCORES = "two-ability-scores";

    private HeroResolver() {}

    /** A hero ready to be put on the map any number of times, and what the answer says of it. */
    record Resolved(Function<Cell, Combatant> make, HeroView view) {}

    /** What a hero is played as, and the catalog it is built from. */
    record Played(Genome genome, MartialCatalog catalog) {}

    /** The background, feats, magic items and weapon masteries of a hero, as the domain holds them. */
    record Picked(FeatChoices feats, ItemChoices items, Set<String> masteries) {}

    /**
     * @param id the id the hero fights under
     * @param scope the request path of the party member
     * @param level the catalog of the hero's own level
     */
    static Resolved resolve(PartyMemberSpec.Hero spec, String id, String scope, MartialCatalog level) {
        Played hero = played(spec, scope, level, () -> new Picked(
                HeroFeatCheck.choicesOf(spec), HeroItemCheck.choicesOf(spec, level.items()),
                HeroMasteryCheck.choicesOf(spec)));
        Genome played = hero.genome();
        MartialCatalog own = hero.catalog();
        HeroView view = view(spec, played, own, Genomes.build(played, own, id));
        return new Resolved(position -> {
            Combatant built = Genomes.build(played, own, id);
            built.setPosition(position);
            return built;
        }, view);
    }

    /**
     * What the hero is played as, or the refusal of what it names beside its background, feats, magic items and weapon
     * masteries.
     *
     * @param picked its background, feats, items and masteries, asked only for a hero whose class is known
     */
    static Played played(PartyMemberSpec.Hero spec, String scope, MartialCatalog level, Supplier<Picked> picked) {
        GenomeInput given = spec.genome();
        String genomeScope = scope + ".genome";
        if (given.classSlug() == null) {
            throw new UnprocessableException("missing-class", "classSlug is required", genomeScope + ".classSlug");
        }
        Genome build = buildFor(given.classSlug(), spec.role(), scope);
        HeroGear.requireGearCounts(given, genomeScope);
        if (spec.baseScores() != null && (spec.abilityScores() != null || given.abilityAssignment() != null)) {
            String other = spec.abilityScores() != null ? "abilityScores" : "genome.abilityAssignment";
            throw new UnprocessableException(TWO_ABILITY_SCORES, "give baseScores or " + other + ", not both",
                    scope + ".baseScores");
        }
        if (spec.abilityScores() != null && given.abilityAssignment() != null) {
            throw new UnprocessableException(TWO_ABILITY_SCORES,
                    "give abilityScores or genome.abilityAssignment, not both", scope + ".abilityScores");
        }
        GenomeResolver.validate(given, level, genomeScope);
        Picked named = picked.get();
        MartialCatalog own = catalogOf(spec, level, named);
        boolean shieldItem = HeroItemCheck.putsShieldOn(named.items());
        Genome played = Genomes.repair(HeroGear.wanted(given, build, shieldItem), own);
        HeroGear.requireAsGiven(given, played, own, genomeScope);
        return new Played(played, own);
    }

    private static HeroView view(PartyMemberSpec.Hero spec, Genome played, MartialCatalog own, Combatant hero) {
        HeroView view = HeroViews.of(spec, played, own, hero);
        HeroFidelity features = HeroViews.features(spec, played.classSlug(), own);
        if (spec.namesMasteries()) {
            MasteryReport.Told told = MasteryReport.of(spec, own, view, hero, features);
            features = told.features();
            view = view.withMasteries(told.masteries(), told.notes(), FidelityReport.of(features, FidelityReport.Feats.NONE));
        }
        FidelityReport.Feats feats = FidelityReport.Feats.NONE;
        if (spec.namesFeats()) {
            FeatReport.Told told = FeatReport.of(spec, played, own, view);
            feats = told.fidelity();
            view = view.withFeats(told.background(), told.feats(), told.notes(), FidelityReport.of(features, feats));
        }
        FidelityReport.Items items = FidelityReport.Items.NONE;
        if (spec.namesItems()) {
            ItemReport.Told told = ItemReport.of(spec, played, own, view, hero);
            items = told.fidelity();
            view = view.withItems(told.items(), told.attacks(), told.notes(),
                    FidelityReport.of(features, new FidelityReport.Named(feats, items, FidelityReport.Traits.NONE)));
        }
        FidelityReport.Traits traits = FidelityReport.Traits.NONE;
        if (spec.namesSpecies()) {
            SpeciesReport.Told told = SpeciesReport.of(spec, own.kitFor(played.classSlug()));
            traits = told.fidelity();
            view = view.withSpecies(told.species(),
                    FidelityReport.of(features, new FidelityReport.Named(feats, items, traits)));
        }
        return spec.spells().isEmpty()
                ? view
                : SpellReport.of(view, own.kitFor(played.classSlug()), hero, picksOf(spec), features,
                        new FidelityReport.Named(feats, items, traits));
    }

    /** What was chosen for the hero's class; {@link HeroSpellCheck} has seen that no entry names another. */
    private static SpellPicks picksOf(PartyMemberSpec.Hero spec) {
        return spec.spells().stream()
                .map(PartyMemberSpec.SpellsChoice::picks)
                .findFirst()
                .orElse(null);
    }

    /**
     * The catalog the hero is built from: its level's, with its own scores, spells, background, feats, magic items,
     * species and weapon masteries in the kit of its class if it has any of them.
     */
    private static MartialCatalog catalogOf(PartyMemberSpec.Hero spec, MartialCatalog level, Picked named) {
        SpellPicks picks = picksOf(spec);
        if (spec.abilityScores() == null && spec.baseScores() == null && picks == null && !spec.namesFeats()
                && !spec.namesItems() && !spec.namesSpecies() && named.masteries().isEmpty()) {
            return level;
        }
        BuildClass c = spec.genome().classSlug();
        HeroChoices choices = new HeroChoices(spec.abilityScores(), picks, named.feats(), spec.baseScores(), named.items(),
                HeroSpeciesCheck.chosen(spec, level.kitFor(c).spellRules()::spell), named.masteries());
        return level.with(c, level.kitFor(c).with(choices));
    }

    static Genome buildFor(BuildClass c, Role role, String scope) {
        if (role == null) {
            return HeroKits.standard(c);
        }
        return HeroKits.forRole(c, role).orElseThrow(() -> new UnprocessableException("role-not-offered",
                "a " + c.code() + " offers " + named(HeroKits.roles(c)) + ", not " + role.code(), scope + ".role"));
    }

    /** "the role burst", or "the roles tank, burst and buffer". */
    static String named(List<Role> roles) {
        if (roles.size() == 1) {
            return "the role " + roles.get(0).code();
        }
        String first = roles.subList(0, roles.size() - 1).stream().map(Role::code).collect(Collectors.joining(", "));
        return "the roles " + first + " and " + roles.get(roles.size() - 1).code();
    }
}
