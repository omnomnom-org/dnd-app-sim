package org.omnomnom.dnd.sim.adapter.out.content;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.omnomnom.dnd.sim.adapter.out.content.MonsterMechanicsGenerator.Damage;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.TargetState;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Aura;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Reads the text of a 2024 stat-block row that forces a saving throw without an attack roll (a breath weapon, a gaze, a
 * death burst) into structure. The SRD writes these rows in one shape: an optional opening, the save and who makes it
 * ("Dexterity Saving Throw: DC 17, each creature in a 30-foot Cone."), then clauses headed "Failure:", "Success:" and
 * so on. The seed already holds the ability, the DC, the usage limit and the damage dice as columns; this grammar reads
 * what is only prose: where the action lands, what a success does, which of the seed's damage rows a failed save deals
 * at once, and what else the action does. What a failed save does beyond damage is read by {@link EffectGrammar}.
 *
 * <p>The result is the JSON entry the mechanics file holds for the row, in the format {@link SaveActionsReader} reads.
 *
 * <p>{@code unsupported} says why the engine cannot play the action, the first of these that applies: {@code no-damage}
 * (a failed save deals none at once, or the seed has no damage row, and not every sentence about what it does instead
 * was read), {@code grappled} (it targets
 * creatures the monster has grappled or swallowed, and says more about them than that), {@code own-space} (creatures in its own or its destination space),
 * {@code trigger} (it happens in response to something, other than the monster's death, which {@code onDeath} says, and than a turn that
 * starts in an aura of it, which {@code aura} says), {@code target-condition} (the target must already be in some
 * state, other than the three below) and {@code preamble} (the monster moves first). Two more reasons are only ever set by the overrides file, on a
 * row that reads as playable: {@code shape} and {@code sequence}.
 *
 * <p>{@code targetNeeds} is the state a target must be in, for the three the engine asks for: "one creature within 5 feet that has
 * the Prone condition", "each creature that isn't currently affected by this breath", and "one creature" or "each creature Grappled by
 * the" monster. "Charmed or Grappled by the aboleth" is read as
 * the last, for nothing the engine plays charms. Whom the monster holds is within the reach of the attack that took hold, or
 * the hold is over: where the text gives no distance, that reach is written.
 *
 * <p>Nothing is guessed, and unread wording never becomes a default. An action counts as one the engine can play
 * ({@code unsupported} absent) only when every word about who it targets and everything before the save has been read.
 * Every amount of damage must say when it is dealt, in the forms the seed uses; every other mention of damage, every
 * clause heading, and every wording of the two facts the engine honours (not to be taken again this round, immunity
 * after a success) must be one the grammar knows, and nothing may scale or repeat the damage of a failure unread. Anything else is an error, for a person to add to the grammar or to
 * transcribe by hand in the overrides file. Only the shape of a row the engine cannot play anyway is read loosely.
 *
 * <p>The simulator's heroes are Medium Humanoids in an arena without loose objects, so a limit such a creature always
 * meets ("one Large or smaller creature", "one creature that isn't a Construct") is not a condition on the target of an action for one
 * creature. An area catches the monster's own side too, and there whom it spares is a state of the target: "each enemy", "that isn't
 * an Undead", "demons succeed automatically". "The dragon" in the text of a dragon is the monster itself; another noun in its place is not read.
 */
final class SaveActionGrammar {

    static final String SAVING_THROW = "Saving Throw:";

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    private static final String FAILURE = "Failure";
    private static final String FIRST_FAILURE = "First Failure";
    private static final String SECOND_FAILURE = "Second Failure";
    private static final String FAILURE_BY_5 = "Failure by 5 or More";
    private static final String SUCCESS = "Success";
    private static final String FAILURE_OR_SUCCESS = "Failure or Success";

    /** The headings of a row's clauses, in the only sequences the seed has. */
    private static final Set<List<String>> CLAUSE_SEQUENCES = Set.of(
            List.of(FAILURE),
            List.of(FAILURE, SUCCESS),
            List.of(FAILURE, FAILURE_OR_SUCCESS),
            List.of(FAILURE, SUCCESS, FAILURE_OR_SUCCESS),
            List.of(FAILURE, SECOND_FAILURE),
            List.of(FIRST_FAILURE, SECOND_FAILURE),
            List.of(FAILURE, FAILURE_BY_5));

    /** The save a row states: the ability (group 1) and the DC (group 2). The first one in a text is the row's. */
    private static final Pattern SAVE =
            Pattern.compile("(Strength|Dexterity|Constitution|Intelligence|Wisdom|Charisma) " + SAVING_THROW + " DC (\\d+)");
    /** The heading a row's clauses start with. */
    private static final Pattern FIRST_CLAUSE = Pattern.compile("(?:First )?Failure: ");
    private static final Pattern CLAUSE_HEAD =
            Pattern.compile("(First Failure|Second Failure|Failure by 5 or More|Failure or Success|Failure|Success):\\s*");
    /** What a clause heading looks like: capitalised words ending in a colon, where a sentence starts. */
    private static final Pattern HEADING_LIKE = Pattern.compile(
            "(?:^|[.!?)]\\s*)((?:[A-Z][A-Za-z']*|by|or|\\d+)(?: (?:[A-Z][A-Za-z']*|by|or|\\d+)){0,5}):");

