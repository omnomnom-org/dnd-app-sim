package org.omnomnom.dnd.sim.adapter.in.web.simulate;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.application.encounter.ChallengeSpec;
import org.omnomnom.dnd.sim.application.error.SimException.FieldError;
import org.omnomnom.dnd.sim.domain.scenario.Difficulty;
import org.omnomnom.dnd.sim.domain.scenario.Shape;

/** The {@code challenge} of an encounter body: a fight asked for by its size, the third way to name the enemies. */
final class ChallengeRequests {

    private static final String FIELD = "challenge";
    private static final String INVALID = "invalid-challenge";
    private static final String WHOLE = "integer";

    private ChallengeRequests() {}

    /** A body says what its enemies are in exactly one way. */
    static void requireOneWay(boolean hasEnemies, boolean hasScenario, ChallengeBody challenge, List<FieldError> errors) {
        long ways = Stream.of(hasEnemies, hasScenario, challenge != null).filter(Boolean::booleanValue).count();
        if (ways != 1) {
            // A body without a challenge is told what it was told before there was one.
            String wanted = challenge == null ? "enemies or scenarioId" : "enemies, scenarioId or challenge";
            errors.add(new FieldError("enemies", "give exactly one of " + wanted, "invalid-enemy-spec"));
        }
    }

    record ChallengeBody(
            @JsonNumber @Schema(type = "number") Object cr,
            @Pattern(regexp = "low|moderate|high", message = "must be low, moderate or high") String difficulty,
            @WholeNumber(min = ChallengeSpec.MIN_XP, max = Integer.MAX_VALUE) @Schema(type = WHOLE, minimum = "11") Object xp,
            @WholeNumber(min = -75, max = 200) @Schema(type = WHOLE, minimum = "-75", maximum = "200") Object percent,
            @Pattern(regexp = "single|pack|swarm|mixed", message = "must be single, pack, swarm or mixed") String shape,
            @WholeNumber(min = 0, max = 99) @Schema(type = WHOLE, minimum = "0", maximum = "99") Object variant,
            @JsonAnySetter @JsonProperty(UnreadFields.MAP_NAME) Map<String, Object> unread) {

        UnreadFields.Unread unreadFields() {
            return new UnreadFields.Unread(FIELD, unread);
        }

        /** The challenge asked for; what does not go together is added to {@code errors}. */
        ChallengeSpec toSpec(List<FieldError> errors) {
            if (Stream.of(cr, difficulty, xp).filter(Objects::nonNull).count() > 1) {
                errors.add(new FieldError(FIELD, "give at most one of cr, difficulty or xp", INVALID));
            }
            if (cr != null && percent != null) {
                errors.add(new FieldError(FIELD + ".percent", "goes with difficulty or xp, not with cr", INVALID));
            }
            return new ChallengeSpec(
                    cr == null ? null : ((Number) cr).doubleValue(),
                    difficulty == null ? null : Difficulty.valueOf(difficulty.toUpperCase(Locale.ROOT)),
                    WholeNumber.Check.intOf(xp),
                    Objects.requireNonNullElse(WholeNumber.Check.intOf(percent), 0),
                    shape == null ? null : Shape.valueOf(shape.toUpperCase(Locale.ROOT)),
                    Objects.requireNonNullElse(WholeNumber.Check.intOf(variant), 0));
        }
    }
}
