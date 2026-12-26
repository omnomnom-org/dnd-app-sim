package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.adapter.out.content.MonsterMechanicsGenerator.Damage;
import org.omnomnom.dnd.sim.adapter.out.content.MonsterMechanicsGenerator.Row;
import tools.jackson.databind.node.ObjectNode;

/**
 * How the generator reads a row that forces a saving throw without an attack roll.
 *
 * <p>A row named by monster and row ({@link #seed}) is read from the bundled seeds: its text, section and damage rows
 * are the seed's own, whole. Every text written out in this class is invented ({@link #invented}): it belongs to a
 * monster "test-dragon", which the seeds do not have, and says what no seed row says.
 */
class SaveActionGrammarTest {

    private static final Map<String, List<Row>> SEED = MonsterMechanicsGenerator.readStatBlocks();
    private static final Predicate<String> NO_SCENE_SETTING = opening -> false;

    private static final String DRAGON = "test-dragon";
    private static final String BREATH = "Test Breath";
    private static final String ACTION = "action";
    private static final Damage FIRE_10 = new Damage(10, "Fire");
    private static final Damage COLD_5 = new Damage(5, "Cold");

    /** Invented: the start of a row that is nothing but a cone of fire. */
    private static final String CONE = "Dexterity Saving Throw: DC 17, each creature in a 30-foot Cone. ";
    private static final String FIRE = "Failure: 10 (3d6) Fire damage.";
    private static final String FIRE_CONE = CONE + FIRE;
    private static final String PLAIN_SINGLE = "{'section':'action','shape':'single','rangeFt':5,'onSuccess':'none'}";
    private static final String PLAIN_CONE = "{'section':'action','shape':'cone','sizeFt':30,'onSuccess':'none'}";

    private static final String TARGET_CONDITION = "target-condition";
    private static final String GRAPPLED = "grappled";
    private static final String OWN_SPACE = "own-space";
    /** How far the invented dragon reaches with what it holds. */
    private static final int HOLD_REACH_FT = 15;
    private static final String TRIGGER = "trigger";
    private static final String PREAMBLE = "preamble";

    /** A row of the seeds, read as the generator reads it when the overrides list no scene-setting sentence. */
    private static ObjectNode seed(String slug, String name) {
        return seed(slug, name, NO_SCENE_SETTING);
    }

    private static ObjectNode seed(String slug, String name, Predicate<String> sceneSetting) {
        Row row = SEED.get(slug).stream().filter(r -> r.name().equals(name)).findFirst().orElseThrow();
        return SaveActionGrammar.read(slug, name, row.section().replace('_', '-'), row.text(), row.damage(),
                MonsterMechanicsGenerator.holdReachFt(slug, SEED.get(slug)), sceneSetting);
    }

    /** An invented action of the invented dragon. */
    private static ObjectNode invented(String text, Damage... seedDamage) {
        return invented(ACTION, text, seedDamage);
    }

    private static ObjectNode invented(String section, String text, Damage... seedDamage) {
        return SaveActionGrammar.read(DRAGON, BREATH, section, text, List.of(seedDamage), HOLD_REACH_FT, NO_SCENE_SETTING);
    }

    /** An invented action that is a cone of fire with the given targets in place of "each creature in a 30-foot Cone". */
    private static ObjectNode targeting(String targets) {
        return invented("Dexterity Saving Throw: DC 17, " + targets + ". " + FIRE, FIRE_10);
    }

    /** The JSON of an entry, written with single quotes for readability. */
    private static String json(String singleQuoted) {
        return singleQuoted.replace('\'', '"');
    }

    private static String unsupported(ObjectNode entry) {
        return entry.path(SaveActionsReader.UNSUPPORTED).asString(null);
    }

    private static List<String> unread(ObjectNode entry) {
        return entry.path(EffectsReader.UNREAD).valueStream().map(n -> n.asString()).toList();
    }

    private static void assertStops(Runnable reading, String because) {
        assertThatThrownBy(reading::run).isInstanceOf(IllegalStateException.class).hasMessageContaining(because);
    }

    // ---- the five shapes -----------------------------------------------------------------------

    @Test
    void readsACone() {
        assertThat(seed("young-red-dragon", "Fire Breath"))
                .hasToString(json("{'section':'action','shape':'cone','sizeFt':30,'onSuccess':'half'}"));
        assertThat(invented(FIRE_CONE, FIRE_10)).hasToString(json(PLAIN_CONE));
    }

    @Test
    void readsALineWithItsWidth() {
        assertThat(seed("ancient-blue-dragon", "Lightning Breath"))
                .hasToString(json("{'section':'action','shape':'line','sizeFt':120,'widthFt':10,'onSuccess':'half'}"));
    }

    @Test
    void readsALineWrittenWithTheSeedsTypos() {
        // "each creature in an 60-foot-long, 5-footwide Line"
        assertThat(seed("adult-copper-dragon", "Acid Breath"))
                .hasToString(json("{'section':'action','shape':'line','sizeFt':60,'widthFt':5,'onSuccess':'half'}"));
    }

    @Test
    void readsAnEmanationAroundTheMonster() {
        assertThat(seed("rakshasa", "Baleful Command")).hasToString(json(
                "{'section':'action','shape':'emanation','sizeFt':30,'onSuccess':'none',"
                        + "'onFail':[{'conditions':['frightened','incapacitated'],'until':'start-of-source-turn'}],'targetNeeds':'enemy'}"));
    }

    @Test
    void readsAnEmanationWrittenWithTheSeedsTypo() {
        // "The pit fiend emanates an aura in a 20foot Emanation", in the sentence before the save.
        assertThat(seed("pit-fiend", "Fear Aura")).hasToString(json("{'section':'trait','shape':'emanation','sizeFt':20,"
                + "'onSuccess':'none','immuneOnSuccess':true,'onFail':[{'conditions':['frightened'],'until':'start-of-target-turn'}],"
                + "'aura':'unless-incapacitated','targetNeeds':'enemy'}"));
    }

    @Test
    void readsASphereAndHowFarAwayItMayBeCentred() {
        // "... centered on a point the dragon can see within 90 feet"
        assertThat(seed("adult-bronze-dragon", "Thunderclap")).hasToString(json("{'section':'legendary-action','shape':'sphere',"
                + "'sizeFt':20,'rangeFt':90,'onSuccess':'none',"
                + "'onFail':[{'conditions':['deafened'],'until':'end-of-target-turn'}]}"));
        // "... centered on a point within 30 feet"
        assertThat(seed("gibbering-mouther", "Blinding Spittle")).hasToString(json(
                "{'section':'action','shape':'sphere','sizeFt':10,'rangeFt':30,'onSuccess':'none',"
                        + "'onFail':[{'conditions':['blinded'],'until':'end-of-source-turn'}]}"));
    }

    @Test
    void readsTheRangeOfASphereFromTheSentenceThatAimsIt() {
        // "The ape hurls a boulder at a point it can see within 90 feet. ... Sphere centered on that point."
        assertThat(seed("giant-ape", "Boulder Toss")).hasToString(json(
                "{'section':'action','shape':'sphere','sizeFt':5,'rangeFt':90,'onSuccess':'half','onFail':[{'conditions':['prone']}]}"));
    }

    @Test
    void aCylinderIsASphereOfItsRadius() {
        assertThat(seed("storm-giant", "Lightning Storm"))
                .hasToString(json("{'section':'action','shape':'sphere','sizeFt':10,'rangeFt':500,'onSuccess':'half'}"));
    }

