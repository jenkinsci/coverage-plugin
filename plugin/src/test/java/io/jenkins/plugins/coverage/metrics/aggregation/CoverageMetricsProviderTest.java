package io.jenkins.plugins.coverage.metrics.aggregation;

import static edu.hm.hafner.coverage.assertions.Assertions.*;
import static org.mockito.Mockito.*;

import edu.hm.hafner.coverage.ContainerNode;
import edu.hm.hafner.coverage.Coverage.CoverageBuilder;
import edu.hm.hafner.coverage.Metric;
import edu.hm.hafner.coverage.ModuleNode;
import edu.hm.hafner.coverage.Node;
import edu.hm.hafner.coverage.Value;
import edu.hm.hafner.util.FilteredLog;
import edu.hm.hafner.util.TreeString;
import hudson.model.Run;
import io.jenkins.plugins.coverage.metrics.model.Baseline;
import io.jenkins.plugins.coverage.metrics.steps.CoverageBuildAction;
import io.jenkins.plugins.metrics.model.MetricsProvider;
import io.jenkins.plugins.util.JenkinsFacade;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Tests the class {@link CoverageMetricsProvider}.
 *
 * @author Ullrich Hafner
 */
class CoverageMetricsProviderTest {
    private static final String PATH = "src/main/java/edu/hm/hafner/";

    @Test
    void shouldProvideCoverageAndSoftwareMetrics() {
        var provider = createProvider();

        assertThat(provider.getId()).isEqualTo("coverage");
        assertThat(provider.getDisplayName()).isEqualTo("Coverage");
        assertThat(provider.getProvidedMetrics())
                .contains(
                        Metric.LINE,
                        Metric.BRANCH,
                        Metric.MUTATION,
                        Metric.LOC,
                        Metric.CYCLOMATIC_COMPLEXITY,
                        Metric.TESTS)
                .doesNotContain(Metric.FILE, Metric.CLASS, Metric.WARNINGS, Metric.AUTHORS, Metric.CODE_CHURN);
    }

    @Test
    void shouldCreateEmptyTreeWithoutCoverageResults() {
        var run = createRun();

        var tree = createProvider().createTree(run, createLog());

        assertThat(tree.getAllFileNodes()).isEmpty();
    }

    @Test
    void shouldMergeTreesOfAllCoverageResults() {
        var run = createRun(
                createAction(createTree("A.java", Metric.LINE)), createAction(createTree("B.java", Metric.BRANCH)));

        var tree = createProvider().createTree(run, createLog());

        assertThat(tree.getAllFileNodes()).extracting(Node::getName).containsExactlyInAnyOrder("A.java", "B.java");
        assertThat(tree.getValue(Metric.LINE)).isPresent();
        assertThat(tree.getValue(Metric.BRANCH)).isPresent();
    }

    @Test
    void shouldMergeFilesOfResultsWithDifferentRoots() {
        var log = createLog();
        var coverage = createTree("Code Coverage Model", "A.java", Metric.LINE);
        var metrics = new ContainerNode("Metrics");
        metrics.addChild(createTree("metrics", "A.java", Metric.MUTATION));
        var complexity = createTree("-", "A.java", Metric.BRANCH);
        addComplexity(coverage, 3);
        addComplexity(complexity, 5);
        var run = createRun(createAction(coverage), createAction(metrics), createAction(complexity));

        var tree = createProvider().createTree(run, log);

        assertThat(tree).hasName("Coverage");
        assertThat(tree.getAllFileNodes()).singleElement().satisfies(file -> {
            assertThat(file).hasName("A.java").hasRelativePath(PATH + "A.java");
            assertThat(file.getValue(Metric.LINE)).isPresent();
            assertThat(file.getValue(Metric.BRANCH)).isPresent();
            assertThat(file.getValue(Metric.MUTATION)).isPresent();
            assertThat(file.getValue(Metric.CYCLOMATIC_COMPLEXITY))
                    .contains(new Value(Metric.CYCLOMATIC_COMPLEXITY, 5));
        });
        assertThat(tree.getChildren()).extracting(Node::getName).containsExactly("edu.hm.hafner");
        assertThat(log.getErrorMessages())
                .as("software metrics of several results are no error")
                .isEmpty();
    }

    @Test
    void shouldLogCoverageThatIsReportedBySeveralResults() {
        var log = createLog();
        var run = createRun(
                createAction(createTree("first", "A.java", Metric.LINE)),
                createAction(createTree("second", "A.java", Metric.LINE)));

        var tree = createProvider().createTree(run, log);

        assertThat(tree.getAllFileNodes()).hasSize(1);
        assertThat(log.getErrorMessages())
                .containsExactly(
                        "Errors",
                        "Coverage [LINE] of file '" + PATH + "A.java' is reported by several coverage results, "
                                + "using the worse values");
    }