    private static final Pattern DAMAGE_STATED = Pattern.compile(MonsterMechanicsGenerator.DAMAGE_CHAIN);
    private static final Pattern HALF_DAMAGE = Pattern.compile("Half damage(?: only)?");
    /** What may follow the damage of a failure or "Half damage": the end of the sentence, or what else happens. */
    private static final Pattern THEN_SOMETHING_ELSE = Pattern.compile("\\.|, and |$");
    private static final Pattern SENTENCE_END = Pattern.compile("(?<=\\.)\\s+");
    private static final Pattern SAYS_NOTHING = Pattern.compile("[\\s.,]*");

    /** Damage that comes on later turns: the amount, straight on, says so. */
    private static final Pattern ON_LATER_TURNS = Pattern.compile(" at the (?:start of each|end of every) ");
    /** A sentence whose damage comes on later turns, or only to the targets the sentence before left out. */
    private static final Pattern LATER_OR_ONLY_SOME = Pattern.compile("^(?:At the start of each of its turns, |Otherwise, )");
    private static final String IT_OTHERWISE_TAKES = "It otherwise takes ";

    /** Damage named without an amount, in the ways that deal none: as an event, a measure or a defence. */
    private static final Pattern DAMAGE_NOT_DEALT = Pattern.compile(
            "takes damage\\b|damage taken|damage rolls|(?:Resistance|Vulnerability|Immunity) to [A-Za-z, ]*damage|by this damage"
                    + "|\\d+ damage or more");
    private static final Pattern DAMAGE_WORD = Pattern.compile("(?i)damage");
    /** What a success may not go on to say unread: anything about damage or halves, or what looks like an immunity. */
    private static final Pattern NOT_FOR_A_SUCCESS = Pattern.compile("(?i)damage|hal[fv]|affected|24 hours");

    /** The words the two facts the engine honours are told in, to catch a sentence that tells one another way. */
    private static final Pattern ABOUT_TAKING_IT_AGAIN = Pattern.compile("(?i)again until|action again|once per (?:turn|round)");
    /**
     * Words that scale, restrict or repeat the damage of a failure without naming damage or an amount ("takes half as
     * much", "is doubled against", "takes 5 less", "this effect repeats"). No clause of a seed row that deals damage has
     * one; "less" is the whole word, since "unless" and "harmless" are in such rows.
     */
    private static final Pattern SCALES_OR_REPEATS = Pattern.compile("(?i)as much|twice|doubl|tripl|\\bless\\b|repeats|unaffected");
    private static final Pattern ABOUT_IMMUNITY = Pattern.compile("(?i)\\bimmune\\b");

    private static final Pattern CONE = Pattern.compile("(\\d+)-foot Cone");
    private static final Pattern LINE = Pattern.compile("(\\d+)-foot-long, (\\d+)-foot-?wide Line");
    private static final Pattern EMANATION = Pattern.compile("(\\d+)-?foot Emanation");
    private static final Pattern SPHERE = Pattern.compile("(\\d+)-foot-radius(?: Sphere|, \\d+-foot-high Cylinder)");
    private static final Pattern WITHIN = Pattern.compile("within (\\d+) feet");
    private static final String ONE = "one ";
    private static final String SINGLE = "single";
    private static final String EMANATION_SHAPE = "emanation";
    private static final String THAT_POINT = "centered on that point";
    private static final String OTHER = "other";
    private static final String TRAIT = "trait";

    private static final String CONDITION = "(?:Blinded|Charmed|Deafened|Frightened|Grappled|Incapacitated|Invisible|Paralyzed"
            + "|Petrified|Poisoned|Prone|Restrained|Stunned|Unconscious)";
    private static final String NOT_A_HUMANOID =
            "(?:Aberration|Beast|Celestial|Construct|Dragon|Elemental|Fey|Fiend|Giant|Monstrosity|Ooze|Plant|Undead)";

    /** The words about who is targeted that are no condition on a Medium Humanoid, whatever the monster. */
    private static final List<Pattern> NOT_A_CONDITION = List.of(
            Pattern.compile("(?<=^one [^.]{1,80}) (?:that|and) isn't an? " + NOT_A_HUMANOID + "(?: or an? " + NOT_A_HUMANOID + ")?"),
            Pattern.compile(" and each object that isn't being worn or carried"),
            Pattern.compile("(?:Medium|Large|Huge|Gargantuan) or smaller "),
            Pattern.compile("(?<=^one )Medium (?=creature\\b)"));

