package org.omnomnom.dnd.sim.application.encounter;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.omnomnom.dnd.sim.application.content.ContentCatalogs;
import org.omnomnom.dnd.sim.application.error.SimException.FieldError;
import org.omnomnom.dnd.sim.application.error.UnprocessableException;
import org.omnomnom.dnd.sim.domain.content.build.SpellProblem;
import org.omnomnom.dnd.sim.domain.content.build.SpellRules;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;

/**
 * Refuses the chosen spells that cannot be played as they stand, everything wrong with every hero of the party at once,
 * before any hero is built.
 */
final class HeroSpellCheck {

    /** How many faults one refusal names. */
    private static final int MOST_NAMED = 10;

    private final ContentCatalogs catalogs;
    private final List<FieldError> errors = new ArrayList<>();

    private HeroSpellCheck(ContentCatalogs catalogs) {
        this.catalogs = catalogs;
    }

    static void require(List<PartyMemberSpec> party, ContentCatalogs catalogs) {
        HeroSpellCheck check = new HeroSpellCheck(catalogs);
        for (int i = 0; i < party.size(); i++) {
            if (party.get(i) instanceof PartyMemberSpec.Hero hero) {
                check.hero(hero, "party[" + i + "].spells");
            }
        }
        check.refuse();
    }

    private void hero(PartyMemberSpec.Hero hero, String scope) {
        BuildClass own = hero.genome().classSlug();
        if (hero.spells().isEmpty() || own == null) {
            // A hero without a class is refused for that when it is built.
            return;
        }
        SpellRules rules = catalogs.heroes(hero.level()).martial().kitFor(own).spellRules();
        Set<BuildClass> seen = new HashSet<>();
        for (int j = 0; j < hero.spells().size(); j++) {
            entry(hero.spells().get(j), own, rules, seen, scope + "[" + j + "]");
        }
    }

    private void entry(PartyMemberSpec.SpellsChoice choice, BuildClass own, SpellRules rules, Set<BuildClass> seen, String path) {
        BuildClass named = choice.ofClass() == null ? own : choice.ofClass();
        String field = choice.ofClass() == null ? path : path + ".class";
        if (named != own) {
            add("class-not-of-hero", field, named.code() + " is not a class of this hero");
        } else if (!seen.add(named)) {
            add("duplicate-class", field, "the " + named.code() + " has two entries; give one");
        } else if (!rules.casts()) {
            add("class-has-no-spells", field, "a " + named.code() + " casts no spells");
        } else {
            rules.problems(choice.picks()).forEach(problem -> add(problem.code(), path(path, problem), problem.text()));
        }
    }

    private static String path(String entry, SpellProblem problem) {
        String list = entry + "." + problem.list().code();
        return problem.index() == SpellProblem.WHOLE_LIST ? list : list + "[" + problem.index() + "]";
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
