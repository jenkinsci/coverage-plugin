package io.jenkins.plugins.coverage.metrics.steps;

import static org.assertj.core.api.Assertions.*;

import edu.hm.hafner.coverage.ChangeSet.ChangeSetBuilder;
import edu.hm.hafner.coverage.ContainerNode;
import edu.hm.hafner.coverage.Difference;
import edu.hm.hafner.coverage.FileDeltas;
import edu.hm.hafner.coverage.Metric;
import edu.hm.hafner.coverage.ModuleNode;
import edu.hm.hafner.coverage.Node;
import io.jenkins.plugins.coverage.metrics.AbstractModifiedFilesCoverageTest;
import java.util.AbstractMap.SimpleEntry;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Test class for {@link FileChangesProcessor}.
 *
 * @author Florian Orendi
 */
class FileChangesProcessorTest extends AbstractModifiedFilesCoverageTest {

    private static final String DUPLICATE_FILE =
            "org/mapstruct/extensions/spring/converter/ConversionServiceAdapter.java";

    @Test
    void shouldAttachChangedCodeLines() {
        var changes = createChangeSet(createCoverageTree());

        assertThat(changes.getModifiedLines(getPathOfFileWithModifiedLines()))
                .containsExactly(5, 6, 7, 8, 9, 14, 15, 16, 17, 18, 20, 21, 22, 33, 34, 35, 36);
        assertThat(changes.getModifiedLines(getNameOfFileWithoutModifiedLines()))
                .isEmpty();
    }

    @Test
    void shouldAttachFileCoverageDelta() {
        var deltas = createFileDeltas(createCoverageTree());

        verifyFileCoverageDeltaOfTestFile1(deltas);
    }

    @Test
    void shouldAttachIndirectCoverageChanges() {
        var changes = createChangeSet(createCoverageTree());

        assertThat(changes.getIndirectCoverageChanges(getPathOfFileWithModifiedLines()))
                .containsExactly(new SimpleEntry<>(11, -1), new SimpleEntry<>(29, -1), new SimpleEntry<>(31, 1));
    }

    /**
     * Verifies the file coverage delta of {@link #getPathOfFileWithModifiedLines() the modified file}.
     *
     * @param deltas
     *         The coverage deltas of the files
     */
    private void verifyFileCoverageDeltaOfTestFile1(final FileDeltas deltas) {
        var path = getPathOfFileWithModifiedLines();
        assertThat(deltas.getDelta(path, Metric.LINE)).isEqualTo(new Difference(Metric.LINE, 100, 39));
        assertThat(deltas.getDelta(path, Metric.BRANCH)).isEqualTo(new Difference(Metric.BRANCH, 25, 2));
        assertThat(deltas.getDelta(path, Metric.INSTRUCTION)).isEqualTo(new Difference(Metric.INSTRUCTION, 1000, 111));
        assertThat(deltas.getDelta(path, Metric.METHOD)).isEqualTo(new Difference(Metric.METHOD, -40, 3));
        assertThat(deltas.getDelta(path, Metric.CLASS)).isEqualTo(Difference.nullObject(Metric.CLASS));
        assertThat(deltas.getDelta(path, Metric.FILE)).isEqualTo(Difference.nullObject(Metric.FILE));
    }

    @Test
    void shouldHandleDuplicateFilesWhenAttachingChangedLines() {
        var first = readJacocoResult("jacoco_mod1.xml");
        var second = readJacocoResult("jacoco_mod2.xml");

        var combined = Node.merge(List.of(first, second));
        var processor = new FileChangesProcessor();
        assertThatCode(() -> processor.attachChangedCodeLines(combined, Map.of(), new ChangeSetBuilder()))
                .doesNotThrowAnyException();
    }

    @Test
    void shouldHandleDuplicateFilesWhenAttachingFileCoverageDeltas() {
        var current = Node.merge(List.of(readJacocoResult("jacoco_mod1.xml"), readJacocoResult("jacoco_mod2.xml")));

        var reference = Node.merge(List.of(readJacocoResult("jacoco_mod1.xml"), readJacocoResult("jacoco_mod2.xml")));

        var builder = new FileDeltas.FileDeltasBuilder();
        var oldPathMapping = Map.of(DUPLICATE_FILE, DUPLICATE_FILE);

        assertThatCode(() -> new FileChangesProcessor()
                        .attachFileCoverageDeltas(current, reference, oldPathMapping, builder))
                .doesNotThrowAnyException();
    }

    @Test
    void shouldHandleDuplicateFilesWhenAttachingIndirectCoverageChanges() {
        var current = Node.merge(List.of(readJacocoResult("jacoco_mod1.xml"), readJacocoResult("jacoco_mod2.xml")));

        var reference = Node.merge(List.of(readJacocoResult("jacoco_mod1.xml"), readJacocoResult("jacoco_mod2.xml")));

        var builder = new ChangeSetBuilder();
        var oldPathMapping = Map.of(DUPLICATE_FILE, DUPLICATE_FILE);

        assertThatCode(() -> new FileChangesProcessor()
                        .attachIndirectCoveragesChanges(current, reference, Map.of(), oldPathMapping, builder))
                .doesNotThrowAnyException();
    }

    @Test
    void shouldHandleDuplicateFilesOnlyInReferenceTree() {
        var current = readJacocoResult("jacoco_mod1.xml");

        var reference = Node.merge(List.of(readJacocoResult("jacoco_mod1.xml"), readJacocoResult("jacoco_mod2.xml")));

        var builder = new FileDeltas.FileDeltasBuilder();
        var oldPathMapping = Map.of(DUPLICATE_FILE, DUPLICATE_FILE);

        assertThatCode(() -> new FileChangesProcessor()
                        .attachFileCoverageDeltas(current, reference, oldPathMapping, builder))
                .doesNotThrowAnyException();
    }

    @Test
    void shouldMergeCoverageOfDuplicateFiles() {
        var current =
                Node.merge(List.of(readJacocoResult("jacoco_mod1.xml"), readJacocoResult("jacoco_mod2_covered.xml")));

        var reference = readJacocoResult("jacoco_mod1.xml");

        var builder = new ChangeSetBuilder();
        var oldPathMapping = Map.of(DUPLICATE_FILE, DUPLICATE_FILE);

        new FileChangesProcessor()
                .attachIndirectCoveragesChanges(current, reference, Map.of(), oldPathMapping, builder);

        assertThat(builder.build().getIndirectCoverageChanges(DUPLICATE_FILE))
                .containsExactly(new SimpleEntry<>(16, 1));
    }

    @Test
    void shouldHandleConflictingMcdcPairTotals() {
        var first = readVectorCastResult("vectorcast-duplicate-mcdc-1.xml");
        var second = readVectorCastResult("vectorcast-duplicate-mcdc-2.xml");

        var current = new ContainerNode("current");

        var firstModule = new ModuleNode("module-one");
        firstModule.addAllChildren(first.getChildren());

        var secondModule = new ModuleNode("module-two");
        secondModule.addAllChildren(second.getChildren());

        current.addChild(firstModule);
        current.addChild(secondModule);

        var duplicatePath = first.getAllFileNodes().getFirst().getRelativePath();
        var reference = readVectorCastResult("vectorcast-duplicate-mcdc-1.xml");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new FileChangesProcessor()
                        .attachFileCoverageDeltas(
                                current,
                                reference,
                                Map.of(duplicatePath, duplicatePath),
                                new FileDeltas.FileDeltasBuilder()))
                .withMessageContaining("Cannot merge coverage information for line 10");
    }
}
