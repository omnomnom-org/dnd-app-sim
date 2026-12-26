package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.ExtraDamage;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SelfSpell;
import org.omnomnom.dnd.sim.domain.combat.SpellMark;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterSpellCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterSpellCatalog.Casting;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterSpellCatalog.Played;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.grid.Area;

/**
 * The spells that monsters are played with, held to the texts of the seed. The text and the entry are each put into the same words
 * ({@link Facts}): the text by looking for the turns of phrase that the spells share, the entry by asking the engine's records.
 * They have to say the same at the spell's own level and above it, so a digit that is wrong in an entry fails here.
 */
class MonsterSpellCatalogTest {

    private static final int DC = 17;
    private static final int BONUS = 9;
    private static final SaveAction.Usage AT_WILL = new SaveAction.Usage.AtWill();
    private static final Map<String, Seed> SEED = new TreeMap<>();
    private static final Map<Ability, String> IN_FULL = Map.of(Ability.DEX, "dexterity", Ability.CON, "constitution", Ability.WIS, "wisdom");

    /** A row of the seed's spells. */
    private record Seed(int level, String range, String duration, boolean concentration, String text, String higher) {}

    @BeforeAll
    static void readTheSeed() throws SQLException {
        String sql = "SELECT spellLevel, spellRange, spellDuration, spellConcentration, spellDescription, spellHigherLevel "
                + "FROM Spell WHERE spellName = ?";
        try (Connection c = SeedDatabase.open(); PreparedStatement ps = c.prepareStatement(sql)) {
            for (String name : MonsterSpellCatalog.names()) {
                ps.setString(1, name);
                try (ResultSet rs = ps.executeQuery()) {
                    assertThat(rs.next()).as(name).isTrue();
                    SEED.put(name, seed(rs));
                }
            }
        }
    }

    /** What a higher level adds stands in a column of its own, but for Shatter, where it is the end of the text. */
    private static Seed seed(ResultSet rs) throws SQLException {
        String[] parts = rs.getString("spellDescription").split(" Using a Higher-Level Spell Slot\\. ");
        String inItsText = parts.length > 1 ? parts[1] : "";
        return new Seed(rs.getInt("spellLevel"), rs.getString("spellRange"), rs.getString("spellDuration"), rs.getBoolean("spellConcentration"),
                parts[0], Optional.ofNullable(rs.getString("spellHigherLevel")).orElse(inItsText));
    }

    /**
     * What a spell does, in words.
     *
     * @param asks the attack rolls it makes, and the ability that is saved with, in that order
     * @param damage each die that is rolled, with its type, "later" for the end of the target's next turn
     * @param half what half of the damage is dealt on; empty for nothing
     * @param covers its area, or how many creatures it goes at
     * @param leaves what it leaves on a creature, and how that ends
     * @param held for how long the caster has to concentrate on it; null for a spell that asks for no concentration
     */
    private record Facts(String range, List<String> asks, List<String> damage, String half, String covers, List<String> leaves, String held) {}

    // ---- the text ------------------------------------------------------------------------------

    private static final Pattern DAMAGE = Pattern.compile("(\\d{1,2})d(\\d{1,2}) (\\w{1,12}) damage( at the end of its next turn)?");
    private static final Pattern MORE = Pattern.compile("(.*) increases? by (\\d+)d(\\d+) for each spell slot level above (\\d+)\\.");
    private static final Pattern ONE_MORE =
            Pattern.compile("You (?:can (?:affect|target)|create) one additional (creature|ray) for each spell slot level above (\\d+)\\.");
    private static final Pattern SAVE = Pattern.compile("(Strength|Dexterity|Constitution|Intelligence|Wisdom|Charisma) saving throw");
    private static final Pattern RADIUS =
            Pattern.compile("(\\d{1,3})-foot-radius(?:, 40-foot-?high)? (?:Sphere|Cylinder)|each creature within (\\d{1,3}) feet of it");
    private static final Pattern CONE = Pattern.compile("(\\d{1,3})-foot Cone");

