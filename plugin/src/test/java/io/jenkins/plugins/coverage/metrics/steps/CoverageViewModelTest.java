package io.jenkins.plugins.coverage.metrics.steps;

import static io.jenkins.plugins.coverage.metrics.steps.CoverageViewModel.*;
import static net.javacrumbs.jsonunit.assertj.JsonAssertions.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import edu.hm.hafner.coverage.ChangeSet;
import edu.hm.hafner.coverage.ChangeSet.ChangeSetBuilder;
import edu.hm.hafner.coverage.Coverage;
import edu.hm.hafner.coverage.Coverage.CoverageBuilder;
import edu.hm.hafner.coverage.FileDeltas;
import edu.hm.hafner.coverage.FileNode;
import edu.hm.hafner.coverage.FileNodeFixture;
import edu.hm.hafner.coverage.Metric;
import edu.hm.hafner.coverage.ModuleNode;
import edu.hm.hafner.coverage.Node;
import edu.hm.hafner.coverage.parser.PitestParser;
import edu.hm.hafner.util.FilteredLog;
import hudson.model.Run;
import io.jenkins.plugins.bootstrap5.MessagesViewModel;
import io.jenkins.plugins.coverage.metrics.AbstractCoverageTest;
import io.jenkins.plugins.coverage.metrics.restapi.FileCoverageApiModel;
import io.jenkins.plugins.coverage.metrics.steps.CoverageTableModel.CoverageRow;
import io.jenkins.plugins.util.QualityGateResult;
import java.io.File;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.function.Function;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Test;
import org.junitpioneer.jupiter.DefaultLocale;
import org.junitpioneer.jupiter.Issue;

/**
 * Tests the class {@link CoverageViewModel}.
 *
 * @author Ullrich Hafner
 * @author Florian Orendi
 */
class CoverageViewModelTest extends AbstractCoverageTest {
    @Test
    void shouldReportOverview() {
        var model = createModelFromCodingStyleReport();

        var overview = model.getOverview();

        var expectedMetrics = List.of("Package", "File", "Class", "Method", "Line", "Branch", "Instruction");
        assertThat(overview.getMetrics()).containsExactlyElementsOf(expectedMetrics);

        var expectedCovered = List.of(4, 7, 15, 97, 294, 109, 1260);
        assertThat(overview.getCovered()).containsExactlyElementsOf(expectedCovered);
        ensureValidPercentages(overview.getCoveredPercentages());

        var expectedMissed = List.of(0, 1, 1, 5, 29, 7, 90);
        assertThat(overview.getMissed()).containsExactlyElementsOf(expectedMissed);
        ensureValidPercentages(overview.getMissedPercentages());

        assertThatJson(overview).node("metrics").isArray().containsExactlyElementsOf(expectedMetrics);
        assertThatJson(overview).node("covered").isArray().containsExactlyElementsOf(expectedCovered);
        assertThatJson(overview).node("missed").isArray().containsExactlyElementsOf(expectedMissed);

        assertThat(model.getTableModel(ABSOLUTE_COVERAGE_TABLE_ID).getRows())
                .anySatisfy(row -> assertThat(row)
                        .isInstanceOfSatisfying(
                                CoverageRow.class,
                                coverageRow -> assertThat(
                                                coverageRow.getFileName().getDisplay())
                                        .contains(
                                                "title=\"edu/hm/hafner/util/",
                                                "data-bs-toggle=\"tooltip\" data-bs-placement=\"top\"")));

        assertThat(model.getTableRows(ABSOLUTE_COVERAGE_TABLE_ID))
                .startsWith("[{\"branchCoverage\":{\"display\":\"<div ");
    }

    @Test
    @DefaultLocale("fr")
    @Issue("https://github.com/jenkinsci/coverage-plugin/issues/733")
    void shouldUseEnglishLocalWhenRenderingNumbers() {
        var model = createModelFromCodingStyleReport();

        assertThat(model.getTableModel(ABSOLUTE_COVERAGE_TABLE_ID).getRows())
                .anySatisfy(
                        row -> assertThat(row)
                                .isInstanceOfSatisfying(
                                        CoverageRow.class,
                                        coverageRow -> assertThat(coverageRow
                                                        .getLineCoverage()
                                                        .getDisplay())
                                                .contains(
                                                        "linear-gradient(90deg, #FFCC0050 80.000000%, transparent 80.000000%")));
    }

    private static void ensureValidPercentages(final List<Double> percentages) {
        assertThat(percentages)
                .allSatisfy(d -> assertThat(d).isLessThanOrEqualTo(100.0).isGreaterThanOrEqualTo(0.0));
    }

    @Test
    void shouldProvideIndirectCoverageChanges() {
        var node = createIndirectCoverageChangesNode();

        var model = createModel(node, createIndirectCoverageChanges());

        assertThat(model.hasIndirectCoverageChanges()).isTrue();
    }