    @Test
    void readsASingleTargetAndItsRange() {
        // "one creature the kraken can see within 120 feet"
        assertThat(seed("kraken", "Lightning Strike"))
                .hasToString(json("{'section':'action','shape':'single','rangeFt':120,'onSuccess':'half'}"));
        // "one creature within 5 feet that the gladiator can see"
        assertThat(seed("gladiator", "Shield Bash"))
                .hasToString(json("{'section':'action','shape':'single','rangeFt':5,'onSuccess':'none','onFail':[{'conditions':['prone']}]}"));
        // "one creature within 5 feet"
        assertThat(seed("wight", "Life Drain"))
                .hasToString(json("{'section':'action','shape':'single','rangeFt':5,'onSuccess':'none','unread':['max-hp']}"));
    }

    // ---- limits every hero meets ---------------------------------------------------------------

    @Test
    void aSizeLimitAMediumCreatureMeetsIsNotACondition() {
        // "one Large or smaller creature the behir can see within 5 feet", "one Medium or smaller creature the snake ..."
        assertThat(unsupported(seed("behir", "Constrict"))).isNull();
        assertThat(unsupported(seed("constrictor-snake", "Constrict"))).isNull();
        for (String size : List.of("Medium", "Large", "Huge", "Gargantuan")) {
            assertThat(targeting("one " + size + " or smaller creature within 5 feet")).as(size)
                    .hasToString(json("{'section':'action','shape':'single','rangeFt':5,'onSuccess':'none'}"));
        }
        assertThat(unsupported(targeting("one Medium creature within 5 feet"))).isNull();
    }

    @Test
    void aSizeLimitAMediumCreatureDoesNotMeetIsACondition() {
        for (String size : List.of("Tiny", "Small")) {
            assertThat(unsupported(targeting("one " + size + " or smaller creature within 5 feet"))).as(size)
                    .isEqualTo(TARGET_CONDITION);
        }
        for (String size : List.of("Tiny", "Small", "Large", "Huge", "Gargantuan")) {
            assertThat(unsupported(targeting("one " + size + " creature within 5 feet"))).as(size).isEqualTo(TARGET_CONDITION);
        }
    }

    @Test
    void aLimitOnCreatureTypeAHumanoidMeetsIsNotAConditionOnATargetButSaysWhomAnAreaSpares() {
        // "each creature that isn't an Undead in a 20-foot Emanation originating from the lich"
        assertThat(seed("lich", "Disrupt Life")).hasToString(json(
                "{'section':'legendary-action','shape':'emanation','sizeFt':20,'onSuccess':'half','oncePerRound':true,'targetNeeds':'not-undead'}"));
        // "each creature in a 60-foot Cone that can see the ghost and isn't an Undead"
        assertThat(unsupported(seed("ghost", "Horrific Visage"))).isNull();
        for (String type : List.of("an Aberration", "a Beast", "a Celestial", "a Construct", "a Dragon", "an Elemental", "a Fey",
                "a Fiend", "a Giant", "a Monstrosity", "an Ooze", "a Plant", "an Undead")) {
            assertThat(targeting("one creature that isn't " + type + " within 5 feet")).as(type).hasToString(json(PLAIN_SINGLE));
        }
        assertThat(targeting("one creature that isn't a Construct or an Undead within 5 feet")).hasToString(json(PLAIN_SINGLE));
        String sparing = PLAIN_CONE.replace("}", ",'targetNeeds':'%s'}");
        assertThat(targeting("each creature that isn't an Undead in a 30-foot Cone")).hasToString(json(sparing.formatted("not-undead")));
        assertThat(targeting("each creature in a 30-foot Cone that can see the dragon and isn't an Undead"))
                .hasToString(json(sparing.formatted("not-undead")));
        assertThat(targeting("each enemy in a 30-foot Cone")).hasToString(json(sparing.formatted("enemy")));
        // The seed has no area for another type, or for two of them, and no state for it.
        assertStops(() -> targeting("each creature that isn't a Construct in a 30-foot Cone"), "every word about who");
        assertStops(() -> targeting("each creature that isn't an Undead or a Construct in a 30-foot Cone"), "every word about who");
        assertStops(() -> targeting("each enemy that isn't an Undead in a 30-foot Cone"), "every word about who");
        // A hero is a Humanoid: that limit is a condition the grammar does not read.
        assertStops(() -> targeting("each creature that isn't a Humanoid in a 30-foot Cone"), "every word about who");
        assertStops(() -> targeting("each creature that isn't an Undead or a Humanoid in a 30-foot Cone"), "every word about who");
    }

    @Test
    void otherLimitsEveryHeroMeetsAreNotConditions() {
        // "... originating from the vrock (demons succeed automatically)", and a success spares them all of it.
        assertThat(unsupported(seed("vrock", "Stunning Screech"))).isNull();
        assertThat(targeting("each creature in a 30-foot Cone (demons succeed automatically)"))
                .hasToString(json(PLAIN_CONE.replace("}", ",'targetNeeds':'not-a-demon'}")));
        assertStops(() -> invented("Dexterity Saving Throw: DC 15, each creature in a 30-foot Cone (demons succeed automatically). "
                + FIRE + " Success: Half damage.", FIRE_10), "a success does not spare them all of it");
        // "each creature and each object that isn't being worn or carried in a 150-foot Cone"
        assertThat(seed("tarrasque", "Thunderous Bellow")).hasToString(json(
                "{'section':'action','shape':'cone','sizeFt':150,'onSuccess':'half',"
                        + "'onFail':[{'conditions':['deafened','frightened'],'until':'end-of-target-turn'}]}"));
        assertStops(() -> targeting("each creature in a 30-foot Cone (Humanoids fail automatically)"), "every word about who");
    }

    // ---- "the monster" is only the monster -----------------------------------------------------

    @Test
    void theMonsterIsNamedByWordsOfItsSlug() {
        assertThat(targeting("each creature in a 20-foot Emanation originating from the dragon"))
                .hasToString(json("{'section':'action','shape':'emanation','sizeFt':20,'onSuccess':'none'}"));
        assertThat(targeting("each creature in a 20-foot Emanation originating from the test dragon").path("shape").asString())
                .isEqualTo("emanation");
        assertThat(targeting("one creature the dragon can see within 30 feet")).hasToString(
                json("{'section':'action','shape':'single','rangeFt':30,'onSuccess':'none'}"));
    }

    @Test
    void anotherNounInTheMonstersPlaceIsNotRead() {
        for (String origin : List.of("the target", "the corpse", "the dragon's lair", "the lich", "a point within 60 feet")) {
            assertStops(() -> targeting("each creature in a 20-foot Emanation originating from " + origin), "every word about who");
        }
        assertStops(() -> targeting("each creature in a 20-foot Emanation"), "every word about who");
        assertStops(() -> targeting("one creature the target can see within 30 feet"), "every word about who");
        assertStops(() -> targeting("one creature within 30 feet that the lich can see"), "every word about who");
        assertStops(() -> targeting("each creature in a 30-foot Cone that can see the dragon's eyes"), "every word about who");
        assertStops(() -> targeting("each creature in a 30-foot Cone that can see the lich"), "every word about who");
        assertStops(() -> targeting("each creature in a 20-foot-radius Sphere centered on a point the lich can see within 90 feet"),
                "how far away");
    }

    // ---- targets the grammar does not read stop it ---------------------------------------------

