package io.jenkins.plugins.coverage.metrics.steps;

import static org.assertj.core.api.Assertions.*;

import edu.hm.hafner.util.FilteredLog;
import hudson.model.Run;
import io.jenkins.plugins.coverage.metrics.AbstractCoverageITest;
import io.jenkins.plugins.coverage.metrics.source.SourceCodeFacade;
import io.jenkins.plugins.prism.CollectOptions;
import io.jenkins.plugins.prism.SourceCodeViewModel;
import io.jenkins.plugins.prism.SourceStore;
import java.io.IOException;
import java.util.List;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.Test;

/**
 * Tests the class {@link CoverageMarkerProvider}.
 *
 * @author Ullrich Hafner
 */
class CoverageMarkerProviderITest extends AbstractCoverageITest {
    private static final String FILE = "src/main/java/edu/hm/Foo.java";
    private static final String OTHER_FILE = "src/main/java/edu/other/Foo.java";
    private static final String EMPTY_FILE = "src/main/java/edu/hm/Empty.java";
    private static final String JACOCO = "[[parser: 'JACOCO', pattern: 'jacoco.xml']]";
    private static final String PIT = "[[parser: 'PIT', pattern: 'pit.xml']]";

    @Test
    void shouldShowCoverageAndMutations() throws IOException {
        var build = record(
                createJob(), recordCoverage("pit", PIT, "LAST_BUILD"), recordCoverage("jacoco", JACOCO, "LAST_BUILD"));

        var view = createView(build, FILE);

        assertThat(view.getElementsByClass("prism-marker"))
                .extracting(e -> e.attr("id"), e -> e.attr("data-severity"), e -> e.hasClass("prism-marker--gutter"))
                .containsExactly(
                        tuple("coverage-jacoco-L2-2", "success", true),
                        tuple("coverage-pit-mutations-L2", "error", false),
                        tuple("coverage-jacoco-L3-3", "error", true));
        assertThat(view.getElementsByClass("prism-marker--navigable")).isEmpty();
        assertThat(view.getElementsByClass("prism-line__annotation"))
                .extracting(e -> e.attr("data-line"), Element::text, e -> e.attr("data-marker-provider"))
                .containsExactly(tuple("2", "1", "coverage"), tuple("3", "0", "coverage"));
        assertThat(createView(build, OTHER_FILE).getElementsByClass("prism-marker"))
                .extracting(e -> e.attr("id"))
                .containsExactly("coverage-jacoco-L1-1");
    }

    @Test
    void shouldShowLineCoverageOfMutationsIfThereIsNoOtherCoverage() throws IOException {
        var build = record(createJob(), recordCoverage("pit", PIT, "LAST_BUILD"));

        assertThat(createView(build, FILE).getElementsByClass("prism-marker"))
                .extracting(e -> e.attr("id"))
                .containsExactly("coverage-pit-L2-2", "coverage-pit-mutations-L2");
    }

    @Test
    void shouldShowCoverageOfFilesOfOtherPlugins() throws IOException, InterruptedException {
        var job = createJob();
        var build = record(job, recordCoverage("jacoco", JACOCO, "NEVER"));
        assertThat(SourceStore.of(build).isEmpty()).isTrue();

        store(job, build, FILE, OTHER_FILE);

        assertThat(createView(build, FILE).getElementsByClass("prism-marker"))
                .extracting(e -> e.attr("id"))
                .containsExactly("coverage-jacoco-L2-2", "coverage-jacoco-L3-3");
    }

    @Test
    void shouldShowNothingForFileWithoutCoveredLines() throws IOException {
        var build = record(createJob(), recordCoverage("jacoco", JACOCO, "LAST_BUILD"));

        assertThat(createView(build, EMPTY_FILE).getElementsByClass("prism-marker"))
                .isEmpty();
    }

