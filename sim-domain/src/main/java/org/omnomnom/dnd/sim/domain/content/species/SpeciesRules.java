package org.omnomnom.dnd.sim.domain.content.species;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.StrikeBack;
import org.omnomnom.dnd.sim.domain.content.spell.SpellEntry;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;
import org.omnomnom.dnd.sim.domain.core.CoreRules;

/**
 * What the traits of a species are to a hero of one class at one level: the one place that knows the grade and the
 * sentence of a trait. The list of species and the answer about a hero both ask here, so the list never promises more
 * than an answer does. The seed is no source for this; a test holds the names against it.
 *
 * @param classSlug the hero's class
 * @param level its level
 * @param caster it is built with a caster's spells and gear
 * @param shield it has Shield among its spells
 */
public record SpeciesRules(String classSlug, int level, boolean caster, boolean shield) {

    /** The level from which a druid may take the form of a Beast. */
    private static final int WILD_SHAPE_LEVEL = 2;
    /** The level from which a druid of the land is immune to Poisoned. */
    private static final int NATURES_WARD_LEVEL = 10;
    private static final int LARGE_AND_FLIGHT_LEVEL = 5;
    private static final String DRUID = "druid";

    private static final String VERSATILE = "Versatile";
    private static final String DARKVISION = "Darkvision";
    private static final String RESISTANCE_TO = "They have Resistance to %s damage.";
    private static final String ADVANTAGE_AGAINST = "They have Advantage on saving throws to avoid or end the %s condition.";
    private static final String NOT_CAST = "%s %s not cast here.";
    /** When a teleport of a Bonus Action is made. */
    private static final String STEPS = " on a turn on which they would attack with a weapon and could reach nobody by walking, to"
            + " where they then can, walking on from there if they need to. While friends of theirs stand, they wait until one of them"
            + " is beside an enemy, so in a party they seldom use it. They never use it to get away from anybody.";
    private static final String SHIELD_FIRST = " They keep their Reaction for Shield while a spell slot is left, so they hardly"
            + " ever come to it.";
    private static final String HELLISH_REBUKE = "Hellish Rebuke";
    /** What is said of each spell of a lineage or a legacy that everybody casts, whose cantrips and slots they need not. */
    private static final Map<String, String> CAST = Map.of(
            HELLISH_REBUKE,
            "Once between Long Rests they cast Hellish Rebuke, never with a spell slot, at the first damage from a creature that"
                    + " they see within 60 feet and that Fire hurts.",
            "Misty Step",
            "Once between Long Rests they cast Misty Step, never with a spell slot: with their Bonus Action they teleport up to 30"
                    + " feet" + STEPS,
            "False Life",
            "Before the first fight after a Long Rest they cast False Life, never with a spell slot, and gain 2d4 plus 4"
                    + " Temporary Hit Points.");
    private static final String HOLD_PERSON = "Hold Person";
    /** The cantrips of a legacy that are cast, by a hero that casts spells for its class. */
    private static final Set<String> CAST_CANTRIPS = Set.of("Fire Bolt", "Poison Spray");
    private static final String AMONG_THEIR_CANTRIPS = "They have %s among their cantrips and cast it when it is worth the most.";
    private static final String NO_SPELLS_OF_THEIR_OWN = "They have %s. With no spells of their own they would do less with %s than"
            + " with a weapon, so they do not cast %s.";
    private static final String CANTRIP_UNPLAYED = "Their cantrip, %s, is not cast here.";
    private static final String CANTRIP_IDLE = "Their cantrip, %s, does nothing in a fight.";
    /** The classes that cast spells beside those built as casters. */
    private static final Set<String> HALF_CASTERS = Set.of("paladin", "ranger");

    /** A spell that a lineage or a legacy brings from a level on. */
    private record Gift(int fromLevel, String spell) {}