    @Test
    void shouldSkipLineCoverageThatIsDerivedFromMutations() {
        var log = createLog();
        var jacoco = createTree("jacoco", "A.java", Metric.LINE);
        var pit = createTree("pit", "A.java", Metric.MUTATION);
        addCoverage(pit, Metric.LINE, 1);
        var run = createRun(createAction(jacoco), createAction(pit));

        var tree = createProvider().createTree(run, log);

        assertThat(tree.getAllFileNodes()).singleElement().satisfies(file -> {
            assertThat(file.getValue(Metric.LINE)).contains(createCoverage(Metric.LINE, 5));
            assertThat(file.getValue(Metric.MUTATION)).contains(createCoverage(Metric.MUTATION, 5));
        });
        assertThat(log.getInfoMessages())
                .containsExactly("Skipping the line coverage of the mutation results: "
                        + "it is derived from the mutations and reported by another coverage result");
        assertThat(log.getErrorMessages()).isEmpty();
        assertThat(pit.getValue(Metric.LINE)).isPresent();
    }

    @Test
    void shouldUseLineCoverageOfMutationsIfNoOtherResultReportsLines() {
        var log = createLog();
        var pit = createTree("pit", "A.java", Metric.MUTATION);
        addCoverage(pit, Metric.LINE, 1);
        var run = createRun(createAction(pit), createAction(createTree("tests", "B.java", Metric.BRANCH)));

        var tree = createProvider().createTree(run, log);

        assertThat(tree.getAllFileNodes()).hasSize(2).first().satisfies(file -> {
            assertThat(file).hasName("A.java");
            assertThat(file.getValue(Metric.LINE)).contains(createCoverage(Metric.LINE, 1));
        });
        assertThat(log.getInfoMessages()).isEmpty();
        assertThat(log.getErrorMessages()).isEmpty();
    }

    @Test
    void shouldMatchPathsOfResultsWithDifferentRootFolders() {
        var log = createLog();
        var jacoco = new ModuleNode("jacoco");
        jacoco.createPackageNode("edu.hm.hafner")
                .createFileNode("A.java", TreeString.valueOf("edu/hm/hafner/A.java"))
                .createClassNode("edu.hm.hafner.A")
                .createMethodNode("method", "()V")
                .addValue(new CoverageBuilder()
                        .withMetric(Metric.LINE)
                        .withCovered(1)
                        .withMissed(1)
                        .build());
        var metrics = new ModuleNode("metrics");
        metrics.createPackageNode("edu.hm.hafner")
                .createFileNode("A.java", TreeString.valueOf("module/" + PATH + "A.java"))
                .addValue(new Value(Metric.LOC, 20));
        var run = createRun(createAction(jacoco), createAction(metrics));

        var tree = createProvider().createTree(run, log);

        assertThat(tree.getAllFileNodes()).singleElement().satisfies(file -> {
            assertThat(file).hasRelativePath("module/" + PATH + "A.java");
            assertThat(file.getValue(Metric.LINE)).isPresent();
            assertThat(file.getValue(Metric.LOC)).contains(new Value(Metric.LOC, 20));
        });
        assertThat(log.getInfoMessages()).containsExactly("mapped 1 paths to the paths of other coverage results");
        assertThat(log.getErrorMessages()).isEmpty();
    }

    @Test
    void shouldDetectTestsOfCoverageResults() {
        var coverage = mock(CoverageBuildAction.class);
        when(coverage.getAllValues(Baseline.PROJECT)).thenReturn(List.of(new Value(Metric.LOC, 100)));
        var tests = mock(CoverageBuildAction.class);
        when(tests.getAllValues(Baseline.PROJECT)).thenReturn(List.of(new Value(Metric.TESTS, 10)));

        var provider = createProvider();

        assertThat(provider.reportsMetric(createRun(), Metric.TESTS)).isFalse();
        assertThat(provider.reportsMetric(createRun(coverage), Metric.TESTS)).isFalse();
        assertThat(provider.reportsMetric(createRun(coverage), Metric.LOC)).isTrue();
        assertThat(provider.reportsMetric(createRun(coverage, tests), Metric.TESTS))
                .isTrue();
    }

