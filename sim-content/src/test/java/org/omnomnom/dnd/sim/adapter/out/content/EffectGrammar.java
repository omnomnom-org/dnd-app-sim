package org.omnomnom.dnd.sim.adapter.out.content;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Reads what a 2024 stat block says a hit or a failed save does beyond damage into effects: the conditions, when they
 * end, the grip and its escape DC, and the few other things the engine plays. The result is what the mechanics file
 * holds for it, in the format {@link EffectsReader} reads.
 *
 * <p>A sentence is read whole or not at all. One that is not a sentence this grammar knows, to its last word, is handed
 * back as it stands, for the caller to label; so nothing is lost and nothing is half-played. A condition whose text does
 * not say how it ends is such a sentence, unless the next one does ("At the end of each of its turns, the target repeats
 * the save"); only Prone needs no ending, since a creature stands up from it. "Second Failure:" is read after an effect
 * whose bearer repeats the save once, and only together with it: when what the second failure does is not one effect read to
 * its last word, neither is read. What any other heading introduces (a failure by 5 or more) belongs to another outcome and is
 * not read, nor is anything after it.
 *
 * <p>The simulator's heroes are Medium Humanoids in an open, dry arena without loose objects. So a limit such a creature
 * always meets ("If the target is a Large or smaller creature") is no condition, and five sentences say nothing here:
 * what being underwater does not do, what happens to objects, a thrown weapon that comes back by itself, the balor's
 * new body in the Abyss, and the chain devil's conjured chain that is gone when it holds nobody. The
 * ghoul's exception for elves is such a limit as well: the engine does not know a hero's species.
 */
final class EffectGrammar {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    /**
     * What was read of a text.
     *
     * @param effects the effects, in the order of the text
     * @param unread the sentences that were not read, as they stand
     */
    record Reading(ArrayNode effects, List<String> unread) {}

    private static final Pattern SENTENCE_END = Pattern.compile("(?<=[.])\\s+");
    /** What joins the first sentence to the damage before it, and the full stop at the end. */
    private static final Pattern JOINT = Pattern.compile("^(?:\\.\\s*|, and |, )");
    private static final Pattern ALWAYS_MET = Pattern.compile(
            "^If the target is (?:(?:a )?(?:Medium|Large|Huge|Gargantuan) or smaller(?: creature)?|a creature|a creature that isn't an Undead or elf"
                    + "|a non-Undead creature), ");

    private static final String IT = "(?:[Tt]he target|[Tt]he creature|[Ii]t)";
    private static final String CONDITION = "(Blinded|Charmed|Deafened|Frightened|Grappled|Incapacitated|Invisible|Paralyzed"
            + "|Petrified|Poisoned|Prone|Restrained|Stunned|Unconscious)";
    private static final String CONDITIONS = CONDITION + "(?: and " + CONDITION + ")? conditions?";
    private static final String LIMBS = "(?:one of (two|three|four|five|six|seven|eight|nine|ten) [a-z ]+|(?:both|all [a-z]+)(?: of the @'s)? [a-z ]+)";
    private static final String A_NEXT_TURN = "(start|end) of (the @'s|its|the target's) next turn";
    /** An amount as a stat block has it, "5 (1d10)". */
    private static final String ROLLED = "\\d+ \\((\\d+d\\d+)\\)";
    private static final String EACH_START = " at the start of each of its turns";
    private static final String REPEATS = "repeats the save at the end of each of its turns, ending the effect on itself on a success";
    private static final String AN_INFERNAL_WOUND = "infernal wound";
    private static final List<String> NUMBERS = List.of("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten");

    /** The conditions the engine does not play yet when a monster brings them about: they stay unread. */
    private static final List<String> NOT_PLAYED = List.of("Invisible");

    /**
     * One sentence of the grammar.
     *
     * @param fits whether it can be about what was read before it: "While Poisoned, ..." needs something that poisons
     * @param meaning what it does to the effects read so far
     */
    private record Rule(Pattern sentence, BiPredicate<Matcher, EffectGrammar> fits, BiConsumer<Matcher, EffectGrammar> meaning) {}

    /** A sentence that is read and means nothing in a fight of this simulator. */
    private static final BiConsumer<Matcher, EffectGrammar> NOTHING_TO_PLAY = (m, g) -> { /* nothing to write down */ };

    /** A sentence that begins something of its own. */
    private static final BiPredicate<Matcher, EffectGrammar> ANYWHERE = (m, g) -> true;
    private static final BiPredicate<Matcher, EffectGrammar> ABOUT_A_GRIP = (m, g) -> g.lastHas(EffectsReader.ESCAPE_DC);
    private static final BiPredicate<Matcher, EffectGrammar> ABOUT_POISON = (m, g) -> g.lastGives("poisoned");

    private final List<Rule> rules = new ArrayList<>();
    private final ArrayNode effects = JSON.arrayNode();
    private final List<String> unread = new ArrayList<>();
    /** The save that the sentences being read come after ("Failure: ..."); null outside one. */
    private ObjectNode save;
    /** A condition whose text has not said yet how it ends; the sentence it stands in. Null when nothing is open. */
    private String withoutAnEnding;
    /** The first stage of an effect in two, whose second one has not been read yet; its sentence. Null when nothing is open. */
    private String firstStage;
    /** What the first stage gives when this reads what a second failure does; null otherwise. */
    private final String insteadOf;
    private final String slug;

    /** @param insteadOf the condition that a first failure brought, for a text that says what a second one does; else null */
    private EffectGrammar(String slug, String insteadOf) {
        this.slug = slug;
        this.insteadOf = insteadOf;
        String monster = namesOf(slug);
        rule(monster, IT + " has the " + CONDITIONS + " until the end of its next turn, (?:at which point|when) it repeats the save",
                (m, g) -> g.firstStage(m).put(EffectsReader.UNTIL, "end-of-target-turn"));
        rule(monster, IT + " has the " + CONDITIONS + "(?: and|\\. The target) repeats the save at the end of its next turn if it is still " + CONDITION
                        + ", ending the effect on itself on a success",
                (m, g) -> m.group(1).equals(m.group(3)) && m.group(2) == null, (m, g) -> g.firstStage(m));
        rule(monster, IT + " has the " + CONDITION + " condition,? instead of the " + CONDITION + " condition(?:, for \\d+ hours)?",
                (m, g) -> m.group(2).toLowerCase(Locale.ROOT).equals(g.insteadOf),
                (m, g) -> g.add().putArray(EffectsReader.CONDITIONS).add(m.group(1).toLowerCase(Locale.ROOT)));
        rule(monster, "This effect ends for the target if it takes damage or a creature within 5 feet of it takes an action to wake it",
                (m, g) -> g.lastGives("unconscious"),
                (m, g) -> g.whileIn("unconscious").putArray(EffectsReader.ENDS_ON).add(EffectsReader.DAMAGE).add(EffectsReader.WAKING));
        rule(monster, IT + " is cursed for \\d+ hours?\\. Until the curse ends, the target has the " + CONDITIONS, (m, g) -> g.conditions(m));
        rule(monster, IT + " has the Grappled condition \\(escape DC (\\d+)\\)(?: from " + LIMBS + ")?(, and it has the Restrained condition until the grapple ends)?",
                (m, g) -> g.grip(m));
        rule(monster, "While Grappled, the target has the Restrained condition(?: and can't be targeted by the @'s ([A-Z][A-Za-z ]*))?",
                ABOUT_A_GRIP, (m, g) -> g.whileGrappled(m));
        rule(monster, "Ability checks made to escape this grapple have Disadvantage", ABOUT_A_GRIP,
                (m, g) -> g.last("escapeDc").put(EffectsReader.ESCAPE_AT_DISADVANTAGE, true));
        rule(monster, WhenGrammar.CHARGED, (m, g) -> g.charged(m));
        rule(monster, IT + " has the Prone condition", (m, g) -> g.add().putArray(EffectsReader.CONDITIONS).add("prone"));
        rule(monster, IT + " is pushed up to (\\d+) feet straight away from the @(?: and has (?:(the Prone condition)"
                        + "|(Disadvantage on the next attack roll it makes before the end of its next turn)))?", (m, g) -> g.pushed(m));
        rule(monster, "the @ pushes the target up to (\\d+) feet straight away from itself", (m, g) -> g.moved(EffectsReader.AWAY, m));
        rule(monster, "the @ (?:pulls the target(?: up to)?|moves the target up to) (\\d+) feet straight toward itself(, and the target has the Prone condition)?",
                (m, g) -> g.pulled(m));
        rule(monster, IT + " has the Incapacitated condition and is transported to a harmless demiplane until the " + A_NEXT_TURN + ", at which point "
                        + "it re ?appears in an unoccupied space of the @'s choice within 120 feet of the @",
                (m, g) -> g.add().put(EffectsReader.UNTIL, until(m, 1)).put(EffectsReader.AWAY, true).putArray(EffectsReader.CONDITIONS).add("incapacitated"));
        rule(monster, IT + " has the " + CONDITIONS + " until the " + A_NEXT_TURN + "(?:, at which point the chain disappears)?",
                (m, g) -> g.conditions(m).put(EffectsReader.UNTIL, until(m, 3)));
        rule(monster, IT + " has the " + CONDITIONS + " for (1 minute|(?:\\d+|an?) hours?|\\d\\d+ minutes)", (m, g) -> g.lasting(m));
        rule(monster, IT + " has the " + CONDITIONS, (m, g) -> g.withoutAnEnding(m));
        rule(monster, IT + " has the " + CONDITIONS + ",?(?: and it| and) " + REPEATS,
                (m, g) -> g.conditions(m).put(EffectsReader.REPEAT, true));
        rules.add(new Rule(
                Pattern.compile("The wound closes after 1 minute, after a spell restores Hit Points to the target, or after the target or a creature "
                        + "within 5 feet of it takes an action to stanch the wound, doing so by succeeding on a DC \\d+ Wisdom \\(Medicine\\) check"),
                (m, g) -> g.withoutAnEnding != null && g.lastHas(EffectsReader.DAMAGE), (m, g) -> g.theWoundCloses()));
        rules.add(new Rule(
                Pattern.compile("At the end of each of its turns, the target repeats the save, ending the effect on itself on a success"),
                (m, g) -> g.withoutAnEnding != null && !g.lastHas(EffectsReader.DAMAGE), (m, g) -> g.repeatsTheSave()));
        rule(monster, IT + " receives an infernal wound(?: if it doesn't have one)?\\. While wounded, the target loses " + ROLLED + " Hit Points" + EACH_START,
                (m, g) -> g.wounded(m));
        rule(monster, IT + " has the Poisoned condition\\. While Poisoned, the target can't regain Hit Points and takes " + ROLLED + " ([A-Z][a-z]+) damage"
                        + EACH_START + ", and it " + REPEATS, (m, g) -> {
                    g.add().putArray(EffectsReader.CONDITIONS).add("poisoned");
                    g.whileIn("poisoned").put(EffectsReader.REPEAT, true).put(EffectsReader.NO_HEALING, true);
                    g.hurting(m);
                });
        rule(monster, "While Poisoned, the target takes " + ROLLED + " ([A-Z][a-z]+) damage" + EACH_START, ABOUT_POISON, (m, g) -> g.hurting(m));
        rule(monster, "Emptying a flask of Holy Water on the target ends the effect early", (m, g) -> g.lastHas(EffectsReader.DAMAGE), NOTHING_TO_PLAY);
        rule(monster, "After 1 minute, it succeeds automatically", (m, g) -> g.lastHas(EffectsReader.REPEAT),
                (m, g) -> g.last(EffectsReader.REPEAT).put(EffectsReader.UNTIL, EffectsReader.MINUTE));
        rule(monster, "While " + CONDITION + ", the target has the " + CONDITION + " condition",
                (m, g) -> g.lastGives(m.group(1).toLowerCase(Locale.ROOT)), (m, g) -> g.alsoHas(m));
        rule(monster, "(?:While Poisoned|Until this poison ends), the target can't regain Hit Points", ABOUT_POISON,
                (m, g) -> g.whileIn("poisoned").put(EffectsReader.NO_HEALING, true));
        rule(monster, "While Poisoned, the creature can take either an action or a Bonus Action on its turn, not both, and it can't take Reactions",
                ABOUT_POISON, (m, g) -> g.whileIn("poisoned").put(EffectsReader.NO_REACTIONS, true).put(EffectsReader.ACTION_OR_BONUS, true));
        rule(monster, "The target can't take Reactions; its Speed is halved; and it can take either an action or a Bonus Action on its turn, not both\\. "
                        + "This effect lasts until the " + A_NEXT_TURN,
                (m, g) -> g.add().put(EffectsReader.UNTIL, until(m, 1)).put(EffectsReader.SPEED, EffectsReader.HALVED)
                        .put(EffectsReader.NO_REACTIONS, true).put(EffectsReader.ACTION_OR_BONUS, true));
        rule(monster, IT + " can't take Reactions until the " + A_NEXT_TURN,
                (m, g) -> g.add().put(EffectsReader.UNTIL, until(m, 1)).put(EffectsReader.NO_REACTIONS, true));
        rule(monster, "(?:the target's|its) Speed (?:decreases by (\\d+) feet|is (halved|0)) until the " + A_NEXT_TURN, (m, g) -> g.slowed(m));
        rule(monster, "Until the end of its next turn, the target rolls (\\d+d\\d+) whenever it makes an ability check or attack roll and subtracts the number "
                + "rolled from the D20 Test", (m, g) -> g.penalizing("end-of-target-turn").put(EffectsReader.ATTACKS_AND_CHECKS, m.group(1)));
        rule(monster, IT + " takes a [\u2212-](\\d+) penalty to AC until the " + A_NEXT_TURN,
                (m, g) -> g.penalizing(until(m, 2)).put(EffectsReader.AC, Integer.parseInt(m.group(1))));
        rule(monster, IT + " has Disadvantage on saving throws to maintain Concentration until the " + A_NEXT_TURN,
                (m, g) -> g.penalizing(until(m, 1)).put(EffectsReader.CONCENTRATION, EffectsReader.DISADVANTAGE));
        rule(monster, IT + " has Disadvantage on Strength-based D20 Tests and subtracts " + ROLLED + " from its damage rolls\\. It " + REPEATS, (m, g) -> {
            ObjectNode effect = g.add().put(EffectsReader.REPEAT, true);
            effect.putObject(EffectsReader.PENALTIES).put(EffectsReader.STRENGTH, EffectsReader.DISADVANTAGE).put(EffectsReader.DAMAGE, m.group(1));
        });
        rule(monster, IT + " has Disadvantage on the next attack roll it makes before the end of its next turn",
                (m, g) -> g.add().put(EffectsReader.UNTIL, "end-of-target-turn").put(EffectsReader.NEXT_ATTACK, "disadvantage"));
        rule(monster, "the next attack roll made against the target before the start of the @'s next turn has Advantage",
                (m, g) -> g.add().put(EffectsReader.UNTIL, "start-of-source-turn").put(EffectsReader.NEXT_ATTACK_AGAINST, "advantage"));
        rule(monster, "the @ has Advantage on the next attack roll it makes before the end of this turn",
                (m, g) -> g.add().put(EffectsReader.UNTIL, "end-of-this-turn").put(EffectsReader.OWN_NEXT_ATTACK, "advantage"));
        rule(monster, "The @ gains the target's memories if the target is a Humanoid and is reduced to 0 Hit Points by this action", NOTHING_TO_PLAY);
        rule(monster, "Being underwater doesn't grant Resistance to this [A-Z][a-z]+ damage", NOTHING_TO_PLAY);
        rule(monster, "If the @ dies outside the Abyss, it gains a new body instantly, reviving with all its Hit Points somewhere in the Abyss",
                NOTHING_TO_PLAY);
        rule(monster, "The chain disappears", NOTHING_TO_PLAY);
        rule(monster, "If the target is a flammable object that isn't being worn or carried, it starts burning", NOTHING_TO_PLAY);
        rule(monster, "Hit or Miss: The [a-z]+ magically returns to the @'s hand(?: or hovers within \\d+ feet of the @)? immediately after a ranged attack",
                NOTHING_TO_PLAY);
    }

    /** The one word of a slug that its text has another for: "the horse moved 20+ feet". */
    private static final Map<String, String> ALSO_CALLED = Map.of("warhorse", "horse");

    /**
     * How the text of a monster names it: by words of its slug ("the pit fiend", "the fiend"), as an expression for one
     * pattern. Another noun in that place is not read as the monster.
     */
    static String namesOf(String slug) {
        String word = Arrays.stream(slug.split("-")).flatMap(w -> Stream.of(w, ALSO_CALLED.getOrDefault(w, w))).distinct().map(Pattern::quote).collect(Collectors.joining("|", "(?:", ")"));
        return word + "(?: " + word + ")*";
    }

    private void rule(String monster, String sentence, BiConsumer<Matcher, EffectGrammar> meaning) {
        rule(monster, sentence, ANYWHERE, meaning);
    }

    private void rule(String monster, String sentence, BiPredicate<Matcher, EffectGrammar> fits, BiConsumer<Matcher, EffectGrammar> meaning) {
        // While a condition waits for the sentence that says how it ends, or for its second stage, no other sentence fits.
        rules.add(new Rule(Pattern.compile(sentence.replace("@", monster)), (m, g) -> g.withoutAnEnding == null && g.firstStage == null && fits.test(m, g), meaning));
    }

    /**
     * Read what comes after the damage of a hit or of a failed save.
     *
     * @param slug the monster's slug, whose words are how its text names it
     * @param text everything after the damage, with straight apostrophes
     */
    static Reading read(String slug, String text) {
        return read(slug, text, null);
    }

    private static Reading read(String slug, String text, String insteadOf) {
        EffectGrammar g = new EffectGrammar(slug, insteadOf);
        g.sentences(JOINT.matcher(text.strip()).replaceFirst(""));
        g.leaveUnreadWhatHasNoEnding();
        return new Reading(g.effects, g.unread);
    }

    /** Whether a text is only of sentences that have no bearing on a fight in this arena. */
    static boolean saysNothingHere(String slug, String text) {
        Reading reading = read(slug, text);
        return reading.effects().isEmpty() && reading.unread().isEmpty();
    }

    // ---- going through the text ----------------------------------------------------------------------

    private static final Pattern SAVED_FROM = Pattern.compile("(If the target is a creature and doesn't already have an infernal wound, )?" + IT
            + " (?:is subjected to the following effect|must make the following saving throw)\\.");
    private static final Pattern THE_SAVE = Pattern.compile("(Strength|Dexterity|Constitution|Intelligence|Wisdom|Charisma) Saving Throw: DC (\\d+)\\.");
    private static final Pattern FAILURE = Pattern.compile("^(?:First )?Failure: ");
    private static final String SECOND_FAILURE = "Second Failure: ";
    /** What a heading looks like that starts a clause of its own. */
    private static final Pattern OTHER_HEADING = Pattern.compile("^(?:First Failure|Second Failure|Failure by \\d+ or More|Success|Failure or Success):");

    private void sentences(String text) {
        List<String> all = text.isEmpty() ? List.of() : List.of(SENTENCE_END.split(text));
        int at = 0;
        while (at < all.size()) {
            String sentence = ALWAYS_MET.matcher(all.get(at)).replaceFirst("");
            if (firstStage != null && sentence.startsWith(SECOND_FAILURE)) {
                secondStage(all, at);
                return;
            }
            if (OTHER_HEADING.matcher(sentence).find()) {
                unread.addAll(all.subList(at, all.size()));
                return;
            }
            Matcher savedFrom = SAVED_FROM.matcher(sentence);
            if (savedFrom.matches() && at + 2 < all.size() && FAILURE.matcher(all.get(at + 2)).find()
                    && THE_SAVE.matcher(all.get(at + 1)).matches()) {
                underASave(all, at, savedFrom.group(1) != null);
                return;
            }
            at += readAt(all, at, sentence);
        }
    }

    /**
     * A hit that asks for a saving throw: everything from there on is what a failure does. If its first sentence is not
     * read, all of it is left as it stands, the words about the save included; and so it is when it speaks of a first failure
     * and what was read is not an effect in two stages.
     *
     * @param unlessWounded a creature with an infernal wound is left out: what follows has to be such a wound, of which a creature
     *     has one at a time
     */
    private void underASave(List<String> all, int at, boolean unlessWounded) {
        Matcher m = THE_SAVE.matcher(all.get(at + 1));
        m.matches();
        save = JSON.objectNode().put("ability", m.group(1).substring(0, 3).toLowerCase(Locale.ROOT)).put("dc", Integer.parseInt(m.group(2)));
        int before = effects.size();
        List<String> failure = new ArrayList<>(all.subList(at + 2, all.size()));
        boolean firstOfTwo = failure.get(0).startsWith("First");
        failure.set(0, FAILURE.matcher(failure.get(0)).replaceFirst(""));
        List<String> left = List.copyOf(unread);
        sentences(String.join(" ", failure));
        leaveUnreadWhatHasNoEnding();
        boolean something = effects.size() > before;
        boolean wounds = something && last().filter(e -> e.path(EffectsReader.DAMAGE).has(EffectsReader.WOUND)).isPresent();
        if (!something || firstOfTwo && !lastHas(EffectsReader.THEN) || unlessWounded && !wounds) {
            while (effects.size() > before) {
                effects.remove(effects.size() - 1);
            }
            unread.clear();
            unread.addAll(left);
            unread.addAll(all.subList(at, all.size()));
        }
    }

    /**
     * What a second failure does, to the end of the text, as the second stage of the effect read last. When it is not one effect
     * read to the last word, the first stage is not read either.
     */
    private void secondStage(List<String> all, int at) {
        ObjectNode first = (ObjectNode) effects.get(effects.size() - 1);
        String text = String.join(" ", all.subList(at, all.size())).substring(SECOND_FAILURE.length());
        Reading second = read(slug, text, first.get(EffectsReader.CONDITIONS).get(0).asString());
        if (second.effects().size() == 1 && second.unread().isEmpty()) {
            first.set(EffectsReader.THEN, second.effects().get(0));
            firstStage = null;
            return;
        }
        leaveUnreadWhatHasNoEnding();
        unread.addAll(all.subList(at, all.size()));
    }

    /** Read the sentence at that place, alone or with the next one; returns how many sentences were dealt with. */
    private int readAt(List<String> all, int at, String sentence) {
        boolean another = at + 1 < all.size();
        if (another && reads(sentence + " " + all.get(at + 1))) {
            return 2;
        }
        if (!reads(sentence)) {
            leaveUnreadWhatHasNoEnding();
            unread.add(all.get(at));
        }
        return 1;
    }

    private boolean reads(String sentence) {
        if (!sentence.endsWith(".")) {
            return false;
        }
        String words = sentence.substring(0, sentence.length() - 1);
        for (Rule rule : rules) {
            Matcher m = rule.sentence().matcher(words);
            if (m.matches() && rule.fits().test(m, this) && namesOnlyWhatIsPlayed(m)) {
                rule.meaning().accept(m, this);
                return true;
            }
        }
        return false;
    }

    private static boolean namesOnlyWhatIsPlayed(Matcher m) {
        for (int group = 1; group <= m.groupCount(); group++) {
            if (m.group(group) != null && NOT_PLAYED.contains(m.group(group))) {
                return false;
            }
        }
        return true;
    }

    // ---- what the sentences mean ---------------------------------------------------------------------

    private ObjectNode add() {
        ObjectNode effect = effects.addObject();
        if (save != null) {
            effect.set(EffectsReader.SAVE, save.deepCopy());
        }
        return effect;
    }

    /** An effect that takes something off its bearer's Armor Class or rolls until then; what it takes is still to be put in. */
    private ObjectNode penalizing(String until) {
        return add().put(EffectsReader.UNTIL, until).putObject(EffectsReader.PENALTIES);
    }

    private Optional<ObjectNode> last() {
        return effects.isEmpty() ? Optional.empty() : Optional.of((ObjectNode) effects.get(effects.size() - 1));
    }

    private boolean lastHas(String property) {
        return last().filter(e -> e.has(property)).isPresent();
    }

    private boolean lastGives(String condition) {
        return last().stream().flatMap(e -> e.path(EffectsReader.CONDITIONS).valueStream()).anyMatch(c -> c.asString().equals(condition));
    }

    private ObjectNode last(String property) {
        return last().filter(e -> e.has(property)).orElseThrow();
    }

    private ObjectNode whileIn(String condition) {
        return last().filter(e -> lastGives(condition)).orElseThrow();
    }

    private static String until(Matcher m, int group) {
        String whose = m.group(group + 1).startsWith("the target") || m.group(group + 1).equals("its") ? "target" : "source";
        return m.group(group) + "-of-" + whose + "-turn";
    }

    /** An effect that gives the conditions of groups 1 and 2, in the order of the text. */
    private ObjectNode conditions(Matcher m) {
        ObjectNode effect = add();
        ArrayNode given = effect.putArray(EffectsReader.CONDITIONS).add(m.group(1).toLowerCase(Locale.ROOT));
        if (m.group(2) != null) {
            given.add(m.group(2).toLowerCase(Locale.ROOT));
        }
        return effect;
    }

    private void lasting(Matcher m) {
        ObjectNode effect = conditions(m);
        if (m.group(3).equals("1 minute")) {
            effect.put(EffectsReader.UNTIL, EffectsReader.MINUTE);
        } // ten minutes and more is longer than a fight: no ending of its own
    }

    /** What a charge does beside its extra damage, which is no effect: {@link WhenGrammar} reads that in the same sentence. */
    private void charged(Matcher m) {
        ObjectNode effect = add();
        effect.putArray(EffectsReader.CONDITIONS).add("prone");
        effect.set(EffectsReader.AFTER, WhenGrammar.charge(m.group(1)));
    }

    /** An effect that begins with a push or a pull of as many feet as group 1 says. */
    private ObjectNode moved(String way, Matcher m) {
        ObjectNode effect = add();
        effect.putObject(EffectsReader.MOVE).put(EffectsReader.WAY, way).put(EffectsReader.FT, Integer.parseInt(m.group(1)));
        return effect;
    }

    private void pushed(Matcher m) {
        ObjectNode effect = moved(EffectsReader.AWAY, m);
        if (m.group(2) != null) {
            effect.putArray(EffectsReader.CONDITIONS).add("prone");
        } else if (m.group(3) != null) {
            effect.put(EffectsReader.UNTIL, "end-of-target-turn").put(EffectsReader.NEXT_ATTACK, "disadvantage");
        }
    }

    private void pulled(Matcher m) {
        ObjectNode effect = moved(EffectsReader.TOWARD, m);
        if (m.group(2) != null) {
            effect.putArray(EffectsReader.CONDITIONS).add("prone");
        }
    }

    private void grip(Matcher m) {
        ObjectNode effect = add();
        ArrayNode given = effect.putArray(EffectsReader.CONDITIONS).add("grappled");
        if (m.group(3) != null) {
            given.add("restrained");
        }
        effect.put(EffectsReader.ESCAPE_DC, Integer.parseInt(m.group(1)));
        if (m.group(2) != null) {
            effect.put(EffectsReader.LIMBS, NUMBERS.indexOf(m.group(2)));
        }
    }

    private void whileGrappled(Matcher m) {
        ObjectNode effect = last(EffectsReader.ESCAPE_DC);
        ((ArrayNode) effect.get(EffectsReader.CONDITIONS)).add("restrained");
        if (m.group(1) != null) {
            effect.put(EffectsReader.SPARED_FROM, m.group(1));
        }
    }

    /** One condition carries another: who is rid of the first has neither. */
    private void alsoHas(Matcher m) {
        String carrier = m.group(1).toLowerCase(Locale.ROOT);
        ObjectNode effect = whileIn(carrier);
        ((ArrayNode) effect.get(EffectsReader.CONDITIONS)).add(m.group(2).toLowerCase(Locale.ROOT));
        effect.put(EffectsReader.HANGS_ON, carrier);
    }

    private void slowed(Matcher m) {
        ObjectNode effect = add().put(EffectsReader.UNTIL, until(m, 3));
        if (m.group(1) != null) {
            effect.put(EffectsReader.SPEED, -Integer.parseInt(m.group(1)));
        } else {
            effect.put(EffectsReader.SPEED, m.group(2).equals("0") ? EffectsReader.ZERO : EffectsReader.HALVED);
        }
    }

    // ---- a condition that does not say how it ends -----------------------------------------------------

    private void withoutAnEnding(Matcher m) {
        conditions(m);
        withoutAnEnding = m.group() + ".";
    }

    private void repeatsTheSave() {
        ((ObjectNode) effects.get(effects.size() - 1)).put(EffectsReader.REPEAT, true);
        withoutAnEnding = null;
    }

    /** What the effect read last costs its bearer at the start of its turns: the dice of group 1, of the type of group 2. */
    private void hurting(Matcher m) {
        last().orElseThrow().putObject(EffectsReader.DAMAGE)
                .put(EffectsReader.DICE, m.group(1)).put(EffectsReader.TYPE, m.group(2).toLowerCase(Locale.ROOT));
    }

    /** A wound that takes the dice of group 1. The next sentence says when it closes. */
    private void wounded(Matcher m) {
        add().putObject(EffectsReader.DAMAGE).put(EffectsReader.DICE, m.group(1)).put(EffectsReader.WOUND, AN_INFERNAL_WOUND);
        withoutAnEnding = m.group() + ".";
    }

    private void theWoundCloses() {
        last().orElseThrow().put(EffectsReader.UNTIL, EffectsReader.MINUTE).putArray(EffectsReader.ENDS_ON).add(EffectsReader.HEALING);
        withoutAnEnding = null;
    }

    /** The first of two stages: the save of it is repeated once. What a second failure does has to follow. */
    private ObjectNode firstStage(Matcher m) {
        firstStage = m.group() + ".";
        return conditions(m);
    }

    /**
     * The next sentence did not say how the condition ends, or what a second failure does: the sentence that gave it is not
     * read after all.
     */
    private void leaveUnreadWhatHasNoEnding() {
        String open = withoutAnEnding != null ? withoutAnEnding : firstStage;
        if (open != null) {
            effects.remove(effects.size() - 1);
            unread.add(open);
            withoutAnEnding = null;
            firstStage = null;
        }
    }

    /** The labels of the sentences that were not read, by the words that give them away; one without any is "other". */
    static List<String> labels(List<String> unread, Map<String, String> words) {
        List<String> labels = new ArrayList<>();
        if (unread.isEmpty()) {
            return labels;
        }
        String all = String.join(" ", unread);
        words.forEach((label, expression) -> {
            if (Pattern.compile(expression).matcher(all).find()) {
                labels.add(label);
            }
        });
        if (labels.isEmpty()) {
            labels.add("other");
        }
        return labels;
    }
}
