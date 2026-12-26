package io.jenkins.plugins.coverage.metrics.aggregation;

import edu.hm.hafner.coverage.Metric;
import edu.hm.hafner.coverage.MetricAggregation;
import edu.hm.hafner.coverage.Value;
import edu.hm.hafner.util.VisibleForTesting;
import hudson.model.Run;
import io.jenkins.plugins.coverage.metrics.charts.CoverageTrendChart;
import io.jenkins.plugins.coverage.metrics.charts.MetricsTrendChart;
import io.jenkins.plugins.coverage.metrics.model.Baseline;
import io.jenkins.plugins.coverage.metrics.model.CoverageStatistics;
import io.jenkins.plugins.coverage.metrics.steps.CoverageBuildAction;
import io.jenkins.plugins.echarts.GenericBuildActionIterator.BuildActionIterable;
import io.jenkins.plugins.metrics.model.TileSize;
import io.jenkins.plugins.metrics.model.TrendChartDefinition;
import io.jenkins.plugins.metrics.model.TrendChartProvider;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.jenkinsci.plugins.variant.OptionalExtension;

/**
 * Provides the trend charts of the coverage plugin. For each coverage result of a build, there is a chart with all
 * coverage metrics (and other percentages, e.g., the test success rate) and a small chart for each absolute metric
 * (e.g., the lines of code or the complexity). If an absolute metric is reported by several results (e.g., the lines of
 * code are reported by JaCoCo and by the metrics parser), there is only one chart for this metric: the result without
 * coverage (i.e., the result of the software metrics) wins. Metrics that are reported by another provider (e.g., the
 * software metrics of the step {@code recordMetrics}) are skipped, see
 * {@link CoverageMetricsProvider#getMetricsOfOtherProviders(Run)}. The charts of a result are available as soon as at
 * least two builds have this result.
 *
 * @author Ullrich Hafner
 */
@OptionalExtension(requirePlugins = "metrics-aggregation", ordinal = -10)
public class CoverageTrendChartProvider extends TrendChartProvider {
    /** Absolute metrics that are not shown, same as in the trend charts of the coverage plugin. */
    private static final Set<Metric> IGNORED_METRICS = EnumSet.of(
            Metric.ACCESS_TO_FOREIGN_DATA,
            Metric.WEIGHED_METHOD_COUNT,
            Metric.NUMBER_OF_ACCESSORS,
            Metric.WEIGHT_OF_CLASS,
            Metric.FAN_OUT);
    /** Absolute metrics that are shown by default. */
    private static final Set<Metric> VISIBLE_METRICS =
            EnumSet.of(Metric.LOC, Metric.CYCLOMATIC_COMPLEXITY, Metric.TESTS);

    private final CoverageMetricsProvider metricsProvider;

    /**
     * Creates a new provider.
     */
    public CoverageTrendChartProvider() {
        this(new CoverageMetricsProvider());
    }

    @VisibleForTesting
    CoverageTrendChartProvider(final CoverageMetricsProvider metricsProvider) {
        super();

        this.metricsProvider = metricsProvider;
    }

    @Override
    public String getId() {
        return CoverageMetricsProvider.ID;
    }

    @Override
    public String getDisplayName() {
        return Messages.Coverage_displayName();
    }

    @Override
    public List<TrendChartDefinition> createCharts(final Run<?, ?> run) {
        var actions = run.getActions(CoverageBuildAction.class).stream()
                .filter(CoverageBuildAction::hasMultipleResults)
                .toList();

        List<TrendChartDefinition> charts = new ArrayList<>();
        actions.stream()
                .map(this::createCoverageChart)
                .flatMap(Optional::stream)
                .forEach(charts::add);

        var skipped = metricsProvider.getMetricsOfOtherProviders(run);
        Map<Metric, CoverageBuildAction> metrics = new EnumMap<>(Metric.class);
        actions.stream()
                .sorted(Comparator.comparing(CoverageBuildAction::hasCoverage)) // results without coverage win
                .forEach(action -> getMetrics(action).stream()
                        .filter(metric -> !isPercentage(metric))
                        .filter(metric -> !IGNORED_METRICS.contains(metric))
                        .filter(metric -> !skipped.contains(metric))
                        .forEach(metric -> metrics.putIfAbsent(metric, action)));
        metrics.forEach((metric, action) -> charts.add(createMetricChart(action, metric)));

        return charts;
    }

    private Set<Metric> getMetrics(final CoverageBuildAction action) {
        return action.getAllValues(Baseline.PROJECT).stream()
                .map(Value::getMetric)
                .filter(metric -> !metric.isContainer())
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(Metric.class)));
    }

    private Optional<TrendChartDefinition> createCoverageChart(final CoverageBuildAction action) {
        var percentages = getMetrics(action).stream()
                .filter(CoverageTrendChartProvider::isPercentage)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(Metric.class)));
        if (percentages.stream().noneMatch(Metric::isCoverage)) {
            return Optional.empty();
        }
        var history = createHistory(action);
        return Optional.of(new TrendChartDefinition(
                        action.getUrlName(),
                        action.getDisplayName(),
                        configuration -> new CoverageTrendChart(
                                        percentages, false, true, MetricAggregation.getDefault())
                                .create(history, configuration))
                .withSize(TileSize.WIDE)
                .withUrl(action.getUrlName()));
    }

    private TrendChartDefinition createMetricChart(final CoverageBuildAction action, final Metric metric) {
        var history = createHistory(action);
        var chart = new TrendChartDefinition(
                        action.getUrlName() + "." + metric.name(),
                        metric.getDisplayName(),
                        configuration -> new MetricsTrendChart(
                                        Set.of(metric), true, true, MetricAggregation.getDefault())
                                .create(history, configuration))
                .withUrl(action.getUrlName());
        if (VISIBLE_METRICS.contains(metric)) {
            return chart;
        }
        return chart.hiddenByDefault();
    }

    private static boolean isPercentage(final Metric metric) {
        return metric.getUnit().isPercentage();
    }

    private BuildActionIterable<CoverageBuildAction, CoverageStatistics> createHistory(
            final CoverageBuildAction action) {
        return new BuildActionIterable<>(
                CoverageBuildAction.class,
                Optional.of(action),
                other -> action.getUrlName().equals(other.getUrlName()),
                CoverageBuildAction::getStatistics);
    }
}