    /** Turns of phrase and what they are in the words of {@link Facts#leaves}. */
    private static final Map<String, String> LEAVES = new TreeMap<>(Map.of(
            "has the Invisible condition until the spell ends", "invisible",
            "makes an attack roll, deals damage, or casts a spell", "until its own deed",
            "have the Frightened condition for the duration", "frightened",
            "takes the Dash action and moves away from you by the safest route on each of its turns", "flees",
            "have the Paralyzed condition for the duration", "paralyzed",
            "At the end of each of its turns, the target repeats the save, ending the spell on itself on a success", "repeats the save",
            "follow the command on its next turn", "obeys on its next turn",
            "Grovel. The target has the Prone condition and then ends its turn", "falls Prone and ends its turn",
            "the next attack roll made against it before the end of your next turn has Advantage", "the next attack at it has Advantage"));

    private static Facts ofTheText(String name, int level) {
        Seed seed = SEED.get(name);
        int above = level - seed.level();
        List<String> asks = new ArrayList<>();
        if (seed.text().contains("Make a ranged spell attack")) {
            asks.add("attack x" + ((seed.text().contains("three fiery rays") ? 3 : 1) + above * more(seed, "ray")));
        }
        SAVE.matcher(seed.text()).results().map(m -> m.group(1).toLowerCase(Locale.ROOT)).distinct().forEach(asks::add);
        List<String> damage = new ArrayList<>();
        Matcher dice = DAMAGE.matcher(seed.text());
        while (dice.find()) {
            boolean later = dice.group(4) != null;
            int count = Integer.parseInt(dice.group(1)) + above * more(seed, dice.group(3), later, Integer.parseInt(dice.group(2)));
            damage.add(count + "d" + dice.group(2) + " " + dice.group(3).toLowerCase(Locale.ROOT) + (later ? " later" : ""));
        }
        return new Facts(seed.range(), asks, damage, half(seed.text()), covers(seed, above),
                LEAVES.entrySet().stream().filter(e -> seed.text().contains(e.getKey())).map(Map.Entry::getValue).sorted().toList(),
                seed.concentration() ? seed.duration() : null);
    }

    private static String half(String text) {
        if (text.contains("On a miss, the arrow splashes the target with acid for half as much of the initial damage only")) {
            return "miss";
        }
        boolean onASuccess = text.contains("half as much damage on a successful one")
                || text.contains("On a successful save, a creature takes half the initial damage only");
        return onASuccess ? "success" : "";
    }

    private static String covers(Seed seed, int above) {
        Matcher radius = RADIUS.matcher(seed.text());
        Matcher cone = CONE.matcher(seed.text());
        if (radius.find()) {
            return "radius " + radius.group(radius.group(1) != null ? 1 : 2);
        }
        return cone.find() ? "cone " + cone.group(1) : "creatures " + (1 + above * more(seed, "creature"));
    }

    /** How many creatures or rays more a level adds. */
    private static int more(Seed seed, String what) {
        Matcher m = ONE_MORE.matcher(seed.higher());
        boolean grows = m.matches() && m.group(1).equals(what);
        assertThat(!grows || Integer.parseInt(m.group(2)) == seed.level()).isTrue();
        return grows ? 1 : 0;
    }

    /** How many dice more a level adds to the damage of that type: "The Cold damage", "The damage (both initial and later)", "The damage". */
    private static int more(Seed seed, String type, boolean later, int sides) {
        Matcher m = MORE.matcher(seed.higher());
        if (!m.matches()) {
            return 0;
        }
        String subject = m.group(1);
        boolean all = subject.equals("The damage") || subject.equals("The damage (both initial and later)");
        boolean grows = all || subject.contains("The " + type + " damage") || subject.contains("the " + type + " damage")
                || subject.equals("The initial damage") && !later;
        assertThat(!grows || Integer.parseInt(m.group(3)) == sides && Integer.parseInt(m.group(4)) == seed.level()).as(seed.higher()).isTrue();
        return grows ? Integer.parseInt(m.group(2)) : 0;
    }

    // ---- the entry -----------------------------------------------------------------------------

