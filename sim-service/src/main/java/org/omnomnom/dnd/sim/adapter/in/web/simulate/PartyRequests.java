package org.omnomnom.dnd.sim.adapter.in.web.simulate;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.application.content.ContentCatalogs;
import org.omnomnom.dnd.sim.application.encounter.PartyMemberSpec;
import org.omnomnom.dnd.sim.application.error.SimException.FieldError;
import org.omnomnom.dnd.sim.application.evaluation.GenomeInput;
import org.omnomnom.dnd.sim.domain.content.build.FightingStyle;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.content.build.SpellPicks;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;

/** The party members of an encounter request. */
final class PartyRequests {

    /** A name starts with a letter or digit and holds nothing that could be taken for markup or a new line. */
    static final String NAME_PATTERN = "[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N} .,'’\\-]{0,39}";

    private static final String NAME_RULE =
            "must be 1 to 40 letters, digits, spaces and . , ' ’ -, and start with a letter or a digit";
    private static final String WHOLE = "integer";

    private static final int LOWEST_SCORE = 1;
    private static final int HIGHEST_SCORE = 30;
    /** What three six-sided dice can give. */
    private static final int LOWEST_ROLLED = 3;
    private static final int HIGHEST_ROLLED = 18;
    private static final String REQUIRED = "required";
    private static final int MOST_SPELL_ENTRIES = 12;
    private static final int MOST_SPELLS = 40;
    private static final int MOST_FEATS = 20;
    private static final int MOST_ITEMS = 20;
    private static final int MOST_RAISED = 3;
    /** As many weapon masteries as a hero of any class can learn. */
    private static final int MOST_MASTERIES = 6;
    /** The longest a name in a background or a feat may be; no name there is is as long. */
    private static final int LONGEST_CHOICE = 40;
    /** The longest a name in a magic item may be. */
    private static final int LONGEST_ITEM = 60;

    private PartyRequests() {}

    /** A genome of an encounter's member: as of the other endpoints, but here every unread field is refused. */
    record HeroGenomeBody(
            @NotNull BuildClass classSlug,
            @Size(min = 6, max = 6) List<@NotNull @Min(0) @Max(5) Integer> abilityAssignment,
            @Size(max = 100) String weaponName,
            @Size(max = 100) String armorName,
            Boolean shield,
            Boolean twoHanded,
            FightingStyle fightingStyle,
            @JsonAnySetter @JsonProperty(UnreadFields.MAP_NAME) Map<String, Object> unread) {

        GenomeInput toInput() {
            return new GenomeInput(classSlug, abilityAssignment, weaponName, armorName, shield, twoHanded, fightingStyle);
        }
    }

    /** Six scores, of a sheet or of a hero's creation; all of them, each within the bounds of what they are. */
    record AbilityScoresBody(
            @WholeNumber @Schema(type = WHOLE) Object str,
            @WholeNumber @Schema(type = WHOLE) Object dex,
            @WholeNumber @Schema(type = WHOLE) Object con,
            @JsonProperty("int") @Schema(type = WHOLE) Object intelligence,
            @WholeNumber @Schema(type = WHOLE) Object wis,
            @WholeNumber @Schema(type = WHOLE) Object cha,
            @JsonAnySetter @JsonProperty(UnreadFields.MAP_NAME) Map<String, Object> unread) {

        /** Intelligence under the name the request gives it, which an error then names; no component can be called so. */
        @WholeNumber
        public Object getInt() {
            return intelligence;
        }

        /** The scores; null, with what is wrong added to {@code errors}, if one is missing or out of range. */
        AbilityScores toScores(String path, int lowest, int highest, List<FieldError> errors) {
            Map<String, Integer> named = new LinkedHashMap<>();
            named.put("str", WholeNumber.Check.intOf(str));
            named.put("dex", WholeNumber.Check.intOf(dex));
            named.put("con", WholeNumber.Check.intOf(con));
            named.put("int", WholeNumber.Check.intOf(intelligence));
            named.put("wis", WholeNumber.Check.intOf(wis));
            named.put("cha", WholeNumber.Check.intOf(cha));
            int before = errors.size();
            named.forEach((name, score) -> check(path + "." + name, score, lowest, highest, errors));
            return errors.size() > before
                    ? null
                    : AbilityScores.of(named.get("str"), named.get("dex"), named.get("con"), named.get("int"), named.get("wis"),
                            named.get("cha"));
        }

        private static void check(String field, Integer score, int lowest, int highest, List<FieldError> errors) {
            if (score == null) {
                errors.add(new FieldError(field, "is required", REQUIRED));
            } else if (score < lowest || score > highest) {
                errors.add(new FieldError(field, "must be between " + lowest + " and " + highest, "out-of-range"));
            }
        }
    }