    /** The spells that a lineage or a legacy brings, and the level of each; none by any other option. */
    private static List<Gift> gifts(SpeciesOption option) {
        return switch (option) {
            case DROW -> List.of(new Gift(3, "Faerie Fire"), new Gift(5, "Darkness"));
            case HIGH_ELF -> List.of(new Gift(3, "Detect Magic"), new Gift(5, "Misty Step"));
            case WOOD_ELF -> List.of(new Gift(3, "Longstrider"), new Gift(5, "Pass without Trace"));
            case ABYSSAL -> List.of(new Gift(1, "Poison Spray"), new Gift(3, "Ray of Sickness"), new Gift(5, HOLD_PERSON));
            case CHTHONIC -> List.of(new Gift(1, "Chill Touch"), new Gift(3, "False Life"),
                    new Gift(5, "Ray of Enfeeblement"));
            case INFERNAL -> List.of(new Gift(1, "Fire Bolt"), new Gift(3, HELLISH_REBUKE), new Gift(5, "Darkness"));
            default -> List.of();
        };
    }

    /** Whether the hero casts spells for its class, and so casts the cantrips and Hold Person that a species brings. */
    private boolean castsForTheirClass() {
        return caster || HALF_CASTERS.contains(classSlug);
    }

    /**
     * Whether the hero casts, at its level, a spell that everybody casts who has it from a lineage or a legacy. The SRD asks no
     * more of a Spellcaster.
     */
    public boolean castsASpell(SpeciesChoice choice) {
        return choice.option() != null && spellsOf(choice.option()).stream().anyMatch(CAST::containsKey);
    }

    /** Every trait that a hero with these picks has or will have, in the order of the SRD. */
    public List<SpeciesTrait> listed(Species species, SpeciesOption option) {
        return listed(new SpeciesChoice(species, option), Optional.empty());
    }

    /**
     * The traits a hero has at its level.
     *
     * @param versatileFeat the name of the feat the person named for Versatile; empty if none was named
     */
    public List<SpeciesTrait> of(SpeciesChoice choice, Optional<String> versatileFeat) {
        return listed(choice, versatileFeat).stream().filter(trait -> trait.fromLevel() <= level).toList();
    }

    private List<SpeciesTrait> listed(SpeciesChoice choice, Optional<String> versatileFeat) {
        return switch (choice.species()) {
            case DRAGONBORN -> dragonborn(choice.picked());
            case DWARF -> dwarf();
            case ELF -> elf(choice);
            case GNOME -> gnome(choice.picked());
            case GOLIATH -> goliath(choice.picked());
            case HALFLING -> halfling();
            case HUMAN -> human(versatileFeat);
            case ORC -> orc();
            case TIEFLING -> tiefling(choice.picked());
        };
    }

    private List<SpeciesTrait> dragonborn(SpeciesOption ancestor) {
        String damage = damageOf(ancestor);
        return List.of(
                noEffect("Draconic Ancestry: " + ancestor.title(), "Their ancestry only decides the type of their other traits."),
                breathWeapon(damage),
                full("Damage Resistance", RESISTANCE_TO.formatted(damage)),
                darkvision(),
                new SpeciesTrait("Draconic Flight", LARGE_AND_FLIGHT_LEVEL, SpellGrade.NOT_PLAYED, "Heroes do not fly here."));
    }

    private SpeciesTrait breathWeapon(String damage) {
        return full("Breath Weapon", ("In place of one attack of their Attack action, once on a turn and %s, they breathe a"
                + " 15-foot Cone or a 30-foot Line: Dexterity save, DC 8 plus their Constitution modifier plus %d, %dd10 %s damage,"
                + " half on a success. They do so when it is worth more from where they stand than the attack or the cantrip, and"
                + " when they can reach nobody with either, with the friends it would catch counted against it. They never give up"
                + " a spell of level 1 or higher for it.")
                .formatted(timesADay(), CoreRules.proficiencyBonus(level), breathDice(level), damage));
    }

    /** How many d10 a dragonborn's Breath Weapon rolls at this level. */
    public static int breathDice(int level) {
        return 1 + (level >= 5 ? 1 : 0) + (level >= 11 ? 1 : 0) + (level >= 17 ? 1 : 0);
    }

    private List<SpeciesTrait> dwarf() {
        String resilience = RESISTANCE_TO.formatted("Poison") + " " + (classSlug.equals(DRUID) && level >= NATURES_WARD_LEVEL
                ? "Their Nature's Ward already makes them immune to the Poisoned condition."
                : ADVANTAGE_AGAINST.formatted("Poisoned"));
        return List.of(
                darkvision(),
                full("Dwarven Resilience", resilience),
                new SpeciesTrait("Dwarven Toughness", 1, SpellGrade.FULL,
                        "Their Hit Point maximum is %d higher at level %d.".formatted(level, level)),
                noEffect("Stonecunning", "Every fight is in the open and in sight."));
    }