    private static Facts ofTheEntry(String name, int level) {
        return switch (MonsterSpellCatalog.of(name, new Casting(level, DC, BONUS, AT_WILL)).orElseThrow()) {
            case Played.Attack(AttackProfile attack) -> ofAttack(attack);
            case Played.Saved(SaveAction action) -> ofAction(action);
            case Played.OnItself(SelfSpell(var self, var mark, var effect)) ->
                    new Facts("Touch", List.of(), List.of(), "", "creatures 1", leaves(List.of(effect)), held(mark, List.of(effect)));
        };
    }

    private static Facts ofAttack(AttackProfile attack) {
        AttackProfile.Casting casting = attack.casting();
        SaveAction burst = casting.burst();
        List<String> asks = new ArrayList<>(List.of("attack x" + casting.rolls()));
        List<String> damage = new ArrayList<>(
                damage(new ExtraDamage(attack.damage(), attack.damageType()), attack.extraDamage(), casting.mark()));
        String covers = "creatures 1";
        if (burst != null) {
            Facts then = ofAction(burst);
            assertThat(then.range()).isEqualTo(attack.rangeFt() + " feet");
            asks.addAll(then.asks());
            damage.addAll(then.damage());
            covers = then.covers();
            assertThat(then.half()).isEmpty();
        }
        assertThat(attack.attackBonus()).isEqualTo(BONUS);
        return new Facts(attack.rangeFt() + " feet", asks, damage, casting.halfOnMiss() ? "miss" : "", covers,
                leaves(attack.onHit()), held(casting.mark(), attack.onHit()));
    }

    private static Facts ofAction(SaveAction action) {
        assertThat(action.dc()).isEqualTo(DC);
        String range = switch (action.area()) {
            case Area.Sphere sphere -> sphere.rangeFt() + " feet";
            case Area.Single single -> single.rangeFt() + " feet";
            default -> "Self";
        };
        String covers = switch (action.area()) {
            case Area.Sphere sphere -> "radius " + sphere.radiusFt();
            case Area.Cone cone -> "cone " + cone.lengthFt();
            case Area.Single single -> "creatures " + single.creatures();
            default -> "another area";
        };
        return new Facts(range, List.of(IN_FULL.get(action.save())),
                damage(action.damage() == null ? null : new ExtraDamage(action.damage(), action.damageType()), action.extraDamage(), action.spell()),
                action.halfOnSuccess() ? "success" : "", covers, leaves(action.onFail()), held(action.spell(), action.onFail()));
    }

    private static List<String> damage(ExtraDamage main, List<ExtraDamage> more, SpellMark mark) {
        List<String> now = Stream.concat(Stream.ofNullable(main), more.stream()).map(MonsterSpellCatalogTest::words).toList();
        return Stream.concat(now.stream(), Stream.ofNullable(mark.later()).map(later -> words(later) + " later")).toList();
    }

    private static String words(ExtraDamage damage) {
        assertThat(damage.damage().bonus()).isZero();
        return damage.damage().count() + "d" + damage.damage().sides() + " " + damage.type().code();
    }

    private static List<String> leaves(List<Rider> riders) {
        List<String> out = new ArrayList<>();
        for (Rider rider : riders) {
            rider.conditions().stream().map(Condition::code).forEach(out::add);
            if (rider.repeatSave() != null) {
                assertThat(rider.repeatSave().dc()).isEqualTo(DC);
                out.add("repeats the save");
            }
            out.addAll(limits(rider));
        }
        return out.stream().sorted().toList();
    }

    private static List<String> limits(Rider rider) {
        Limits limits = rider.limits();
        List<String> out = new ArrayList<>();
        if (limits.endedBy().contains(Limits.EndedBy.OWN_DEED)) {
            out.add("until its own deed");
        }
        switch (limits.compulsion()) {
            case FLIGHT -> out.add("flees");
            case GROVEL -> out.addAll(rider.until() == Rider.Until.END_OF_TARGET_TURN
                    ? List.of("obeys on its next turn", "falls Prone and ends its turn") : List.of("obeys for too long"));
            case NONE -> { /* nothing to say */ }
        }
        if (limits.nextAttack() == Limits.NextAttack.AGAINST_IT_WITH_ADVANTAGE) {
            out.add(rider.until() == Rider.Until.END_OF_SOURCE_TURN ? "the next attack at it has Advantage" : "Advantage for too long");
        }
        return out;
    }

