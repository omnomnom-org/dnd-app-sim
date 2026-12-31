package org.omnomnom.dnd.sim.application.encounter;

import java.util.List;
import org.omnomnom.dnd.sim.domain.content.build.FightingStyle;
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
        Fidelity fidelity) {

    /** The same hero with the spells a person chose written out. */
    HeroView withSpells(SpellEntry chosen, Source spellsFrom, Fidelity withSpells) {
        From own = new From(from.abilityScores(), from.weaponName(), from.armorName(), from.shield(), from.twoHanded(),
                from.fightingStyle(), spellsFrom);
        return new HeroView(classSlug, subclass, classes, abilityScores, weaponName, armorName, shield, twoHanded,
                fightingStyle, maxHp, ac, speedFt, List.of(chosen), own, notes, withSpells);
    }

    /** A class of the hero with the hero's level in it; {@code ofClass} travels as {@code class}. */
    public record ClassEntry(BuildClass ofClass, int level, String subclass) {}

    /**
     * The spells a class gives the hero, by their ids; {@code ofClass} travels as {@code class}. The last four are there
     * only for a hero whose spells a person chose, and hold everything named, played or not.
     *
     * @param magicalDiscoveries null unless the hero has Magical Discoveries
     * @param mysticArcanum null unless the hero has Mystic Arcanum and the person named it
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

    /** Where each field of the hero came from; {@code spells} is null for a hero that casts none. */
    public record From(
            Source abilityScores,
            Source weaponName,
            Source armorName,
            Source shield,
            Source twoHanded,
            Source fightingStyle,
            Source spells) {}

    /** Something to know about the hero; {@code field} names the field of the hero it is about. */
    public record Note(String field, String code, String text) {}

    /**
     * How much of the hero the simulator plays; only what it does not play, or not wholly, is listed, but for the spells
     * a person chose, each of which has an entry.
     *
     * @param tier full, partial or minimal, from the same gaps as the line
     * @param text one line about the hero for a person to read: the class features and, with them, what the spells a
     *     person chose lack
     */
    public record Fidelity(String tier, String text, List<Graded> entries) {}

    /**
     * One thing of the hero and how much of it is played.
     *
     * @param of what kind of thing: feature, feat, item, trait, spell or row
     * @param from standard for what the hero was built with, user for what the person chose
     * @param grade full, partial, not-played or no-effect
     */
    public record Graded(String of, String name, String from, String grade, String text) {}
}