    private static final Pattern GRAPPLED = Pattern.compile("(?:Grappled|swallowed) by ");
    private static final Pattern PRONE = Pattern.compile("^(one creature within \\d+ feet) that has the Prone condition$");
    private static final Pattern EACH_ENEMY = Pattern.compile("^each enemy (?=in )");
    private static final Pattern NOT_UNDEAD = Pattern.compile("^each creature\\b.*?( (?:that|and) isn't an Undead\\b)(?! or )");
    private static final Pattern DEMONS_SUCCEED = Pattern.compile(" \\(demons succeed automatically\\)");
    private static final Pattern NOT_UNDER_IT = Pattern.compile("^(each creature) that isn't currently affected by this breath( in )");
    private static final Pattern OWN_SPACE = Pattern.compile("in the (?:[a-z'-]+ )*space|whose space the ");
    private static final Pattern TRIGGERED_OPENING = Pattern.compile("^Trigger:|when it dies");
    private static final Pattern TRIGGERED_TARGET = Pattern.compile("starts its turn");
    private static final Pattern TARGET_CONDITION = Pattern.compile(
            "that has the [A-Z][A-Za-z, ]* conditions?|that has \\d+ Hit Points|\\b" + CONDITION + " by the |^one " + CONDITION
                    + " creature|(?:Tiny|Small) or smaller|^one (?:Tiny|Small|Large|Huge|Gargantuan) creature");
    private static final Pattern MOVES_FIRST = Pattern.compile("\\b(?:moves|teleports) up to\\b|\\bto jump to\\b");

    /**
     * What a save action can do beyond its damage, as the label to record and the words that give it away: the labels
     * of an attack's riders with three differences. The row is itself a saving throw, so no saving throw its text speaks
     * of is a rider; all its damage is lined up with the seed, so "extra-damage" is a stated amount of further damage,
     * not the bare word; and forced movement is what happens to the target ("is pushed"), not what someone may do. One
     * label is added: "deafened", which no attack imposes.
     */
    private static final Map<String, Pattern> RIDER_WORDS = riderWords();

    /** The save a row's text states. */
    record Header(String ability, int dc) {}

    /** Where a save action lands, as far as its text says. */
    private record Landing(String shape, int sizeFt, int widthFt, int rangeFt) {
        static final Landing NOWHERE = new Landing(null, 0, 0, 0);
    }

    /**
     * A part of the text that comes after the damage a failed save deals.
     *
     * @param onlySometimes its heading alone says it does not apply to every failed save ("Second Failure")
     */
    private record Beyond(String text, boolean onlySometimes) {}

    /**
     * A row's text cut in three at the save it states and at the heading of its first clause.
     *
     * @param opening what comes before the save
     * @param ability the ability of the save
     * @param dc the DC of the save, as its digits
     * @param targets who makes the save: what stands between the DC and the first clause
     * @param clauses the clauses, from the heading of the first on
     */
    private record Cut(String opening, String ability, String dc, String targets, String clauses) {}

    /**
     * What the text asks of a target.
     *
     * @param state the state the target must be in, as the file has it; null when it asks for none that the engine knows
     * @param targets who makes the save, without the words about that state
     */
    private record Needs(TargetState state, String targets) {

        static Needs of(String targets, Wording wording) {
            Matcher prone = PRONE.matcher(targets);
            if (prone.matches()) {
                return new Needs(TargetState.PRONE, prone.group(1));
            }
            Matcher unaffected = NOT_UNDER_IT.matcher(targets);
            if (unaffected.find()) {
                return new Needs(TargetState.NOT_UNDER_IT, unaffected.replaceFirst("$1$2"));
            }
            Matcher held = wording.held().matcher(targets);
            return held.matches() ? new Needs(TargetState.HELD_BY_SELF, held.group(1)) : sparing(targets);
        }

        /** Whom an area spares of the monster's own side. What is left of the words is "each creature", with where they are. */
        private static Needs sparing(String targets) {
            Matcher enemy = EACH_ENEMY.matcher(targets);
            if (enemy.find()) {
                return new Needs(TargetState.ENEMY, enemy.replaceFirst("each creature "));
            }
            Matcher undead = NOT_UNDEAD.matcher(targets);
            if (undead.find()) {
                return new Needs(TargetState.NOT_UNDEAD, targets.substring(0, undead.start(1)) + targets.substring(undead.end(1)));
            }
            Matcher demons = DEMONS_SUCCEED.matcher(targets);
            return demons.find() ? new Needs(TargetState.NOT_A_DEMON, demons.replaceFirst("")) : new Needs(null, targets);
        }

        /** Whether it is about creatures the monster holds, and does not say within how many feet. */
        boolean heldAtNoDistance() {
            return state == TargetState.HELD_BY_SELF && !WITHIN.matcher(targets).find();
        }
    }

    /**
     * An aura that a creature saves against when it starts its turn in it, as the three texts of the seed put it.
     *
     * @param radiusFt how far from the monster it reaches
     * @param needs what the creature has to be; null when it can be any
     */
    private record Around(Aura aura, int radiusFt, TargetState needs) {