    private Node createIndirectCoverageChangesNode() {
        var root = new ModuleNode("root");
        for (int file = 0; file < 5; file++) {
            var fileNode = new FileNode("File-" + file, "path");

            for (int line = 0; line < 2; line++) {
                new FileNodeFixture(fileNode).withCounters(10 + line, 1, 1);
            }
            root.addChild(fileNode);
        }
        return root;
    }

    private ChangeSet createIndirectCoverageChanges() {
        var builder = new ChangeSetBuilder();
        for (int line = 0; line < 2; line++) {
            builder.addIndirectCoverageChange("path", 10 + line, 2);
        }
        return builder.build();
    }

    /**
     * Verifies that the table of the indirect coverage changes contains the mutations of the affected lines.
     */
    @Test
    void shouldProvideMutationCoverageOfIndirectCoverageChanges() {
        var tree = readResult("mutations.xml", new PitestParser());
        var path = tree.getAllFileNodes().stream()
                .filter(file -> "CoberturaParser.java".equals(file.getName()))
                .findFirst()
                .orElseThrow()
                .getRelativePath();
        var changes = new ChangeSetBuilder()
                .addIndirectCoverageChange(path, 137, 1) // SURVIVED
                .addIndirectCoverageChange(path, 148, 1) // KILLED
                .addIndirectCoverageChange(path, 138, -1) // NO_COVERAGE
                .addIndirectCoverageChange(path, 195, -1) // 2 x NO_COVERAGE
                .build();

        var model = createModel(tree, changes);

        assertThat(model.hasIndirectCoverageChanges()).isTrue();
        assertThat(model.getTableModel(INDIRECT_COVERAGE_TABLE_ID).getRows())
                .singleElement()
                .isInstanceOfSatisfying(CoverageRow.class, row -> {
                    assertThat(row.getCoverageOfNode(Metric.LINE)).isEqualTo(createCoverage(Metric.LINE, 2, 2));
                    assertThat(row.getCoverageOfNode(Metric.MUTATION)).isEqualTo(createCoverage(Metric.MUTATION, 1, 4));
                    assertThat(row.getMutationCoverageDelta().getSort())
                            .isNotEqualTo(CoverageTableModel.NO_COVERAGE.getSort());
                    assertThat(row.getCoverageOfNode(Metric.TEST_STRENGTH))
                            .isEqualTo(createCoverage(Metric.TEST_STRENGTH, 1, 1));
                    assertThat(row.getTestStrengthDelta().getSort())
                            .isNotEqualTo(CoverageTableModel.NO_COVERAGE.getSort());
                });
    }

    /**
     * Creates a coverage value for the specified metric.
     *
     * @param metric the metric of the coverage
     * @param covered the number of covered items
     * @param missed the number of missed items
     * @return the coverage value
     */
    private Coverage createCoverage(final Metric metric, final int covered, final int missed) {
        return new CoverageBuilder(metric)
                .withCovered(covered)
                .withMissed(missed)
                .build();
    }

    @Test
    void shouldProvideRightTableModelById() {
        var model = createModelFromCodingStyleReport();
        assertThat(model.getTableModel(MODIFIED_LINES_COVERAGE_TABLE_ID))
                .isInstanceOf(ModifiedLinesCoverageTableModel.class);
        assertThat(model.getTableModel(INDIRECT_COVERAGE_TABLE_ID)).isInstanceOf(IndirectCoverageChangesTable.class);
        assertThat(model.getTableModel(ABSOLUTE_COVERAGE_TABLE_ID)).isInstanceOf(CoverageTableModel.class);

        assertThatExceptionOfType(NoSuchElementException.class).isThrownBy(() -> model.getTableModel("wrong-id"));
    }

    @Test
    void shouldProvideFileCoverageApi() {
        var model = createModel(createIndirectCoverageChangesNode(), createIndirectCoverageChanges());

        assertThat(model.getDynamic("files")).isInstanceOf(FileCoverageApiModel.class);
        assertThat(model.getDynamic("info")).isInstanceOf(MessagesViewModel.class);
    }

    private CoverageViewModel createModelFromCodingStyleReport() {
        return createModel(readJacocoResult("jacoco-codingstyle.xml"));
    }

    private CoverageViewModel createModel(final Node node) {
        return createModel(node, ChangeSet.empty());
    }

    private CoverageViewModel createModel(final Node node, final ChangeSet changes) {
        return new CoverageViewModel(
                createRun(),
                "id",
                StringUtils.EMPTY,
                node,
                changes,
                FileDeltas.empty(),
                createStatistics(),
                new QualityGateResult(),
                "-",
                new FilteredLog("Errors"),
                Function.identity(),
                Function.identity());
    }

    private Run<?, ?> createRun() {
        Run<?, ?> run = mock(Run.class);
        when(run.getRootDir()).thenReturn(new File("build-folder-without-source-files"));
        return run;
    }
}