    private List<SpeciesTrait> elf(SpeciesChoice choice) {
        return List.of(
                darkvision(),
                elvenLineage(choice),
                full("Fey Ancestry", ADVANTAGE_AGAINST.formatted("Charmed")),
                noEffect("Keen Senses", "There are no skills in a fight."),
                noEffect("Trance", "No spell that puts to sleep is played."));
    }

    private SpeciesTrait elvenLineage(SpeciesChoice choice) {
        SpeciesOption lineage = choice.picked();
        String name = "Elven Lineage: " + lineage.title();
        List<String> spells = spellsOf(lineage);
        return switch (lineage) {
            case WOOD_ELF -> woodElf(name, spells);
            case HIGH_ELF -> highElf(name, choice.cantrip(), spells);
            default -> spells.isEmpty()
                    ? noEffect(name, "Their lineage only makes light, and every fight is in bright light.")
                    : notPlayed(name, castAndNot(spells));
        };
    }

    private SpeciesTrait woodElf(String name, List<String> spells) {
        return spells.isEmpty()
                ? full(name, "Their Speed is 35 feet.")
                : partial(name, "Their Speed of 35 feet is played. " + named(spells) + " " + verb(spells) + " not.");
    }

    /**
     * What a fight plays of a cantrip for a high elf of this class that has it in place of Prestidigitation: a hero that casts no
     * spells for its class does not cast this one either.
     */
    public SpellGrade cantripGrade(SpellEntry cantrip) {
        if (cantrip.slug().equals(SpeciesChoice.PRESTIDIGITATION.slug())) {
            return SpeciesChoice.PRESTIDIGITATION.grade();
        }
        return cantrip.grade().isPlayed() && !castsForTheirClass() ? SpellGrade.NOT_PLAYED : cantrip.grade();
    }

    /** The cantrip first, and then the spells that come with the levels. */
    private SpeciesTrait highElf(String name, SpellEntry cantrip, List<String> spells) {
        String said = cantripSaid(cantrip);
        String text = spells.isEmpty() ? said : said + " " + castAndNot(spells);
        if (spells.stream().anyMatch(CAST::containsKey)) {
            return partial(name, text);
        }
        SpellGrade grade = cantripGrade(cantrip);
        return grade.isPlayed() ? played(name, grade, text) : new SpeciesTrait(name, 1, grade, text);
    }

    private String cantripSaid(SpellEntry cantrip) {
        if (cantrip.grade() == SpellGrade.NO_EFFECT) {
            return CANTRIP_IDLE.formatted(cantrip.name());
        }
        if (!cantrip.grade().isPlayed()) {
            return CANTRIP_UNPLAYED.formatted(cantrip.name());
        }
        if (!castsForTheirClass()) {
            return noSpellsOfTheirOwn(List.of(cantrip.name()));
        }
        String said = AMONG_THEIR_CANTRIPS.formatted(cantrip.name());
        // What is said of a spell that is played in part is a whole sentence about the spell, which starts with its verb.
        return cantrip.grade() == SpellGrade.FULL
                ? said
                : said + " It " + Character.toLowerCase(cantrip.text().charAt(0)) + cantrip.text().substring(1);
    }

    private static String noSpellsOfTheirOwn(List<String> spells) {
        String them = spells.size() == 1 ? "it" : "them";
        return NO_SPELLS_OF_THEIR_OWN.formatted(named(spells), them, them);
    }

    /** A sentence for each of the spells that is cast, one for those this hero leaves, and one that names those nobody casts. */
    private String castAndNot(List<String> spells) {
        List<String> said = new ArrayList<>();
        List<String> left = new ArrayList<>();
        List<String> not = new ArrayList<>();
        for (String spell : spells) {
            if (CAST.containsKey(spell)) {
                said.add(everybodyCasts(spell));
            } else if (!CAST_CANTRIPS.contains(spell) && !spell.equals(HOLD_PERSON)) {
                not.add(spell);
            } else if (!castsForTheirClass()) {
                left.add(spell);
            } else {
                said.add(spell.equals(HOLD_PERSON) ? holdPerson() : AMONG_THEIR_CANTRIPS.formatted(spell));
            }
        }
        if (!left.isEmpty()) {
            said.add(noSpellsOfTheirOwn(left));
        }
        if (!not.isEmpty()) {
            said.add(NOT_CAST.formatted(named(not), verb(not)));
        }
        return String.join(" ", said);
    }