        static Optional<Around> of(String slug, Parts parts) {
            String it = EffectGrammar.namesOf(slug);
            Matcher inIt = Pattern.compile("any creature that starts its turn in a (\\d+)-foot Emanation originating from the " + it).matcher(parts.targets());
            if (inIt.matches() && parts.opening().isEmpty()) {
                return Optional.of(new Around(Aura.ALWAYS, feet(inIt.toMatchResult(), 1), null));
            }
            Matcher emanates = Pattern.compile("The " + it + " emanates an aura in a (\\d+)-?foot Emanation while it doesn't have the Incapacitated condition\\.")
                    .matcher(parts.opening());
            if (emanates.matches() && parts.targets().equals("any enemy that starts its turn in the aura")) {
                return Optional.of(new Around(Aura.UNLESS_INCAPACITATED, feet(emanates.toMatchResult(), 1), TargetState.ENEMY));
            }
            Matcher seen = Pattern.compile("any Beast or Humanoid that starts its turn within (\\d+) feet of the " + it + " and can see the " + it + "'s true form")
                    .matcher(parts.targets());
            return seen.matches() && parts.opening().isEmpty()
                    ? Optional.of(new Around(Aura.ALWAYS, feet(seen.toMatchResult(), 1), TargetState.BEAST_OR_HUMANOID_THAT_SEES))
                    : Optional.empty();
        }

        Landing landing() {
            return new Landing(EMANATION_SHAPE, radiusFt, 0, 0);
        }
    }

    /** The parts of a row's text: the opening, who makes the save, and each clause by its heading. */
    private record Parts(String opening, String targets, Map<String, String> clauses) {
        String clause(String heading) {
            return clauses.getOrDefault(heading, "");
        }
    }

    /**
     * The sentences that name the monster, for one monster: its text calls it by words of its slug ("the pit fiend",
     * "the fiend"), and only that noun is read as the monster.
     */
    private record Wording(
            Pattern targetSeesIt, Pattern itSees, Pattern onlyAShape, Pattern point, Pattern aimsAtAPoint, Pattern notAgain,
            Pattern immune, Pattern explodes, Pattern held, Pattern mirror) {

        static Wording of(String slug) {
            String it = EffectGrammar.namesOf(slug);
            return new Wording(
                    Pattern.compile(" that can see the " + it + "$"),
                    Pattern.compile(" (?:that )?the " + it + " can see"),
                    Pattern.compile("each creature in an? (?:\\d+-foot Cone"
                            + "|\\d+-foot-long, \\d+-foot-?wide Line"
                            + "|\\d+-foot Emanation originating from the " + it
                            + "|\\d+-foot-radius Sphere centered on (?:a point within \\d+ feet|that point)"
                            + "|\\d+-foot-radius, \\d+-foot-high Cylinder originating from a point within \\d+ feet)"
                            + "|one creature within \\d+ feet"),
                    Pattern.compile("a point (?:(?:the " + it + "|it) can see )?within (\\d+) feet"),
                    Pattern.compile("The " + it + " [a-z ]+ at a point it can see within \\d+ feet\\."),
                    Pattern.compile("The " + it + " can't take this action again until the start of its next turn\\."),
                    Pattern.compile("The target is immune to this " + it + "'s ([A-Za-z' -]+?) for (?:the next )?24 hours\\."),
                    Pattern.compile("The " + it + " explodes when it dies\\."),
                    Pattern.compile("^((?:one|each) creature(?: within \\d+ feet)?)(?: that is Charmed or)? Grappled by the " + it + "$"),
                    Pattern.compile("\\. If the " + it + " sees its reflection in the Cone, the " + it + " must make this save$"));
        }
    }

    private SaveActionGrammar() {}

    /** The ability and DC in the row's text, to hold against the seed's columns. */
    static Header header(String where, String text) {
        Cut cut = cut(where, text);
        return new Header(cut.ability(), Integer.parseInt(cut.dc()));
    }

