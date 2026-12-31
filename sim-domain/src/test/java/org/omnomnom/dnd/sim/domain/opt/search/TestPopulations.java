package org.omnomnom.dnd.sim.domain.opt.search;

import java.util.ArrayList;
import java.util.List;
import org.omnomnom.dnd.sim.domain.core.FloatOrder;
import org.omnomnom.dnd.sim.domain.opt.evaluation.EvalResult;
import org.omnomnom.dnd.sim.domain.opt.evaluation.Interval;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;

/**
 * NSGA-II results made by hand, for tests of what is built from a result. The members are ranked and given their
 * crowding distances by the sort a run uses, so a test chooses the ranks by choosing who dominates whom and does not
 * depend on how any fight goes.
 */
public final class TestPopulations {

    private static final int RUNS = 10;

    private TestPopulations() {}

    /**
     * One member of a population: a build and its objective vector, in the order of the objectives (reliability,
     * offense, survival, efficiency, control, support), each higher is better.
     */
    public record Member(Genome genome, double reliability, double offense, double survival, double efficiency, double control) {

        double[] objectives() {
            return new double[] {reliability, offense, survival, efficiency, control, 0};
        }

        /** The solo result that has these objectives. */
        EvalResult result() {
            Interval none = new Interval(0, 0, 0, 0);
            return new EvalResult(100 * reliability, reliability, survival, survival, offense, -efficiency, -efficiency, control, RUNS,
                    new EvalResult.Confidence(none, none, none));
        }
    }

    /**
     * The result of a run that ends with these members as its population, in this order: every member ranked, and the
     * front (rank 0) ordered by crowding distance, as a run returns it.
     */
    public static Nsga2.Result of(Member... members) {
        List<Nsga2.Individual> population = new ArrayList<>();
        for (Member member : members) {
            population.add(new Nsga2.Individual(member.genome(), member.result(), member.objectives()));
        }
        Nsga2.assignRanksAndCrowding(population);
        List<Nsga2.Individual> front = population.stream()
                .filter(individual -> individual.rank() == 0)
                .sorted(FloatOrder.descendingBy(Nsga2.Individual::crowding))
                .toList();
        return new Nsga2.Result(front, List.copyOf(population), 0);
    }
}