    /** The spells chosen for one class of a hero; a list left out stays the standard one. */
    record HeroSpellsBody(
            @JsonProperty("class") BuildClass ofClass,
            @Size(max = MOST_SPELLS) List<@NotNull String> cantrips,
            @Size(max = MOST_SPELLS) List<@NotNull String> prepared,
            @Size(max = 2) List<@NotNull String> magicalDiscoveries,
            @Size(max = 4) List<@NotNull String> mysticArcanum,
            @JsonAnySetter @JsonProperty(UnreadFields.MAP_NAME) Map<String, Object> unread) {

        PartyMemberSpec.SpellsChoice toChoice() {
            return new PartyMemberSpec.SpellsChoice(ofClass, new SpellPicks(cantrips, prepared, magicalDiscoveries, mysticArcanum));
        }
    }

    /** The background of a hero. Its names are strings, so that an unknown one is answered with what it was. */
    record BackgroundBody(
            @NotNull @Size(max = LONGEST_CHOICE) String slug,
            @Size(max = MOST_RAISED) List<@NotNull @Size(max = LONGEST_CHOICE) String> raise,
            @JsonAnySetter @JsonProperty(UnreadFields.MAP_NAME) Map<String, Object> unread) {

        PartyMemberSpec.BackgroundPick toPick() {
            return new PartyMemberSpec.BackgroundPick(slug, raise);
        }
    }

    /** What is chosen of one feat. */
    record FeatChoicesBody(
            @Size(max = MOST_RAISED) List<@NotNull @Size(max = LONGEST_CHOICE) String> raise,
            @Size(max = LONGEST_CHOICE) String swap,
            @Size(max = LONGEST_CHOICE) String list,
            @JsonAnySetter @JsonProperty(UnreadFields.MAP_NAME) Map<String, Object> unread) {}

    /** One feat of a hero; {@code class} and {@code level} are those of a feat its class gives. */
    record FeatBody(
            @NotNull @Size(max = LONGEST_CHOICE) String feat,
            @Size(max = LONGEST_CHOICE) String from,
            @WholeNumber @Schema(type = WHOLE) Object level,
            @JsonProperty("class") @Size(max = LONGEST_CHOICE) String ofClass,
            @Valid FeatChoicesBody choices,
            @JsonAnySetter @JsonProperty(UnreadFields.MAP_NAME) Map<String, Object> unread) {

        PartyMemberSpec.FeatPick toPick() {
            return new PartyMemberSpec.FeatPick(feat, from, WholeNumber.Check.intOf(level), ofClass,
                    choices == null ? null : choices.raise(), choices == null ? null : choices.swap(),
                    choices == null ? null : choices.list());
        }
    }

    /** What is chosen of one magic item. */
    record ItemChoicesBody(
            @Size(max = LONGEST_ITEM) String on,
            @Size(max = LONGEST_ITEM) String base,
            @JsonAnySetter @JsonProperty(UnreadFields.MAP_NAME) Map<String, Object> unread) {}

    /** One magic item of a hero. Its names are strings, so that an unknown one is answered with what it was. */
    record ItemBody(
            @NotNull @Size(max = LONGEST_ITEM) String item,
            @Valid ItemChoicesBody choices,
            @JsonAnySetter @JsonProperty(UnreadFields.MAP_NAME) Map<String, Object> unread) {

        PartyMemberSpec.ItemPick toPick() {
            return new PartyMemberSpec.ItemPick(item, choices == null ? null : choices.on(),
                    choices == null ? null : choices.base());
        }
    }

