package org.omnomnom.dnd.sim.domain.content.build;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.ContentSource;
import org.omnomnom.dnd.sim.domain.content.SpellCounts;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.content.spell.SpellEntry;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;

/**
 * What a hero of one class and level may choose among its spells, and what the engine gets of a choice. One is made
 * with the kit of its class and level and serves both the request that chooses and the catalog that lists the choices,
 * so the two cannot differ. Counts come from the seed's class tables, corrected where those differ from SRD 5.2.1, and
 * the highest slot from the seed's slot table (the ranger's slots are not in the engine, but they are in the table).
 */
public final class SpellRules {

    private static final String WIZARD = "wizard";
    private static final String DRUID = "druid";
    private static final String WARLOCK = "warlock";
    private static final String BARD = "bard";
    private static final String COLLEGE_OF_LORE = "college-of-lore";
    private static final String MAGICAL_DISCOVERIES = "lore-magical-discoveries";
    private static final String MAGICAL_SECRETS = "bard-magical-secrets";

    /** The lists Magical Discoveries and Magical Secrets reach beside the bard's own. */
    private static final List<String> OTHER_LISTS = List.of("cleric", DRUID, WIZARD);

    /** SRD 5.2.1 p.77; the seed stops growing where these grow on. From level 14, one a level. */
    private static final List<Integer> WIZARD_PREPARED_FROM_14 = List.of(18, 19, 21, 22, 23, 24, 25);
    private static final int WIZARD_CORRECTED_FROM = 14;

    /** SRD 5.2.1 p.41: the seed gives a druid one cantrip too many at these two levels. */
    private static final Map<Integer, Integer> DRUID_CANTRIPS = Map.of(7, 3, 16, 4);

    private static final int DISCOVERIES = 2;

    /** Magical Secrets: what a bard prepares above what it prepared at the level before the feature, and more. */
    private static final int LEVEL_BEFORE_SECRETS = 9;

    private static final String DIVINE_SMITE = "divine-smite";
    private static final int ARCANUM_FROM = 11;
    private static final int ARCANUM_LOWEST = 6;

    /** How many spells of each kind a hero may choose; 0 where there is nothing to choose. */
    public record Allowed(int cantrips, int prepared, int magicalDiscoveries, int fromOtherLists) {}

    /** A spell a request may name, as it is for this hero, and the lists it may name it in. */
    public record Offer(SpellEntry spell, List<SpellList> lists) {}

    /** What the engine gets of a choice. */
    record Played(List<Spell> cantrips, List<Spell> spells, boolean mageArmor) {}

    private final ClassLevel of;
    private final CasterPackage standardPackage;
    private final SpellcastingSpec standardGish;
    private final Map<String, SpellEntry> spells;
    private final int highestSlot;
    private final Allowed allowed;
    private final List<String> alwaysPrepared;

    private SpellRules(ClassLevel of, CasterPackage standardPackage, SpellcastingSpec standardGish,
            Map<String, SpellEntry> spells, int highestSlot, Allowed allowed) {
        this.of = of;
        this.standardPackage = standardPackage;
        this.standardGish = standardGish;
        this.spells = spells;
        this.highestSlot = highestSlot;
        this.allowed = allowed;
        this.alwaysPrepared = AlwaysPrepared.of(classSlug(), of.level()).stream()
                .sorted(byLevelAndSlug())
                .toList();
    }

    /** The rules of a class at a level, with the package (of a caster) or the short list (of a half caster) it has. */
    static SpellRules of(ContentSource source, ClassLevel of, CasterPackage casterPackage, SpellcastingSpec gish) {
        String slug = of.classInfo().slug();
        Map<String, SpellEntry> spells = new LinkedHashMap<>();
        source.spells().forEach(spell -> spells.put(spell.slug(), spell));
        int highest = source.spellSlots(slug, of.level()).stream().mapToInt(SpellcastingSpec.Slot::level).max().orElse(0);
        boolean casts = casterPackage != null || gish != null;
        Allowed allowed = casts ? allowed(source, of) : new Allowed(0, 0, 0, 0);
        return new SpellRules(of, casterPackage, gish, spells, highest, allowed);
    }

