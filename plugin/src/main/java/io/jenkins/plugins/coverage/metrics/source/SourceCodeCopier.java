package io.jenkins.plugins.coverage.metrics.source;

import edu.hm.hafner.coverage.FileNode;
import edu.hm.hafner.util.FilteredLog;
import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.FilePath;
import hudson.model.Run;
import io.jenkins.plugins.prism.CollectOptions;
import io.jenkins.plugins.prism.SourceCodeRetention;
import io.jenkins.plugins.prism.SourceStore;
import java.util.List;

/**
 * Copies the source code files with coverage information from the agent to the {@link SourceStore} of the build. The
 * files are stored in their original form (encoded as UTF-8): the coverage is highlighted when a file is shown in the
 * user interface, see {@link SourceCodeFacade}. Files that are also referenced by other plugins (e.g., by warnings) are
 * stored only once.
 */
public class SourceCodeCopier {
    /** The name of the plugin in the consumers of the {@link SourceStore}. */
    static final String CONSUMER = "coverage";

    private final Run<?, ?> build;
    private final FilePath workspace;
    private final String id;

    /**
     * Creates a copier for the passed build.
     *
     * @param build
     *         the build which processes the source code
     * @param workspace
     *         the workspace which contains the source code files
     * @param id
     *         the ID of the coverage results
     */
    public SourceCodeCopier(@NonNull final Run<?, ?> build, @NonNull final FilePath workspace, final String id) {
        this.build = build;
        this.workspace = workspace;
        this.id = id;
    }

    /**
     * Copies the source code files to the source store of the build, depending on the retention strategy. Afterward,
     * the source code files of previous builds are deleted, if required by the retention strategy.
     *
     * @param files
     *         the files to copy
     * @param sourceCodeEncoding
     *         the encoding of the source code files, the default encoding of the agent is used if the encoding is
     *         blank or not supported
     * @param sourceCodeRetention
     *         the source code retention strategy
     * @param log
     *         the log
     *
     * @throws InterruptedException
     *         if the copying has been interrupted
     */
    public void copySourceFiles(
            final List<FileNode> files,
            final String sourceCodeEncoding,
            final SourceCodeRetention sourceCodeRetention,
            final FilteredLog log)
            throws InterruptedException {
        var paths = files.stream().map(FileNode::getRelativePath).toList();
        var options = createOptions(id)
                .withSourceCodeEncoding(sourceCodeEncoding)
                .withRetention(sourceCodeRetention)
                .build();
        SourceStore.of(build).collect(build, workspace, paths, options, log);

        // the files of older builds are stored in a folder of the coverage plugin
        sourceCodeRetention.cleanup(build, SourceCodeFacade.getCoverageSourcesDirectory(id), log);
    }

    /**
     * Creates the options to collect the source code files of the coverage results with the specified ID.
     *
     * @param id
     *         the ID of the coverage results
     *
     * @return the options builder
     */
    static CollectOptions.Builder createOptions(final String id) {
        return new CollectOptions.Builder(CONSUMER, id);
    }

    /**
     * Returns the consumer of the {@link SourceStore} for the coverage results with the specified ID.
     *
     * @param id
     *         the ID of the coverage results
     *
     * @return the consumer
     */
    static String getConsumer(final String id) {
        return createOptions(id).build().getConsumer();
    }
}
