package org.omnomnom.dnd.sim.application.encounter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.build.ClassKit;
import org.omnomnom.dnd.sim.domain.content.build.HeroFidelity;
import org.omnomnom.dnd.sim.domain.content.build.SpellList;
import org.omnomnom.dnd.sim.domain.content.build.SpellPicks;
import org.omnomnom.dnd.sim.domain.content.build.SpellRules;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.content.spell.SpellEntry;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;

/**
 * What the answer says of the spells a person chose: the lists as they stand, and for the whole and for each spell how
 * much of it is played. Whether a spell is played is read from the built hero, never from the list of grades: a spell
 * the engine knows and this hero does not hold is not played.
 */
final class SpellReport {

    private static final String SPELL = "spell";
    private static final String MAGE_ARMOR = "mage-armor";

    private final HeroView view;
    private final ClassKit kit;
    private final Combatant hero;
    private final SpellPicks picks;
    private final SpellRules rules;
    private final HeroFidelity features;
    private final FidelityReport.Named named;
    /** Every spell the built hero casts, Mage Armor and Divine Smite among them where it does. */
    private final Set<String> held;

    private SpellReport(HeroView view, ClassKit kit, Combatant hero, SpellPicks picks, HeroFidelity features,
            FidelityReport.Named named) {
        this.view = view;
        this.kit = kit;
        this.hero = hero;
        this.picks = picks;
        this.rules = kit.spellRules();
        this.features = features;
        this.named = named;
        this.held = view.spells().stream()
                .flatMap(entry -> Stream.of(entry.cantrips(), entry.prepared(), entry.alwaysPrepared(),
                        Objects.requireNonNullElse(entry.mysticArcanum(), List.<String>of())).flatMap(List::stream))
                .collect(Collectors.toSet());
    }

    /** The view with the chosen spells written into it. */
    static HeroView of(HeroView view, ClassKit kit, Combatant hero, SpellPicks picks, HeroFidelity features,
            FidelityReport.Named named) {
        return new SpellReport(view, kit, hero, picks, features, named).report();
    }

    private HeroView report() {
        SpellPicks lists = lists();
        boolean discoveries = rules.allowed().magicalDiscoveries() > 0;
        HeroView.Source from = picks.choosesNothing() ? HeroView.Source.STANDARD : HeroView.Source.USER;
        List<String> arcanum = arcanumShown(lists);
        HeroView.SpellEntry entry = new HeroView.SpellEntry(view.classSlug(), lists.cantrips(), lists.prepared(),
                rules.alwaysPrepared(), discoveries ? lists.magicalDiscoveries() : null, arcanum,
                new HeroView.SpellAllowed(rules.allowed().cantrips(), rules.allowed().prepared()),
                new HeroView.SpellFrom(source(picks.cantrips()), source(picks.prepared()),
                        discoveries ? source(picks.magicalDiscoveries()) : null,
                        arcanum == null ? null : source(picks.mysticArcanum())));

        List<HeroView.Graded> each = perSpell(lists);
        Set<String> notPlayed = each.stream()
                .filter(spell -> SpellGrade.NOT_PLAYED.code().equals(spell.grade()))
                .map(HeroView.Graded::name)
                .collect(Collectors.toSet());
        List<String> chosen = listed(
                lists, Stream.of(SpellList.values()).filter(list -> picks.of(list) != null).toArray(SpellList[]::new));
        int unplayed = (int) chosen.stream().filter(notPlayed::contains).count();

        List<HeroView.Graded> spells = new ArrayList<>();
        spells.add(whole(lists, from));
        spells.addAll(each);
        return view.withSpells(entry, from, FidelityReport.of(features, named, new FidelityReport.Chosen(
                picks.prepared() != null, picks.magicalDiscoveries() != null,
                picks.mysticArcanum() != null && !picks.mysticArcanum().isEmpty(), chosen.size(), unplayed, spells)));
    }

    /** The Mystic Arcanum as the answer lists it: left out where the hero has none, or has none and was asked for none. */
    private List<String> arcanumShown(SpellPicks lists) {
        List<String> arcanum = lists.mysticArcanum();
        return arcanum == null || arcanum.isEmpty() && picks.mysticArcanum() == null ? null : arcanum;
    }

    private static HeroView.Source source(List<String> named) {
        return named == null ? HeroView.Source.STANDARD : HeroView.Source.USER;
    }

    /** The named lists, and the standard ones where none was named. */
    private SpellPicks lists() {
        SpellPicks lists = rules.lists(picks);
        if (picks.prepared() != null || !held.contains(MAGE_ARMOR)) {
            return lists;
        }
        List<String> prepared = new ArrayList<>(lists.prepared());
        prepared.add(MAGE_ARMOR);
        return new SpellPicks(lists.cantrips(), prepared, lists.magicalDiscoveries(), lists.mysticArcanum());
    }

    /** One entry for each spell named and each spell always prepared. */
    private List<HeroView.Graded> perSpell(SpellPicks lists) {
        Map<String, HeroView.Source> spells = new LinkedHashMap<>();
        Stream.of(picks.cantrips() == null ? List.<String>of() : lists.cantrips(),
                        picks.prepared() == null ? List.<String>of() : lists.prepared(),
                        picks.magicalDiscoveries() == null ? List.<String>of() : lists.magicalDiscoveries(),
                        picks.mysticArcanum() == null ? List.<String>of()
                                : Objects.requireNonNullElse(lists.mysticArcanum(), List.<String>of()))
                .flatMap(List::stream)
                .forEach(id -> spells.put(id, HeroView.Source.USER));
        rules.alwaysPrepared().forEach(id -> spells.putIfAbsent(id, HeroView.Source.STANDARD));
        return spells.entrySet().stream().map(spell -> graded(spell.getKey(), spell.getValue())).toList();
    }