    private static Allowed allowed(ContentSource source, ClassLevel of) {
        SpellCounts counts = corrected(of.classInfo().slug(), of.level(), source);
        int discoveries = of.has(COLLEGE_OF_LORE, MAGICAL_DISCOVERIES) ? DISCOVERIES : 0;
        // Every prepared spell gained since the level before the feature, and one replaced at each level, may be a secret.
        int fromOtherLists = of.has(MAGICAL_SECRETS)
                ? counts.prepared() - source.spellCounts(BARD, LEVEL_BEFORE_SECRETS).prepared() + of.level() - LEVEL_BEFORE_SECRETS
                : 0;
        return new Allowed(counts.cantrips(), counts.prepared(), discoveries, fromOtherLists);
    }

    private static SpellCounts corrected(String slug, int level, ContentSource source) {
        SpellCounts seed = source.spellCounts(slug, level);
        if (WIZARD.equals(slug) && level >= WIZARD_CORRECTED_FROM) {
            return new SpellCounts(seed.cantrips(), WIZARD_PREPARED_FROM_14.get(level - WIZARD_CORRECTED_FROM));
        }
        if (DRUID.equals(slug)) {
            return new SpellCounts(DRUID_CANTRIPS.getOrDefault(level, seed.cantrips()), seed.prepared());
        }
        return seed;
    }

    /** Whether the class casts spells at all. */
    public boolean casts() {
        return standardPackage != null || standardGish != null;
    }

    public String classSlug() {
        return of.classInfo().slug();
    }

    public int level() {
        return of.level();
    }

    /** The highest slot level of the seed's table; 0 for a class without slots. */
    public int highestSlot() {
        return highestSlot;
    }

    public Allowed allowed() {
        return allowed;
    }

    /** The spells the hero always has prepared, whether or not the simulator plays them, by level and id. */
    public List<String> alwaysPrepared() {
        return alwaysPrepared;
    }

    /** The spell with this id; empty for an id the reference data does not have. */
    public Optional<SpellEntry> spell(String slug) {
        return Optional.ofNullable(spells.get(slug));
    }

    /** The lists of the standard hero, Mage Armor among the prepared spells where that hero casts it. */
    public SpellPicks standard() {
        List<String> discoveries = standardDiscoveries();
        List<String> prepared = new ArrayList<>(standardPrepared());
        if (standardPackage != null && standardPackage.mageArmor() && standardPackage.unarmoredAcAbility() == null) {
            prepared.add(MageArmor.SPELL_ID);
        }
        List<String> cantrips = standardPackage == null ? List.of() : ids(standardPackage.cantrips());
        return new SpellPicks(cantrips, prepared, discoveries);
    }

    private List<String> standardDiscoveries() {
        return allowed.magicalDiscoveries() > 0 ? ids(CasterPackages.MAGICAL_DISCOVERIES_TAKEN) : List.of();
    }

    /** The standard prepared spells that take a place: neither always prepared nor one of the Magical Discoveries. */
    private List<String> standardPrepared() {
        Set<String> without = new HashSet<>(alwaysPrepared);
        without.addAll(standardDiscoveries());
        return ids(standardSpells()).stream().filter(id -> !without.contains(id)).toList();
    }

    private List<Spell> standardSpells() {
        if (standardPackage != null) {
            return standardPackage.spells();
        }
        return standardGish == null ? List.of() : standardGish.spells();
    }

    private List<Spell> standardCantrips() {
        return standardPackage == null ? List.of() : standardPackage.cantrips();
    }

    /**
     * What a choice leaves the hero with: each list as the person chose it, else the standard one, each in the order the
     * engine gets it. The order in which a list was sent never matters.
     */
    public SpellPicks lists(SpellPicks picks) {
        List<String> cantrips = picks.cantrips() == null ? ids(standardCantrips()) : ordered(picks.cantrips(), standardCantrips());
        List<String> prepared = picks.prepared() == null ? standardPrepared() : ordered(picks.prepared(), standardSpells());
        List<String> discoveries = picks.magicalDiscoveries() == null
                ? standardDiscoveries()
                : ordered(picks.magicalDiscoveries(), standardSpells());
        return new SpellPicks(cantrips, prepared, discoveries);
    }

