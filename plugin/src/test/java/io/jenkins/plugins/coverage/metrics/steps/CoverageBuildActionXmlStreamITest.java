package io.jenkins.plugins.coverage.metrics.steps;

import static edu.hm.hafner.coverage.Metric.BRANCH;
import static edu.hm.hafner.coverage.Metric.CYCLOMATIC_COMPLEXITY;
import static edu.hm.hafner.coverage.Metric.INSTRUCTION;
import static edu.hm.hafner.coverage.Metric.LINE;
import static edu.hm.hafner.coverage.Metric.LOC;
import static edu.hm.hafner.coverage.Metric.METHOD;
import static org.mockito.Mockito.*;
import static org.xmlunit.assertj.XmlAssert.assertThat;

import edu.hm.hafner.coverage.ChangeSet;
import edu.hm.hafner.coverage.ChangeSet.ChangeSetBuilder;
import edu.hm.hafner.coverage.Difference;
import edu.hm.hafner.coverage.FileDeltas;
import edu.hm.hafner.coverage.FileDeltas.FileDeltasBuilder;
import edu.hm.hafner.coverage.MetricAggregation;
import edu.hm.hafner.coverage.Node;
import edu.hm.hafner.coverage.Value;
import edu.hm.hafner.coverage.parser.JacocoParser;
import edu.hm.hafner.util.FilteredLog;
import edu.hm.hafner.util.SerializableTest;
import hudson.XmlFile;
import hudson.model.FreeStyleBuild;
import hudson.util.XStream2;
import io.jenkins.plugins.coverage.api.NodeXmlStream;
import io.jenkins.plugins.coverage.metrics.Assertions;
import io.jenkins.plugins.coverage.metrics.model.Baseline;
import io.jenkins.plugins.coverage.metrics.model.CoverageStatistics;
import io.jenkins.plugins.util.QualityGateResult;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Test;
import org.junitpioneer.jupiter.Issue;
import org.xmlunit.builder.Input;
import org.xmlunit.builder.Input.Builder;

/**
 * Tests the serialization of the {@link CoverageBuildAction} and its additional files (change set, file deltas).
 *
 * @author Ullrich Hafner
 */
@SuppressWarnings({"checkstyle:ClassDataAbstractionCoupling", "checkstyle:ClassFanOutComplexity"})
class CoverageBuildActionXmlStreamITest extends SerializableTest<Node> {
    private static final String ACTION_QUALIFIED_NAME = "io.jenkins.plugins.coverage.metrics.steps.CoverageBuildAction";

    private static final String MODIFIED_FILE = "Test1.java";
    private static final String MODIFIED_FILE_PATH = "test/example/" + MODIFIED_FILE;
    private static final String MODIFIED_FILE_PATH_OLD = "test/example/old/" + MODIFIED_FILE;

    @Override
    protected Node createSerializable() {
        return parseJacocoReport("jacoco-codingstyle.xml");
    }

    private Node parseJacocoReport(final String fileName) {
        return new JacocoParser()
                .parse(
                        new InputStreamReader(asInputStream(fileName), StandardCharsets.UTF_8),
                        fileName,
                        new FilteredLog("Errors"));
    }

    @Test
    void shouldRestoreAction() throws IOException {
        var xmlStream = new NodeXmlStream();
        var file = getResourceAsFile("coverage-action-1.x.xml");
        var stream = xmlStream.getStream();
        var xmlFile = new XmlFile(stream, file.toFile());
        var restored = xmlFile.read();

        var expectedMetrics = new String[] {
            "Module Coverage: 100.00% (1/1)",
            "Package Coverage: 75.00% (3/4)",
            "File Coverage: 100.00% (32/32)",
            "Class Coverage: 94.23% (49/52)",
            "Method Coverage: 95.79% (569/594)",
            "Line Coverage: 96.35% (2164/2246)",
            "Branch Coverage: 92.92% (932/1003)",
            "Instruction Coverage: 96.44% (10534/10923)",
            "Number of Tests: 305",
            "Lines of Code: 2246",
            "Cyclomatic Complexity: 1105"
        };

        assertThat(restored)
                .isInstanceOfSatisfying(
                        CoverageBuildAction.class,
                        a -> Assertions.assertThat(a.getAllValues(Baseline.PROJECT))
                                .map(v -> v.getDetails(Locale.ENGLISH))
                                .containsExactlyInAnyOrder(expectedMetrics));
        assertThat(restored)
                .isInstanceOfSatisfying(CoverageBuildAction.class, this::assertThatOnlyOverallValuesAreAvailable);
    }

