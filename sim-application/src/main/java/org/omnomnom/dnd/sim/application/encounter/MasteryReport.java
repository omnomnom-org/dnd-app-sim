package org.omnomnom.dnd.sim.application.encounter;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.content.FeatureFidelity;
import org.omnomnom.dnd.sim.domain.content.build.HeroFidelity;
import org.omnomnom.dnd.sim.domain.content.build.MasteryRules;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;

/** Writes down the weapon masteries a person named for a hero: asked of the hero as it was built. */
final class MasteryReport {

    private static final String FIELD = "masteries";
    private static final String UNUSUAL = "unusual";
    private static final String FEATURE = "-weapon-mastery";
    private static final String NOT_NAMED =
            "The mastery property of a weapon they did not name is not played, and neither is Nick.";
    private static final String NONE_PLAYED = "They use none of the weapons named, so no weapon mastery property is played.";
    private static final String TACTICAL_MASTER = "fighter-tactical-master";
    private static final String NOTHING_TO_REPLACE = "Tactical Master is not played: no weapon of theirs is mastered.";

    private MasteryReport() {}

    /**
     * @param masteries one entry for each weapon named
     * @param notes what the person should know about the list
     * @param features the hero's features, that of Weapon Mastery graded by what of the list is played
     */
    record Told(List<HeroView.MasteryEntry> masteries, List<HeroView.Note> notes, HeroFidelity features) {}

    static Told of(PartyMemberSpec.Hero spec, MartialCatalog own, HeroView view, Combatant hero, HeroFidelity features) {
        Set<String> carried = hero.attacks().stream().map(AttackProfile::name).collect(Collectors.toSet());
        Set<String> played = hero.attacks().stream()
                .filter(MasteryReport::playsItsProperty)
                .map(AttackProfile::name)
                .collect(Collectors.toSet());
        List<HeroView.MasteryEntry> entries = spec.masteries().stream()
                .map(name -> new HeroView.MasteryEntry(name,
                        own.knownWeapon(name).orElseThrow().mastery().name().toLowerCase(Locale.ROOT), played.contains(name)))
                .toList();
        return new Told(entries, notes(spec, own, view.weaponName(), carried),
                graded(features, view.classSlug().code(), view.weaponName(), played));
    }

    private static boolean playsItsProperty(AttackProfile attack) {
        AttackProfile.Wielding wielding = attack.wielding();
        return wielding != null && wielding.mastery() != null && wielding.mastery().isPlayed();
    }

    private static List<HeroView.Note> notes(
            PartyMemberSpec.Hero spec, MartialCatalog own, String main, Set<String> carried) {
        List<HeroView.Note> notes = new ArrayList<>();
        List<String> idle = spec.masteries().stream().filter(name -> !carried.contains(name)).toList();
        if (!idle.isEmpty()) {
            String what = idle.size() == 1 ? "that property is" : "those properties are";
            notes.add(new HeroView.Note(FIELD, UNUSUAL,
                    "the hero carries no " + String.join(" or ", idle) + ", so " + what + " never played"));
        }
        MasteryRules rules = own.kitFor(spec.genome().classSlug()).masteryRules();
        if (!spec.masteries().contains(main) && rules.barred(own.knownWeapon(main).orElseThrow()).isEmpty()) {
            notes.add(new HeroView.Note(FIELD, UNUSUAL,
                    "the list leaves out the " + main + " that the hero fights with, so its property is not played"));
        }
        return List.copyOf(notes);
    }

    /**
     * The features with Weapon Mastery as partly played, since a hero with a list of its own has not the standard one. With
     * the main weapon's property missing it stays a big gap. Where no property of the list is played it is not played at
     * all, and neither is Tactical Master, which then has nothing to replace.
     */
    private static HeroFidelity graded(HeroFidelity features, String classSlug, String main, Set<String> played) {
        FeatureFidelity row = held(features, classSlug + FEATURE).orElseThrow();
        if (played.isEmpty()) {
            HeroFidelity none = features.regraded(notPlayed(row, NONE_PLAYED));
            return held(none, TACTICAL_MASTER)
                    .map(master -> none.regraded(notPlayed(master, NOTHING_TO_REPLACE)))
                    .orElse(none);
        }
        boolean ofMain = played.contains(main);
        return features.regraded(new FeatureFidelity(row.classSlug(), row.subclass(), row.slug(), row.name(), row.level(),
                row.from(), SpellGrade.PARTIAL,
                ofMain ? FeatureFidelity.Weight.MAIN : FeatureFidelity.Weight.SIDE,
                ofMain ? FeatureFidelity.Weight.SIDE : FeatureFidelity.Weight.MAIN,
                FeatureFidelity.Bias.WEAK, null, row.shown(), NOT_NAMED));
    }

    private static Optional<FeatureFidelity> held(HeroFidelity features, String slug) {
        return features.held().stream().filter(row -> row.slug().equals(slug)).findFirst();
    }

    /** The row of a feature that is not played: as big a gap as what is played of it is worth. */
    private static FeatureFidelity notPlayed(FeatureFidelity row, String text) {
        FeatureFidelity.Weight worth = row.plays() != null ? row.plays() : row.gap();
        return new FeatureFidelity(row.classSlug(), row.subclass(), row.slug(), row.name(), row.level(), row.from(),
                SpellGrade.NOT_PLAYED, null, worth, FeatureFidelity.Bias.WEAK, null, null, text);
    }
}
