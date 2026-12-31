package org.omnomnom.dnd.sim.adapter.in.web.simulate;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.omnomnom.dnd.sim.adapter.in.web.error.RequestValidationException;
import org.omnomnom.dnd.sim.adapter.in.web.validation.ValidLevel;
import org.omnomnom.dnd.sim.application.content.ContentCatalogs;
import org.omnomnom.dnd.sim.application.encounter.EncounterCommand;
import org.omnomnom.dnd.sim.application.encounter.PartyMemberSpec;
import org.omnomnom.dnd.sim.application.error.SimException.FieldError;
import org.omnomnom.dnd.sim.application.error.UnprocessableException;
import org.omnomnom.dnd.sim.application.evaluation.EvaluationService;
import org.omnomnom.dnd.sim.application.evaluation.GenomeInput;
import org.omnomnom.dnd.sim.application.job.OptimizeCommand;
import org.omnomnom.dnd.sim.domain.content.build.FightingStyle;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;

/** Request bodies of the simulate endpoints, with the schema's bounds as Bean Validation constraints. */
final class SimulateRequests {

    private SimulateRequests() {}

    static final String MAP_PATTERN = "open-field|corridor-chokepoint|party-field";
    static final long MAX_SEED = 4294967295L;

    private static final String LEVEL_FIELD = "level";
    private static final String LEVEL_REQUIRED = "level-required";