    /** What the engine gets of a choice that has no problems. */
    Played played(SpellPicks picks) {
        SpellPicks held = lists(picks);
        List<String> discovered = held.magicalDiscoveries();
        Stream<String> discoveredCantrips = discovered.stream().filter(this::isCantrip);
        Stream<String> discoveredSpells = discovered.stream().filter(id -> !isCantrip(id));

        List<Spell> cantrips = engineSpells(
                Stream.concat(held.cantrips().stream(), discoveredCantrips).toList(), standardCantrips());
        Set<String> chosen = picks.prepared() == null
                ? new LinkedHashSet<>(standardAsItIs(picks))
                : chosenAndAlways(held.prepared());
        discoveredSpells.forEach(chosen::add);
        return new Played(cantrips, engineSpells(ordered(chosen, standardSpells()), standardSpells()), mageArmor(picks));
    }

    /**
     * The chosen spells the engine has a slot for, and what is always prepared, which it keeps whatever the slots are: a
     * ranger, whose slots are not modelled, casts Hunter's Mark with its free uses and nothing else.
     */
    private Set<String> chosenAndAlways(List<String> prepared) {
        int highest = engineHighestSlot();
        Set<String> chosen = new LinkedHashSet<>(
                prepared.stream().filter(id -> spells.get(id).level() <= highest).toList());
        chosen.addAll(alwaysPrepared);
        return chosen;
    }

    /** The standard spells, without the standard Magical Discoveries if the person chose its own. */
    private List<String> standardAsItIs(SpellPicks picks) {
        List<String> standard = ids(standardSpells());
        if (picks.magicalDiscoveries() == null) {
            return standard;
        }
        Set<String> replaced = new HashSet<>(standardDiscoveries());
        return standard.stream().filter(id -> !replaced.contains(id)).toList();
    }

    /** A hero who chooses its prepared spells casts Mage Armor only if it is among them. */
    private boolean mageArmor(SpellPicks picks) {
        if (picks.magicalDiscoveries() != null && picks.magicalDiscoveries().contains(MageArmor.SPELL_ID)) {
            return true;
        }
        if (picks.prepared() != null) {
            return picks.prepared().contains(MageArmor.SPELL_ID);
        }
        return standardPackage != null && standardPackage.mageArmor();
    }

    /** The highest slot the engine gives the hero: none for a ranger, whose slots are not modelled, or a class without spells. */
    private int engineHighestSlot() {
        return engineSlots().stream().mapToInt(SpellcastingSpec.Slot::level).max().orElse(0);
    }

    private List<SpellcastingSpec.Slot> engineSlots() {
        if (standardPackage != null) {
            return standardPackage.slots();
        }
        return standardGish == null ? List.of() : standardGish.slots();
    }

    /** The engine's spells for the ids it can play, taken from the standard list where it has them. */
    private List<Spell> engineSpells(List<String> ids, List<Spell> standard) {
        Map<String, Spell> own = standard.stream().collect(Collectors.toMap(Spell::id, spell -> spell));
        return ids.stream()
                .distinct()
                .map(id -> own.getOrDefault(id, SpellCatalog.all().get(id)))
                .filter(Objects::nonNull)
                .toList();
    }

    /** The ids in the order of the standard list, then the others by level and id. */
    private List<String> ordered(Collection<String> ids, List<Spell> standard) {
        List<String> first = ids(standard);
        Comparator<String> standardFirst = Comparator.comparingInt(id -> first.contains(id) ? first.indexOf(id) : first.size());
        return ids.stream().distinct().sorted(standardFirst.thenComparing(byLevelAndSlug())).toList();
    }

    private Comparator<String> byLevelAndSlug() {
        Comparator<String> byLevel = Comparator.comparingInt(id -> spells.containsKey(id) ? spells.get(id).level() : 0);
        return byLevel.thenComparing(Comparator.naturalOrder());
    }

    private boolean isCantrip(String id) {
        SpellEntry spell = spells.get(id);
        return spell != null && spell.level() == 0;
    }

    private static List<String> ids(List<Spell> spells) {
        return spells.stream().map(Spell::id).toList();
    }

    // ---- what may be named ---------------------------------------------------------------------

