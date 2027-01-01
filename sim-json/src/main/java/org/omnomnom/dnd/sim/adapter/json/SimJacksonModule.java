package org.omnomnom.dnd.sim.adapter.json;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import java.util.List;
import java.util.function.Function;
import org.omnomnom.dnd.sim.application.content.ContentService;
import org.omnomnom.dnd.sim.application.encounter.ChallengeView;
import org.omnomnom.dnd.sim.application.encounter.EncounterResult;
import org.omnomnom.dnd.sim.application.encounter.Story;
import org.omnomnom.dnd.sim.application.encounter.ToldFight;
import org.omnomnom.dnd.sim.application.encounter.HeroView;
import org.omnomnom.dnd.sim.application.evaluation.EvaluationService;
import org.omnomnom.dnd.sim.application.job.JobView;
import org.omnomnom.dnd.sim.application.report.ReportStore;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.content.build.FightingStyle;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.content.build.SpellPicks;
import org.omnomnom.dnd.sim.domain.content.build.SpellRules;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Coded;
import org.omnomnom.dnd.sim.domain.opt.evaluation.Interval;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;
import org.omnomnom.dnd.sim.domain.opt.report.Reports;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.deser.std.StdDeserializer;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.std.StdSerializer;

/**
 * JSON wiring for the domain types, so the domain itself stays free of Jackson: enums travel as their lowercase codes,
 * combat events carry a {@code kind} discriminator (the TypeScript {@code CombatEvent} union, plus the kinds this
 * engine adds), and intervals drop the derived half-width.
 */
public final class SimJacksonModule extends SimpleModule {

    private static final long serialVersionUID = 1L;

    public SimJacksonModule() {
        super("dnd-app-sim");
        addSerializer(Coded.class, new CodedSerializer());
        addCoded(BuildClass.class, BuildClass::fromCode);
        addCoded(FightingStyle.class, code -> {
            for (FightingStyle s : FightingStyle.values()) {
                if (s.code().equals(code)) {
                    return s;
                }
            }
            throw new IllegalArgumentException(code);
        });
        addCoded(Role.class, Role::fromCode);
        addCoded(EvaluationService.Context.class, code -> {
            for (EvaluationService.Context c : EvaluationService.Context.values()) {
                if (c.code().equals(code)) {
                    return c;
                }
            }
            throw new IllegalArgumentException(code);
        });
        setMixInAnnotation(CombatEvent.class, CombatEventMixin.class);
        setMixInAnnotation(CombatEvent.DeathSave.class, OmitNulls.class);
        setMixInAnnotation(CombatEvent.SpellCast.class, OmitNulls.class);
        setMixInAnnotation(CombatEvent.Dash.class, OmitNulls.class);
        setMixInAnnotation(Interval.class, IntervalMixin.class);
        setMixInAnnotation(EvaluationService.EvalOutcome.class, OmitNulls.class);
        setMixInAnnotation(EvaluationService.Metrics.class, OmitNulls.class);
        setMixInAnnotation(EncounterResult.MemberStats.class, OmitNulls.class);
        setMixInAnnotation(Genome.class, GenomeMixin.class);
        setMixInAnnotation(EncounterResult.class, EncounterResultMixin.class);
        // Only a lost turn that somebody took says who, and only a hold that the log names a cause of says with what.
        setMixInAnnotation(ToldFight.Turn.class, ToldTurnMixin.class);
        setMixInAnnotation(ToldFight.LostTo.class, OmitNulls.class);
        setMixInAnnotation(ToldFight.Hit.class, ToldHitMixin.class);
        setMixInAnnotation(HeroView.ClassEntry.class, OfClassMixin.class);
        setMixInAnnotation(HeroView.SpellEntry.class, SpellEntryMixin.class);
        // Only a hero with Magical Discoveries has a source for them.
        setMixInAnnotation(HeroView.SpellFrom.class, OmitNulls.class);
        setMixInAnnotation(ContentService.SpellsView.class, OfClassMixin.class);
        setMixInAnnotation(ContentService.SpellView.class, SpellViewMixin.class);
        // Only a warlock with Mystic Arcanum has a number and a list of it.
        setMixInAnnotation(SpellRules.Allowed.class, ArcanumMixin.class);
        setMixInAnnotation(SpellPicks.class, ArcanumMixin.class);
        // A hero who named no background, feats or items is told of none of them; its other nulls are printed.
        setMixInAnnotation(HeroView.class, HeroViewMixin.class);
        setMixInAnnotation(HeroView.BackgroundEntry.class, OmitNulls.class);
        setMixInAnnotation(HeroView.SpeciesEntry.class, OmitNulls.class);
        setMixInAnnotation(HeroView.FeatEntry.class, FeatEntryMixin.class);
        setMixInAnnotation(ContentService.FeatsView.class, OfClassMixin.class);
        setMixInAnnotation(ContentService.SpeciesListView.class, OfClassMixin.class);
        setMixInAnnotation(ContentService.SpeciesView.class, OmitNulls.class);
        setMixInAnnotation(ContentService.SpeciesOptionView.class, OmitNulls.class);
        setMixInAnnotation(ContentService.SpeciesTraitView.class, OmitNulls.class);
        setMixInAnnotation(ContentService.FeatView.class, OmitNulls.class);
        // Only a magic weapon is on one of a hero's weapons.
        setMixInAnnotation(HeroView.ItemEntry.class, OmitNulls.class);
        setMixInAnnotation(ContentService.ItemsView.class, OfClassMixin.class);
        setMixInAnnotation(ContentService.ItemView.class, OmitNulls.class);
        setMixInAnnotation(ContentService.ItemChoicesView.class, OmitNulls.class);
        // A hero that casts nothing has no source for its spells.
        setMixInAnnotation(HeroView.From.class, OmitNulls.class);
        setMixInAnnotation(AbilityScores.class, AbilityScoresMixin.class);
        setMixInAnnotation(JobView.class, OmitNulls.class);
        setMixInAnnotation(Reports.Entry.class, OmitNulls.class);
        // A report stored before versions existed has no engine, and is served without one rather than with null.
        setMixInAnnotation(Reports.Report.class, OmitNulls.class);
        setMixInAnnotation(ReportStore.Summary.class, OmitNulls.class);
    }

