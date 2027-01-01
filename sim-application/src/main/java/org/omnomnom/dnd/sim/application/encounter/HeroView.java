package org.omnomnom.dnd.sim.application.encounter;

import java.util.ArrayList;
import java.util.List;
import org.omnomnom.dnd.sim.domain.content.build.FightingStyle;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Coded;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;

/**
 * What the answer says of a hero somebody put together: what was played, where each value came from, and what the
 * person should know about it.
 *
 * @param subclass the subclass of the first class; null before level 3
 * @param classes one entry today
 * @param abilityScores the scores the hero fights with
 * @param weaponName the weapon it holds (a caster's is that of its package, a monk's its Unarmed Strike)
 * @param armorName null for a hero that wears none
 * @param fightingStyle null for a hero that has none
 * @param spells a class's spells; empty for a hero that casts none
 * @param background the background named; left out of the answer if none was
 * @param feats the feats of the hero; left out of the answer if the request named neither a background nor a feat
 * @param items the magic items named; left out of the answer if none was
 * @param attacks what the hero attacks with; left out of the answer unless magic items were named
 * @param species the species named; left out of the answer if none was
 * @param masteries the weapons named for the hero's masteries; left out of the answer if none was
 */
public record HeroView(
        BuildClass classSlug,
        String subclass,
        List<ClassEntry> classes,
        AbilityScores abilityScores,
        String weaponName,
        String armorName,
        boolean shield,
        boolean twoHanded,
        FightingStyle fightingStyle,
        int maxHp,
        int ac,
        int speedFt,
        List<SpellEntry> spells,
        From from,
        List<Note> notes,
        Fidelity fidelity,
        BackgroundEntry background,
        List<FeatEntry> feats,
        List<ItemEntry> items,
        List<AttackEntry> attacks,
        SpeciesEntry species,
        List<MasteryEntry> masteries) {

    /** The same hero with the weapon masteries a person named written out. */
    HeroView withMasteries(List<MasteryEntry> named, List<Note> said, Fidelity withMasteries) {
        return new HeroView(classSlug, subclass, classes, abilityScores, weaponName, armorName, shield, twoHanded,
                fightingStyle, maxHp, ac, speedFt, spells, from, noting(said), withMasteries, background, feats, items, attacks,
                species, named);
    }

    /** The same hero with the background and feats a person named written out. */
    HeroView withFeats(BackgroundEntry named, List<FeatEntry> had, List<Note> said, Fidelity withFeats) {
        return new HeroView(classSlug, subclass, classes, abilityScores, weaponName, armorName, shield, twoHanded,
                fightingStyle, maxHp, ac, speedFt, spells, from, noting(said), withFeats, named, had, items, attacks, species,
                masteries);
    }

    /** The same hero with the magic items a person named written out. */
    HeroView withItems(List<ItemEntry> named, List<AttackEntry> with, List<Note> said, Fidelity withItems) {
        return new HeroView(classSlug, subclass, classes, abilityScores, weaponName, armorName, shield, twoHanded,
                fightingStyle, maxHp, ac, speedFt, spells, from, noting(said), withItems, background, feats, named, with, species,
                masteries);
    }

    private List<Note> noting(List<Note> said) {
        List<Note> all = new ArrayList<>(notes);
        all.addAll(said);
        return List.copyOf(all);
    }

    /** The same hero with the spells a person chose written out. */
    HeroView withSpells(SpellEntry chosen, Source spellsFrom, Fidelity withSpells) {
        From own = new From(from.abilityScores(), from.weaponName(), from.armorName(), from.shield(), from.twoHanded(),
                from.fightingStyle(), spellsFrom, from.species(), from.masteries());
        return new HeroView(classSlug, subclass, classes, abilityScores, weaponName, armorName, shield, twoHanded,
                fightingStyle, maxHp, ac, speedFt, List.of(chosen), own, notes, withSpells, background, feats, items, attacks,
                species, masteries);
    }

    /** The same hero with the species a person named written out. */
    HeroView withSpecies(SpeciesEntry named, Fidelity withTraits) {
        return new HeroView(classSlug, subclass, classes, abilityScores, weaponName, armorName, shield, twoHanded,
                fightingStyle, maxHp, ac, speedFt, spells, from, notes, withTraits, background, feats, items, attacks, named,
                masteries);
    }

    /**
     * The species a person named.
     *
     * @param option what was picked of its options; null and left out for a species with nothing to choose
     */
    public record SpeciesEntry(String species, String name, String option, String optionName) {}

    /**
     * One weapon named for the hero's masteries.
     *
     * @param property the mastery property of the weapon
     * @param played whether the hero attacks with the weapon and the property is then played
     */
    public record MasteryEntry(String weapon, String property, boolean played) {}

    /**
     * The background a person named.
     *
     * @param raised the abilities it raised, each once for each point; null if none, as on a sheet that does not say
     */
    public record BackgroundEntry(String slug, String name, List<Ability> raised) {}

    /**
     * One feat of the hero; {@code ofClass} travels as {@code class}. Every value that does not apply is null and left
     * out.
     *
     * @param from background, class or other
     * @param level the level of the class that gives it
     * @param raised the abilities it raised, each once for each point; on a sheet, those the person said it raised
     * @param swap auto or never, for an Alert
     * @param chosenBy the user, or the rules for a feat of the class nobody named
     */
    public record FeatEntry(String feat, String name, String from, BuildClass ofClass, Integer level, List<Ability> raised,
            String swap, Source chosenBy) {}

    /**
     * One magic item named for the hero.
     *
     * @param item the item, or the kind of it that was named
     * @param attuned whether the hero is attuned to it, as an item that asks for attunement is
     * @param on main or second for a magic weapon; null and left out for anything else
     */
    public record ItemEntry(String item, String name, boolean attuned, String on) {}

    /**
     * One weapon the hero attacks with.
     *
     * @param toHit what is added to the d20
     * @param damage the dice and what is added to them, as in 1d8+7
     */
    public record AttackEntry(String weapon, int toHit, String damage) {}

    /** A class of the hero with the hero's level in it; {@code ofClass} travels as {@code class}. */
    public record ClassEntry(BuildClass ofClass, int level, String subclass) {}

    /**
     * The spells a class gives the hero, by their ids; {@code ofClass} travels as {@code class}. For a hero whose spells a
     * person chose the lists hold everything named, played or not; the Magical Discoveries, what is allowed and who each
     * list came from are there only for such a hero.
     *
     * @param magicalDiscoveries null unless the hero has Magical Discoveries
     * @param mysticArcanum null unless the hero has Mystic Arcanum: the spells the person named, else the standard ones
     */
    public record SpellEntry(BuildClass ofClass, List<String> cantrips, List<String> prepared, List<String> alwaysPrepared,
            List<String> magicalDiscoveries, List<String> mysticArcanum, SpellAllowed allowed, SpellFrom from) {

        /** The spells of a hero who chose none. */
        public SpellEntry(BuildClass ofClass, List<String> cantrips, List<String> prepared, List<String> alwaysPrepared) {
            this(ofClass, cantrips, prepared, alwaysPrepared, null, null, null, null);
        }
    }

    /** How many cantrips and prepared spells the hero may choose. */
    public record SpellAllowed(int cantrips, int prepared) {}

    /** Who each list of spells came from; the last two are null where the hero's entry has no such list. */
    public record SpellFrom(Source cantrips, Source prepared, Source magicalDiscoveries, Source mysticArcanum) {}

    /** Who a value came from. */
    public enum Source implements Coded {
        USER("user"),
        ROLE("role"),
        STANDARD("standard");

        private final String code;

        Source(String code) {
            this.code = code;
        }

        @Override
        public String code() {
            return code;
        }
    }

    /**
     * Where each field of the hero came from; {@code spells} is null for a hero that casts none, and {@code species} and
     * {@code masteries} for one that names none.
     */
    public record From(
            Source abilityScores,
            Source weaponName,
            Source armorName,
            Source shield,
            Source twoHanded,
            Source fightingStyle,
            Source spells,
            Source species,
            Source masteries) {}

    /** Something to know about the hero; {@code field} names the field of the hero it is about. */
    public record Note(String field, String code, String text) {}

    /**
     * How much of the hero the simulator plays; only what it does not play, or not wholly, is listed, but for the spells
     * and feats a person chose, each of which has an entry.
     *
     * @param tier full, partial or minimal, from the same gaps as the line
     * @param text one line about the hero for a person to read: the class features and, with them, what the spells and
     *     feats a person chose lack
     */
    public record Fidelity(String tier, String text, List<Graded> entries) {}

    /**
     * One thing of the hero and how much of it is played.
     *
     * @param of what kind of thing: feature, feat, item, trait, spell or row
     * @param from standard for what the hero was built with, user for what the person chose; for a feat where the hero
     *     has it from: background, other, or the class
     * @param grade full, partial, not-played or no-effect
     */
    public record Graded(String of, String name, String from, String grade, String text) {}
}