    private void assertThatOnlyOverallValuesAreAvailable(final CoverageBuildAction action) {
        var statistics = action.getStatistics();
        Assertions.assertThat(statistics.getAllValues(Baseline.PROJECT, MetricAggregation.OVERALL))
                .isNotEmpty();
        Assertions.assertThat(statistics.getAllValues(Baseline.PROJECT, MetricAggregation.MAXIMUM))
                .isEmpty();
        Assertions.assertThat(statistics.getAllValues(Baseline.PROJECT, MetricAggregation.MINIMUM))
                .isEmpty();
        Assertions.assertThat(statistics.getAllDeltas(Baseline.PROJECT_DELTA, MetricAggregation.MAXIMUM))
                .isEmpty();
    }

    @Test
    void shouldStoreAndRestoreAggregatedValues() throws IOException {
        Path saved = createTempFile();

        var stream = new XStream2();

        CoverageBuildAction.registerValueListConverters(stream);
        NodeXmlStream.registerConverters(stream);

        var file = new XmlFile(stream, saved.toFile());
        file.write(createActionWithAggregatedValues());

        var xml = Input.from(saved);
        assertThat(xml)
                .nodesByXPath("//" + ACTION_QUALIFIED_NAME + "/aggregatedValues/coverage-aggregated-values")
                .hasSize(2);
        assertThat(xml)
                .nodesByXPath("//" + ACTION_QUALIFIED_NAME
                        + "/aggregatedValues/coverage-aggregated-values[aggregation='MAXIMUM']/projectValues/*")
                .extractingText()
                .containsExactly("LOC: 100", "CYCLOMATIC_COMPLEXITY: 20");

        var restored = file.read();
        assertThat(restored)
                .isInstanceOfSatisfying(CoverageBuildAction.class, this::assertThatAggregatedValuesAreRestored);
    }

    private void assertThatAggregatedValuesAreRestored(final CoverageBuildAction action) {
        var statistics = action.getStatistics();

        Assertions.assertThat(statistics.getValue(Baseline.PROJECT, CYCLOMATIC_COMPLEXITY))
                .contains(new Value(CYCLOMATIC_COMPLEXITY, 160));
        Assertions.assertThat(statistics.getValue(Baseline.PROJECT, CYCLOMATIC_COMPLEXITY, MetricAggregation.MAXIMUM))
                .contains(new Value(CYCLOMATIC_COMPLEXITY, 20));
        Assertions.assertThat(statistics.getValue(Baseline.PROJECT, CYCLOMATIC_COMPLEXITY, MetricAggregation.MINIMUM))
                .contains(new Value(CYCLOMATIC_COMPLEXITY, 1));
        Assertions.assertThat(
                        statistics.getValue(Baseline.PROJECT_DELTA, CYCLOMATIC_COMPLEXITY, MetricAggregation.MAXIMUM))
                .contains(new Difference(CYCLOMATIC_COMPLEXITY, 5));
        Assertions.assertThat(
                        statistics.getValue(Baseline.MODIFIED_LINES, CYCLOMATIC_COMPLEXITY, MetricAggregation.MAXIMUM))
                .contains(new Value(CYCLOMATIC_COMPLEXITY, 12));
        Assertions.assertThat(statistics.getValue(
                        Baseline.MODIFIED_FILES_DELTA, CYCLOMATIC_COMPLEXITY, MetricAggregation.MINIMUM))
                .contains(new Difference(CYCLOMATIC_COMPLEXITY, -1));

        Assertions.assertThat(serializeValues(action.getAllValues(Baseline.MODIFIED_LINES)))
                .containsExactly("CYCLOMATIC_COMPLEXITY: 30");
    }