    /** The species of a hero. Its names are strings, so that an unknown one is answered with what it was. */
    record SpeciesBody(
            @NotNull @Size(max = LONGEST_CHOICE) String species,
            @Size(max = LONGEST_CHOICE) String option,
            @Size(max = LONGEST_CHOICE) String cantrip,
            @JsonAnySetter @JsonProperty(UnreadFields.MAP_NAME) Map<String, Object> unread) {

        PartyMemberSpec.SpeciesPick toPick() {
            return new PartyMemberSpec.SpeciesPick(species, option, cantrip);
        }
    }

    record PartyMemberBody(
            @NotNull @Pattern(regexp = "build|filler") String type,
            @Size(max = 64) String id,
            @Valid HeroGenomeBody genome,
            Role role,
            @WholeNumber(min = ContentCatalogs.LOWEST_LEVEL, max = ContentCatalogs.HIGHEST_LEVEL)
            @Schema(type = WHOLE, minimum = "1", maximum = "20") Object level,
            @Pattern(regexp = NAME_PATTERN, message = NAME_RULE) String name,
            @Valid AbilityScoresBody abilityScores,
            @Valid AbilityScoresBody baseScores,
            @Size(max = MOST_SPELL_ENTRIES) List<@NotNull @Valid HeroSpellsBody> spells,
            @Valid BackgroundBody background,
            @Size(max = MOST_FEATS) List<@NotNull @Valid FeatBody> feats,
            @Size(max = MOST_ITEMS) List<@NotNull @Valid ItemBody> items,
            @Valid SpeciesBody species,
            @Size(max = MOST_MASTERIES) List<@NotNull @Size(max = LONGEST_CHOICE) String> masteries,
            @JsonAnySetter @JsonProperty(UnreadFields.MAP_NAME) Map<String, Object> unread) {

        private boolean isBuild() {
            return "build".equals(type);
        }

        /**
         * The unread fields of the member and of what it holds; a filler holds no genome, scores, spells, background,
         * feats, items, species or masteries. A member whose type is missing or unknown is neither kind, so nothing of it is refused here: its
         * type is what the answer names.
         */
        Stream<UnreadFields.Unread> unreadUnder(String path) {
            Map<String, Object> own = new LinkedHashMap<>(unread);
            if (isBuild()) {
                Stream<UnreadFields.Unread> scores = Stream.concat(
                        unreadInScores(path + ".abilityScores", abilityScores),
                        unreadInScores(path + ".baseScores", baseScores));
                Stream<UnreadFields.Unread> held = genome == null
                        ? scores
                        : Stream.concat(Stream.of(new UnreadFields.Unread(path + ".genome", genome.unread())), scores);
                return Stream.of(Stream.of(new UnreadFields.Unread(path, own)), held, unreadInSpells(path),
                                unreadInFeats(path), unreadInItems(path), unreadInSpecies(path))
                        .flatMap(unreadOnes -> unreadOnes);
            }
            if (!"filler".equals(type)) {
                return Stream.empty();
            }
            if (genome != null) {
                own.put("genome", genome);
            }
            if (abilityScores != null) {
                own.put("abilityScores", abilityScores);
            }
            if (baseScores != null) {
                own.put("baseScores", baseScores);
            }
            if (spells != null) {
                own.put("spells", spells);
            }
            if (background != null) {
                own.put("background", background);
            }
            if (feats != null) {
                own.put("feats", feats);
            }
            if (items != null) {
                own.put("items", items);
            }
            if (species != null) {
                own.put("species", species);
            }
            if (masteries != null) {
                own.put("masteries", masteries);
            }
            return Stream.of(new UnreadFields.Unread(path, own));
        }

        private static Stream<UnreadFields.Unread> unreadInScores(String path, AbilityScoresBody scores) {
            return scores == null ? Stream.empty() : Stream.of(new UnreadFields.Unread(path, scores.unread()));
        }

        private Stream<UnreadFields.Unread> unreadInSpecies(String path) {
            return species == null
                    ? Stream.empty()
                    : Stream.of(new UnreadFields.Unread(path + ".species", species.unread()));
        }

        private Stream<UnreadFields.Unread> unreadInSpells(String path) {
            if (spells == null) {
                return Stream.empty();
            }
            return IntStream.range(0, spells.size())
                    .filter(j -> spells.get(j) != null)
                    .mapToObj(j -> new UnreadFields.Unread(path + ".spells[" + j + "]", spells.get(j).unread()));
        }

        private Stream<UnreadFields.Unread> unreadInFeats(String path) {
            Stream<UnreadFields.Unread> ofBackground = background == null
                    ? Stream.empty()
                    : Stream.of(new UnreadFields.Unread(path + ".background", background.unread()));
            if (feats == null) {
                return ofBackground;
            }
            return Stream.concat(ofBackground, IntStream.range(0, feats.size())
                    .filter(j -> feats.get(j) != null)
                    .boxed()
                    .flatMap(j -> unreadInFeat(path + ".feats[" + j + "]", feats.get(j))));
        }

        private static Stream<UnreadFields.Unread> unreadInFeat(String path, FeatBody feat) {
            UnreadFields.Unread own = new UnreadFields.Unread(path, feat.unread());
            return feat.choices() == null
                    ? Stream.of(own)
                    : Stream.of(own, new UnreadFields.Unread(path + ".choices", feat.choices().unread()));
        }

        private Stream<UnreadFields.Unread> unreadInItems(String path) {
            if (items == null) {
                return Stream.empty();
            }
            return IntStream.range(0, items.size())
                    .filter(j -> items.get(j) != null)
                    .boxed()
                    .flatMap(j -> unreadInItem(path + ".items[" + j + "]", items.get(j)));
        }

        private static Stream<UnreadFields.Unread> unreadInItem(String path, ItemBody item) {
            UnreadFields.Unread own = new UnreadFields.Unread(path, item.unread());
            return item.choices() == null
                    ? Stream.of(own)
                    : Stream.of(own, new UnreadFields.Unread(path + ".choices", item.choices().unread()));
        }

        /** Whether the member asks for what only a member with a level has, and names none. */
        boolean lacksItsLevel() {
            if (level != null) {
                return false;
            }
            return name != null || isBuild() && (role != null || abilityScores != null || namesBaseScores()
                    || !choices().isEmpty() || namesFeats() || namesItems() || namesSpecies() || namesMasteries());
        }

        PartyMemberSpec toSpec(String path, List<FieldError> errors) {
            if (!isBuild()) {
                if (role == null) {
                    errors.add(new FieldError(path + ".role", "is required for a filler member", REQUIRED));
                    return null;
                }
                return new PartyMemberSpec.Filler(id, role, name, WholeNumber.Check.intOf(level));
            }
            if (genome == null) {
                errors.add(new FieldError(path + ".genome", "is required for a build member", REQUIRED));
                return null;
            }
            AbilityScores scores = abilityScores == null
                    ? null
                    : abilityScores.toScores(path + ".abilityScores", LOWEST_SCORE, HIGHEST_SCORE, errors);
            AbilityScores created = baseScores == null
                    ? null
                    : baseScores.toScores(path + ".baseScores", LOWEST_ROLLED, HIGHEST_ROLLED, errors);
            if (level == null) {
                return new PartyMemberSpec.Build(id, genome.toInput());
            }
            return new PartyMemberSpec.Hero(id, name, WholeNumber.Check.intOf(level), role, scores, genome.toInput(),
                    choices(), backgroundPick(), picks(), created, itemPicks(), speciesPick(), masteries);
        }

        private PartyMemberSpec.BackgroundPick backgroundPick() {
            return background == null ? null : background.toPick();
        }

        private PartyMemberSpec.SpeciesPick speciesPick() {
            return species == null ? null : species.toPick();
        }

        boolean namesMasteries() {
            return masteries != null && !masteries.isEmpty();
        }

        boolean namesSpecies() {
            return species != null;
        }

        boolean namesBaseScores() {
            return baseScores != null;
        }

        boolean namesFeats() {
            return background != null || feats != null && !feats.isEmpty();
        }

        boolean namesItems() {
            return items != null && !items.isEmpty();
        }

        private List<PartyMemberSpec.FeatPick> picks() {
            return feats == null ? List.of() : feats.stream().map(FeatBody::toPick).toList();
        }

        private List<PartyMemberSpec.ItemPick> itemPicks() {
            return items == null ? List.of() : items.stream().map(ItemBody::toPick).toList();
        }

        private List<PartyMemberSpec.SpellsChoice> choices() {
            return spells == null ? List.of() : spells.stream().map(HeroSpellsBody::toChoice).toList();
        }
    }
}
