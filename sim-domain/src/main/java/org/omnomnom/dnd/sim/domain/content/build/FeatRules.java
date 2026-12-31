package org.omnomnom.dnd.sim.domain.content.build;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.omnomnom.dnd.sim.domain.content.ClassInfo;
import org.omnomnom.dnd.sim.domain.content.species.Species;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesChoice;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;

/**
 * What a hero of one class and level may choose among feats, and what is wrong with a choice. One is made with the kit
 * of its class and level.
 */
public final class FeatRules {

    private static final String SLOT_TAKEN = "slot-taken";
    private static final String NOT_FOR_SLOT = "feat-not-for-slot";
    private static final String PREREQUISITE = "feat-prerequisite";
    private static final String TWICE = "feat-twice";
    private static final String CHOICE = "feat-choice";
    private static final String NO_SUCH_SLOT = "no-such-slot";

    private static final String FEAT = "feat";
    private static final String LEVEL_FIELD = "level";
    private static final String RAISE = "choices.raise";
    private static final String LIST = "choices.list";

    private static final List<String> SPELL_LISTS = List.of("cleric", "druid", "wizard");
    private static final int PREREQUISITE_SCORE = 13;

    private final ClassInfo classInfo;
    private final int level;

    FeatRules(ClassInfo classInfo, int level) {
        this.classInfo = classInfo;
        this.level = level;
    }

    /** The class levels, up to the hero's, at which its class gives it a feat. */
    public List<Integer> slots() {
        return classInfo.featLevels().stream().filter(l -> l <= level).sorted().toList();
    }

    /**
     * What a hero of the kit is missing for a feat whatever its scores are: a level, or a feature of its class. Empty if
     * nothing is.
     *
     * @param at the level at which the feat is taken
     */
    public Optional<String> missing(Feat feat, int at) {
        Optional<String> lacked = lacks(feat, at);
        if (lacked.isEmpty() || at < feat.minLevel()) {
            return lacked.map(what -> feat.title() + " needs " + what);
        }
        String who = classInfo.featureLevels().containsKey(featureSlug(feat)) ? hero() : article(classInfo.slug());
        return lacked.map(what -> feat.title() + " needs " + what + ", which " + who + " does not have");
    }

    /**
     * What the list says a feat needs of the hero: what the hero is missing for it, else the score it asks for, which the
     * list does not know. Empty for a feat that asks for neither.
     */
    public Optional<String> needs(Feat feat) {
        return lacks(feat, level).or(() -> feat.need() == Feat.Need.STR_OR_DEX_13
                ? Optional.of("Strength or Dexterity " + PREREQUISITE_SCORE)
                : Optional.empty());
    }

    /** Whether the hero has the level and the class features the feat asks for. */
    public boolean fits(Feat feat) {
        return lacks(feat, level).isEmpty();
    }

    /** "level 19" or "the Fighting Style feature"; empty if the hero is missing nothing. */
    private Optional<String> lacks(Feat feat, int at) {
        if (at < feat.minLevel()) {
            return Optional.of("level " + feat.minLevel());
        }
        String slug = featureSlug(feat);
        if (slug == null || classInfo.hasFeature(slug, level)) {
            return Optional.empty();
        }
        return Optional.of("the " + (feat.need() == Feat.Need.FIGHTING_STYLE ? "Fighting Style" : "Spellcasting") + " feature");
    }

    /** The slug of the class feature a feat asks for; null for a feat that asks for none. */
    private String featureSlug(Feat feat) {
        return switch (feat.need()) {
            case FIGHTING_STYLE -> classInfo.slug() + "-fighting-style";
            case SPELLCASTING -> classInfo.slug() + "-spellcasting";
            default -> null;
        };
    }

    /**
     * Everything wrong with the background and feats of a choice; empty for one that can be played as it stands.
     *
     * @param choices what was chosen, with the scores of the hero's sheet if it has one
     * @param base the scores of the hero's build at creation; a person's own ({@link HeroChoices#baseScores}) take
     *     their place
     * @param named the Fighting Style the person named for the hero's build; null if it named none
     */
    public List<FeatProblem> problems(HeroChoices choices, AbilityScores base, FightingStyle named) {
        List<FeatProblem> problems = new ArrayList<>();
        boolean sheet = choices.sheetScores() != null;
        FeatChoices chosen = choices.feats();
        if (chosen.background() != null) {
            checkBackgroundRaise(chosen.background(), sheet, problems);
        }
        checkPlaces(chosen, choices.species(), problems);
        for (int i = 0; i < chosen.feats().size(); i++) {
            checkChoices(chosen, i, sheet, problems);
        }
        checkPrerequisites(choices, base, problems);
        checkTwice(chosen, named, problems);
        return problems;
    }

