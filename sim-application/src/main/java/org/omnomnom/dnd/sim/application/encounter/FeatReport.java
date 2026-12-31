package org.omnomnom.dnd.sim.application.encounter;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import org.omnomnom.dnd.sim.domain.content.build.AbilityProgression;
import org.omnomnom.dnd.sim.domain.content.build.BackgroundChoice;
import org.omnomnom.dnd.sim.domain.content.build.Feat;
import org.omnomnom.dnd.sim.domain.content.build.FeatChoice;
import org.omnomnom.dnd.sim.domain.content.build.FeatChoices;
import org.omnomnom.dnd.sim.domain.content.build.FeatPlay;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;

/**
 * What the answer says of the background and feats a person named: each feat the hero has and what it raised, how much
 * of each is played, and what the person should know about them.
 */
final class FeatReport {

    private static final String FEAT = "feat";
    private static final String FEATS = "feats";
    private static final String BACKGROUND = "background";
    private static final String AUTO = "auto";
    private static final String NEVER = "never";

    private final PartyMemberSpec.Hero spec;
    private final BuildClass ofClass;
    private final boolean sheet;
    private final FeatChoices choices;
    private final FeatPlay.Held held;
    private final List<AbilityProgression.Step> steps;
    /** The step of the walk each named feat of a class or from elsewhere took. */
    private final Map<FeatChoice, AbilityProgression.Step> stepOf = new IdentityHashMap<>();

    private final List<HeroView.FeatEntry> had = new ArrayList<>();
    private final List<HeroView.Graded> graded = new ArrayList<>();

    /**
     * @param background null if none was named
     * @param fidelity what the feats change of what is said of the hero
     */
    record Told(HeroView.BackgroundEntry background, List<HeroView.FeatEntry> feats, List<HeroView.Note> notes,
            FidelityReport.Feats fidelity) {}

    private FeatReport(PartyMemberSpec.Hero spec, Genome played, MartialCatalog own, HeroView view) {
        this.spec = spec;
        this.ofClass = played.classSlug();
        this.sheet = spec.abilityScores() != null;
        this.choices = HeroFeatCheck.choicesOf(spec);
        // Only a hero that holds its own weapon can have a feat whose effect the gear decides.
        this.held = new FeatPlay.Held(own.kitFor(ofClass).isCaster() || ofClass == BuildClass.MONK
                ? null : own.weaponByName(view.weaponName()), view.twoHanded(), view.armorName() != null);
        this.steps = sheet
                ? List.of()
                : AbilityProgression.walk(startingScores(spec, played), choices, own.classByName(ofClass), spec.level())
                        .steps();
        steps.stream().filter(step -> step.choice() != null).forEach(step -> stepOf.put(step.choice(), step));
    }

    /** The scores the hero was created with: the person's own, else those of the build. */
    private static AbilityScores startingScores(PartyMemberSpec.Hero spec, Genome played) {
        return spec.baseScores() != null ? spec.baseScores() : Genomes.abilitiesFrom(played.abilityAssignment());
    }

    static Told of(PartyMemberSpec.Hero spec, Genome played, MartialCatalog own, HeroView view) {
        return new FeatReport(spec, played, own, view).told();
    }

    private Told told() {
        HeroView.BackgroundEntry background = background();
        for (FeatChoice choice : choices.feats()) {
            if (choice.from() != FeatChoice.Source.BACKGROUND) {
                named(choice);
            }
        }
        standard();
        boolean boon = choices.feats().stream()
                .anyMatch(choice -> choice.from() == FeatChoice.Source.CLASS && Integer.valueOf(19).equals(choice.level()));
        return new Told(background, List.copyOf(had), notes(), new FidelityReport.Feats(boon, List.copyOf(graded)));
    }