    /** Every spell a request may name, by level and id. */
    public List<Offer> offers() {
        return spells.values().stream()
                .map(spell -> new Offer(forThisHero(spell), Stream.of(SpellList.values()).filter(list -> offers(spell, list)).toList()))
                .filter(offer -> !offer.lists().isEmpty())
                .sorted(Comparator.comparing(offer -> offer.spell().slug(), byLevelAndSlug()))
                .toList();
    }

    /**
     * The spell with the grade and the text it has for a hero of this class and level: its own, unless no such hero casts it,
     * whatever is chosen. What is always prepared is cast.
     */
    public SpellEntry forThisHero(SpellEntry spell) {
        if (!spell.grade().isPlayed() || spell.level() == 0 || alwaysPrepared.contains(spell.slug())) {
            return spell;
        }
        if (engineSlots().isEmpty()) {
            return spell.graded(SpellGrade.NOT_PLAYED,
                    "The simulator does not play the " + classSlug() + "'s spell slots yet, so this spell is not cast.");
        }
        return switch (spell.slug()) {
            // It comes with the feature that always prepares it.
            case DIVINE_SMITE -> spell.graded(SpellGrade.NOT_PLAYED, "The simulator casts it only from level 2, with Paladin's Smite.");
            case MageArmor.SPELL_ID -> mageArmorForThisHero(spell);
            default -> spell;
        };
    }

    /** Whoever may wear armor wears some. Mage Armor's 13 beats Draconic Resilience's 10 plus Charisma only below a modifier of 3. */
    private SpellEntry mageArmorForThisHero(SpellEntry spell) {
        if (of.classInfo().training().wearsArmor()) {
            return spell.graded(SpellGrade.NO_EFFECT, "Not cast: it works only on someone without armor, and the hero wears some.");
        }
        return standardPackage != null && standardPackage.unarmoredAcAbility() != null
                ? spell.graded(SpellGrade.NO_EFFECT, "Changes nothing beside Draconic Resilience, unless Charisma is 15 or less.")
                : spell;
    }

    private boolean offers(SpellEntry spell, SpellList list) {
        return hasRoomFor(list) && isListedFor(spell, list) && fits(spell, list);
    }

    private boolean hasRoomFor(SpellList list) {
        return switch (list) {
            case CANTRIPS -> allowed.cantrips() > 0;
            case PREPARED -> casts();
            case DISCOVERIES -> allowed.magicalDiscoveries() > 0;
        };
    }

    private boolean isListedFor(SpellEntry spell, SpellList list) {
        boolean own = spell.classes().contains(classSlug());
        boolean other = OTHER_LISTS.stream().anyMatch(spell.classes()::contains);
        return switch (list) {
            case CANTRIPS -> own;
            case PREPARED -> own || alwaysPrepared.contains(spell.slug()) || other && allowed.fromOtherLists() > 0;
            case DISCOVERIES -> other;
        };
    }

    private boolean fits(SpellEntry spell, SpellList list) {
        boolean cantrip = spell.level() == 0;
        return switch (list) {
            case CANTRIPS -> cantrip;
            case PREPARED -> !cantrip && spell.level() <= highestSlot;
            case DISCOVERIES -> spell.level() <= highestSlot;
        };
    }

    // ---- what is wrong with a choice -----------------------------------------------------------

    /** Everything wrong with a choice, list by list; empty for one that can be played as it stands. */
    public List<SpellProblem> problems(SpellPicks picks) {
        List<SpellProblem> problems = new ArrayList<>();
        for (SpellList list : SpellList.values()) {
            List<String> named = picks.of(list);
            if (named == null || named.isEmpty()) {
                continue;
            }
            if (list == SpellList.DISCOVERIES && allowed.magicalDiscoveries() == 0) {
                problems.add(new SpellProblem("discoveries-not-available", list, SpellProblem.WHOLE_LIST,
                        "only a College of Lore bard of level 6 or higher has Magical Discoveries"));
            } else {
                problemsOf(list, named, problems);
            }
        }
        return problems;
    }

