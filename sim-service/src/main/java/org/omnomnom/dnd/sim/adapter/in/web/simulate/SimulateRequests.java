package org.omnomnom.dnd.sim.adapter.in.web.simulate;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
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
import java.util.function.Function;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.adapter.in.web.error.RequestValidationException;
import org.omnomnom.dnd.sim.adapter.in.web.validation.ValidLevel;
import org.omnomnom.dnd.sim.application.content.ContentCatalogs;
import org.omnomnom.dnd.sim.application.encounter.ChallengeSpec;
import org.omnomnom.dnd.sim.application.encounter.EncounterCommand;
import org.omnomnom.dnd.sim.application.encounter.FightPick;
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
    private static final int MAX_RUNS = 2000;
    /** The highest number a run of a request can have. */
    private static final int LAST_RUN = MAX_RUNS - 1;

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

    /** A body whose unread fields are refused as it is read, when nothing in it is validated yet. */
    interface RefusesUnread {
        void refuseUnread();
    }

    /** Refuse what a body with one genome asks for that no hero has yet; its other unread fields are ignored as ever. */
    private static void refuseReserved(Map<String, Object> body, GenomeInputBody genome) {
        UnreadFields.Unread own = new UnreadFields.Unread("", body);
        UnreadFields.refuseReserved(genome == null ? List.of(own) : List.of(own, new UnreadFields.Unread("genome", genome.unread())));
    }

    /** A fight to be told round by round: run {@code run} of the request with the seed {@code seed}. */
    record StoryFightBody(
            @NotNull @Min(0) @Max(MAX_SEED) Long seed,
            @NotNull @Min(0) @Max(LAST_RUN) Integer run,
            @JsonAnySetter @JsonProperty(UnreadFields.MAP_NAME) Map<String, Object> unread) {

        FightPick toPick() {
            return new FightPick(seed, run);
        }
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
            @Min(1) @Max(MAX_RUNS) Integer runs,
            @Min(0) @Max(MAX_SEED) Long seed,
            @Min(1) @Max(100) Integer roundCap,
            Boolean includeLog,
            @Min(0) Integer logRun,
            @Valid ChallengeRequests.ChallengeBody challenge,
            @TrueOrFalse @Schema(type = "boolean") Object story,
            @Size(min = 1, max = 3) List<@NotNull @Valid StoryFightBody> storyFights) implements RefusesUnread {

        /** Reserved fields are refused before unknown ones; what a member holds is refused, and the body's own ignored. */
        @Override
        public void refuseUnread() {
            if (party == null) {
                return;
            }
            List<UnreadFields.Unread> unread = Stream.of(
                            IntStream.range(0, party.size())
                                    .filter(i -> party.get(i) != null)
                                    .boxed()
                                    .flatMap(i -> party.get(i).unreadUnder(memberPath(i))),
                            Stream.ofNullable(challenge).map(ChallengeRequests.ChallengeBody::unreadFields),
                            unreadOfStoryFights())
                    .flatMap(Function.identity())
                    .toList();
            UnreadFields.refuseReserved(unread);
            UnreadFields.refuseUnknown(unread);
        }

        private Stream<UnreadFields.Unread> unreadOfStoryFights() {
            if (storyFights == null) {
                return Stream.empty();
            }
            return IntStream.range(0, storyFights.size())
                    .filter(i -> storyFights.get(i) != null)
                    .mapToObj(i -> new UnreadFields.Unread("storyFights[" + i + "]", storyFights.get(i).unread()));
        }

        /** The command, or a refusal of what is missing or does not go together. */
        EncounterCommand toCommand() {
            List<FieldError> errors = new ArrayList<>();
            boolean hasEnemies = enemies != null && !enemies.isEmpty();
            ChallengeRequests.requireOneWay(hasEnemies, scenarioId != null, challenge, errors);
            ChallengeSpec size = challenge == null ? null : challenge.toSpec(errors);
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
                    logRun != null ? logRun : 0,
                    size,
                    Boolean.TRUE.equals(story),
                    storyFights == null ? null : storyFights.stream().map(StoryFightBody::toPick).toList());
        }

        private static String memberPath(int index) {
            return "party[" + index + "]";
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
                            "is required: " + heroOnly(party.get(i).namesBaseScores(), party.get(i).namesFeats(),
                                    party.get(i).namesItems(), party.get(i).namesSpecies(), party.get(i).namesMasteries(),
                                    "and")
                                    + " are for a member with a level",
                            LEVEL_REQUIRED))
                    .toList();
            if (!errors.isEmpty()) {
                boolean base = party.stream().anyMatch(member -> member.lacksItsLevel() && member.namesBaseScores());
                boolean feats = party.stream().anyMatch(member -> member.lacksItsLevel() && member.namesFeats());
                boolean items = party.stream().anyMatch(member -> member.lacksItsLevel() && member.namesItems());
                boolean species = party.stream().anyMatch(member -> member.lacksItsLevel() && member.namesSpecies());
                boolean masteries = party.stream().anyMatch(member -> member.lacksItsLevel() && member.namesMasteries());
                throw new UnprocessableException(LEVEL_REQUIRED,
                        "a member with a " + heroOnly(base, feats, items, species, masteries, "or") + " needs its level",
                        errors);
            }
        }

        /** The fields only a member with a level has; those of a later kind are named only where one was sent. */
        private static String heroOnly(
                boolean baseScores, boolean feats, boolean items, boolean species, boolean masteries, String joint) {
            List<String> fields = new ArrayList<>(List.of("name", "role", "abilityScores"));
            if (baseScores) {
                fields.add("baseScores");
            }
            fields.add("spells");
            if (feats) {
                fields.addAll(List.of("background", "feats"));
            }
            if (items) {
                fields.add("items");
            }
            if (species) {
                fields.add("species");
            }
            if (masteries) {
                fields.add("masteries");
            }
            int last = fields.size() - 1;
            return String.join(", ", fields.subList(0, last)) + " " + joint + " " + fields.get(last);
        }
    }

    record EvalBody(
            @NotNull @ValidLevel Integer level,
            @NotNull @Valid GenomeInputBody genome,
            EvaluationService.Context context,
            @Size(max = 32) String role,
            @Min(1) @Max(200) Integer runs,
            @Min(0) @Max(MAX_SEED) Long seed,
            @JsonAnySetter @JsonProperty(UnreadFields.MAP_NAME) Map<String, Object> unread) implements RefusesUnread {

        @Override
        public void refuseUnread() {
            refuseReserved(unread, genome);
        }

        EvaluationService.EvalCommand toCommand() {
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
            @JsonAnySetter @JsonProperty(UnreadFields.MAP_NAME) Map<String, Object> unread) implements RefusesUnread {

        @Override
        public void refuseUnread() {
            refuseReserved(unread, genome);
        }

        EvaluationService.CampaignCommand toCommand() {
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
            @JsonAnySetter @JsonProperty(UnreadFields.MAP_NAME) Map<String, Object> unread) implements RefusesUnread {

        /** {@code classes} is a field of this body, so it is read and not among the reserved names refused here. */
        @Override
        public void refuseUnread() {
            UnreadFields.refuseReserved(List.of(new UnreadFields.Unread("", unread)));
        }

        OptimizeCommand toCommand() {
            return new OptimizeCommand(level, role, classes, preset,
                    ga == null ? null : new OptimizeCommand.GaParams(ga.populationSize(), ga.generations(), ga.evalRuns(), ga.mutationRate()),
                    "party".equals(context), campaign != null && campaign, seed);
        }
    }
}