    /** "Up to 1 hour" is more than a fight lasts. */
    private static String held(SpellMark mark, List<Rider> riders) {
        if (!mark.concentration()) {
            return null;
        }
        return riders.getFirst().until() == Rider.Until.MINUTE ? "up to 1 minute" : "up to 1 hour";
    }

    // ---- the two agree --------------------------------------------------------------------------

    static Stream<String> spells() {
        return MonsterSpellCatalog.names().stream();
    }

    @ParameterizedTest
    @MethodSource("spells")
    void anEntrySaysWhatTheTextSaysAtEveryLevel(String name) {
        int own = SEED.get(name).level();
        for (int level : List.of(own, own + 1, own + 3)) {
            assertThat(ofTheEntry(name, level)).as("%s at level %d", name, level).isEqualTo(asPlayed(name, ofTheText(name, level)));
        }
    }

    /**
     * Two spells depart from their text, and say so. What Mind Spike holds is where its target is, which has nothing to act on: it is
     * played without concentration. Invisibility at a higher level is for more creatures: a monster casts it on itself alone.
     */
    private static Facts asPlayed(String name, Facts text) {
        return switch (name) {
            case "Mind Spike" -> new Facts(text.range(), text.asks(), text.damage(), text.half(), text.covers(), text.leaves(), null);
            case "Invisibility" -> new Facts(text.range(), text.asks(), text.damage(), text.half(), "creatures 1", text.leaves(), text.held());
            default -> text;
        };
    }

    /** So that neither stays an exception when the text no longer asks for one. */
    @Test
    void theTwoDeparturesAreThere() {
        assertThat(ofTheText("Mind Spike", 2).held()).isEqualTo("up to 1 hour");
        assertThat(ofTheText("Invisibility", 3).covers()).isEqualTo("creatures 2");
    }

    @Test
    void theSpellsArePlayedUnderTheirOwnNamesAndMarkedWithTheirLevel() {
        for (String name : MonsterSpellCatalog.names()) {
            int level = SEED.get(name).level() + 2;
            Played played = MonsterSpellCatalog.of(name, new Casting(level, DC, BONUS, new SaveAction.Usage.PerDay(1))).orElseThrow();
            String as = switch (played) {
                case Played.Attack(AttackProfile attack) -> attack.name() + " " + attack.casting().mark().level();
                case Played.Saved(SaveAction action) -> action.name() + " " + action.spell().level();
                case Played.OnItself(SelfSpell spell) -> spell.name() + " " + spell.mark().level();
            };
            assertThat(as).isEqualTo(name + " " + level);
            if (played instanceof Played.Saved(SaveAction action)) {
                assertThat(action.usage()).isEqualTo(new SaveAction.Usage.PerDay(1));
                assertThat(action.cost()).isEqualTo(SaveAction.Cost.ACTION);
            }
        }
    }

    @Test
    void theFourteenSpellsOfTheDragonsAreThere() {
        assertThat(MonsterSpellCatalog.names()).containsExactly(
                "Acid Arrow", "Command", "Fear", "Fireball", "Flame Strike", "Guiding Bolt", "Hold Monster", "Ice Knife", "Ice Storm",
                "Invisibility", "Mind Spike", "Scorching Ray", "Shatter", "Vitriolic Sphere");
    }

    @Test
    void whatCannotBeCastIsNoEntry() {
        Set<String> withAnAttackRoll = Set.of("Acid Arrow", "Guiding Bolt", "Ice Knife", "Scorching Ray");
        Casting noBonus = new Casting(5, DC, null, AT_WILL);
        assertThat(MonsterSpellCatalog.names().stream().filter(name -> MonsterSpellCatalog.of(name, noBonus).isEmpty()))
                .containsExactlyInAnyOrderElementsOf(withAnAttackRoll);
        assertThat(MonsterSpellCatalog.of("Wish", new Casting(9, DC, BONUS, AT_WILL))).isEmpty();
        Casting tooLow = new Casting(2, DC, BONUS, AT_WILL);
        assertThatThrownBy(() -> MonsterSpellCatalog.of("Fireball", tooLow))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("level 3").hasMessageContaining("at 2");
    }
}