    private void problemsOf(SpellList list, List<String> named, List<SpellProblem> problems) {
        boolean noCantripsAtAll = list == SpellList.CANTRIPS && allowed.cantrips() == 0;
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < named.size(); i++) {
            String id = named.get(i);
            SpellEntry spell = spells.get(id);
            if (spell == null) {
                problems.add(new SpellProblem("unknown-spell", list, i, shortened(id) + " is not a spell of the SRD"));
            } else if (!seen.add(id)) {
                problems.add(new SpellProblem("duplicate-spell", list, i, spell.name() + " is named twice"));
            } else if (!noCantripsAtAll) {
                addSpellProblem(list, i, spell, problems);
            }
        }
        addCountProblem(list, named, problems);
    }

    private void addSpellProblem(SpellList list, int index, SpellEntry spell, List<SpellProblem> problems) {
        if (!isListedFor(spell, list)) {
            problems.add(new SpellProblem("spell-not-on-list", list, index, notOnList(spell, list)));
        } else if (list != SpellList.DISCOVERIES && (spell.level() == 0) != (list == SpellList.CANTRIPS)) {
            problems.add(new SpellProblem("wrong-spell-level", list, index, wrongLevel(spell, list)));
        } else if (spell.level() > highestSlot) {
            problems.add(new SpellProblem("spell-level-too-high", list, index, tooHigh(spell)));
        }
    }

    private void addCountProblem(SpellList list, List<String> named, List<SpellProblem> problems) {
        List<String> counted = named.stream().distinct().filter(id -> !takesNoPlace(list, id)).toList();
        int most = switch (list) {
            case CANTRIPS -> allowed.cantrips();
            case PREPARED -> allowed.prepared();
            case DISCOVERIES -> allowed.magicalDiscoveries();
        };
        if (list != SpellList.DISCOVERIES && counted.size() > most) {
            problems.add(tooMany(list, counted.size() + " named, " + hero() + countedAs(list, most)));
        } else if (list == SpellList.DISCOVERIES && counted.size() > most) {
            problems.add(tooMany(list, counted.size() + " named, Magical Discoveries gives " + most));
        } else if (list == SpellList.PREPARED && allowed.fromOtherLists() > 0) {
            addSecretsProblem(counted, problems);
        }
    }

    private void addSecretsProblem(List<String> counted, List<SpellProblem> problems) {
        long others = counted.stream()
                .map(spells::get)
                .filter(spell -> spell != null && !spell.classes().contains(BARD))
                .count();
        if (others > allowed.fromOtherLists()) {
            problems.add(tooMany(SpellList.PREPARED, others + " named from other lists, " + hero() + " may take "
                    + allowed.fromOtherLists() + " that way (Magical Secrets)"));
        }
    }

    private boolean takesNoPlace(SpellList list, String id) {
        return list == SpellList.PREPARED && alwaysPrepared.contains(id);
    }

    private static SpellProblem tooMany(SpellList list, String text) {
        return new SpellProblem("too-many-spells", list, SpellProblem.WHOLE_LIST, text);
    }

    private String countedAs(SpellList list, int most) {
        if (list == SpellList.PREPARED) {
            return " prepares " + most;
        }
        return most == 0 ? " has no cantrips" : " knows " + most;
    }

    private String hero() {
        return "a " + classSlug() + " of level " + of.level();
    }

    private String notOnList(SpellEntry spell, SpellList list) {
        if (AlwaysPrepared.circleSpells(classSlug(), of.level()).contains(spell.slug())) {
            return "Circle Spells cannot be chosen yet";
        }
        if (list == SpellList.DISCOVERIES) {
            return spell.name() + " is not on the cleric, druid or wizard list";
        }
        return spell.name() + " is not on the " + classSlug() + " list";
    }

    private static String wrongLevel(SpellEntry spell, SpellList list) {
        return list == SpellList.CANTRIPS
                ? spell.name() + " is a level " + spell.level() + " spell, not a cantrip"
                : spell.name() + " is a cantrip; name it under cantrips";
    }

    private String tooHigh(SpellEntry spell) {
        if (WARLOCK.equals(classSlug()) && of.level() >= ARCANUM_FROM && spell.level() >= ARCANUM_LOWEST) {
            return "Mystic Arcanum is not played yet; leave it out";
        }
        return spell.name() + " is a level " + spell.level() + " spell; " + hero() + " has slots up to level " + highestSlot;
    }

    /** At most the first characters of a name a stranger chose, cut between characters and not within one. */
    private static String shortened(String name) {
        int longest = 64;
        return name.codePointCount(0, name.length()) <= longest ? name : name.substring(0, name.offsetByCodePoints(0, longest));
    }
}