    /**
     * The mechanics-file entry of one save action.
     *
     * @param slug the monster's slug, whose words are how its text names it
     * @param name the row's name
     * @param section the row's section in the gap vocabulary ("action", "bonus-action", ...)
     * @param seedDamage the damage rows the seed holds for the row, in damage-index order
     * @param holdReachFt how far the attack reaches with which the monster takes hold of a creature; 0 when it has none
     * @param sceneSetting whether an opening only describes the action, as the overrides file says
     * @throws IllegalStateException when the text is not in a shape this grammar reads
     */
    static ObjectNode read(
            String slug, String name, String section, String text, List<Damage> seedDamage, int holdReachFt, Predicate<String> sceneSetting) {
        String where = slug + " / " + name;
        if (!SaveActionsReader.SECTIONS.contains(section)) {
            throw new IllegalStateException(where + " is in a section a save action cannot be in: " + section);
        }
        Parts parts = parts(where, text);
        Wording wording = Wording.of(slug);
        String failure = parts.clause(FAILURE);
        int dealtEnd = endOf(where, DAMAGE_STATED, failure);
        if (dealtEnd == 0 && !failure.isEmpty() && Character.isDigit(failure.charAt(0))) {
            throw new IllegalStateException("cannot read the damage a failed save deals for " + where + ": " + failure);
        }
        String success = parts.clause(SUCCESS);
        int halfEnd = endOf(where, HALF_DAMAGE, success);
        boolean halfOnSuccess = halfEnd > 0;
        if (halfOnSuccess && dealtEnd == 0) {
            throw new IllegalStateException("a success halves damage that a failure does not deal for " + where + ": " + text);
        }
        Matcher immune = wording.immune().matcher(success.substring(halfEnd));
        boolean immuneOnSuccess = immune.find() && namesTheRow(immune.group(1), name);
        String beyondHalf = immuneOnSuccess ? immune.replaceFirst("") : success.substring(halfEnd);

        List<String> stated = List.of(
                failure.substring(dealtEnd), parts.clause(SECOND_FAILURE), parts.clause(FAILURE_BY_5),
                parts.clause(FAILURE_OR_SUCCESS), beyondHalf);
        boolean oncePerRound = stated.stream().anyMatch(part -> wording.notAgain().matcher(part).find());
        List<String> said = stated.stream().map(part -> wording.notAgain().matcher(part).replaceAll("")).toList();
        requireNothingUnreadAbout(where, said);

        List<Beyond> later = List.of(
                new Beyond(said.get(0), false), new Beyond(said.get(1), true), new Beyond(said.get(2), true),
                new Beyond(said.get(3), false));
        List<Integer> conditional = conditionalDamage(where, failure.substring(0, dealtEnd), later, seedDamage);
        boolean dealsDamage = conditional.size() < seedDamage.size();
        // What a plain failure does is read into effects, and what a second one does after it, as the second stage of it. What
        // is left of the two, and all the rest, is only labelled.
        String failures = said.get(1).isEmpty() ? said.get(0) : said.get(0) + " " + SECOND_FAILURE + ": " + said.get(1);
        EffectGrammar.Reading onFailure = EffectGrammar.read(slug, failures);
        List<String> unread = new ArrayList<>(List.of(String.join(" ", onFailure.unread())));
        unread.addAll(said.subList(2, said.size()));
        unread.removeIf(part -> SAYS_NOTHING.matcher(part).matches() || EffectGrammar.saysNothingHere(slug, part));
        if (dealsDamage) {
            unread.stream().filter(part -> SCALES_OR_REPEATS.matcher(part).find()).findFirst().ifPresent(part -> {
                throw new IllegalStateException("cannot read what " + where + " says of how much or how often: " + part);
            });
        }
        Around around = section.equals(TRAIT) ? Around.of(slug, parts).orElse(null) : null;
        Needs needs = around != null ? new Needs(around.needs(), parts.targets()) : Needs.of(parts.targets(), wording);
        if (needs.state() == TargetState.NOT_A_DEMON && !(success.isEmpty() && said.get(3).isEmpty())) {
            throw new IllegalStateException("demons succeed against " + where + ", and a success does not spare them all of it: " + text);
        }
        Landing named = landing(where, parts, wording);
        boolean doesSomething = dealsDamage || !onFailure.effects().isEmpty() && unread.isEmpty();
        boolean onDeath = section.equals(TRAIT) && wording.explodes().matcher(parts.opening()).matches();
        String unsupported = "no-damage";
        if (doesSomething) {
            unsupported = around != null ? null : whyNotPlayable(where, section, parts, needs, wording, sceneSetting);
        }
        Landing landing = named;
        if (unsupported == null && around != null) {
            landing = around.landing();
        } else if (unsupported == null && needs.heldAtNoDistance()) {
            landing = amongTheHeld(where, needs, holdReachFt);
        }

        ObjectNode out = JSON.objectNode();
        out.put(SaveActionsReader.SECTION, section);
        if (landing.shape() != null) {
            out.put(SaveActionsReader.SHAPE, landing.shape());
        }
        putIfPositive(out, SaveActionsReader.SIZE_FT, landing.sizeFt());
        putIfPositive(out, SaveActionsReader.WIDTH_FT, landing.widthFt());
        putIfPositive(out, SaveActionsReader.RANGE_FT, landing.rangeFt());
        out.put(SaveActionsReader.ON_SUCCESS, halfOnSuccess ? SaveActionsReader.HALF : SaveActionsReader.NONE);
        if (!conditional.isEmpty()) {
            ArrayNode positions = out.putArray(SaveActionsReader.CONDITIONAL_DAMAGE);
            conditional.forEach(positions::add);
        }
        if (oncePerRound) {
            out.put(SaveActionsReader.ONCE_PER_ROUND, true);
        }
        if (immuneOnSuccess) {
            out.put(SaveActionsReader.IMMUNE_ON_SUCCESS, true);
        }
        if (!onFailure.effects().isEmpty()) {
            out.set(SaveActionsReader.ON_FAIL, onFailure.effects());
        }
        List<String> left = unreadLabels(unread);
        if (!left.isEmpty()) {
            ArrayNode labels = out.putArray(EffectsReader.UNREAD);
            left.forEach(labels::add);
        }
        if (unsupported != null) {
            out.put(SaveActionsReader.UNSUPPORTED, unsupported);
        } else if (onDeath) {
            out.put(SaveActionsReader.ON_DEATH, true);
        } else if (around != null) {
            out.put(SaveActionsReader.AURA, around.aura().code());
        }
        if (unsupported == null && needs.state() != null) {
            out.put(SaveActionsReader.TARGET_NEEDS, needs.state().code());
        }
        return out;
    }