    private static void checkBackgroundRaise(BackgroundChoice choice, boolean sheet, List<FeatProblem> problems) {
        if (sheet && choice.raise().isEmpty()) {
            return;
        }
        Background background = choice.background();
        List<Ability> raise = choice.raise();
        boolean fits = raise.size() == 3
                && background.abilities().containsAll(raise)
                && raise.stream().noneMatch(ability -> Collections.frequency(raise, ability) == 3);
        if (!fits) {
            problems.add(new FeatProblem("background-scores", FeatProblem.BACKGROUND, "raise",
                    article(background.code()) + " raises " + either(background.abilities())
                            + ": one of them twice and another once, or each once"));
        }
    }

    // ---- where each feat comes from ----------------------------------------------------------------

    private void checkPlaces(FeatChoices chosen, SpeciesChoice species, List<FeatProblem> problems) {
        List<Integer> taken = new ArrayList<>();
        Feat versatile = null;
        boolean background = false;
        for (int i = 0; i < chosen.feats().size(); i++) {
            FeatChoice choice = chosen.feats().get(i);
            if (choice.from() == FeatChoice.Source.CLASS) {
                checkSlot(choice, i, taken, problems);
                continue;
            }
            if (choice.level() != null) {
                problems.add(new FeatProblem(NO_SUCH_SLOT, i, LEVEL_FIELD, "only a feat from class has a level; leave level out"));
            }
            if (choice.from() == FeatChoice.Source.BACKGROUND) {
                checkBackgroundFeat(chosen.background(), choice, i, problems);
                if (background) {
                    problems.add(new FeatProblem(SLOT_TAKEN, i, "", "the feat of the background is named twice"));
                }
                background = true;
            } else if (choice.from() == FeatChoice.Source.SPECIES) {
                checkVersatile(species, choice, versatile, i, problems);
                versatile = versatile == null ? choice.feat() : versatile;
            }
        }
    }

    /**
     * The feat a species gives: only Versatile does, a human's trait, and it gives one Origin feat.
     *
     * @param named the feat named for Versatile already; null if this is the first
     */
    private static void checkVersatile(SpeciesChoice species, FeatChoice choice, Feat named, int index,
            List<FeatProblem> problems) {
        if (species == null || species.species() != Species.HUMAN) {
            problems.add(new FeatProblem(NOT_FOR_SLOT, index, FEAT, "only a human gets a feat from their species"));
        } else if (choice.feat().category() != Feat.Category.ORIGIN) {
            problems.add(new FeatProblem(NOT_FOR_SLOT, index, FEAT,
                    choice.feat().title() + " is no Origin feat: Versatile gives " + originFeats()));
        } else if (named != null) {
            problems.add(new FeatProblem(SLOT_TAKEN, index, "",
                    "Versatile gives one feat, and " + named.title() + " is named for it already"));
        }
    }

    /** "Alert, Magic Initiate, Savage Attacker or Skilled". */
    private static String originFeats() {
        List<String> titles = Arrays.stream(Feat.values())
                .filter(feat -> feat.category() == Feat.Category.ORIGIN)
                .map(Feat::title)
                .toList();
        String first = String.join(", ", titles.subList(0, titles.size() - 1));
        return first + " or " + titles.get(titles.size() - 1);
    }

    private void checkSlot(FeatChoice choice, int index, List<Integer> taken, List<FeatProblem> problems) {
        Integer at = choice.level();
        if (at == null || !slots().contains(at)) {
            problems.add(new FeatProblem(NO_SUCH_SLOT, index, LEVEL_FIELD, noSuchSlot(at)));
        } else if (taken.contains(at)) {
            problems.add(new FeatProblem(SLOT_TAKEN, index, "",
                    "the feat of " + classInfo.slug() + " level " + at + " is named twice"));
        } else {
            taken.add(at);
        }
    }

    private String noSuchSlot(Integer at) {
        List<Integer> slots = slots();
        if (slots.isEmpty()) {
            return hero() + " gets no feat from their class yet";
        }
        String where = slots.size() == 1
                ? "level " + slots.get(0)
                : "levels " + slots.stream().limit(slots.size() - 1L).map(String::valueOf).collect(Collectors.joining(", "))
                        + " and " + slots.get(slots.size() - 1);
        String told = hero() + " gets a feat at " + where;
        return at == null ? "give the level of the feat: " + told : told + ", not at level " + at;
    }