    /** The background, with its feat at the head of the list: it is the hero's whether the request named it or not. */
    private HeroView.BackgroundEntry background() {
        BackgroundChoice chosen = choices.background();
        if (chosen == null) {
            return null;
        }
        Feat feat = chosen.background().feat();
        boolean swaps = choices.feats().stream()
                .filter(choice -> choice.from() == FeatChoice.Source.BACKGROUND)
                .allMatch(FeatChoice::swaps);
        add(new HeroView.FeatEntry(feat.code(), feat.title(), BACKGROUND, null, null, null, swapOf(feat, swaps),
                HeroView.Source.USER), feat, swaps, BACKGROUND);
        List<Ability> raised = sheet
                ? chosen.raise()
                : steps.stream().filter(step -> step.from() == FeatChoice.Source.BACKGROUND).findFirst().orElseThrow().raised();
        return new HeroView.BackgroundEntry(chosen.background().code(), chosen.background().title(), orNull(raised));
    }

    private void named(FeatChoice choice) {
        Feat feat = choice.feat();
        boolean ofTheClass = choice.from() == FeatChoice.Source.CLASS;
        List<Ability> raised = sheet ? choice.raise() : stepOf.get(choice).raised();
        add(new HeroView.FeatEntry(feat.code(), feat.title(), choice.from().code(), ofTheClass ? ofClass : null, choice.level(),
                        orNull(raised), swapOf(feat, choice.swaps()), HeroView.Source.USER),
                feat, choice.swaps(), ofTheClass ? ofClass.code() : choice.from().code());
    }

    /** The feats of the class nobody named, which the rules filled; a sheet holds them already. */
    private void standard() {
        steps.stream()
                .filter(step -> step.from() == FeatChoice.Source.CLASS && step.choice() == null)
                .forEach(step -> had.add(new HeroView.FeatEntry(step.feat().code(), step.feat().title(),
                        step.from().code(), ofClass, step.level(), orNull(step.raised()), null, HeroView.Source.STANDARD)));
    }

    private void add(HeroView.FeatEntry entry, Feat feat, boolean swaps, String from) {
        had.add(entry);
        FeatPlay play = FeatPlay.of(feat, held, swaps, sheet);
        graded.add(new HeroView.Graded(FEAT, feat.code(), from, play.grade().code(), play.text()));
    }

    private static String swapOf(Feat feat, boolean swaps) {
        if (feat != Feat.ALERT) {
            return null;
        }
        return swaps ? AUTO : NEVER;
    }

    private static List<Ability> orNull(List<Ability> raised) {
        return raised.isEmpty() ? null : List.copyOf(raised);
    }

    // ---- notes -------------------------------------------------------------------------------------

    private List<HeroView.Note> notes() {
        List<HeroView.Note> notes = new ArrayList<>();
        steps.stream().filter(step -> step.lost() > 0).forEach(step -> notes.add(increaseLost(step)));
        choices.feats().stream()
                .filter(choice -> choice.from() == FeatChoice.Source.OTHER)
                .forEach(choice -> notes.add(new HeroView.Note(FEATS, "feat-unexplained", choice.feat().title()
                        + " counts as you gave it: the simulator does not check where this hero has the feat from.")));
        if (spec.background() == null) {
            notes.add(new HeroView.Note(FEATS, "no-background", "No background was named, so the hero has no background feat"
                    + (sheet ? "." : " and the +2 and +1 of a background go to the scores the rules pick.")));
        }
        return List.copyOf(notes);
    }

    private HeroView.Note increaseLost(AbilityProgression.Step step) {
        boolean ofBackground = step.from() == FeatChoice.Source.BACKGROUND;
        String what = ofBackground
                ? "The " + choices.background().background().title() + " background"
                : step.feat().title();
        int most = ofBackground ? AbilityProgression.MAX_SCORE : step.feat().raise().maximum();
        String points = step.lost() == 1 ? "1 point was" : step.lost() + " points were";
        return new HeroView.Note(ofBackground ? BACKGROUND : FEATS, "increase-lost",
                what + ": " + points + " not added, because the score is already at " + most + ".");
    }
}