    @Test
    void targetWordingItDoesNotKnowStopsItRatherThanBecomeAReason() {
        for (String targets : List.of(
                "each creature in a 30 foot Cone", "each creature in a 30-footCone", "each creature in a 30-foot cone",
                "each creature in a 1,200-foot Cone", "each creature in a 60-foot long, 5-foot wide Line",
                "each creature in a 5-foot-wide, 60-foot-long Line", "each creature in a 60-foot-long Line that is 5 feet wide",
                "each creature in a 20foot Emanation originating from the dragon",
                "each creature in a 20-foot radius Sphere centered on a point within 60 feet",
                "each creature in a 20-foot Cube", "each creature within 30 feet", "each creature within 30 feet of the dragon",
                "one creature within 1,000 feet", "one creature the dragon can see",
                "up to three creatures the dragon can see within 60 feet", "one creature or object within 5 feet",
                "each ally in a 30-foot Cone", "each creature in a 30-foot Cone that is standing in water",
                "each creature of the dragon's choice in a 30-foot Cone", "each creature other than the dragon in a 30-foot Cone",
                "each creature in a 30-foot Cone or within 5 feet of the dragon", "one hostile creature within 5 feet",
                "one creature within 5 feet that is Prone", "one Bloodied creature within 5 feet",
                "each creature in a 30-foot Cone. If the dragon is airborne, it lands")) {
            assertStops(() -> targeting(targets), "every word about who");
        }
        // No targets at all.
        assertStops(() -> invented("Dexterity Saving Throw: DC 17. " + FIRE, FIRE_10), "every word about who");
    }

    @Test
    void aRowThatNamesTwoShapesOrTwoPointsStopsIt() {
        assertStops(() -> targeting("each creature in a 30-foot Cone or a 60-foot-long, 5-foot-wide Line"), "which of the shapes");
        assertStops(() -> targeting("one creature within 5 feet of a creature within 30 feet"), "which of the shapes");
        assertStops(() -> targeting("one creature within 60 feet in a 30-foot Cone"), "which of the shapes");
        assertStops(() -> invented("The dragon spits at a point it can see within 60 feet. Dexterity Saving Throw: DC 17, each "
                + "creature in a 20-foot-radius Sphere centered on a point within 90 feet. " + FIRE, FIRE_10), "how far away");
        assertStops(() -> targeting("each creature in a 20-foot-radius Sphere centered on that point"), "how far away");
        assertStops(() -> targeting("each creature in a 20-foot-radius Sphere centered on the dragon"), "how far away");
    }

    // ---- why the engine cannot play an action --------------------------------------------------

    @Test
    void anActionWithoutDamageOnAFailureIsNotPlayed() {
        String repulsion = CONE + "Failure: The target is pushed up to 60 feet %s and has the Prone condition.";
        assertThat(invented(repulsion.formatted("in a direction of the dragon's choice"))).hasToString(json("{'section':'action','shape':'cone',"
                + "'sizeFt':30,'onSuccess':'none','unread':['prone','forced-movement'],'unsupported':'no-damage'}"));
        // The adult bronze dragon's Repulsion Breath is read to its last word, and that is something to play.
        String played = json("{'section':'action','shape':'cone','sizeFt':30,'onSuccess':'none',"
                + "'onFail':[{'move':{'way':'away','ft':60},'conditions':['prone']}]}");
        assertThat(invented(repulsion.formatted("straight away from the dragon"))).hasToString(played);
        assertThat(seed("adult-bronze-dragon", "Repulsion Breath")).hasToString(played);
    }

    @Test
    void damageThatOnlyComesOnLaterTurnsIsNotDealtByTheSave() {
        // "While Poisoned, the target takes 5 (1d10) Poison damage at the start of each of its turns."
        assertThat(seed("vrock", "Spores")).hasToString(json("{'section':'action','shape':'emanation','sizeFt':20,"
                + "'onSuccess':'none','conditionalDamage':[0],"
                + "'onFail':[{'conditions':['poisoned'],'repeat':true,'damage':{'dice':'1d10','type':'poison'}}]}"));
        // "At the start of each of its turns, the Restrained target takes 21 (6d6) Thunder damage."
        assertThat(seed("djinni", "Create Whirlwind").path("conditionalDamage")).hasToString("[0]");
        // "... the creature takes 6 (1d12) Acid damage at the end of every 10 minutes unless ..."
        assertThat(seed("aboleth", "Mucus Cloud").path("conditionalDamage")).hasToString("[0]");
        // "... takes 10 (3d6) Acid damage plus 10 (3d6) Fire damage at the start of each of the remorhaz's turns."
        assertThat(seed("remorhaz", "Swallow").path("conditionalDamage")).hasToString("[0,1]");
    }

    @Test
    void laterDamageIsSetApartFromWhatTheSaveDeals() {
        // 22 Bludgeoning on a failure; 9 more at the start of each of the elemental's turns while the target is held.
        assertThat(seed("water-elemental", "Whelm")).hasToString(json("{'section':'action','onSuccess':'half',"
                + "'conditionalDamage':[1],'onFail':[{'conditions':['grappled'],'escapeDc':14}],"
                + "'unread':['restrained','extra-damage'],'unsupported':'own-space'}"));
        assertThat(invented(CONE + "Failure: 10 (3d6) Fire damage, and the target takes 5 (1d10) Cold damage at the start of each "
                + "of its turns.", FIRE_10, COLD_5)).hasToString(json("{'section':'action','shape':'cone','sizeFt':30,"
                + "'onSuccess':'none','conditionalDamage':[1],'unread':['extra-damage']}"));
    }

    @Test
    void damageOnlySomeTargetsTakeIsNotDealtByTheSave() {
        // "If the creature has 100 Hit Points or fewer, it dies. It otherwise takes 24 ... plus 36 (8d8) Radiant damage."
        assertThat(seed("solar", "Slaying Bow")).hasToString(json("{'section':'action','shape':'single','rangeFt':600,"
                + "'onSuccess':'none','conditionalDamage':[0,1],'unread':['extra-damage'],'unsupported':'no-damage'}"));
        // "If the target has 20 Hit Points or fewer, ... Otherwise, the target takes 18 (4d8) Psychic damage."
        assertThat(seed("incubus", "Nightmare")).hasToString(json("{'section':'bonus-action','shape':'single','rangeFt':60,"
                + "'onSuccess':'none','conditionalDamage':[0],'unread':['unconscious','extra-damage'],'unsupported':'no-damage'}"));
    }

    @Test
    void damageUnderAHeadingThatSaysItIsOnlySometimesIsNotDealtByTheSave() {
        assertThat(invented(CONE + "First Failure: 10 (3d6) Fire damage. Second Failure: The target takes 5 (1d10) Cold damage.",
                FIRE_10, COLD_5)).hasToString(json("{'section':'action','shape':'cone','sizeFt':30,'onSuccess':'none',"
                + "'conditionalDamage':[1],'unread':['extra-damage']}"));
        assertThat(invented(CONE + FIRE + " Failure by 5 or More: The target also takes 5 (1d10) Cold damage.", FIRE_10, COLD_5))
                .hasToString(json("{'section':'action','shape':'cone','sizeFt':30,'onSuccess':'none','conditionalDamage':[1],"
                        + "'unread':['extra-damage']}"));
    }

    @Test
    void damageInAFailureOrSuccessClauseMustSayWhenLikeAnyOther() {
        assertStops(() -> invented(CONE + FIRE + " Failure or Success: The target takes 5 (1d10) Cold damage.", FIRE_10, COLD_5),
                "cannot tell when");
        assertThat(invented(CONE + FIRE + " Failure or Success: The target takes 5 (1d10) Cold damage at the start of each of "
                + "its turns.", FIRE_10, COLD_5).path("conditionalDamage")).hasToString("[1]");
    }

