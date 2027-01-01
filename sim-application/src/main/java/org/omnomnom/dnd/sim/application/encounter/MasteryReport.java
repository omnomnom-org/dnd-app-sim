package org.omnomnom.dnd.sim.application.encounter;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Mastery;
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
        return wielding != null && wielding.mastery() != null && wielding.mastery() != Mastery.NICK;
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
     * The features with Weapon Mastery as partly played, once any property of the list is; else as they were, since the
     * mastery of the hero's weapon is then not played. With the main weapon's property missing it stays a big gap.
     */
    private static HeroFidelity graded(HeroFidelity features, String classSlug, String main, Set<String> played) {
        if (played.isEmpty()) {
            return features;
        }
        FeatureFidelity row = features.held().stream()
                .filter(held -> held.slug().equals(classSlug + FEATURE))
                .findFirst()
                .orElseThrow();
        boolean ofMain = played.contains(main);
        return features.regraded(new FeatureFidelity(row.classSlug(), row.subclass(), row.slug(), row.name(), row.level(),
                row.from(), SpellGrade.PARTIAL,
                ofMain ? FeatureFidelity.Weight.MAIN : FeatureFidelity.Weight.SIDE,
                ofMain ? FeatureFidelity.Weight.SIDE : FeatureFidelity.Weight.MAIN,
                FeatureFidelity.Bias.WEAK, null, row.shown(), NOT_NAMED));
    }
}