    private CoverageBuildAction createActionWithAggregatedValues() {
        var statistics = new CoverageStatistics(
                Map.of(
                        MetricAggregation.OVERALL,
                        List.of(),
                        MetricAggregation.MAXIMUM,
                        List.of(Value.valueOf("LOC: 100"), new Value(CYCLOMATIC_COMPLEXITY, 20)),
                        MetricAggregation.MINIMUM,
                        List.of(new Value(CYCLOMATIC_COMPLEXITY, 1))),
                Map.of(MetricAggregation.MAXIMUM, List.of(new Difference(CYCLOMATIC_COMPLEXITY, 5))),
                Map.of(
                        MetricAggregation.OVERALL,
                        List.of(new Value(CYCLOMATIC_COMPLEXITY, 30)),
                        MetricAggregation.MAXIMUM,
                        List.of(new Value(CYCLOMATIC_COMPLEXITY, 12))),
                Map.of(),
                Map.of(),
                Map.of(MetricAggregation.MINIMUM, List.of(new Difference(CYCLOMATIC_COMPLEXITY, -1))));

        return new CoverageBuildAction(
                mock(FreeStyleBuild.class),
                CoverageRecorder.DEFAULT_ID,
                StringUtils.EMPTY,
                StringUtils.EMPTY,
                createSerializable(),
                new QualityGateResult(),
                new FilteredLog("Test"),
                "-",
                statistics,
                ChangeSet.empty(),
                FileDeltas.empty(),
                List.of(),
                false);
    }

    /**
     * Verifies that the modified lines and the indirect coverage changes are stored in a separate file (sidecar) and
     * that they survive a save and restore cycle.
     *
     * @throws IOException
     *         if the change set cannot be written or read
     */
    @Test
    void shouldSaveAndRestoreChangeSet() throws IOException {
        Path saved = createTempFile();
        var changes = new ChangeSetBuilder()
                .addModifiedLines(MODIFIED_FILE_PATH, 5, 6, 7)
                .addModifiedLines("Other.java", 1)
                .addIndirectCoverageChange(MODIFIED_FILE_PATH, 11, -1)
                .addIndirectCoverageChange(MODIFIED_FILE_PATH, 31, 1)
                .build();

        var xmlStream = new ChangeSetXmlStream();
        xmlStream.write(saved, changes);

        Assertions.assertThat(Files.readString(saved))
                .contains("<changes>")
                .contains("<sorted-set>[1]</sorted-set>")
                .contains("<sorted-set>[5, 6, 7]</sorted-set>");
        Assertions.assertThat(xmlStream.read(saved)).isEqualTo(changes);
    }

    /**
     * Verifies that the coverage deltas of the individual files are stored in a separate file (sidecar) and that they
     * survive a save and restore cycle. Otherwise, the delta columns of the file tables will vanish as soon as the
     * coverage tree has been restored from disk (i.e., after a restart of Jenkins or after the cached tree has been
     * garbage collected).
     *
     * @throws IOException
     *         if the deltas cannot be written or read
     */
    @Test
    @Issue("https://github.com/jenkinsci/coverage-plugin/issues/643")
    void shouldSaveAndRestoreFileCoverageDeltas() throws IOException {
        Path saved = createTempFile();
        var deltas = createFileCoverageDeltas();

        assertThatDeltasOfModifiedFileAreCorrect(deltas);

        var xmlStream = new FileDeltasXmlStream();
        xmlStream.write(saved, deltas);

        Assertions.assertThat(Files.readString(saved)).contains("<deltas>").contains("LINE: Δ100:39");

        var restored = xmlStream.read(saved);
        assertThatDeltasOfModifiedFileAreCorrect(restored);
        Assertions.assertThat(restored).isEqualTo(deltas);
    }