    @Test
    void damageWhoseOwnWordingDoesNotSayWhenStopsIt() {
        for (String failure : List.of(
                "The target takes 10 (3d6) Fire damage.",
                "The target takes 10 (3d6) Fire damage and repeats the save at the start of each of its turns.",
                "The target takes 10 (3d6) Fire damage and has the Poisoned condition; it repeats the save at the end of each of "
                        + "its turns.",
                "The target takes 10 (3d6) Fire damage immediately and again at the start of each of its turns.",
                "The target has the Prone condition and otherwise takes 10 (3d6) Fire damage.",
                "The target takes 10 (3d6) Fire damage at the start of the dragon's next turn.",
                "The target takes 10 (3d6) Fire damage at the start of every turn.",
                "The target takes 10 (3d6) Fire damage at the end of each of its turns.")) {
            assertStops(() -> invented(CONE + "Failure: " + failure, FIRE_10), "cannot tell when");
        }
        for (String more : List.of(
                "The target also takes 5 (1d10) Cold damage, otherwise it is unharmed.",
                "A target wearing metal armor also takes 5 (1d10) Cold damage and is otherwise unaffected.",
                "The target also takes 5 (1d10) Cold damage now and repeats the save at the end of each of its turns.",
                "It otherwise is unharmed and takes 5 (1d10) Cold damage.")) {
            assertStops(() -> invented(CONE + FIRE + " " + more, FIRE_10, COLD_5), "cannot tell when");
        }
        assertStops(() -> invented(CONE + "Failure: 10 (3d6) Fire damage, and 5 (1d10) Cold damage.", FIRE_10, COLD_5),
                "cannot tell when");
    }

    @Test
    void theSentenceWithTheDamageMustSayWhenNotTheOneBefore() {
        assertStops(() -> invented(CONE + FIRE + " At the start of each of its turns, the target repeats the save. It takes "
                + "5 (1d10) Cold damage on a failure.", FIRE_10, COLD_5), "cannot tell when");
        assertStops(() -> invented(CONE + FIRE + " Otherwise, the target is unharmed. It takes 5 (1d10) Cold damage.",
                FIRE_10, COLD_5), "cannot tell when");
        // The same damage in the sentence that says when is read.
        assertThat(invented(CONE + FIRE + " The target is set alight. At the start of each of its turns, it takes "
                + "5 (1d10) Cold damage.", FIRE_10, COLD_5).path("conditionalDamage")).hasToString("[1]");
    }

    @Test
    void anActionAgainstWhomTheMonsterHoldsReachesAsFarAsItsGrip() {
        // "one creature Grappled by the glabrezu", whose Pincer reaches 10 ft; "each creature Grappled by the otyugh".
        assertThat(seed("glabrezu", "Pummel")).hasToString(json(
                "{'section':'action','shape':'single','rangeFt':10,'onSuccess':'half','targetNeeds':'held-by-self'}"));
        assertThat(seed("otyugh", "Tentacle Slam")).hasToString(json("{'section':'action','shape':'emanation','sizeFt':10,"
                + "'onSuccess':'half','onFail':[{'conditions':['stunned'],'until':'start-of-source-turn'}],'targetNeeds':'held-by-self'}"));
        // "one creature within 30 feet that is Charmed or Grappled by the aboleth": it says how far itself, and nothing here charms.
        assertThat(seed("aboleth", "Consume Memories")).hasToString(json(
                "{'section':'action','shape':'single','rangeFt':30,'onSuccess':'half','targetNeeds':'held-by-self'}"));
        assertThat(targeting("one creature Grappled by the dragon").path("rangeFt").asInt()).isEqualTo(HOLD_REACH_FT);
        // Without an attack that takes hold there is nobody it could be about.
        assertStops(() -> SaveActionGrammar.read(DRAGON, BREATH, ACTION, "Dexterity Saving Throw: DC 17, one creature Grappled by the dragon. "
                + FIRE, List.of(FIRE_10), 0, NO_SCENE_SETTING), "none of its attacks takes hold");
    }

    /** "Each creature that isn't currently affected by this breath in a 60-foot Cone": by this breath, and by no other. */
    @Test
    void anActionThatPassesOverWhoIsUnderItSaysSo() {
        assertThat(seed("adult-gold-dragon", "Weakening Breath")).hasToString(json("{'section':'action','shape':'cone','sizeFt':60,"
                + "'onSuccess':'none','onFail':[{'repeat':true,'penalties':{'strength':'disadvantage','damage':'1d6'},'until':'minute'}],"
                + "'targetNeeds':'not-under-it'}"));
        assertStops(() -> targeting("each creature that isn't currently affected by that breath in a 60-foot Cone"), "every word about who");
        assertStops(() -> targeting("one creature that isn't currently affected by this breath in a 60-foot Cone"), "every word about who");
    }

    /** What says more about them, or names another holder, is not read; nor is what the monster has swallowed. */
    @Test
    void anActionAgainstAGrappledOrSwallowedCreatureOfAnotherKindIsNotPlayed() {
        assertThat(unsupported(seed("kraken", "Swallow"))).isEqualTo(GRAPPLED);
        for (String targets : List.of("each creature swallowed by the dragon", "one creature Grappled by the lich",
                "one creature Grappled by the dragon that has the Prone condition", "each creature within 5 feet of a creature Grappled by the dragon")) {
            ObjectNode entry = targeting(targets);
            assertThat(unsupported(entry)).as(targets).isEqualTo(GRAPPLED);
            assertThat(entry.has(SaveActionsReader.TARGET_NEEDS)).as(targets).isFalse();
        }
    }

    @Test
    void anActionInTheMonstersOwnOrDestinationSpaceIsNotPlayed() {
        // "one Medium or smaller creature in the elemental's space"
        assertThat(seed("air-elemental", "Whirlwind")).hasToString(json("{'section':'action','onSuccess':'half',"
                + "'onFail':[{'move':{'way':'away','ft':20},'conditions':['prone']}],'unsupported':'own-space'}"));
        // "Each creature whose space the centaur enters is targeted once by the following effect", before a save with no targets.
        assertThat(unsupported(seed("centaur-trooper", "Trampling Charge"))).isEqualTo(OWN_SPACE);
        // "each creature whose space the cube enters for the first time during this move"
        assertThat(unsupported(seed("gelatinous-cube", "Engulf"))).isEqualTo(OWN_SPACE);
    }

    /** "The mephit explodes when it dies." Those very words, of a trait, and of the monster itself. */
    @Test
    void whatHappensWhenTheMonsterDiesIsPlayed() {
        assertThat(seed("magma-mephit", "Death Burst")).hasToString(json(
                "{'section':'trait','shape':'emanation','sizeFt':5,'onSuccess':'half','onDeath':true}"));
        String burst = " Constitution Saving Throw: DC 17, each creature in a 10-foot Emanation originating from the dragon. " + FIRE;
        assertThat(invented("trait", "The dragon explodes when it dies." + burst, FIRE_10).path("onDeath").asBoolean()).isTrue();
        assertThat(unsupported(invented("trait", "The dragon's egg cracks when it dies." + burst, FIRE_10))).isEqualTo(TRIGGER);
        assertThat(unsupported(invented("action", "The dragon explodes when it dies." + burst, FIRE_10))).isEqualTo(TRIGGER);
    }

    @Test
    void anActionSetOffBySomethingIsNotPlayed() {
        // "Trigger: The giant is hit by a ranged attack roll ..."
        assertThat(seed("stone-giant", "Deflect Missile")).hasToString(json(
                "{'section':'reaction','shape':'single','rangeFt':60,'onSuccess':'none','unsupported':'trigger'}"));
        assertThat(unsupported(invented("trait", "Constitution Saving Throw: DC 17, any creature that starts its turn in a 10-foot "
                + "Emanation originating from the brazier. " + FIRE, FIRE_10))).isEqualTo(TRIGGER);
    }