    private <E extends Enum<E> & Coded> void addCoded(Class<E> type, Function<String, E> parse) {
        addDeserializer(type, new StdDeserializer<E>(type) {
            private static final long serialVersionUID = 1L;

            @Override
            public E deserialize(JsonParser p, DeserializationContext ctxt) {
                String code = p.getString();
                try {
                    return parse.apply(code);
                } catch (IllegalArgumentException e) {
                    return type.cast(ctxt.handleWeirdStringValue(type, code, "not one of the allowed values"));
                }
            }
        });
    }

    private static final class CodedSerializer extends StdSerializer<Coded> {
        private static final long serialVersionUID = 1L;

        CodedSerializer() {
            super(Coded.class);
        }

        @Override
        public void serialize(Coded value, JsonGenerator gen, SerializationContext ctxt) {
            gen.writeString(value.code());
        }
    }

    @JsonIgnoreProperties("halfWidth")
    abstract static class IntervalMixin {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    abstract static class OmitNulls {}

    /** {@code armorName} is required and nullable (null means unarmored); {@code fightingStyle} is simply absent when unset. */
    abstract static class GenomeMixin {
        @JsonInclude(JsonInclude.Include.NON_NULL)
        abstract FightingStyle fightingStyle();
    }

    /**
     * {@code level} is left out of the answer to a request that named none, and {@code challenge} of one without a
     * challenge; {@code log} stays, null or not.
     */
    abstract static class EncounterResultMixin {
        @JsonInclude(JsonInclude.Include.NON_NULL)
        abstract Integer level();

        @JsonInclude(JsonInclude.Include.NON_NULL)
        abstract ChallengeView challenge();

        @JsonInclude(JsonInclude.Include.NON_NULL)
        abstract Story story();

        @JsonInclude(JsonInclude.Include.NON_NULL)
        abstract List<ToldFight> storyFights();
    }

    /** A turn says that its creature died in it of its own roll only where it did. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    abstract static class ToldTurnMixin {
        @JsonInclude(JsonInclude.Include.NON_DEFAULT)
        abstract boolean died();
    }

    /** A hit says that it missed, was saved against or cost a death saving throw only where it did or was. */
    abstract static class ToldHitMixin {
        @JsonInclude(JsonInclude.Include.NON_DEFAULT)
        abstract int failedSaves();


