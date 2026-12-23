package io.jenkins.plugins.coverage.metrics.steps;

import edu.hm.hafner.coverage.FileNode;
import hudson.Extension;
import hudson.model.Run;
import io.jenkins.plugins.coverage.metrics.source.CoverageMarkerFactory;
import io.jenkins.plugins.coverage.metrics.source.SourceCodeFacade;
import io.jenkins.plugins.prism.LineAnnotation;
import io.jenkins.plugins.prism.Marker;
import io.jenkins.plugins.prism.SourceFile;
import io.jenkins.plugins.prism.SourceMarkerProvider;
import io.jenkins.plugins.prism.SourceMarkers;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Provides the coverage of the lines and the mutations that have not been killed for the source code views of other
 * plugins. The coverage of the lines is shown by a stripe, so it does not hide the markers of other plugins.
 *
 * <p>
 * The coverage of the lines is taken from a single coverage result, since the results of different tools might
 * contradict each other. The results of mutation tests (e.g., PIT) are used only if there is no other result: their line
 * coverage is derived from the mutations. The mutations of all results are shown.
 * </p>
 *
 * @author Ullrich Hafner
 */
@Extension
public class CoverageMarkerProvider extends SourceMarkerProvider {
    static final String ID = "coverage";

    private static final SourceCodeFacade SOURCE_CODE_FACADE = new SourceCodeFacade();

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public String getDisplayName() {
        return Messages.Coverage_Link_Name();
    }

    @Override
    public SourceMarkers createMarkers(final Run<?, ?> run, final SourceFile file) {
        var results = run.getActions(CoverageBuildAction.class).stream()
                .flatMap(action -> findFile(run, action, file))
                .toList();

        var factory = new CoverageMarkerFactory();
        List<Marker> markers = new ArrayList<>();
        List<LineAnnotation> annotations = new ArrayList<>();
        results.stream()
                .filter(result -> !result.file().getLinesWithCoverage().isEmpty())
                .min(Comparator.comparing(FileResult::hasMutations))
                .map(result -> factory.createStripes(result.file(), result.id()))
                .ifPresent(coverage -> {
                    markers.addAll(coverage.markers());
                    annotations.addAll(coverage.annotations());
                });
        results.forEach(result -> markers.addAll(factory.createMutationMarkers(result.file(), result.id())));
        return new SourceMarkers(markers, annotations);
    }

    private Stream<FileResult> findFile(final Run<?, ?> run, final CoverageBuildAction action, final SourceFile file) {
        return action.getResult().getAllFileNodes().stream()
                .filter(node -> SOURCE_CODE_FACADE.isStoredAs(
                        run.getRootDir(), action.getUrlName(), node.getRelativePath(), file))
                .limit(1)
                .map(node -> new FileResult(action.getUrlName(), node));
    }

    /**
     * The coverage of the file in one of the coverage results of the build.
     *
     * @param id
     *         the ID of the coverage results
     * @param file
     *         the coverage of the file
     */
    private record FileResult(String id, FileNode file) {
        boolean hasMutations() {
            return !file.getMutations().isEmpty();
        }
    }
}