    /** "Any creature that starts its turn in a 5-foot Emanation originating from the ghast": in those words, of a trait, around the monster itself. */
    @Test
    void anAuraThatATurnStartsInIsPlayed() {
        String failure = "'onSuccess':'none','immuneOnSuccess':true,'onFail':[{'conditions':['%s'],'until':'start-of-target-turn'}],'aura':'always'";
        assertThat(seed("ghast", "Stench")).hasToString(json("{'section':'trait','shape':'emanation','sizeFt':5," + failure.formatted("poisoned") + "}"));
        assertThat(seed("sea-hag", "Vile Appearance")).hasToString(json("{'section':'trait','shape':'emanation','sizeFt':30,"
                + failure.formatted("frightened") + ",'targetNeeds':'beast-or-humanoid-that-sees'}"));
        String around = "Constitution Saving Throw: DC 17, any creature that starts its turn in a 10-foot Emanation originating from the dragon. ";
        assertThat(invented("trait", around + FIRE, FIRE_10)).hasToString(json(
                "{'section':'trait','shape':'emanation','sizeFt':10,'onSuccess':'none','aura':'always'}"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "Constitution Saving Throw: DC 17, any creature that starts its turn in a 10-foot Emanation originating from the brazier. ",
        "Constitution Saving Throw: DC 17, any creature that enters or starts its turn in a 10-foot Emanation originating from the dragon. ",
        "Constitution Saving Throw: DC 17, any creature that starts its turn in a 10-foot Emanation originating from the dragon while asleep. ",
        "While it burns, the dragon smoulders. Constitution Saving Throw: DC 17, any creature that starts its turn in a 10-foot Emanation originating from the dragon. ",
        "The dragon emanates an aura in a 20-foot Emanation. Wisdom Saving Throw: DC 17, any enemy that starts its turn in the aura. ",
        "Wisdom Saving Throw: DC 17, any enemy that starts its turn in the aura. ",
        "Wisdom Saving Throw: DC 17, any Elf that starts its turn within 30 feet of the dragon and can see the dragon's true form. "})
    void anAuraInOtherWordsIsNotGuessed(String opening) {
        ObjectNode read = invented("trait", opening + FIRE, FIRE_10);
        assertThat(unsupported(read)).isNotNull();
        assertThat(read.has("aura")).isFalse();
    }

    @Test
    void onlyATraitIsAnAura() {
        String around = "Constitution Saving Throw: DC 17, any creature that starts its turn in a 10-foot Emanation originating from the dragon. ";
        assertThat(unsupported(invented("action", around + FIRE, FIRE_10))).isEqualTo(TRIGGER);
    }

    @Test
    void anActionThatNeedsTheTargetInAStateOtherThanProneIsNotPlayed() {
        // "one creature within 5 feet that has the Prone condition"
        assertThat(seed("elephant", "Trample")).hasToString(json("{'section':'bonus-action','shape':'single','rangeFt':5,"
                + "'onSuccess':'half','targetNeeds':'prone'}"));
        assertThat(unsupported(targeting("each creature in a 30-foot Cone that has the Prone condition"))).isEqualTo(TARGET_CONDITION);
        // "... that is willing or that has the Grappled, Incapacitated, or Restrained condition"
        assertThat(unsupported(seed("vampire-vampire", "Bite"))).isEqualTo(TARGET_CONDITION);
        // "one creature Charmed by the succubus within 5 feet"
        assertThat(unsupported(seed("succubus", "Draining Kiss"))).isEqualTo(TARGET_CONDITION);
        assertThat(unsupported(targeting("one creature the dragon can see within 5 feet that has 0 Hit Points")))
                .isEqualTo(TARGET_CONDITION);
        for (String condition : List.of("Blinded", "Charmed", "Deafened", "Frightened", "Grappled", "Incapacitated", "Invisible",
                "Paralyzed", "Petrified", "Poisoned", "Prone", "Restrained", "Stunned", "Unconscious")) {
            assertThat(unsupported(targeting("one " + condition + " creature the dragon can see within 30 feet"))).as(condition)
                    .isEqualTo(TARGET_CONDITION);
            assertThat(unsupported(targeting("one creature " + condition + " by the dragon within 5 feet"))).as(condition)
                    .isEqualTo(condition.equals("Grappled") ? GRAPPLED : TARGET_CONDITION);
        }
    }

    @Test
    void anActionThatMovesTheMonsterFirstIsNotPlayed() {
        // "The solar teleports up to 60 feet to an unoccupied space it can see."
        assertThat(seed("solar", "Radiant Teleport")).hasToString(json("{'section':'legendary-action','shape':'emanation',"
                + "'sizeFt':10,'onSuccess':'half','unsupported':'preamble'}"));
        for (String opening : List.of("The dragon moves up to half its Speed.", "The dragon teleports up to 30 feet.",
                "The dragon spends 5 feet of movement to jump to a space within 15 feet.")) {
            assertThat(unsupported(invented(opening + " " + FIRE_CONE, FIRE_10))).as(opening).isEqualTo(PREAMBLE);
        }
    }

    @Test
    void theFirstReasonInTheContractsOrderWins() {
        // no-damage before grappled: "one creature Grappled by the remorhaz", and swallowing deals none at once.
        assertThat(unsupported(seed("remorhaz", "Swallow"))).isEqualTo("no-damage");
        // Once all of what a failure does is read, that it deals no damage is no reason: "one creature Grappled by the chuul".
        assertThat(unsupported(seed("chuul", "Paralyzing Tentacles"))).isNull();
        // grappled before own-space: a creature "Grappled by it" is thrown at "each creature in the destination space".
        assertThat(unsupported(seed("kraken", "Fling"))).isEqualTo(GRAPPLED);
        // grappled before target-condition
        assertThat(unsupported(targeting("one creature within 30 feet that is Charmed or Grappled by the lich"))).isEqualTo(GRAPPLED);
        // own-space before trigger
        assertThat(unsupported(invented("trait", "The dragon explodes when it dies. Dexterity Saving Throw: DC 17, each creature "
                + "in the dragon's space. " + FIRE, FIRE_10))).isEqualTo(OWN_SPACE);
        // own-space before preamble: "to jump to a space ...", onto "each creature in the bulette's destination space".
        assertThat(unsupported(seed("bulette", "Deadly Leap"))).isEqualTo(OWN_SPACE);
        // trigger before target-condition
        assertThat(unsupported(invented("trait", "Dexterity Saving Throw: DC 17, any creature that starts its turn within 5 feet "
                + "of the dragon that has the Prone condition. " + FIRE, FIRE_10))).isEqualTo(TRIGGER);
        // target-condition before preamble
        assertThat(unsupported(invented("The dragon teleports up to 30 feet. Dexterity Saving Throw: DC 17, one creature within "
                + "5 feet that has the Poisoned condition. " + FIRE, FIRE_10))).isEqualTo(TARGET_CONDITION);
        // ... and before an opening that is not read, for a target in a state that is
        assertThat(unsupported(invented("The dragon teleports up to 30 feet. Dexterity Saving Throw: DC 17, one creature within "
                + "5 feet that has the Prone condition. " + FIRE, FIRE_10))).isEqualTo(PREAMBLE);
    }

    // ---- what a success does -------------------------------------------------------------------

    @Test
    void aSuccessHalvesTheDamageOrTakesNone() {
        for (String half : List.of(" Success: Half damage.", " Success: Half damage only.", " Success: Half damage",
                " Success:Half damage.")) {
            assertThat(invented(FIRE_CONE + half, FIRE_10)).as(half)
                    .hasToString(json("{'section':'action','shape':'cone','sizeFt':30,'onSuccess':'half'}"));
        }
        assertThat(invented(FIRE_CONE, FIRE_10)).hasToString(json(PLAIN_CONE));
    }

    @Test
    void whatASuccessDoesBesidesHalvingTheDamageIsARider() {
        ObjectNode pushed = invented(FIRE_CONE + " Success: Half damage, and the target is pushed 5 feet straight away from the "
                + "dragon.", FIRE_10);
        assertThat(pushed).hasToString(json(
                "{'section':'action','shape':'cone','sizeFt':30,'onSuccess':'half','unread':['forced-movement']}"));
        // "Success: The chain disappears." says nothing here, once the overrides call the opening sentence scene-setting.
        assertThat(seed("chain-devil", "Conjure Infernal Chain", opening -> true)).hasToString(json(
                "{'section':'action','shape':'single','rangeFt':60,'onSuccess':'none',"
                        + "'onFail':[{'conditions':['restrained'],'until':'end-of-source-turn'},{'move':{'way':'toward','ft':30}}]}"));
    }

    @Test
    void aSuccessThatSpeaksOfDamageOrHalvesInAnyOtherWayStopsIt() {
        for (String success : List.of("Half as much damage.", "The target takes half damage.", "half damage.", "Half the damage.",
                "Halved damage.", "Quarter damage.", "No damage.", "Half Damage.", "HALF DAMAGE.",
                "The target takes half as much damage and isn't pushed.", "The target is pushed half as far.",
                "Half damage. The damage can't be reduced further.")) {
            assertStops(() -> invented(FIRE_CONE + " Success: " + success, FIRE_10), "what a success against");
        }
        assertStops(() -> invented(FIRE_CONE + " Success: Half damage, and the target takes 5 (1d10) Cold damage at the start of "
                + "each of its turns.", FIRE_10, COLD_5), "what a success against");
    }

    @Test
    void halfDamageMustEndTheSentenceOrGoOnWithAnd() {
        for (String success : List.of("Half damage; the target isn't pushed.", "Half damage and the target is pushed 5 feet.",
                "Half damage only if the target is prone.", "Half damage, or none if the target is prone.",
                "Half damage (rounded up).")) {
            assertStops(() -> invented(FIRE_CONE + " Success: " + success, FIRE_10), "goes on");
        }
        assertStops(() -> invented(CONE + "Failure: The target has the Prone condition. Success: Half damage."), "halves damage");
    }

    @Test
    void theDamageOfAFailureMustEndTheSentenceOrGoOnWithAnd() {
        for (String failure : List.of(
                "10 (3d6) Fire damage if the target is wearing metal armor.", "10 (3d6) Fire damage and the target is pushed 5 feet.",
                "10 (3d6) Fire damage, or 5 if the target is prone.", "10 (3d6) Fire damage (or half as much against a Construct).",
                "10 (3d6) Fire damage; the target is pushed.", "10 (3d6) Fire damage at the start of each of its turns.",
                "10 (3d6) Fire damage and 5 (1d10) Cold damage.")) {
            assertStops(() -> invented(CONE + "Failure: " + failure, FIRE_10, COLD_5), "goes on");
        }
        assertThat(invented(CONE + "Failure: 10 (3d6) Fire damage", FIRE_10)).hasToString(json(PLAIN_CONE));
        assertThat(invented(CONE + "Failure: 10 Fire damage.", FIRE_10)).hasToString(json(PLAIN_CONE));
        assertThat(invented(CONE + "Failure: 10 (3d6) Fire damage plus 5 (1d10) Cold damage.", FIRE_10, COLD_5))
                .hasToString(json(PLAIN_CONE));
        assertThat(invented(CONE + "Failure: 10 (3d6) Fire damage, and the target has the Prone condition.", FIRE_10)).hasToString(json(
                "{'section':'action','shape':'cone','sizeFt':30,'onSuccess':'none','onFail':[{'conditions':['prone']}]}"));
    }

    // ---- clause headings -----------------------------------------------------------------------

    @Test
    void aHeadingItDoesNotKnowStopsIt() {
        for (String clause : List.of("Sucess: Half damage.", "Succes: The target is pushed 5 feet.", "Sucess: The chain disappears.",
                "Success by 5 or More: No damage.", "Success by 5 or More: The target is unharmed. Success: Half damage.",
                "Third Failure: The target dies.", "Critical Failure: The target dies.", "Failure: 10 (3d6) Fire damage.")) {
            assertStops(() -> invented(FIRE_CONE + " " + clause, FIRE_10, FIRE_10), "not ones the grammar knows");
        }
        // A heading among the targets: the clauses the wrong way round.
        assertStops(() -> invented(CONE + "Success: Half damage. " + FIRE, FIRE_10), "not ones the grammar knows");
    }

    @Test
    void clausesInAnOrderTheSeedsDoNotHaveStopIt() {
        String pleased = " Failure or Success: The dragon is pleased.";
        for (String clauses : List.of(pleased + " Success: Half damage.", " Second Failure: The target dies. Success: Half damage.",
                " Failure by 5 or More: The target dies. Success: Half damage.",
                " Second Failure: The target dies. Failure by 5 or More: The target is dust.",
                " Failure by 5 or More: The target dies. Second Failure: The target is dust.")) {
            assertStops(() -> invented(FIRE_CONE + clauses, FIRE_10), "not ones the grammar knows");
        }
        assertStops(() -> invented(CONE + "First Failure: The target has the Prone condition."), "not ones the grammar knows");
        assertThat(unread(invented(FIRE_CONE + " Success: Half damage." + pleased, FIRE_10))).containsExactly("other");
    }

    // ---- the two facts the engine honours ------------------------------------------------------

    @Test
    void notBeingTakenAgainThisRoundIsAFactOfItsOwnAndNotARider() {
        // "... and the target's Speed is halved ... Failure or Success: The dragon can't take this action again until ..."
        assertThat(seed("adult-brass-dragon", "Scorching Sands")).hasToString(json("{'section':'legendary-action','shape':'single',"
                + "'rangeFt':120,'onSuccess':'none','oncePerRound':true,"
                + "'onFail':[{'until':'end-of-target-turn','speed':'halved'}]}"));
        // A row that deals no damage says it too.
        assertThat(seed("kraken", "Toxic Ink").path(SaveActionsReader.ONCE_PER_ROUND).asBoolean()).isTrue();
        assertThat(seed("young-red-dragon", "Fire Breath").has(SaveActionsReader.ONCE_PER_ROUND)).isFalse();
        // Told at the end of the failure clause.
        assertThat(invented(CONE + "Failure: 10 (3d6) Fire damage, and the target has the Blinded condition. The dragon can't take "
                + "this action again until the start of its next turn.", FIRE_10)).hasToString(json("{'section':'action',"
                + "'shape':'cone','sizeFt':30,'onSuccess':'none','oncePerRound':true,'unread':['blinded']}"));
    }

    @Test
    void notBeingTakenAgainToldInAnyOtherWayStopsIt() {
        for (String told : List.of(
                " Failure or Success: The dragon can't use this action again until the start of its next turn.",
                " Failure or Success: The dragon can't take this legendary action again until the start of its next turn.",
                " Failure or Success: This action can't be taken again until the start of the dragon's next turn.",
                " Failure or Success: The dragon cant take this action again until the start of its next turn.",
                " Failure or Success: The dragon can't take this action again until the start of its next turn",
                " Failure or Success: The dragon can't take this action again until the end of its next turn.",
                " Failure or Success: The lich can't take this action again until the start of its next turn.",
                " Failure or Success: The dragon can't take this action again this round.",
                " Failure or Success: The dragon can't take this action again before its next turn.",
                " The dragon can use this action only once per turn.",
                " The dragon can use this action once per round.")) {
            assertStops(() -> invented(FIRE_CONE + told, FIRE_10), "taking it again");
        }
        assertStops(() -> invented(CONE + "Failure: 10 (3d6) Fire damage, and the dragon can't take this action again until the "
                + "start of its next turn.", FIRE_10), "taking it again");
    }

    @Test
    void immunityAfterASuccessIsAFactOfItsOwnAndNotARider() {
        // "Success: The target is immune to this ghost's Horrific Visage for 24 hours."
        assertThat(seed("ghost", "Horrific Visage")).hasToString(json("{'section':'action','shape':'cone','sizeFt':60,"
                + "'onSuccess':'none','immuneOnSuccess':true,'onFail':[{'conditions':['frightened'],'until':'start-of-source-turn'}],"
                + "'targetNeeds':'not-undead'}"));
        // "... immune to this cloaker's Moan for the next 24 hours", and the pit fiend's "immune to this pit fiend's aura".
        assertThat(seed("cloaker", "Moan").path(SaveActionsReader.IMMUNE_ON_SUCCESS).asBoolean()).isTrue();
        assertThat(seed("pit-fiend", "Fear Aura").path(SaveActionsReader.IMMUNE_ON_SUCCESS).asBoolean()).isTrue();
        assertThat(seed("young-red-dragon", "Fire Breath").has(SaveActionsReader.IMMUNE_ON_SUCCESS)).isFalse();
        assertThat(invented(FIRE_CONE + " Success: Half damage. The target is immune to this dragon's Test Breath for 24 hours.",
                FIRE_10)).hasToString(json("{'section':'action','shape':'cone','sizeFt':30,'onSuccess':'half','immuneOnSuccess':true}"));
    }

    @Test
    void immunityToldInAnyOtherWayOrPlaceStopsIt() {
        String immune = "The target is immune to this dragon's Test Breath for 24 hours.";
        for (String told : List.of(
                " Failure or Success: " + immune,
                " " + immune,
                " The target is pushed, and the target is immune to this dragon's Test Breath for 24 hours.",
                " Success: The target is immune to this dragon's Test Breath for 1 hour.",
                " Success: The target is immune to this dragon's Frightful Presence for 24 hours.",
                " Success: The target is immune to this lich's Test Breath for 24 hours.",
                " Success: The target is Immune to this dragon's Test Breath for 24 hours.",
                " Success: " + immune + " " + immune)) {
            assertStops(() -> invented(FIRE_CONE + told, FIRE_10), "of immunity");
        }
        for (String told : List.of(" Success: The target can't be affected by this dragon's Test Breath for 24 hours.",
                " Success: The target is unaffected by this dragon's Test Breath for the next day.",
                " Success: Half damage, and the target is safe from this dragon's Test Breath for 24 hours.")) {
            assertStops(() -> invented(FIRE_CONE + told, FIRE_10), "what a success against");
        }
    }

    @Test
    void immunityAFailureAlsoGivesStopsItAndIsTranscribedByHand() {
        // The ghost's Possession: "... When the possession ends, ... and the target is immune to this ghost's Possession for
        // 24 hours. Success: The target is immune to this ghost's Possession for 24 hours."
        assertStops(() -> seed("ghost", "Possession"), "of immunity");
    }

    // ---- every mention of damage is read -------------------------------------------------------

    @Test
    void damageNamedInAWayThatIsNotKnownToDealNoneStopsIt() {
        for (String said : List.of(", and the target takes no damage if it is wearing metal armor.",
                " A target that is Bloodied takes no damage.", " This damage is doubled against a Humanoid.",
                " The target takes half as much damage if it is prone.", " The damage ignores Resistance.",
                " Failure or Success: The DAMAGE can't be reduced.")) {
            assertStops(() -> invented(CONE + "Failure: 10 (3d6) Fire damage" + (said.startsWith(",") ? "" : ".") + said, FIRE_10),
                    "says about damage");
        }
    }

    @Test
    void damageNamedAsAnEventAMeasureOrADefenceIsNotDamageDealt() {
        // "... for 1 minute, until it takes damage, or until it ends its turn with the nalfeshnee out of line of sight"
        assertThat(seed("nalfeshnee", "Horror Nimbus")).hasToString(json("{'section':'bonus-action','shape':'emanation',"
                + "'sizeFt':15,'onSuccess':'none','immuneOnSuccess':true,'unread':['frightened']}"));
        // "Failure or Success: Being underwater doesn't grant Resistance to this Fire damage."
        assertThat(seed("dragon-turtle", "Steam Breath")).hasToString(json(
                "{'section':'action','shape':'cone','sizeFt':60,'onSuccess':'half'}"));
        // "... the target's Hit Point maximum decreases by an amount equal to the damage taken"
        assertThat(unread(seed("wight", "Life Drain"))).containsExactly("max-hp");
        // "(AC 10; HP 5; Vulnerability to Fire damage; Immunity to Bludgeoning, Poison, and Psychic damage)"
        assertThat(unread(seed("ettercap", "Web Strand"))).containsExactly("restrained");
        // "... subtracts 3 (1d6) from its damage rolls"
        assertThat(unread(seed("adult-gold-dragon", "Weakening Breath"))).isEmpty();
        // "If the behir takes 30 damage or more on a single turn ..."; "A Humanoid reduced to 0 Hit Points by this damage ..."
        assertThat(unsupported(seed("behir", "Swallow"))).isEqualTo("no-damage");
        assertThat(unsupported(seed("vampire-vampire", "Bite"))).isEqualTo(TARGET_CONDITION);
    }

    @Test
    void wordsThatScaleRestrictOrRepeatTheDamageOfAFailureStopIt() {
        for (String said : List.of("A creature that succeeds on the save takes half as much.",
                "The target takes twice the amount if it is a Humanoid.", "The amount is doubled against a Restrained target.",
                "The amount is tripled against a Construct.", "Each target after the first takes 5 less.",
                "This effect repeats at the start of each of the dragon's turns for 1 minute.",
                "A target behind Total Cover is unaffected.", "Failure or Success: The target TAKES TWICE the amount if prone.")) {
            assertStops(() -> invented(FIRE_CONE + " " + said, FIRE_10), "how much or how often");
        }
        assertStops(() -> invented(FIRE_CONE + " Success: Half damage, and the effect repeats on its next turn.", FIRE_10),
                "how much or how often");
    }

    @Test
    void thoseWordsDecideNothingInARowThatDealsNoDamageOrInsideAnotherWord() {
        // "... the target repeats the save, ending the effect on itself on a success": no damage to repeat.
        assertThat(seed("doppelganger", "Unsettling Visage")).hasToString(json("{'section':'action','shape':'emanation',"
                + "'sizeFt':15,'onSuccess':'none','onFail':[{'conditions':['frightened'],'repeat':true,'until':'minute'}]}"));
        assertThat(invented(CONE + "Failure: 10 (3d6) Fire damage, and the target has the Poisoned condition and repeats the save at the end "
                + "of each of its turns, ending the effect on itself on a success.", FIRE_10).path(EffectsReader.UNREAD).isMissingNode()).isTrue();
        assertThat(unsupported(invented(CONE + "Failure: The target has the Prone condition and repeats the save."))).isEqualTo("no-damage");
        // "... unless the Humanoid is restored to life"; "... transported to a harmless demiplane".
        assertThat(unsupported(seed("wight", "Life Drain"))).isNull();
        assertThat(unsupported(seed("adult-gold-dragon", "Banish"))).isNull();
    }

    // ---- what else the action does -------------------------------------------------------------

    @Test
    void whatAFailureDoesBeyondItsDamageIsReadIntoEffects() {
        // "... and the target has the Stunned condition until the start of the otyugh's next turn"
        assertThat(seed("otyugh", "Tentacle Slam").path(SaveActionsReader.ON_FAIL))
                .hasToString(json("[{'conditions':['stunned'],'until':'start-of-source-turn'}]"));
        // "The target has the Grappled condition (escape DC 14), and it has the Restrained condition until the grapple ends."
        assertThat(seed("salamander", "Constrict").path(SaveActionsReader.ON_FAIL))
                .hasToString(json("[{'conditions':['grappled','restrained'],'escapeDc':14}]"));
        assertThat(unread(seed("salamander", "Constrict"))).isEmpty();
        assertThat(seed("young-red-dragon", "Fire Breath").has(SaveActionsReader.ON_FAIL)).isFalse();
    }

    @Test
    void aRiderIsWhatHappensToTheTargetNotAWordThatHappensToBeThere() {
        // "Disadvantage on saving throws to maintain Concentration": no saving throw is forced.
        assertThat(seed("adult-black-dragon", "Cloud of Insects")).hasToString(json("{'section':'legendary-action',"
                + "'shape':'single','rangeFt':120,'onSuccess':'none','oncePerRound':true,"
                + "'onFail':[{'until':'end-of-target-turn','penalties':{'concentration':'disadvantage'}}]}"));
        // "... the behir must succeed on a DC 14 Constitution saving throw ... or regurgitate the creature": the monster's own.
        assertThat(unread(seed("behir", "Swallow"))).doesNotContain("saving-throw");
        // "As an action, a creature within 5 feet of the elemental can pull a creature out of it": nobody is moved by the save.
        assertThat(unread(seed("water-elemental", "Whelm"))).doesNotContain("forced-movement");
        // "The target is pulled into the shambling mound's space": that is forced movement.
        assertThat(unread(seed("shambling-mound", "Engulf"))).contains("forced-movement");
    }

    @Test
    void failureOrSuccessTextIsARider() {
        // "Failure or Success: The target's Hit Point maximum decreases by an amount equal to the damage taken."
        assertThat(unread(seed("succubus", "Draining Kiss"))).containsExactly("max-hp");
        // "Failure or Success: If the balor dies outside the Abyss, it gains a new body instantly, ..."
        // which is no part of a fight in this arena.
        assertThat(unread(seed("balor", "Death Throes"))).isEmpty();
    }

    @Test
    void aSecondFailureIsTheSecondStageOfTheFirstAndAFailureByFiveOrMoreIsARider() {
        // "First Failure: ... the Restrained condition ... Second Failure: The target has the Petrified condition ..."
        assertThat(unread(seed("gorgon", "Petrifying Breath"))).isEmpty();
        assertThat(seed("gorgon", "Petrifying Breath").get("onFail"))
                .hasToString("[{\"conditions\":[\"restrained\"],\"then\":{\"conditions\":[\"petrified\"]}}]");
        // "If the medusa sees its reflection in the Cone, the medusa must make this save": there are no mirrors here.
        assertThat(unsupported(seed("medusa", "Petrifying Gaze"))).isNull();
        // "Failure: ... the Poisoned condition for 1 hour. Failure by 5 or More: ... also has the Unconscious condition ..."
        assertThat(unread(seed("pseudodragon", "Sting"))).containsExactly("poisoned", "unconscious");
    }

    // ---- what comes before the save ------------------------------------------------------------

    @Test
    void anOpeningTheOverridesCallSceneSettingDoesNotStopAnActionBeingPlayed() {
        // "The devil conjures a fiery chain to bind a creature."
        Predicate<String> listed = "The devil conjures a fiery chain to bind a creature."::equals;
        assertThat(unsupported(seed("chain-devil", "Conjure Infernal Chain", listed))).isNull();
        assertStops(() -> seed("chain-devil", "Conjure Infernal Chain"), "before its saving throw");
    }

    @Test
    void anOpeningItDoesNotKnowStopsIt() {
        for (String opening : List.of("The dragon inhales deeply.", "The dragon removes its mask.", "The dragon flies up 30 feet.",
                "The dragon charges its breath.", "The dragon leaps into the air.", "While Bloodied, the dragon breathes fire.",
                "The dragon expends a spell slot.", "The dragon moves the target 5 feet.")) {
            assertStops(() -> invented(opening + " " + FIRE_CONE, FIRE_10), "before its saving throw");
        }
    }

    @Test
    void aSentenceThatAimsAtAPointIsReadOnlyInFrontOfAnAreaCentredOnThatPoint() {
        String aims = "The dragon spits fire at a point it can see within 60 feet. ";
        assertThat(invented(aims + "Dexterity Saving Throw: DC 17, each creature in a 20-foot-radius Sphere centered on that "
                + "point. " + FIRE, FIRE_10))
                .hasToString(json("{'section':'action','shape':'sphere','sizeFt':20,'rangeFt':60,'onSuccess':'none'}"));
        assertStops(() -> invented(aims + FIRE_CONE, FIRE_10), "before its saving throw");
        assertStops(() -> invented("The lich spits fire at a point it can see within 60 feet. Dexterity Saving Throw: DC 17, each "
                + "creature in a 20-foot-radius Sphere centered on that point. " + FIRE, FIRE_10), "before its saving throw");
    }

    @Test
    void stopsRatherThanPlayATraitOrReactionWithNothingToSetItOff() {
        String aura = "Dexterity Saving Throw: DC 17, each creature in a 10-foot Emanation originating from the dragon. " + FIRE;
        assertStops(() -> invented("trait", aura, FIRE_10), "sets off");
        assertStops(() -> invented("reaction", aura, FIRE_10), "sets off");
        assertThat(unsupported(invented("bonus-action", aura, FIRE_10))).isNull();
        assertThat(unsupported(invented("legendary-action", aura, FIRE_10))).isNull();
    }

    @Test
    void aSectionASaveActionCannotBeInStopsIt() {
        for (String section : List.of("lair_action", "bonus_action", "banana", "")) {
            assertStops(() -> invented(section, FIRE_CONE, FIRE_10), "section");
        }
    }

    // ---- the save itself, and damage that does not line up --------------------------------------

    @Test
    void readsTheSaveItself() {
        assertThat(SaveActionGrammar.header("test", FIRE_CONE)).isEqualTo(new SaveActionGrammar.Header("Dexterity", 17));
        // "Trigger: ... Response(dash)Wisdom Saving Throw: DC 15, the triggering creature."
        Row gaze = SEED.get("chain-devil").stream().filter(r -> r.name().equals("Unnerving Gaze")).findFirst().orElseThrow();
        assertThat(SaveActionGrammar.header("test", gaze.text())).isEqualTo(new SaveActionGrammar.Header("Wisdom", 15));
        assertThat(gaze.save()).isEqualTo(new SaveActionGrammar.Header("Wisdom", 15));
    }

    @Test
    void stopsWithoutASaveOrAFailureClause() {
        assertStops(() -> invented("The dragon exhales fire in a 30-foot Cone."), "cannot find one saving throw");
        assertStops(() -> invented(CONE + "Success: Half damage."), "its failure clause");
        assertStops(() -> invented(FIRE_CONE + " Constitution Saving Throw: DC 12, the same creatures. " + FIRE, FIRE_10, FIRE_10),
                "one saving throw");
        assertStops(() -> invented(FIRE_CONE, FIRE_10, FIRE_10), DRAGON + " / " + BREATH);
    }

    @Test
    void stopsWhenTheDamageDoesNotLineUpWithTheSeed() {
        // another amount, another type, a row the text does not state, an amount the seed does not hold
        assertStops(() -> invented(FIRE_CONE, new Damage(11, "Fire")), "does not match its seed rows");
        assertStops(() -> invented(FIRE_CONE, new Damage(10, "Cold")), "does not match its seed rows");
        assertStops(() -> invented(FIRE_CONE, FIRE_10, COLD_5), "not all in its text");
        assertStops(() -> invented(FIRE_CONE), "does not match its seed rows");
    }

    @Test
    void stopsOnDamageWithoutAType() {
        // The half-dragon's breath, "28 (8d6) damage of the type chosen for the Draconic Origin trait": transcribed by hand.
        assertStops(() -> seed("half-dragon", "Dragon\u2019s Breath"), "cannot read the damage");
        assertStops(() -> invented(CONE + "Failure: 10 (3d6) fire damage.", FIRE_10), "cannot read the damage");
    }
}