    /**
     * Verifies that the coverage deltas of old builds can still be read: they have been stored in the field
     * {@code coverageDelta} of the files in the coverage tree.
     *
     * @throws IOException
     *         if the coverage tree cannot be written or read
     */
    @Test
    void shouldRestoreTreeWithLegacyFileDeltas() throws IOException {
        Path saved = createTempFile();

        var xmlStream = new NodeXmlStream();
        var tree = createSerializable();
        xmlStream.write(saved, tree);
        var xml = Files.readString(saved);
        Assertions.assertThat(xml).doesNotContain("coverageDelta");
        Files.writeString(
                saved,
                xml.replaceFirst(
                        "(<file(?: [^>]*)?>)",
                        "$1<coverageDelta class=\"tree-map\">[LINE: Δ100:39, BRANCH: Δ25:2]</coverageDelta>"));

        var deltas = FileDeltas.fromLegacyTree(xmlStream.read(saved));

        var path = tree.getAllFileNodes().get(0).getRelativePath();
        Assertions.assertThat(deltas.hasDelta(path, LINE)).isTrue();
        Assertions.assertThat(deltas.getDelta(path, LINE)).isEqualTo(new Difference(LINE, 100, 39));
        Assertions.assertThat(deltas.getDelta(path, BRANCH)).isEqualTo(new Difference(BRANCH, 25, 2));
    }

    private void assertThatDeltasOfModifiedFileAreCorrect(final FileDeltas deltas) {
        Assertions.assertThat(deltas.hasDelta(MODIFIED_FILE_PATH, LINE)).isTrue();
        Assertions.assertThat(deltas.hasDelta(MODIFIED_FILE_PATH, BRANCH)).isTrue();
        Assertions.assertThat(deltas.getDelta(MODIFIED_FILE_PATH, LINE)).isEqualTo(new Difference(LINE, 100, 39));
        Assertions.assertThat(deltas.getDelta(MODIFIED_FILE_PATH, BRANCH)).isEqualTo(new Difference(BRANCH, 25, 2));
        Assertions.assertThat(deltas.getDelta(MODIFIED_FILE_PATH, INSTRUCTION))
                .isEqualTo(new Difference(INSTRUCTION, 1000, 111));
        Assertions.assertThat(deltas.getDelta(MODIFIED_FILE_PATH, METHOD)).isEqualTo(new Difference(METHOD, -40, 3));
    }

    private FileDeltas createFileCoverageDeltas() {
        var reference = parseJacocoReport("file-changes-test-before.xml");
        var tree = parseJacocoReport("file-changes-test-after.xml");

        var builder = new FileDeltasBuilder();
        new FileChangesProcessor()
                .attachFileCoverageDeltas(tree, reference, Map.of(MODIFIED_FILE_PATH, MODIFIED_FILE_PATH_OLD), builder);
        return builder.build();
    }

    @Test
    void shouldStoreActionCompactly() throws IOException {
        Path saved = createTempFile();

        var stream = new XStream2();

        CoverageBuildAction.registerValueListConverters(stream);
        NodeXmlStream.registerConverters(stream);

        var file = new XmlFile(stream, saved.toFile());
        var buildAction = createAction();
        file.write(buildAction);

        var xml = Input.from(saved);
        assertThat(xml)
                .nodesByXPath("//" + ACTION_QUALIFIED_NAME + "/projectValues/*")
                .hasSize(11)
                .extractingText()
                .containsExactly(
                        "MODULE: 1/1",
                        "PACKAGE: 1/1",
                        "FILE: 7/8",
                        "CLASS: 15/16",
                        "METHOD: 97/102",
                        "LINE: 294/323",
                        "BRANCH: 109/116",
                        "INSTRUCTION: 1260/1350",
                        "LOC: 323",
                        "CYCLOMATIC_COMPLEXITY: 160",
                        "CRAP: 6");

        assertThat(xml)
                .nodesByXPath("//" + ACTION_QUALIFIED_NAME + "/projectValues/coverage")
                .hasSize(8)
                .extractingText()
                .containsExactly(
                        "MODULE: 1/1",
                        "PACKAGE: 1/1",
                        "FILE: 7/8",
                        "CLASS: 15/16",
                        "METHOD: 97/102",
                        "LINE: 294/323",
                        "BRANCH: 109/116",
                        "INSTRUCTION: 1260/1350");

        assertThatDifferencesAreCorrectlyStored(xml, "differences");
        assertThatDifferencesAreCorrectlyStored(xml, "modifiedLinesDifferences");
        assertThatDifferencesAreCorrectlyStored(xml, "modifiedFilesDifferences");

        assertThatValuesAreCorrectlyStored(xml, "modifiedLinesCoverage");
        assertThatValuesAreCorrectlyStored(xml, "modifiedFilesCoverage");
        assertThatValuesAreCorrectlyStored(xml, "indirectCoverageChanges");

        var action = file.read();
        assertThat(action)
                .isNotNull()
                .isInstanceOfSatisfying(CoverageBuildAction.class, this::assertThatActionIsCorrectlyDeserialized);
    }