    /**
     * Where {@code lead} ends at the start of {@code clause}; 0 when the clause does not start with it. A clause that
     * starts with it and then goes on in a way the grammar does not know ("10 Fire damage if ...") is an error.
     */
    private static int endOf(String where, Pattern lead, String clause) {
        Matcher m = lead.matcher(clause);
        if (!m.lookingAt()) {
            return 0;
        }
        if (!THEN_SOMETHING_ELSE.matcher(clause).region(m.end(), clause.length()).lookingAt()) {
            throw new IllegalStateException("cannot read how a clause of " + where + " goes on: " + clause);
        }
        return m.end();
    }

    /** Whether what a success makes the target immune to is this row: its name, or words of it ("this pit fiend's aura"). */
    private static boolean namesTheRow(String immuneTo, String rowName) {
        List<String> words = List.of(rowName.toLowerCase(Locale.ROOT).split("\\W+"));
        return Arrays.stream(immuneTo.toLowerCase(Locale.ROOT).split("\\W+")).allMatch(words::contains);
    }

    /**
     * Stop on what the sentences read so far leave unread and the engine would have to honour: either of the two facts
     * told another way, damage named in a way that is not known to deal none, and anything a success says about damage.
     *
     * @param said the clauses without the damage a failure deals, "Half damage" and the two facts; the last is what a
     *     success goes on to say
     */
    private static void requireNothingUnreadAbout(String where, List<String> said) {
        for (String part : said) {
            if (ABOUT_TAKING_IT_AGAIN.matcher(part).find() || ABOUT_IMMUNITY.matcher(part).find()) {
                throw new IllegalStateException("cannot read what " + where + " says of taking it again or of immunity: " + part);
            }
        }
        String success = said.get(said.size() - 1);
        if (NOT_FOR_A_SUCCESS.matcher(success).find()) {
            throw new IllegalStateException("cannot read what a success against " + where + " does: " + success);
        }
        for (String part : said) {
            String otherwise = DAMAGE_NOT_DEALT.matcher(DAMAGE_STATED.matcher(part).replaceAll("")).replaceAll("");
            if (DAMAGE_WORD.matcher(otherwise).find()) {
                throw new IllegalStateException("cannot read what " + where + " says about damage: " + part);
            }
        }
    }

    private static void putIfPositive(ObjectNode out, String property, int value) {
        if (value > 0) {
            out.put(property, value);
        }
    }

    // ---- the parts of the text ---------------------------------------------------------------------

    /**
     * Cut the text at its first save and at the first failure heading after that save's DC. Two searches, each from
     * left to right and never over the same characters twice, find what one pattern for the whole text could only find
     * by trying every save against every later character.
     */
    private static Cut cut(String where, String text) {
        String plain = text.replace('\u2019', '\'').strip();
        Matcher save = SAVE.matcher(plain);
        Matcher firstClause = FIRST_CLAUSE.matcher(plain);
        if (!save.find() || !firstClause.find(save.end()) || plain.indexOf(SAVING_THROW) != plain.lastIndexOf(SAVING_THROW)) {
            throw new IllegalStateException("cannot find one saving throw and its failure clause in " + where + ": " + text);
        }
        return new Cut(plain.substring(0, save.start()), save.group(1), save.group(2),
                plain.substring(save.end(), firstClause.start()), plain.substring(firstClause.start()));
    }

    private static Parts parts(String where, String text) {
        Cut cut = cut(where, text);
        String rest = cut.clauses();
        List<String> headings = new ArrayList<>();
        Map<String, String> clauses = new LinkedHashMap<>();
        Matcher head = CLAUSE_HEAD.matcher(rest);
        boolean more = head.find();
        while (more) {
            String heading = head.group(1);
            int from = head.end();
            more = head.find();
            headings.add(heading);
            clauses.put(heading.equals(FIRST_FAILURE) ? FAILURE : heading, rest.substring(from, more ? head.start() : rest.length()).strip());
        }
        String targets = cut.targets().strip().replaceFirst("^, ", "").replaceFirst("\\.$", "");
        boolean unknownHeading = HEADING_LIKE.matcher(targets).find()
                || clauses.values().stream().anyMatch(clause -> HEADING_LIKE.matcher(clause).find());
        if (unknownHeading || !CLAUSE_SEQUENCES.contains(headings)) {
            throw new IllegalStateException("the clauses of " + where + " are not ones the grammar knows, in an order it knows: " + text);
        }
        return new Parts(cut.opening().strip(), targets, clauses);
    }