    record GenomeInputBody(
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

    /** Refuse what a body with one genome asks for that no hero has yet; its other unread fields are ignored as ever. */
    private static void refuseReserved(Map<String, Object> body, GenomeInputBody genome) {
        UnreadFields.refuseReserved(List.of(new UnreadFields.Unread("", body), new UnreadFields.Unread("genome", genome.unread())));
    }

    record EnemyGroupBody(@NotBlank @Size(max = 100) String monsterSlug, @Min(1) @Max(30) int count) {}

    /**
     * @param level the level of every party member that names none; a scenario library is picked by it, so with a
     *     scenario it is always needed and one of the four levels the libraries have
     */
    record EncounterBody(
            @Min(ContentCatalogs.LOWEST_LEVEL) @Max(ContentCatalogs.HIGHEST_LEVEL) Integer level,
            @NotEmpty @Size(max = 6) List<PartyRequests.@NotNull @Valid PartyMemberBody> party,
            @Size(max = 30) List<@NotNull @Valid EnemyGroupBody> enemies,
            @Size(max = 100) String scenarioId,
            @Pattern(regexp = MAP_PATTERN) String map,
            @Min(1) @Max(2000) Integer runs,
            @Min(0) @Max(MAX_SEED) Long seed,
            @Min(1) @Max(100) Integer roundCap,
            Boolean includeLog,
            @Min(0) Integer logRun) {

        /**
         * The command, or a refusal. Reserved fields are refused before unknown ones, and both before what is missing
         * or does not go together.
         */
        EncounterCommand toCommand() {
            refuseUnread();
            List<FieldError> errors = new ArrayList<>();
            boolean hasEnemies = enemies != null && !enemies.isEmpty();
            if (hasEnemies == (scenarioId != null)) {
                errors.add(new FieldError("enemies", "give exactly one of enemies or scenarioId", "invalid-enemy-spec"));
            }
            List<PartyMemberSpec> members = new ArrayList<>();
            for (int i = 0; i < party.size(); i++) {
                PartyMemberSpec spec = party.get(i).toSpec(memberPath(i), errors);
                if (spec != null) {
                    members.add(spec);
                }
            }
            checkLevel(errors);
            if (!errors.isEmpty()) {
                throw new RequestValidationException(errors);
            }
            requireMemberLevels();
            return new EncounterCommand(
                    level,
                    members,
                    hasEnemies ? enemies.stream().map(e -> new EncounterCommand.EnemyGroup(e.monsterSlug(), e.count())).toList() : null,
                    scenarioId,
                    map,
                    runs != null ? runs : 1,
                    seed,
                    roundCap != null ? roundCap : EncounterCommand.DEFAULT_ROUND_CAP,
                    includeLog != null && includeLog,
                    logRun != null ? logRun : 0);
        }

        private static String memberPath(int index) {
            return "party[" + index + "]";
        }

        private void refuseUnread() {
            List<UnreadFields.Unread> unread = IntStream.range(0, party.size()).boxed()
                    .flatMap(i -> party.get(i).unreadUnder(memberPath(i)))
                    .toList();
            UnreadFields.refuseReserved(unread);
            UnreadFields.refuseUnknown(unread);
        }

        private void checkLevel(List<FieldError> errors) {
            String wrong = null;
            if (scenarioId == null) {
                if (level == null && party.stream().anyMatch(m -> m.level() == null)) {
                    wrong = "is required while a party member names none";
                }
            } else if (level == null) {
                wrong = "is required with scenarioId";
            } else if (!ContentCatalogs.CHECKPOINT_LEVELS.contains(level)) {
                wrong = "must be one of " + ContentCatalogs.CHECKPOINT_LEVELS + " with scenarioId";
            }
            if (wrong != null) {
                errors.add(new FieldError(LEVEL_FIELD, wrong, "invalid-level"));
            }
        }

        private void requireMemberLevels() {
            List<FieldError> errors = IntStream.range(0, party.size())
                    .filter(i -> party.get(i).lacksItsLevel())
                    .mapToObj(i -> new FieldError(memberPath(i) + "." + LEVEL_FIELD,
                            "is required: name, role and abilityScores are for a member with a level", LEVEL_REQUIRED))
                    .toList();
            if (!errors.isEmpty()) {
                throw new UnprocessableException(LEVEL_REQUIRED, "a member with a name, role or abilityScores needs its level", errors);
            }
        }
    }

    record EvalBody(
            @NotNull @ValidLevel Integer level,
            @NotNull @Valid GenomeInputBody genome,
            EvaluationService.Context context,
            @Size(max = 32) String role,
            @Min(1) @Max(200) Integer runs,
            @Min(0) @Max(MAX_SEED) Long seed,
            @JsonAnySetter @JsonProperty(UnreadFields.MAP_NAME) Map<String, Object> unread) {

        EvaluationService.EvalCommand toCommand() {
            refuseReserved(unread, genome);
            return new EvaluationService.EvalCommand(level, genome.toInput(),
                    context != null ? context : EvaluationService.Context.SOLO, role, runs, seed);
        }
    }

    /**
     * @param shortRestHealFrac deprecated in the contract: still accepted and checked, and without effect since a short rest gives
     *     Hit Points back by the hero's Hit Dice (rules version 11)
     */
    record CampaignBody(
            @NotNull @ValidLevel Integer level,
            @NotNull @Valid GenomeInputBody genome,
            @Min(1) @Max(100) Integer days,
            @DecimalMin("0") @DecimalMax("1") Double shortRestHealFrac,
            @Min(0) @Max(MAX_SEED) Long seed,
            @JsonAnySetter @JsonProperty(UnreadFields.MAP_NAME) Map<String, Object> unread) {

        EvaluationService.CampaignCommand toCommand() {
            refuseReserved(unread, genome);
            return new EvaluationService.CampaignCommand(level, genome.toInput(), days == null ? 16 : days, seed);
        }
    }

    record GaBody(
            @Min(2) @Max(128) Integer populationSize,
            @Min(0) @Max(100) Integer generations,
            @Min(1) @Max(64) Integer evalRuns,
            @DecimalMin("0") @DecimalMax("1") Double mutationRate) {}

    record OptimizeBody(
            @NotNull @ValidLevel Integer level,
            @Size(max = 32) String role,
            @Size(max = 12) List<@NotNull BuildClass> classes,
            @Pattern(regexp = "solo|party") String context,
            @Pattern(regexp = "quick|standard|thorough") String preset,
            @Valid GaBody ga,
            Boolean campaign,
            @Min(0) @Max(MAX_SEED) Long seed,
            @JsonAnySetter @JsonProperty(UnreadFields.MAP_NAME) Map<String, Object> unread) {

        /** {@code classes} is a field of this body, so it is read and not among the reserved names refused here. */
        OptimizeCommand toCommand() {
            UnreadFields.refuseReserved(List.of(new UnreadFields.Unread("", unread)));
            return new OptimizeCommand(level, role, classes, preset,
                    ga == null ? null : new OptimizeCommand.GaParams(ga.populationSize(), ga.generations(), ga.evalRuns(), ga.mutationRate()),
                    "party".equals(context), campaign != null && campaign, seed);
        }
    }
}