        @JsonInclude(JsonInclude.Include.NON_DEFAULT)
        abstract boolean missed();

        @JsonInclude(JsonInclude.Include.NON_DEFAULT)
        abstract boolean saved();
    }

    abstract static class OfClassMixin {
        @JsonProperty("class")
        abstract BuildClass ofClass();
    }

    /** A hero who chose no spells has only its lists. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    abstract static class SpellEntryMixin {
        @JsonProperty("class")
        abstract BuildClass ofClass();
    }

    abstract static class ArcanumMixin {
        @JsonInclude(JsonInclude.Include.NON_NULL)
        abstract Object mysticArcanum();
    }

    abstract static class HeroViewMixin {
        @JsonInclude(JsonInclude.Include.NON_NULL)
        abstract HeroView.BackgroundEntry background();

        @JsonInclude(JsonInclude.Include.NON_NULL)
        abstract List<HeroView.FeatEntry> feats();

        @JsonInclude(JsonInclude.Include.NON_NULL)
        abstract List<HeroView.ItemEntry> items();

        @JsonInclude(JsonInclude.Include.NON_NULL)
        abstract List<HeroView.AttackEntry> attacks();

        @JsonInclude(JsonInclude.Include.NON_NULL)
        abstract HeroView.SpeciesEntry species();

        @JsonInclude(JsonInclude.Include.NON_NULL)
        abstract List<HeroView.MasteryEntry> masteries();
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    abstract static class FeatEntryMixin {
        @JsonProperty("class")
        abstract BuildClass ofClass();
    }

    abstract static class SpellViewMixin {
        @JsonProperty("for")
        abstract List<String> usableIn();
    }

    abstract static class AbilityScoresMixin {
        @JsonProperty("int")
        abstract int intelligence();
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "kind")
    @JsonSubTypes({
        @JsonSubTypes.Type(value = CombatEvent.Initiative.class, name = "initiative"),
        @JsonSubTypes.Type(value = CombatEvent.Round.class, name = "round"),
        @JsonSubTypes.Type(value = CombatEvent.Turn.class, name = "turn"),
        @JsonSubTypes.Type(value = CombatEvent.Move.class, name = "move"),
        @JsonSubTypes.Type(value = CombatEvent.Attack.class, name = "attack"),
        @JsonSubTypes.Type(value = CombatEvent.Opportunity.class, name = "opportunity"),
        @JsonSubTypes.Type(value = CombatEvent.SpellCast.class, name = "spell"),
        @JsonSubTypes.Type(value = CombatEvent.Down.class, name = "down"),
        @JsonSubTypes.Type(value = CombatEvent.Death.class, name = "death"),
        @JsonSubTypes.Type(value = CombatEvent.DeathSave.class, name = "deathSave"),
        @JsonSubTypes.Type(value = CombatEvent.ControlDenied.class, name = "controlDenied"),
        @JsonSubTypes.Type(value = CombatEvent.ConcentrationBroken.class, name = "concentrationBroken"),
        @JsonSubTypes.Type(value = CombatEvent.GroundLaid.class, name = "groundLaid"),
        @JsonSubTypes.Type(value = CombatEvent.GroundLifted.class, name = "groundLifted"),
        @JsonSubTypes.Type(value = CombatEvent.Heal.class, name = "heal"),
        @JsonSubTypes.Type(value = CombatEvent.Marked.class, name = "marked"),
        @JsonSubTypes.Type(value = CombatEvent.Legendary.class, name = "legendary"),
        @JsonSubTypes.Type(value = CombatEvent.BuffApplied.class, name = "buffApplied"),
        @JsonSubTypes.Type(value = CombatEvent.BuffBoost.class, name = "buffBoost"),
        @JsonSubTypes.Type(value = CombatEvent.AbilityUse.class, name = "ability"),
        @JsonSubTypes.Type(value = CombatEvent.CaughtFriends.class, name = "caughtFriends"),
        @JsonSubTypes.Type(value = CombatEvent.Recharge.class, name = "recharge"),
        @JsonSubTypes.Type(value = CombatEvent.Dash.class, name = "dash"),
        @JsonSubTypes.Type(value = CombatEvent.ConditionChange.class, name = "condition"),
        @JsonSubTypes.Type(value = CombatEvent.End.class, name = "end")
    })
    interface CombatEventMixin {}
}
