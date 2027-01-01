package org.omnomnom.dnd.sim.application.encounter;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.omnomnom.dnd.sim.application.content.ContentCatalogs;
import org.omnomnom.dnd.sim.application.error.SimException.FieldError;
import org.omnomnom.dnd.sim.domain.content.build.HeroChoices;
import org.omnomnom.dnd.sim.domain.content.build.ItemChoices;
import org.omnomnom.dnd.sim.domain.content.build.MasteryRules;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;

/**
 * Finds what is wrong with the weapon masteries a person named for a hero. It refuses nothing itself:
 * {@link HeroFeatCheck} does, together with everything else that is wrong with the party.
 */
final class HeroMasteryCheck {

    private static final String FIELD = ".masteries";

    private HeroMasteryCheck() {}

    /**
     * What can be read of the weapons named for a hero.
     *
     * @param sound the names the hero may have; none if it was named more than it can have
     * @param faults what is wrong, in the order of the names
     */
    record Read(Set<String> sound, List<FieldError> faults) {

        private static final Read NOTHING = new Read(Set.of(), List.of());
    }

    /** What was named, for a hero whose names {@link HeroFeatCheck#require} has let through. */
    static Set<String> choicesOf(PartyMemberSpec.Hero hero) {
        return new LinkedHashSet<>(hero.masteries());
    }

    /**
     * @param scope the request path of the party member
     * @param items its magic items that can be had, as one of them may train the hero with a weapon
     */
    static Read read(PartyMemberSpec.Hero hero, String scope, ContentCatalogs catalogs, ItemChoices items) {
        BuildClass own = hero.genome().classSlug();
        if (!hero.namesMasteries() || own == null) {
            return Read.NOTHING;
        }
        MartialCatalog level = catalogs.heroes(hero.level()).martial();
        MasteryRules rules = level.kitFor(own)
                .with(new HeroChoices(null, null, null, null, items))
                .masteryRules();
        String list = scope + FIELD;
        if (rules.learned() == 0) {
            return new Read(Set.of(), List.of(new FieldError(list,
                    "a " + own.code() + " has no Weapon Mastery: leave masteries out", "class-has-no-masteries")));
        }
        List<FieldError> faults = new ArrayList<>();
        Set<String> sound = new LinkedHashSet<>();
        Set<String> seen = new HashSet<>();
        for (int j = 0; j < hero.masteries().size(); j++) {
            String name = hero.masteries().get(j);
            Optional<FieldError> fault = fault(name, seen.add(name), list + "[" + j + "]", level, rules);
            fault.ifPresentOrElse(faults::add, () -> sound.add(name));
        }
        if (seen.size() > rules.learned()) {
            faults.add(new FieldError(list, seen.size() + " named, a " + own.code() + " of level " + hero.level() + " has "
                    + rules.learned(), "too-many-masteries"));
            sound.clear();
        }
        return new Read(sound, faults);
    }

    /** What is wrong with one name; empty for one the hero may have. */
    private static Optional<FieldError> fault(
            String name, boolean first, String path, MartialCatalog level, MasteryRules rules) {
        if (!first) {
            return Optional.of(new FieldError(path, name + " is named twice", "duplicate-mastery"));
        }
        Optional<WeaponInfo> weapon = level.knownWeapon(name);
        if (weapon.isEmpty()) {
            return Optional.of(new FieldError(path, "there is no weapon \"" + name
                    + "\"; masteries takes the names of the SRD's weapons, as in Longsword", "unknown-weapon"));
        }
        return rules.barred(weapon.get()).map(why -> new FieldError(path, why, "mastery-not-allowed"));
    }
}
