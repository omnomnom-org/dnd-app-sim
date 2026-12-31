package org.omnomnom.dnd.sim.application.encounter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.omnomnom.dnd.sim.application.content.ContentCatalogs;
import org.omnomnom.dnd.sim.application.error.SimException.FieldError;
import org.omnomnom.dnd.sim.application.evaluation.GenomeInput;
import org.omnomnom.dnd.sim.domain.content.build.ClassKit;
import org.omnomnom.dnd.sim.domain.content.build.FeatChoices;
import org.omnomnom.dnd.sim.domain.content.build.HeroChoices;
import org.omnomnom.dnd.sim.domain.content.build.ItemChoice;
import org.omnomnom.dnd.sim.domain.content.build.ItemChoices;
import org.omnomnom.dnd.sim.domain.content.build.ItemProblem;
import org.omnomnom.dnd.sim.domain.content.build.SpellPicks;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.item.ItemEffect;
import org.omnomnom.dnd.sim.domain.content.item.ItemKind;
import org.omnomnom.dnd.sim.domain.content.item.ItemShelf;
import org.omnomnom.dnd.sim.domain.content.item.MagicItem;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.HeroKits;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;

/**
 * Turns the magic items a person named into those of the domain, and finds those a hero cannot have as they are named.
 * {@link HeroFeatCheck} refuses them together with everything else that is wrong with the party.
 */
final class HeroItemCheck {

    /**
     * The items of one hero as far as they can be had.
     *
     * @param sound those with nothing wrong of their own
     * @param faults what is wrong, in the order of the items
     */
    record Read(ItemChoices sound, List<FieldError> faults) {}

    /** A fault of one hero's items, with the place of the item at fault among those named. */
    private record Found(int entry, FieldError error) {}

    private HeroItemCheck() {}

    /** What was named, as the domain holds it; only for a hero whose names {@link HeroFeatCheck#require} has let through. */
    static ItemChoices choicesOf(PartyMemberSpec.Hero hero, ItemShelf shelf) {
        return hero.items().isEmpty()
                ? ItemChoices.NONE
                : new ItemChoices(hero.items().stream()
                        .map(pick -> choice(pick, shelf.find(pick.item()).orElseThrow()))
                        .toList());
    }

    /** Whether one of the items puts a shield on the hero's arm. */
    static boolean putsShieldOn(ItemChoices choices) {
        return choices.items().stream()
                .anyMatch(choice -> choice.effects().stream().anyMatch(ItemEffect.Shield.class::isInstance));
    }

    /**
     * What the hero would hold and wear with no item. A magic shield counts like {@code genome.shield: true} where the
     * person said nothing of a shield, so that the grip is the one that goes with it.
     *
     * @param own the hero's own catalog
     * @param build the build the fields left out are filled from
     * @param shieldItem whether an item puts a shield on the arm
     */
    static ClassKit.Held held(GenomeInput given, Genome build, MartialCatalog own, boolean shieldItem) {
        BuildClass c = given.classSlug();
        ClassKit kit = own.kitFor(c);
        boolean declined = Boolean.FALSE.equals(given.shield());
        if (kit.isCaster()) {
            return new ClassKit.Held(null, false, null, kit.casterPackage().shield(), declined);
        }
        if (c == BuildClass.MONK) {
            return new ClassKit.Held(null, false, null, false, declined);
        }
        Genome played = Genomes.repair(HeroGear.wanted(given, build, shieldItem), own);
        WeaponInfo weapon = own.weaponByName(played.weaponName());
        boolean gripped = Boolean.TRUE.equals(given.twoHanded()) && weapon.versatileDiceCount() != null;
        return new ClassKit.Held(weapon, gripped || played.twoHanded(),
                given.armorName() == null ? null : own.armorByName(given.armorName()), played.shield(), declined);
    }

    private static ItemChoice choice(PartyMemberSpec.ItemPick pick, ItemShelf.Named named) {
        return new ItemChoice(named.item(), named.kind(), pick.on(), pick.base());
    }

    // ---- one hero ----------------------------------------------------------------------------------