    // ---- damage ------------------------------------------------------------------------------------

    /**
     * Line the damage amounts of the text up with the seed's damage rows, as the generator does for an attack: the
     * amounts straight after "Failure:" are what a failed save deals, and every amount stated later belongs to a row an
     * ordinary failed save does not deal. Returns the positions of those rows. An amount without a seed row, a seed
     * row without an amount, and a later amount that does not itself say why it is not dealt at once are all errors.
     */
    private static List<Integer> conditionalDamage(String where, String dealt, List<Beyond> later, List<Damage> seed) {
        List<Integer> conditional = new ArrayList<>();
        int next = alignDamage(where, dealt, seed, 0);
        for (Beyond part : later) {
            for (String sentence : SENTENCE_END.split(part.text())) {
                Matcher stated = DAMAGE_STATED.matcher(sentence);
                while (stated.find()) {
                    if (!part.onlySometimes() && !saysItIsNotDealtAtOnce(sentence, stated)) {
                        throw new IllegalStateException("cannot tell when " + where + " deals the damage in: " + sentence);
                    }
                    int from = next;
                    next = alignDamage(where, stated.group(), seed, from);
                    for (int position = from; position < next; position++) {
                        conditional.add(position);
                    }
                }
            }
        }
        if (next != seed.size()) {
            throw new IllegalStateException("seed damage rows of " + where + " are not all in its text");
        }
        return conditional;
    }

    /**
     * Whether an amount of damage says, in a form the seed uses, that it comes on later turns or only to some targets:
     * "takes 21 (6d6) Acid damage at the start of each of ...", "At the start of each of its turns, ...", "Otherwise,
     * ..." and "It otherwise takes 24 ...". A timing or an "otherwise" elsewhere in the sentence decides nothing.
     */
    private static boolean saysItIsNotDealtAtOnce(String sentence, Matcher stated) {
        return ON_LATER_TURNS.matcher(sentence).region(stated.end(), sentence.length()).lookingAt()
                || LATER_OR_ONLY_SOME.matcher(sentence).find()
                || sentence.startsWith(IT_OTHERWISE_TAKES) && stated.start() == IT_OTHERWISE_TAKES.length();
    }

    /** Match each damage amount of {@code text} with the next seed row from {@code from} on; returns the row after. */
    private static int alignDamage(String where, String text, List<Damage> seed, int from) {
        int next = from;
        Matcher m = MonsterMechanicsGenerator.DAMAGE_CLAUSE.matcher(text);
        while (m.find()) {
            Damage stated = new Damage(Integer.parseInt(m.group(1)), m.group(3));
            if (next == seed.size() || !seed.get(next).equals(stated)) {
                throw new IllegalStateException("damage of " + where + " does not match its seed rows: " + m.group());
            }
            next++;
        }
        return next;
    }

    // ---- where it lands ----------------------------------------------------------------------------

    /**
     * The one shape named where the targets are given or, when none is, in the opening. This is the loose reading that
     * a row the engine cannot play gets; a row it can play has had every word about its targets read first.
     */
    private static Landing landing(String where, Parts parts, Wording wording) {
        List<Landing> named = new ArrayList<>(areas(where, parts.targets(), parts, wording));
        if (parts.targets().startsWith(ONE)) {
            WITHIN.matcher(parts.targets()).results()
                    .forEach(within -> named.add(new Landing(SINGLE, 0, 0, Integer.parseInt(within.group(1)))));
        }
        if (named.isEmpty()) {
            named.addAll(areas(where, parts.opening(), parts, wording));
        }
        if (named.size() > 1) {
            throw new IllegalStateException("cannot tell which of the shapes it names is where " + where + " lands: " + named);
        }
        return named.isEmpty() ? Landing.NOWHERE : named.get(0);
    }

    /** Where the creatures are that the monster holds: one of them, or each, within the reach of what holds them. */
    private static Landing amongTheHeld(String where, Needs needs, int holdReachFt) {
        if (holdReachFt <= 0) {
            throw new IllegalStateException(where + " is about creatures the monster holds, and none of its attacks takes hold");
        }
        return needs.targets().startsWith(ONE) ? new Landing(SINGLE, 0, 0, holdReachFt) : new Landing(EMANATION_SHAPE, holdReachFt, 0, 0);
    }

    /** Every area a text names. */
    private static List<Landing> areas(String where, String text, Parts parts, Wording wording) {
        List<Landing> out = new ArrayList<>();
        CONE.matcher(text).results().forEach(m -> out.add(new Landing("cone", feet(m, 1), 0, 0)));
        LINE.matcher(text).results().forEach(m -> out.add(new Landing("line", feet(m, 1), feet(m, 2), 0)));
        EMANATION.matcher(text).results().forEach(m -> out.add(new Landing(EMANATION_SHAPE, feet(m, 1), 0, 0)));
        SPHERE.matcher(text).results().forEach(m -> out.add(new Landing("sphere", feet(m, 1), 0, pointRangeFt(where, parts, wording))));
        return out;
    }