    /** The sentence about a spell that everybody casts who has it; a Shield goes before the one that is a Reaction. */
    private String everybodyCasts(String spell) {
        return HELLISH_REBUKE.equals(spell) ? CAST.get(spell) + shieldFirst() : CAST.get(spell);
    }

    /** A ranger has no spell slots here. */
    private String holdPerson() {
        String slots = classSlug.equals("ranger") ? "" : " and else with their spell slots";
        return "Once between Long Rests they can cast Hold Person without a spell slot" + slots + ", when it is worth the most.";
    }

    private List<SpeciesTrait> gnome(SpeciesOption lineage) {
        return List.of(
                darkvision(),
                full("Gnomish Cunning", "They have Advantage on Intelligence, Wisdom and Charisma saving throws."),
                noEffect("Gnomish Lineage: " + lineage.title(), "The spells of their lineage do nothing in a fight."));
    }

    private List<SpeciesTrait> goliath(SpeciesOption gift) {
        return List.of(
                giantAncestry(gift),
                new SpeciesTrait("Large Form", LARGE_AND_FLIGHT_LEVEL, SpellGrade.NOT_PLAYED, "Nobody grows here; it would only make them faster."),
                full("Powerful Build", "They have Advantage on checks to end the Grappled condition."));
    }

    private SpeciesTrait giantAncestry(SpeciesOption gift) {
        String name = "Giant Ancestry: " + gift.title();
        return switch (gift) {
            case FIRES_BURN -> full(name, ("At their first hits of the day, with a weapon, an Unarmed Strike or a spell that attacks,"
                    + " they deal 1d10 Fire damage more, %s.").formatted(timesADay()));
            case CLOUDS_JAUNT -> partial(name, "With their Bonus Action they teleport up to 30 feet, " + timesADay() + "," + STEPS);
            case FROSTS_CHILL -> full(name, ("At their first hits of the day, with a weapon, an Unarmed Strike or a spell that attacks,"
                    + " they deal 1d6 Cold damage more and slow the creature by 10 feet until their next turn, %s.")
                    .formatted(timesADay()));
            case HILLS_TUMBLE -> full(name, ("They knock a Large or smaller creature Prone with a hit in melee, %s, when they have"
                    + " another attack on that turn or a friend stands within 5 feet of it.").formatted(timesADay()));
            case STONES_ENDURANCE -> full(name, ("When damage is large enough for it, or would drop them, they take 1d12 plus their"
                    + " Constitution modifier less of it with their Reaction, %s.").formatted(timesADay()));
            case STORMS_THUNDER -> stormsThunder(name);
            default -> throw new IllegalArgumentException("no gift of the giants: " + gift);
        };
    }

    private SpeciesTrait stormsThunder(String name) {
        String text = ("The first time in a round that a creature within 60 feet hurts them while their Reaction is free, they"
                + " deal it 1d8 Thunder damage, %s.").formatted(timesADay()) + shieldFirst();
        return keepsForShield() ? partial(name, text) : full(name, text);
    }

    /** Whether the hero has Shield and is at a level from which it keeps its Reaction for that. */
    private boolean keepsForShield() {
        return shield && level >= StrikeBack.SHIELD_KEPT_FROM_LEVEL;
    }

    /** What is said of a Reaction that Shield goes before; nothing of a hero for whom it does not. */
    private String shieldFirst() {
        return keepsForShield() ? SHIELD_FIRST : "";
    }

    private List<SpeciesTrait> halfling() {
        return List.of(
                full("Brave", ADVANTAGE_AGAINST.formatted("Frightened")),
                notPlayed("Halfling Nimbleness", "Nobody walks through a larger creature here."),
                full("Luck", "When they roll a 1 on the d20 of a D20 Test, they roll it again and use the new roll."),
                notPlayed("Naturally Stealthy", "Nobody hides behind a creature here."));
    }