    private static void checkBackgroundFeat(BackgroundChoice background, FeatChoice choice, int index,
            List<FeatProblem> problems) {
        if (background == null) {
            problems.add(new FeatProblem(NOT_FOR_SLOT, index, FEAT,
                    "name the background whose feat this is, or give the feat as from other"));
        } else if (choice.feat() != background.background().feat()) {
            problems.add(new FeatProblem(NOT_FOR_SLOT, index, FEAT, article(background.background().code())
                    + "'s feat is " + background.background().feat().title() + ", not " + choice.feat().title()));
        }
    }

    // ---- what is chosen of a feat ------------------------------------------------------------------

    private static void checkChoices(FeatChoices chosen, int index, boolean sheet, List<FeatProblem> problems) {
        FeatChoice choice = chosen.feats().get(index);
        Feat feat = choice.feat();
        checkRaise(choice, index, sheet, problems);
        if (choice.swap() != null && feat != Feat.ALERT) {
            problems.add(new FeatProblem(CHOICE, index, "choices.swap", noSuchChoice(feat, "only Alert has a swap to choose")));
        }
        if (choice.list() != null) {
            checkList(chosen.background(), choice, index, problems);
        }
    }

    private static void checkRaise(FeatChoice choice, int index, boolean sheet, List<FeatProblem> problems) {
        Feat.Raise raise = choice.feat().raise();
        List<Ability> named = choice.raise();
        if (raise.points() == 0) {
            if (!named.isEmpty()) {
                problems.add(new FeatProblem(CHOICE, index, RAISE,
                        noSuchChoice(choice.feat(), choice.feat().title() + " raises no score; leave raise out")));
            }
            return;
        }
        boolean leftToTheSheet = sheet && named.isEmpty();
        if (!leftToTheSheet && (named.size() != raise.points() || !raise.of().containsAll(named))) {
            problems.add(new FeatProblem(CHOICE, index, RAISE, howToRaise(choice.feat())));
        }
    }

    /** "X has nothing to choose" for a feat that has no choice at all, else what is said of the choice. */
    private static String noSuchChoice(Feat feat, String otherwise) {
        boolean chooses = feat.raise().points() > 0 || feat == Feat.ALERT || feat == Feat.MAGIC_INITIATE;
        return chooses ? otherwise : feat.title() + " has nothing to choose";
    }

    private static String howToRaise(Feat feat) {
        if (feat.raise().points() == 1) {
            return feat.title() + " raises " + either(feat.raise().of()) + " by 1: give choices.raise with one of them";
        }
        return feat.title() + " raises two points: give choices.raise with two abilities, one of them named twice for +2";
    }

    private static void checkList(BackgroundChoice background, FeatChoice choice, int index, List<FeatProblem> problems) {
        if (choice.feat() != Feat.MAGIC_INITIATE) {
            problems.add(new FeatProblem(CHOICE, index, LIST,
                    noSuchChoice(choice.feat(), "only Magic Initiate has a spell list to choose")));
        } else if (!SPELL_LISTS.contains(choice.list())) {
            problems.add(new FeatProblem(CHOICE, index, LIST,
                    "Magic Initiate takes its spells from the cleric, druid or wizard list"));
        } else if (choice.from() == FeatChoice.Source.BACKGROUND && background != null) {
            background.background().spellList()
                    .filter(list -> !list.equals(choice.list()))
                    .ifPresent(list -> problems.add(new FeatProblem(CHOICE, index, LIST, "the Magic Initiate of "
                            + article(background.background().code()) + " takes its spells from the " + list + " list")));
        }
    }

    // ---- who may have a feat -----------------------------------------------------------------------

    /** A feat of a class is checked at the level the class gives it, any other at the hero's own. */
    private void checkPrerequisites(HeroChoices choices, AbilityScores base, List<FeatProblem> problems) {
        List<AbilityProgression.Step> steps = choices.sheetScores() == null
                ? AbilityProgression.walk(base, choices, classInfo, level).steps()
                : List.of();
        List<FeatChoice> feats = choices.feats().feats();
        for (int i = 0; i < feats.size(); i++) {
            FeatChoice choice = feats.get(i);
            if (choice.from() == FeatChoice.Source.BACKGROUND || choice.from() == FeatChoice.Source.SPECIES) {
                continue; // a background's feat asks for nothing, and an Origin feat neither
            }
            Optional<String> missing = missing(choice.feat(), takenAt(choice));
            if (missing.isPresent()) {
                problems.add(new FeatProblem(PREREQUISITE, i, FEAT, missing.get()));
            } else if (choice.feat().need() == Feat.Need.STR_OR_DEX_13 && !strongOrQuick(choices.sheetScores(), steps, choice)) {
                problems.add(new FeatProblem(PREREQUISITE, i, FEAT,
                        choice.feat().title() + " needs Strength or Dexterity " + PREREQUISITE_SCORE + " before it is taken"));
            }
        }
    }