    private static int feet(MatchResult match, int group) {
        return Integer.parseInt(match.group(group));
    }

    /** How far away the point a sphere is centred on may be: stated once, with the targets or in the opening. */
    private static int pointRangeFt(String where, Parts parts, Wording wording) {
        List<Integer> stated = new ArrayList<>();
        for (String text : List.of(parts.targets(), parts.opening())) {
            wording.point().matcher(text).results().forEach(point -> stated.add(feet(point, 1)));
        }
        if (stated.size() != 1) {
            throw new IllegalStateException("cannot read how far away the area of " + where + " may be centred: " + stated);
        }
        return stated.get(0);
    }

    // ---- whether the engine can play it ------------------------------------------------------------

    /**
     * Why the engine cannot play an action whose failed save does something it can play, the first reason that applies;
     * null when it can, which needs every word about its targets to have been read.
     */
    private static String whyNotPlayable(
            String where, String section, Parts parts, Needs needs, Wording wording, Predicate<String> sceneSetting) {
        String targets = needs.targets();
        String opening = parts.opening();
        if (GRAPPLED.matcher(targets).find() || GRAPPLED.matcher(opening).find()) {
            return "grappled";
        }
        if (OWN_SPACE.matcher(targets).find() || OWN_SPACE.matcher(opening).find()) {
            return "own-space";
        }
        boolean onDeath = section.equals(TRAIT) && wording.explodes().matcher(opening).matches();
        if (!onDeath && TRIGGERED_OPENING.matcher(opening).find() || TRIGGERED_TARGET.matcher(targets).find()) {
            return "trigger";
        }
        if (TARGET_CONDITION.matcher(targets).find()) {
            return "target-condition";
        }
        if (!onDeath && actsFirst(where, parts, wording, sceneSetting)) {
            return "preamble";
        }
        String core = wording.mirror().matcher(targets).replaceAll(""); // there are no mirrors here
        for (Pattern aside : NOT_A_CONDITION) {
            core = aside.matcher(core).replaceAll("");
        }
        core = wording.itSees().matcher(wording.targetSeesIt().matcher(core).replaceAll("")).replaceAll("");
        if (!needs.heldAtNoDistance() && !wording.onlyAShape().matcher(core).matches()) {
            throw new IllegalStateException("cannot read every word about who " + where + " targets: " + targets);
        }
        if (!onDeath && (section.equals(TRAIT) || section.equals("reaction"))) {
            throw new IllegalStateException("cannot read what sets off " + where + ", which is a " + section);
        }
        return null;
    }

    /**
     * Whether the action does something before the save that the engine would have to play first. An opening that only
     * names the point an area is "centered on" does not; nor does one the overrides file lists as scene-setting.
     */
    private static boolean actsFirst(String where, Parts parts, Wording wording, Predicate<String> sceneSetting) {
        String opening = parts.opening();
        if (opening.isEmpty() || sceneSetting.test(opening)) {
            return false;
        }
        if (MOVES_FIRST.matcher(opening).find()) {
            return true;
        }
        if (parts.targets().contains(THAT_POINT) && wording.aimsAtAPoint().matcher(opening).matches()) {
            return false;
        }
        throw new IllegalStateException("cannot tell whether what " + where + " does before its saving throw matters; "
                + "teach the grammar, or list the sentence as scene-setting in the overrides: " + opening);
    }

    // ---- what it does beyond damage ----------------------------------------------------------------

    /**
     * What the action does beyond its damage and beyond what was read into effects, as labels, from each part of the
     * text that is left: sentences of the failure clause, a second failure, a failure by 5 or more, "Failure or Success"
     * and what a success does besides halving the damage, each without the two sentences that are facts of their own. A
     * part with no known word in it adds "other".
     */
    private static List<String> unreadLabels(List<String> said) {
        List<String> labels = new ArrayList<>();
        RIDER_WORDS.forEach((label, words) -> {
            if (said.stream().anyMatch(part -> words.matcher(part).find())) {
                labels.add(label);
            }
        });
        boolean somethingElse = said.stream()
                .anyMatch(part -> RIDER_WORDS.values().stream().noneMatch(words -> words.matcher(part).find()));
        if (somethingElse) {
            labels.add(OTHER);
        }
        return labels;
    }

    /** Every label that what is left unread of a save action can have. */
    static Set<String> unreadLabels() {
        Set<String> out = new java.util.LinkedHashSet<>(RIDER_WORDS.keySet());
        out.add(OTHER);
        return out;
    }

    private static Map<String, Pattern> riderWords() {
        Map<String, Pattern> out = new LinkedHashMap<>();
        MonsterMechanicsGenerator.RIDER_WORDS.forEach((label, words) -> out.put(label, Pattern.compile(words)));
        out.remove("saving-throw");
        out.put("extra-damage", Pattern.compile(MonsterMechanicsGenerator.DAMAGE));
        out.put("forced-movement", Pattern.compile("pushed|pulled"));
        out.put("deafened", Pattern.compile("Deafened"));
        return out;
    }
}