    @Test
    void shouldSkipMetricsThatAreReportedByOtherProviders() {
        var log = createLog();
        var coverage = createTree("A.java", Metric.LINE);
        addComplexity(coverage, 3);
        var metrics = new ModuleNode("metrics");
        metrics.createPackageNode("edu.hm.hafner")
                .createFileNode("B.java", TreeString.valueOf(PATH + "B.java"))
                .createClassNode("edu.hm.hafner.B")
                .createMethodNode("method", "()V")
                .addValue(new Value(Metric.CYCLOMATIC_COMPLEXITY, 5));
        var run = createRun(createAction(coverage), createAction(metrics));
        var provider = createProvider(
                createOtherProvider("metrics", Metric.CYCLOMATIC_COMPLEXITY),
                createOtherProvider(CoverageMetricsProvider.ID, Metric.LOC));

        assertThat(provider.getMetricsOfOtherProviders(run)).containsExactly(Metric.CYCLOMATIC_COMPLEXITY);

        var tree = provider.createTree(run, log);

        assertThat(tree.getAllFileNodes()).singleElement().satisfies(file -> {
            assertThat(file).hasName("A.java").hasParentName("edu.hm.hafner");
            assertThat(file.getValue(Metric.LINE)).isPresent();
            assertThat(file.getValue(Metric.CYCLOMATIC_COMPLEXITY)).isEmpty();
        });
        assertThat(log.getInfoMessages())
                .contains("Skipping the metrics [CYCLOMATIC_COMPLEXITY]: they are reported by another provider");
        assertThat(coverage.getValue(Metric.CYCLOMATIC_COMPLEXITY)).isPresent();
    }

    @Test
    void shouldKeepCrapIfComplexityIsReportedByOtherProvider() {
        var coverage = new ModuleNode("coverage");
        var method = coverage.createPackageNode("edu.hm.hafner")
                .createFileNode("A.java", TreeString.valueOf(PATH + "A.java"))
                .createClassNode("edu.hm.hafner.A")
                .createMethodNode("method", "()V");
        method.addValue(
                new CoverageBuilder(Metric.LINE).withCovered(0).withMissed(3).build());
        method.addValue(new Value(Metric.CYCLOMATIC_COMPLEXITY, 6));
        var run = createRun(createAction(coverage));

        var tree = createProvider(createOtherProvider("metrics", Metric.CYCLOMATIC_COMPLEXITY))
                .createTree(run, createLog());

        assertThat(tree.getAllMethodNodes()).singleElement().satisfies(copy -> {
            assertThat(copy.getValue(Metric.CYCLOMATIC_COMPLEXITY)).isEmpty();
            assertThat(copy.getValue(Metric.CRAP)).contains(new Value(Metric.CRAP, 42));
        });
        assertThat(tree.getValue(Metric.CRAP)).contains(new Value(Metric.CRAP, 42));
        assertThat(method.getValueMetrics()).doesNotContain(Metric.CRAP);
    }

    private CoverageMetricsProvider createProvider(final MetricsProvider... others) {
        return new CoverageMetricsProvider(createJenkins(others));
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

    private void addComplexity(final Node tree, final int complexity) {
        tree.getAllMethodNodes()
                .forEach(method -> method.addValue(new Value(Metric.CYCLOMATIC_COMPLEXITY, complexity)));
    }

    private void addCoverage(final Node tree, final Metric metric, final int covered) {
        tree.getAllMethodNodes().forEach(method -> method.addValue(createCoverage(metric, covered)));
    }

    private Value createCoverage(final Metric metric, final int covered) {
        return new CoverageBuilder()
                .withMetric(metric)
                .withCovered(covered)
                .withMissed(10 - covered)
                .build();
    }

    private Run<?, ?> createRun(final CoverageBuildAction... actions) {
        Run<?, ?> run = mock(Run.class);
        when(run.getActions(CoverageBuildAction.class)).thenReturn(List.of(actions));
        return run;
    }

    private CoverageBuildAction createAction(final Node tree) {
        var action = mock(CoverageBuildAction.class);
        when(action.getResult()).thenReturn(tree);
        return action;
    }

    private ModuleNode createTree(final String fileName, final Metric metric) {
        return createTree("Coverage", fileName, metric);
    }

    private ModuleNode createTree(final String name, final String fileName, final Metric metric) {
        var root = new ModuleNode(name);
        var method = root.createPackageNode("edu.hm.hafner")
                .createFileNode(fileName, TreeString.valueOf(PATH + fileName))
                .createClassNode("edu.hm.hafner." + fileName)
                .createMethodNode("method", "()V");
        method.addValue(new CoverageBuilder()
                .withMetric(metric)
                .withCovered(5)
                .withMissed(5)
                .build());
        return root;
    }

    private FilteredLog createLog() {
        return new FilteredLog("Errors");
    }
}