    /** The level a feat is taken at; a class entry that names no level the class has is judged as the hero is now. */
    private int takenAt(FeatChoice choice) {
        boolean ofClass = choice.from() == FeatChoice.Source.CLASS && choice.level() != null && slots().contains(choice.level());
        return ofClass ? choice.level() : level;
    }

    /** A sheet's scores already hold the feat's own increase, so what the person says it raised is taken off them. */
    private static boolean strongOrQuick(AbilityScores sheet, List<AbilityProgression.Step> steps, FeatChoice choice) {
        AbilityScores before = sheet == null
                ? steps.stream().filter(step -> step.choice() == choice).findFirst().map(AbilityProgression.Step::before).orElse(null)
                : without(sheet, choice.raise());
        return before == null
                || before.get(Ability.STR) >= PREREQUISITE_SCORE || before.get(Ability.DEX) >= PREREQUISITE_SCORE;
    }

    private static AbilityScores without(AbilityScores sheet, List<Ability> raised) {
        Map<Ability, Integer> scores = new EnumMap<>(Ability.class);
        for (Ability a : Ability.values()) {
            scores.put(a, Math.max(1, sheet.get(a) - Collections.frequency(raised, a)));
        }
        return AbilityScores.of(scores.get(Ability.STR), scores.get(Ability.DEX), scores.get(Ability.CON), scores.get(Ability.INT),
                scores.get(Ability.WIS), scores.get(Ability.CHA));
    }

    // ---- once only ---------------------------------------------------------------------------------

    private static void checkTwice(FeatChoices chosen, FightingStyle named, List<FeatProblem> problems) {
        Map<Feat, String> had = new EnumMap<>(Feat.class);
        List<String> spellLists = new ArrayList<>();
        BackgroundChoice background = chosen.background();
        if (background != null) {
            Feat feat = background.background().feat();
            had.put(feat, "the background already gives it");
            if (feat == Feat.MAGIC_INITIATE) {
                spellLists.add(background.background().spellList().orElse(null));
            }
        }
        styleFeat(named).ifPresent(feat -> had.put(feat, "the hero already has it as their fighting style"));
        for (int i = 0; i < chosen.feats().size(); i++) {
            FeatChoice choice = chosen.feats().get(i);
            Feat feat = choice.feat();
            if (choice.from() == FeatChoice.Source.BACKGROUND) {
                continue; // it is the background's own, counted above
            }
            if (!feat.repeatable() && had.containsKey(feat)) {
                problems.add(new FeatProblem(TWICE, i, FEAT, feat.title() + " can be taken only once, and " + had.get(feat)));
            } else if (feat == Feat.MAGIC_INITIATE && !anotherList(spellLists, choice.list())) {
                problems.add(new FeatProblem(TWICE, i, FEAT,
                        "Magic Initiate can be taken again only with another spell list: give each one its own choices.list"));
            }
            had.put(feat, "it is named twice");
            if (feat == Feat.MAGIC_INITIATE) {
                spellLists.add(choice.list());
            }
        }
    }

    /** Whether this is the first of its kind, or names a list that each earlier one is known not to have. */
    private static boolean anotherList(List<String> earlier, String list) {
        return earlier.isEmpty() || list != null && earlier.stream().allMatch(other -> other != null && !other.equals(list));
    }

    private static Optional<Feat> styleFeat(FightingStyle style) {
        for (Feat feat : Feat.values()) {
            if (feat.style().filter(own -> own == style).isPresent()) {
                return Optional.of(feat);
            }
        }
        return Optional.empty();
    }

    // ---- words -------------------------------------------------------------------------------------

    private String hero() {
        return article(classInfo.slug()) + " of level " + level;
    }

    private static String article(String noun) {
        return (Set.of('a', 'e', 'i', 'o', 'u').contains(noun.charAt(0)) ? "an " : "a ") + noun;
    }

    /** "dex, con or int". */
    private static String either(List<Ability> abilities) {
        List<String> names = abilities.stream().map(Ability::code).toList();
        String first = String.join(", ", names.subList(0, names.size() - 1));
        return first + " or " + names.get(names.size() - 1);
    }
}