    private void assertThatDifferencesAreCorrectlyStored(final Builder xml, final String name) {
        assertThat(xml)
                .nodesByXPath("//" + ACTION_QUALIFIED_NAME + "/" + name + "/*")
                .hasSize(4)
                .extractingText()
                .containsExactly("LINE: Δ10", "BRANCH: Δ-10", "LOC: Δ-50", "CYCLOMATIC_COMPLEXITY: Δ50");
    }

    private void assertThatValuesAreCorrectlyStored(final Builder xml, final String name) {
        assertThat(xml)
                .nodesByXPath("//" + ACTION_QUALIFIED_NAME + "/" + name + "/*")
                .hasSize(4)
                .extractingText()
                .containsExactly("LINE: 3/4", "BRANCH: 2/2", "MODULE: 1/1", "LOC: 123");
    }

    private void assertThatActionIsCorrectlyDeserialized(final CoverageBuildAction action) {
        Assertions.assertThat(serializeValues(action.getAllValues(Baseline.PROJECT)))
                .containsExactly(
                        "MODULE: 1/1",
                        "PACKAGE: 1/1",
                        "FILE: 7/8",
                        "CLASS: 15/16",
                        "METHOD: 97/102",
                        "LINE: 294/323",
                        "BRANCH: 109/116",
                        "INSTRUCTION: 1260/1350",
                        "LOC: 323",
                        "CYCLOMATIC_COMPLEXITY: 160",
                        "CRAP: 6");

        assertThatValuesAreCorrectlyDeserialized(action, Baseline.MODIFIED_FILES);
        assertThatValuesAreCorrectlyDeserialized(action, Baseline.MODIFIED_LINES);
        assertThatValuesAreCorrectlyDeserialized(action, Baseline.INDIRECT);
        assertThatDifferencesAreCorrectlyDeserialized(action, Baseline.PROJECT_DELTA);
        assertThatDifferencesAreCorrectlyDeserialized(action, Baseline.MODIFIED_FILES_DELTA);
        assertThatDifferencesAreCorrectlyDeserialized(action, Baseline.MODIFIED_LINES_DELTA);
    }

    private void assertThatValuesAreCorrectlyDeserialized(final CoverageBuildAction action, final Baseline baseline) {
        Assertions.assertThat(serializeValues(action.getAllValues(baseline)))
                .containsExactly("MODULE: 1/1", "LINE: 3/4", "BRANCH: 2/2", "LOC: 123");
    }

    private void assertThatDifferencesAreCorrectlyDeserialized(
            final CoverageBuildAction action, final Baseline baseline) {
        Assertions.assertThat(serializeValues(action.getAllDeltas(baseline)))
                .containsExactly("LINE: Δ10", "BRANCH: Δ-10", "LOC: Δ-50", "CYCLOMATIC_COMPLEXITY: Δ50");
    }

    private static List<String> serializeValues(final List<? extends Value> values) {
        return values.stream().map(Value::serialize).collect(Collectors.toList());
    }

    CoverageBuildAction createAction() {
        var tree = createSerializable();

        return new CoverageBuildAction(
                mock(FreeStyleBuild.class),
                CoverageRecorder.DEFAULT_ID,
                StringUtils.EMPTY,
                StringUtils.EMPTY,
                tree,
                new QualityGateResult(),
                new FilteredLog("Test"),
                "-",
                createDifferences(),
                createCoverages(),
                createDifferences(),
                createCoverages(),
                createDifferences(),
                createCoverages(),
                false);
    }

    private List<? extends Difference> createDifferences() {
        return List.of(
                new Difference(LINE, 10),
                new Difference(BRANCH, -10),
                new Difference(LOC, -50),
                new Difference(CYCLOMATIC_COMPLEXITY, 50));
    }

    private List<? extends Value> createCoverages() {
        return List.of(
                Value.valueOf("LINE: 3/4"),
                Value.valueOf("BRANCH: 2/2"),
                Value.valueOf("MODULE: 1/1"),
                Value.valueOf("LOC: 123"));
    }
}