    /**
     * What is wrong with the items of a hero. A hero that cannot be built at all is refused for that when it is built,
     * and its items are not read.
     *
     * @param feats its background and feats as far as they can be read
     */
    static Read read(PartyMemberSpec.Hero hero, String scope, ContentCatalogs catalogs, FeatChoices feats) {
        GenomeInput given = hero.genome();
        BuildClass own = given.classSlug();
        if (hero.items().isEmpty() || own == null || !buildable(hero, own, catalogs)) {
            return new Read(ItemChoices.NONE, List.of());
        }
        MartialCatalog level = catalogs.heroes(hero.level()).martial();
        List<Found> found = new ArrayList<>();
        List<ItemChoice> known = new ArrayList<>();
        // Where each of the known items stands in the request.
        List<Integer> at = new ArrayList<>();
        for (int j = 0; j < hero.items().size(); j++) {
            Optional<ItemChoice> entry = entry(hero.items().get(j), level.items(), j, scope, found);
            if (entry.isPresent()) {
                known.add(entry.get());
                at.add(j);
            }
        }
        Set<Integer> atFault = new HashSet<>();
        for (ItemProblem problem : problems(hero, own, level, feats, new ItemChoices(known))) {
            found.add(found(problem, at, scope));
            atFault.add(problem.item());
        }
        List<ItemChoice> sound = IntStream.range(0, known.size())
                .filter(j -> !atFault.contains(j))
                .mapToObj(known::get)
                .toList();
        return new Read(new ItemChoices(sound), found.stream()
                .sorted(Comparator.comparingInt(Found::entry))
                .map(Found::error)
                .toList());
    }

    private static List<ItemProblem> problems(
            PartyMemberSpec.Hero hero, BuildClass own, MartialCatalog level, FeatChoices feats, ItemChoices items) {
        SpellPicks picks = hero.spells().stream().map(PartyMemberSpec.SpellsChoice::picks).findFirst().orElse(null);
        HeroChoices choices = new HeroChoices(
                hero.abilityScores(), picks, feats, hero.baseScores(), items, HeroSpeciesCheck.forItems(hero));
        MartialCatalog mine = level.with(own, level.kitFor(own).with(choices));
        ClassKit kit = mine.kitFor(own);
        Genome build = HeroResolver.buildFor(own, hero.role(), "");
        List<Integer> assignment = hero.genome().abilityAssignment() != null
                ? hero.genome().abilityAssignment()
                : build.abilityAssignment();
        ClassKit.Held held = held(hero.genome(), build, mine, putsShieldOn(items));
        return kit.itemRules().problems(items, kit.wearing(Genomes.abilitiesFrom(assignment), held));
    }

    /**
     * Whether the hero has a build to take scores from and gear the catalog knows: a role its class offers, an
     * assignment that is one, and a weapon and armor there are.
     */
    private static boolean buildable(PartyMemberSpec.Hero hero, BuildClass own, ContentCatalogs catalogs) {
        GenomeInput given = hero.genome();
        List<Integer> assignment = given.abilityAssignment();
        boolean assigns = assignment == null || assignment.stream().distinct().count() == Ability.values().length;
        MartialCatalog level = catalogs.heroes(hero.level()).martial();
        boolean weapon = given.weaponName() == null
                || level.weapons().stream().anyMatch(one -> one.name().equals(given.weaponName()));
        boolean armor = given.armorName() == null
                || level.armors().stream().anyMatch(one -> one.name().equals(given.armorName()));
        return assigns && !HeroFeatCheck.namesScoresTwice(hero) && weapon && armor
                && (hero.role() == null || HeroKits.forRole(own, hero.role()).isPresent());
    }

    /** One named item, if there is such an item and it says which kind; else empty, with what is wrong added. */
    private static Optional<ItemChoice> entry(
            PartyMemberSpec.ItemPick pick, ItemShelf shelf, int entry, String scope, List<Found> found) {
        String path = scope + ".items[" + entry + "].item";
        Optional<ItemShelf.Named> named = shelf.find(pick.item());
        if (named.isEmpty()) {
            found.add(new Found(entry, new FieldError(path, "there is no item \"" + pick.item()
                    + "\" here; GET /api/v1/content/items lists them", "unknown-item")));
            return Optional.empty();
        }
        if (named.get().lacksItsKind()) {
            found.add(new Found(entry, new FieldError(path, kindMissing(named.get().item()), "item-kind-missing")));
            return Optional.empty();
        }
        return Optional.of(choice(pick, named.get()));
    }

    private static String kindMissing(MagicItem item) {
        List<String> kinds = item.play().kinds().stream().map(ItemKind::slug).toList();
        int last = kinds.size() - 1;
        return item.name() + " comes in kinds: name " + kinds.subList(0, last).stream().collect(Collectors.joining(", "))
                + " or " + kinds.get(last);
    }

    private static Found found(ItemProblem problem, List<Integer> at, String scope) {
        if (problem.item() == ItemProblem.ALL) {
            return new Found(Integer.MAX_VALUE, new FieldError(scope + ".items", problem.text(), problem.code()));
        }
        int entry = at.get(problem.item());
        return new Found(entry,
                new FieldError(scope + ".items[" + entry + "]." + problem.part(), problem.text(), problem.code()));
    }
}
