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
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.application.content.ContentCatalogs;
import org.omnomnom.dnd.sim.application.encounter.PartyMemberSpec;
import org.omnomnom.dnd.sim.application.error.SimException.FieldError;
import org.omnomnom.dnd.sim.application.evaluation.GenomeInput;
import org.omnomnom.dnd.sim.domain.content.build.FightingStyle;
import org.omnomnom.dnd.sim.domain.content.build.Role;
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
    private static final String REQUIRED = "required";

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

    /** The six scores of a sheet; all of them, each 1 to 30. */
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
        AbilityScores toScores(String path, List<FieldError> errors) {
            Map<String, Integer> named = new LinkedHashMap<>();
            named.put("str", WholeNumber.Check.intOf(str));
            named.put("dex", WholeNumber.Check.intOf(dex));
            named.put("con", WholeNumber.Check.intOf(con));
            named.put("int", WholeNumber.Check.intOf(intelligence));
            named.put("wis", WholeNumber.Check.intOf(wis));
            named.put("cha", WholeNumber.Check.intOf(cha));
            int before = errors.size();
            named.forEach((name, score) -> check(path + "." + name, score, errors));
            return errors.size() > before
                    ? null
                    : AbilityScores.of(named.get("str"), named.get("dex"), named.get("con"), named.get("int"), named.get("wis"),
                            named.get("cha"));
        }

        private static void check(String field, Integer score, List<FieldError> errors) {
            if (score == null) {
                errors.add(new FieldError(field, "is required", REQUIRED));
            } else if (score < LOWEST_SCORE || score > HIGHEST_SCORE) {
                errors.add(new FieldError(field, "must be between " + LOWEST_SCORE + " and " + HIGHEST_SCORE, "out-of-range"));
            }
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
            @JsonAnySetter @JsonProperty(UnreadFields.MAP_NAME) Map<String, Object> unread) {

        private boolean isBuild() {
            return "build".equals(type);
        }

        /**
         * The unread fields of the member and of what it holds; a filler holds neither a genome nor scores. A member whose
         * type is missing or unknown is neither kind, so nothing of it is refused here: its type is what the answer names.
         */
        Stream<UnreadFields.Unread> unreadUnder(String path) {
            Map<String, Object> own = new LinkedHashMap<>(unread);
            if (isBuild()) {
                Stream<UnreadFields.Unread> scores = abilityScores == null
                        ? Stream.empty()
                        : Stream.of(new UnreadFields.Unread(path + ".abilityScores", abilityScores.unread()));
                Stream<UnreadFields.Unread> held = genome == null
                        ? scores
                        : Stream.concat(Stream.of(new UnreadFields.Unread(path + ".genome", genome.unread())), scores);
                return Stream.concat(Stream.of(new UnreadFields.Unread(path, own)), held);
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
            return Stream.of(new UnreadFields.Unread(path, own));
        }

        /** Whether the member asks for what only a member with a level has, and names none. */
        boolean lacksItsLevel() {
            if (level != null) {
                return false;
            }
            return name != null || isBuild() && (role != null || abilityScores != null);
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
            AbilityScores scores = abilityScores == null ? null : abilityScores.toScores(path + ".abilityScores", errors);
            return level == null
                    ? new PartyMemberSpec.Build(id, genome.toInput())
                    : new PartyMemberSpec.Hero(id, name, WholeNumber.Check.intOf(level), role, scores, genome.toInput());
        }
    }
}
