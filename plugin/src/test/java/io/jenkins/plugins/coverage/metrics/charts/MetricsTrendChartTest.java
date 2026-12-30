package io.jenkins.plugins.coverage.metrics.charts;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import edu.hm.hafner.coverage.Metric;
import edu.hm.hafner.coverage.Value;
import edu.hm.hafner.echarts.Build;
import edu.hm.hafner.echarts.BuildResult;
import edu.hm.hafner.echarts.ChartModelConfiguration;
import edu.hm.hafner.echarts.ChartModelConfiguration.AxisType;
import edu.hm.hafner.echarts.line.LineSeries;
import io.jenkins.plugins.coverage.metrics.model.CoverageStatistics;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests the class {@link MetricsTrendChart}.
 *
 * @author Ullrich Hafner
 */
class MetricsTrendChartTest {
    private static final Set<Metric> METRICS = Set.of(Metric.LOC, Metric.CYCLOMATIC_COMPLEXITY);

    @Test
    void shouldFixMinimumAndMaximumByDefault() {
        var model = new MetricsTrendChart(METRICS, true).create(createResults(), createConfiguration());

        assertThat(model.getSeries()).hasSize(2);
        assertThat(model.getRangeMin()).isEqualTo(100.0);
        assertThat(model.getRangeMax()).isEqualTo(9000.0);
    }

    @Test
    void shouldFixOnlyMinimumIfMaximumIsAdaptive() {
        var model = new MetricsTrendChart(METRICS, true, true).create(createResults(), createConfiguration());

        assertThat(model.getSeries()).hasSize(2);
        assertThat(model.getRangeMin()).isEqualTo(100.0);
        assertThat(model.getRangeMax()).isNull();
    }

    @ParameterizedTest(name = "Adaptive maximum: {0}")
    @ValueSource(booleans = {true, false})
    void shouldShowGapIfMetricIsMissingInOlderBuilds(final boolean adaptiveMaximum) {
        var results = List.of(
                createResult(2, new Value(Metric.LOC, 9000), new Value(Metric.CYCLOMATIC_COMPLEXITY, 100)),
                createResult(1, new Value(Metric.LOC, 8000)));

        var model = new MetricsTrendChart(METRICS, true, adaptiveMaximum).create(results, createConfiguration());

        assertThat(model.getSeries())
                .extracting(LineSeries::getName, LineSeries::getData)
                .containsExactlyInAnyOrder(
                        tuple(Metric.LOC.getDisplayName(), List.of(8000.0, 9000.0)),
                        tuple(Metric.CYCLOMATIC_COMPLEXITY.getDisplayName(), List.of(Double.NaN, 100.0)));
        assertThat(model.getRangeMin()).isEqualTo(100.0);
        assertThat(model.toString()).contains("[null,100.0]");
    }

    private List<BuildResult<CoverageStatistics>> createResults() {
        return List.of(createResult(1, new Value(Metric.LOC, 9000), new Value(Metric.CYCLOMATIC_COMPLEXITY, 100)));
    }

    private BuildResult<CoverageStatistics> createResult(final int buildNumber, final Value... values) {
        return new BuildResult<>(
                new Build(buildNumber),
                new CoverageStatistics(List.of(values), List.of(), List.of(), List.of(), List.of(), List.of()));
    }

    private ChartModelConfiguration createConfiguration() {
        ChartModelConfiguration configuration = mock(ChartModelConfiguration.class);
        when(configuration.getAxisType()).thenReturn(AxisType.BUILD);
        return configuration;
    }
}