    private List<SpeciesTrait> human(Optional<String> versatileFeat) {
        return List.of(
                resourceful(),
                noEffect("Skillful", "There are no skills in a fight."),
                // A feat stays in the form of a Beast, so this one never rests.
                versatileFeat.map(feat -> new SpeciesTrait(VERSATILE, 1, SpellGrade.FULL, "They have " + feat + " from it."))
                        .orElseGet(() -> notPlayed(VERSATILE, "They get one Origin feat, and none is named.")));
    }

    /** Heroic Inspiration rolls a saving throw or a weapon attack again; a hero that attacks with spells gets no more of it. */
    private SpeciesTrait resourceful() {
        String text = "Once between Long Rests they roll again with Heroic Inspiration: a failed saving throw, or from the second"
                + " round a weapon attack that misses as the last of their turn.";
        return caster ? partial("Resourceful", text + " Not an attack with a spell.") : full("Resourceful", text);
    }

    private List<SpeciesTrait> orc() {
        return List.of(
                full("Adrenaline Rush", ("With their Bonus Action they Dash and gain %d Temporary Hit Points, %d times between Short or"
                        + " Long Rests: to reach somebody to attack when no friend of theirs stands, and else at the end of a turn"
                        + " whose Bonus Action is still free, while they have no Temporary Hit Points.")
                        .formatted(CoreRules.proficiencyBonus(level), CoreRules.proficiencyBonus(level))),
                darkvision(),
                full("Relentless Endurance", "Once between Long Rests, they drop to 1 Hit Point instead of 0, unless the damage kills"
                        + " them outright."));
    }

    private List<SpeciesTrait> tiefling(SpeciesOption legacy) {
        return List.of(
                darkvision(),
                fiendishLegacy(legacy),
                noEffect("Otherworldly Presence", "Thaumaturgy does nothing in a fight."));
    }

    /** The Resistance is played; the trait is whole only as long as it brings nothing but cantrips that the hero casts. */
    private SpeciesTrait fiendishLegacy(SpeciesOption legacy) {
        String name = "Fiendish Legacy: " + legacy.title();
        List<String> spells = spellsOf(legacy);
        String text = "Their Resistance to " + damageOf(legacy) + " damage is played. " + castAndNot(spells);
        boolean whole = castsForTheirClass() && CAST_CANTRIPS.containsAll(spells);
        return whole ? full(name, text) : partial(name, text);
    }

    /** The spells a lineage or a legacy has brought by the hero's level. */
    private List<String> spellsOf(SpeciesOption option) {
        return gifts(option).stream().filter(gift -> gift.fromLevel() <= level).map(Gift::spell).toList();
    }

    /** How often a use of Giant Ancestry comes back: as many times as the Proficiency Bonus. */
    private String timesADay() {
        return CoreRules.proficiencyBonus(level) + " times a day";
    }

    private static String damageOf(SpeciesOption option) {
        String type = option.damage().orElseThrow().code();
        return Character.toUpperCase(type.charAt(0)) + type.substring(1);
    }

    /** "A", "A and B" or "A, B and C". */
    private static String named(List<String> names) {
        List<String> before = new ArrayList<>(names);
        String last = before.removeLast();
        return before.isEmpty() ? last : String.join(", ", before) + " and " + last;
    }

    private static String verb(List<String> names) {
        return names.size() == 1 ? "is" : "are";
    }

    private static SpeciesTrait darkvision() {
        return noEffect(DARKVISION, "Every fight is in bright light.");
    }

    private SpeciesTrait full(String name, String text) {
        return played(name, SpellGrade.FULL, text);
    }

    private SpeciesTrait partial(String name, String text) {
        return played(name, SpellGrade.PARTIAL, text);
    }

    /** A trait that does something in a fight. Traits are not among what a druid keeps in the form of a Beast. */
    private SpeciesTrait played(String name, SpellGrade grade, String text) {
        boolean shifts = classSlug.equals(DRUID) && level >= WILD_SHAPE_LEVEL;
        return new SpeciesTrait(name, 1, grade, shifts ? text + " In Beast form this trait rests." : text);
    }

    private static SpeciesTrait noEffect(String name, String text) {
        return new SpeciesTrait(name, 1, SpellGrade.NO_EFFECT, text);
    }

    private static SpeciesTrait notPlayed(String name, String text) {
        return new SpeciesTrait(name, 1, SpellGrade.NOT_PLAYED, text);
    }
}
