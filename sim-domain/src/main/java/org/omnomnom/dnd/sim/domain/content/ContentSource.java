package org.omnomnom.dnd.sim.domain.content;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.equipment.ArmorInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.item.MagicItem;
import org.omnomnom.dnd.sim.domain.content.spell.SpellEntry;

/**
 * The domain's view of the SRD reference data (a driven port). Implemented by an outbound adapter backed by the seed
 * database; the domain compilers and catalogs read only through this interface, so they stay free of persistence.
 *
 * <p>Implementations are consulted while catalogs are built (at startup), then the results are immutable in-memory
 * objects, so simulations never touch the data source.
 */
public interface ContentSource {

    /** Every active monster with its related rows, ordered by slug. */
    List<MonsterSource> monsterSources();

    /** A weapon by equipment name (for example {@code "Longsword"}). Throws if the weapon is unknown. */
    WeaponInfo weapon(String name);

    /** Every weapon of the reference data, by name: what a person may name, whether or not a hero here carries it. */
    List<WeaponInfo> weapons();

    /** An armor by equipment name (for example {@code "Chain Mail"}). Throws if the armor is unknown. */
    ArmorInfo armor(String name);

    /** A class's hit die, saving-throw proficiencies, feat levels and training by slug. Throws if the class is unknown. */
    ClassInfo classInfo(String slug);

    /** The slugs of the spells on a class's spell list (for example {@code "mage-armor"}); empty for a class with none. */
    Set<String> spellList(String slug);

    /**
     * The rules text of a class or subclass feature by its slug (for example {@code "fiend-patron-fiend-spells"}).
     * Throws if the feature is unknown.
     */
    String featureText(String featureSlug);

    /** Level-dependent feature values (rage, sneak attack, extra attacks) for a class at a level. */
    BuildProgression progression(String slug, int level);

    /** Spell slots by spell level for a class at a character level (levels with no slots are omitted). */
    List<SpellcastingSpec.Slot> spellSlots(String slug, int level);

    /** Every spell of the reference data, sorted by level and slug. */
    List<SpellEntry> spells();

    /** The numbers of cantrips and prepared spells the class table gives at a level, as the seed has them. */
    SpellCounts spellCounts(String slug, int level);

    /** How much of each class and subclass feature the simulator plays, in the order of class and level. */
    List<FeatureFidelity> featureFidelity();

    /** Every magic item of the SRD, with what of it the simulator plays, by name. */
    List<MagicItem> items();

    /** Experience points by challenge rating value, from the seeds. */
    Map<Double, Integer> xpByChallengeRating();
}