    private HeroView.Graded graded(String id, HeroView.Source from) {
        SpellEntry spell = rules.spell(id).orElseThrow();
        if (held.contains(id)) {
            SpellEntry cast = rules.asCast(spell);
            return entry(id, from, cast.grade(), cast.text());
        }
        if (MAGE_ARMOR.equals(id) && view.armorName() == null) {
            return entry(id, from, SpellGrade.NO_EFFECT, "Changes nothing: the hero's Armor Class without it is at least as high.");
        }
        SpellEntry forThisHero = rules.forThisHero(spell);
        if (!forThisHero.grade().isPlayed()) {
            return entry(id, from, forThisHero.grade(), forThisHero.text());
        }
        return entry(id, from, SpellGrade.NOT_PLAYED, from == HeroView.Source.USER
                ? "The simulator does not cast this spell for this hero yet."
                : "The standard list does not hold it; name the prepared spells to have it.");
    }

    private static HeroView.Graded entry(String id, HeroView.Source from, SpellGrade grade, String text) {
        return new HeroView.Graded(SPELL, id, from.code(), grade.code(), text);
    }

    // ---- the whole -----------------------------------------------------------------------------

    /** The spells of the lists asked for, without those always prepared. */
    private List<String> listed(SpellPicks lists, SpellList... asked) {
        return Stream.of(asked).flatMap(list -> counted(lists, list).stream()).toList();
    }

    private List<String> counted(SpellPicks lists, SpellList list) {
        List<String> ids = lists.of(list);
        if (ids == null || list == SpellList.DISCOVERIES && rules.allowed().magicalDiscoveries() == 0) {
            return List.of();
        }
        return list == SpellList.PREPARED
                ? ids.stream().filter(id -> !rules.alwaysPrepared().contains(id)).toList()
                : ids;
    }

    private HeroView.Graded whole(SpellPicks lists, HeroView.Source from) {
        StringBuilder text = new StringBuilder("Has ");
        if (rules.allowed().cantrips() > 0) {
            text.append(lists.cantrips().size()).append(" of ").append(rules.allowed().cantrips()).append(" cantrips and ");
        }
        text.append(listed(lists, SpellList.PREPARED).size())
                .append(" of ").append(rules.allowed().prepared()).append(" prepared spells");
        if (rules.allowed().magicalDiscoveries() > 0) {
            text.append(" and ").append(listed(lists, SpellList.DISCOVERIES).size()).append(" of ")
                    .append(rules.allowed().magicalDiscoveries()).append(" Magical Discoveries");
        }
        if (arcanumShown(lists) != null) {
            text.append(" and ").append(listed(lists, SpellList.ARCANUM).size()).append(" of ")
                    .append(rules.allowed().mysticArcanum().size()).append(" Mystic Arcanum");
        }
        List<String> listed = listed(lists, SpellList.values());
        if (!listed.isEmpty()) {
            long played = listed.stream().filter(held::contains).count();
            text.append("; ").append(played).append(" of these ").append(listed.size())
                    .append(played == 1 ? " is played" : " are played");
        }
        text.append('.').append(spareSlots());
        List<String> all = Stream.concat(listed.stream(), rules.alwaysPrepared().stream()).toList();
        return new HeroView.Graded(SPELL, "spells", from.code(), gradeOf(all).code(), text.toString());
    }

    private SpellGrade gradeOf(List<String> ids) {
        List<String> grades = ids.stream().map(id -> graded(id, HeroView.Source.USER).grade()).toList();
        if (grades.stream().noneMatch(grade -> SpellGrade.FULL.code().equals(grade) || SpellGrade.PARTIAL.code().equals(grade))) {
            return SpellGrade.NOT_PLAYED;
        }
        return grades.stream().allMatch(SpellGrade.FULL.code()::equals) ? SpellGrade.FULL : SpellGrade.PARTIAL;
    }

    /**
     * A word on the slots above the highest spell the hero casts. A caster that picks its slots by need casts Shield from
     * them too; without that habit Shield takes none of them, as it is cast from level 1 slots only.
     */
    private String spareSlots() {
        List<SpellcastingSpec.Slot> slots = kit.casterPackage() != null
                ? kit.casterPackage().slots()
                : kit.gishSpellcasting().slots();
        int highestSlot = slots.stream().mapToInt(SpellcastingSpec.Slot::level).max().orElse(0);
        // A spell above the highest slot is a Mystic Arcanum, which takes no slot and so says nothing of them.
        int highestSpell = hero.spells().stream().mapToInt(Spell::level).filter(level -> level <= highestSlot).max().orElse(0);
        if (highestSpell == 0 || highestSlot <= highestSpell) {
            return "";
        }
        boolean shieldAlone = !kit.habits().higherSlots()
                && hero.spells().stream().map(Spell::id).allMatch(SpellCatalog.SHIELD.id()::equals);
        return " Slots above level " + highestSpell + (shieldAlone ? " stay unused." : " go to lower spells.");
    }
}