    @Test
    void shouldFindFileByNameInReportOrBySuffix() throws InterruptedException {
        var job = createJob();
        var build = record(job, recordCoverage("jacoco", JACOCO, "NEVER"));
        var alias = "./" + FILE;
        store(job, build, alias, OTHER_FILE);
        var file = SourceStore.of(build).find(FILE).orElseThrow();
        var facade = new SourceCodeFacade();

        assertThat(facade.isStoredAs(build.getRootDir(), "jacoco", alias, file)).isTrue();
        assertThat(facade.isStoredAs(build.getRootDir(), "jacoco", "edu/hm/Foo.java", file))
                .isTrue();
        assertThat(facade.isStoredAs(build.getRootDir(), "jacoco", OTHER_FILE, file))
                .isFalse();
        assertThat(facade.isStoredAs(build.getRootDir(), "jacoco", "Foo.java", file))
                .as("Several files with the same name")
                .isFalse();
    }

    private void store(final WorkflowJob job, final Run<?, ?> build, final String... files)
            throws InterruptedException {
        SourceStore.of(build)
                .collect(
                        build,
                        getWorkspace(job),
                        List.of(files),
                        new CollectOptions.Builder("other", "id").build(),
                        new FilteredLog("Errors"));
    }

    private Document createView(final Run<?, ?> build, final String path) throws IOException {
        var store = SourceStore.of(build);
        var file = store.find(path).orElseThrow();
        try (var reader = store.openReader(file)) {
            var view = new SourceCodeViewModel.Builder(build, path)
                    .withMarkersOfProviders(file)
                    .build(reader);
            assertThat(view).isInstanceOf(SourceCodeViewModel.class);
            return Jsoup.parse(((SourceCodeViewModel) view).getSourceCode());
        }
    }

    private Run<?, ?> record(final WorkflowJob job, final String... steps) {
        setPipelineScript(job, String.join("\n", steps));
        return buildSuccessfully(job);
    }

    private String recordCoverage(final String id, final String tools, final String retention) {
        return "recordCoverage id: '%s', name: '%s', tools: %s, sourceCodeRetention: '%s'"
                .formatted(id, id, tools, retention);
    }

    private WorkflowJob createJob() {
        var job = createPipeline();
        createFileInWorkspace(job, FILE, "class Foo {\n  int a;\n  int b;\n}\n");
        createFileInWorkspace(job, OTHER_FILE, "class Foo {}\n");
        createFileInWorkspace(job, EMPTY_FILE, "interface Empty {}\n");
        createFileInWorkspace(job, "jacoco.xml", """
                <report name="jacoco">
                  <package name="edu/hm">
                    <class name="edu/hm/Foo" sourcefilename="Foo.java"/>
                    <sourcefile name="Foo.java">
                      <line nr="2" mi="0" ci="1" mb="0" cb="0"/>
                      <line nr="3" mi="1" ci="0" mb="0" cb="0"/>
                      <counter type="LINE" missed="1" covered="1"/>
                    </sourcefile>
                    <class name="edu/hm/Empty" sourcefilename="Empty.java"/>
                    <sourcefile name="Empty.java"/>
                  </package>
                  <package name="edu/other">
                    <class name="edu/other/Foo" sourcefilename="Foo.java"/>
                    <sourcefile name="Foo.java">
                      <line nr="1" mi="0" ci="1" mb="0" cb="0"/>
                      <counter type="LINE" missed="0" covered="1"/>
                    </sourcefile>
                  </package>
                </report>
                """);
        createFileInWorkspace(job, "pit.xml", """
                <mutations>
                  <mutation detected="false" status="SURVIVED" numberOfTestsRun="1">
                    <sourceFile>Foo.java</sourceFile>
                    <mutatedClass>edu.hm.Foo</mutatedClass>
                    <mutatedMethod>run</mutatedMethod>
                    <methodDescription>()V</methodDescription>
                    <lineNumber>2</lineNumber>
                    <mutator>org.pitest.mutationtest.engine.gregor.mutators.MathMutator</mutator>
                    <indexes><index>1</index></indexes>
                    <blocks><block>1</block></blocks>
                    <killingTest/>
                    <description>Replaced addition with subtraction</description>
                  </mutation>
                </mutations>
                """);
        return job;
    }
}
