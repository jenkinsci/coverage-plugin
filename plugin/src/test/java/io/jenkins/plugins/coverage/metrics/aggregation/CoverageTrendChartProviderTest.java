package io.jenkins.plugins.coverage.metrics.aggregation;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import edu.hm.hafner.coverage.Coverage.CoverageBuilder;
import edu.hm.hafner.coverage.Metric;
import edu.hm.hafner.coverage.Value;
import hudson.model.Run;
import io.jenkins.plugins.coverage.metrics.model.Baseline;
import io.jenkins.plugins.coverage.metrics.steps.CoverageBuildAction;
import io.jenkins.plugins.metrics.model.MetricsProvider;
import io.jenkins.plugins.metrics.model.TileSize;
import io.jenkins.plugins.metrics.model.TrendChartDefinition;
import io.jenkins.plugins.util.JenkinsFacade;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Tests the class {@link CoverageTrendChartProvider}.
 *
 * @author Ullrich Hafner
 */
class CoverageTrendChartProviderTest {
    @Test
    void shouldUseIdAndNameOfCoverage() {
        var provider = createProvider();

        assertThat(provider.getId()).isEqualTo("coverage");
        assertThat(provider.getDisplayName()).isEqualTo(Messages.Coverage_displayName());
    }

    @Test
    void shouldHaveNoChartsWithoutResults() {
        assertThat(createProvider().createCharts(createRun())).isEmpty();
    }

    @Test
    void shouldHaveNoChartsForResultsOfSingleBuild() {
        var coverage = createAction("coverage", createCoverage(Metric.LINE), new Value(Metric.LOC, 100));
        when(coverage.hasMultipleResults()).thenReturn(false);

        assertThat(createProvider().createCharts(createRun(coverage))).isEmpty();

        var metrics = createAction("metrics", new Value(Metric.NCSS, 80));

        assertThat(createProvider().createCharts(createRun(coverage, metrics)))
                .extracting(TrendChartDefinition::getId)
                .containsExactly("metrics.NCSS");
    }

    @Test
    void shouldCreateCoverageChartAndChartPerAbsoluteMetric() {
        var action = createAction(
                "coverage",
                createCoverage(Metric.LINE),
                createCoverage(Metric.BRANCH),
                new Value(Metric.LOC, 100),
                new Value(Metric.NCSS, 80),
                new Value(Metric.FAN_OUT, 5));

        var charts = createProvider().createCharts(createRun(action));

        assertThat(charts)
                .extracting(TrendChartDefinition::getId)
                .containsExactly("coverage", "coverage.LOC", "coverage.NCSS");

        var coverage = charts.get(0);
        assertThat(coverage.getDisplayName()).isEqualTo("Code Coverage");
        assertThat(coverage.getDefaultSize()).isEqualTo(TileSize.WIDE);
        assertThat(coverage.isVisibleByDefault()).isTrue();
        assertThat(coverage.getUrl()).contains("coverage");

        var loc = charts.get(1);
        assertThat(loc.getDisplayName()).isEqualTo(Metric.LOC.getDisplayName());
        assertThat(loc.getDefaultSize()).isEqualTo(TileSize.SMALL);
        assertThat(loc.isVisibleByDefault()).isTrue();
        assertThat(loc.getUrl()).contains("coverage");

        assertThat(charts.get(2).isVisibleByDefault()).isFalse();
    }

    @Test
    void shouldPreferAbsoluteMetricsOfResultWithoutCoverage() {
        var coverage = createAction("coverage", createCoverage(Metric.LINE), new Value(Metric.LOC, 100));
        when(coverage.hasCoverage()).thenReturn(true);
        var metrics = createAction("metrics", new Value(Metric.LOC, 120), new Value(Metric.NCSS, 80));

        var charts = createProvider().createCharts(createRun(coverage, metrics));

        assertThat(charts)
                .extracting(TrendChartDefinition::getId)
                .containsExactly("coverage", "metrics.LOC", "metrics.NCSS");
        assertThat(charts.get(1).getUrl()).contains("metrics");
    }

    @Test
    void shouldSkipCoverageChartWithoutCoverage() {
        var action = createAction("metrics", new Value(Metric.CYCLOMATIC_COMPLEXITY, 10));

        var charts = createProvider().createCharts(createRun(action));

        assertThat(charts).extracting(TrendChartDefinition::getId).containsExactly("metrics.CYCLOMATIC_COMPLEXITY");
        assertThat(charts.get(0).getUrl()).contains("metrics");
    }

    @Test
    void shouldSkipChartsOfMetricsThatAreReportedByOtherProviders() {
        var action = createAction("metrics", new Value(Metric.LOC, 120), new Value(Metric.NCSS, 80));

        var charts = createProvider(createOtherProvider("metrics", Metric.NCSS)).createCharts(createRun(action));

        assertThat(charts).extracting(TrendChartDefinition::getId).containsExactly("metrics.LOC");
    }

    private CoverageTrendChartProvider createProvider(final MetricsProvider... others) {
        return new CoverageTrendChartProvider(new CoverageMetricsProvider(createJenkins(others)));
    }

    private MetricsProvider createOtherProvider(final String id, final Metric metric) {
        var other = mock(MetricsProvider.class);
        when(other.getId()).thenReturn(id);
        when(other.reportsMetric(any(), eq(metric))).thenReturn(true);
        return other;
    }

    private JenkinsFacade createJenkins(final MetricsProvider... providers) {
        var jenkins = mock(JenkinsFacade.class);
        when(jenkins.getExtensionsFor(MetricsProvider.class)).thenReturn(List.of(providers));
        return jenkins;
    }

    private Value createCoverage(final Metric metric) {
        return new CoverageBuilder()
                .withMetric(metric)
                .withCovered(5)
                .withMissed(5)
                .build();
    }

    private Run<?, ?> createRun(final CoverageBuildAction... actions) {
        Run<?, ?> run = mock(Run.class);
        when(run.getActions(CoverageBuildAction.class)).thenReturn(List.of(actions));
        return run;
    }

    private CoverageBuildAction createAction(final String id, final Value... values) {
        var action = mock(CoverageBuildAction.class);
        when(action.getUrlName()).thenReturn(id);
        when(action.getDisplayName()).thenReturn("Code Coverage");
        when(action.hasMultipleResults()).thenReturn(true);
        when(action.getAllValues(Baseline.PROJECT)).thenReturn(List.of(values));
        return action;
    }
}
