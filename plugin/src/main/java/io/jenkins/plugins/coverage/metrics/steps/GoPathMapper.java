package io.jenkins.plugins.coverage.metrics.steps;

import edu.hm.hafner.coverage.parser.GoModuleResolver;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import org.apache.commons.lang3.StringUtils;

/**
 * Maps the paths of Go coverage reports to possible files. Go reports the import path of a file (e.g., {@code
 * example.com/module/package/file.go}) rather than the location in the workspace.
 */
class GoPathMapper {
    private static final String GO_SUFFIX = ".go";
    private static final String SLASH = "/";
    private static final int MINIMUM_SEGMENTS = 2;

    /** Maps import paths to files (relative to the workspace). */
    private final Map<String, String> files = new HashMap<>();

    /**
     * Creates a new instance of {@link GoPathMapper}. Scans the workspace for Go modules if there is at least one Go
     * file.
     *
     * @param paths
     *         the paths of the coverage report
     * @param workspace
     *         the workspace to scan for Go modules
     */
    GoPathMapper(final Set<String> paths, final Path workspace) {
        var importPaths = paths.stream().filter(this::isGoFile).toList();
        if (!importPaths.isEmpty()) {
            var resolver = new GoModuleResolver(workspace);
            for (String importPath : importPaths) {
                resolver.resolve(importPath).ifPresent(file -> files.put(importPath, file));
            }
        }
    }

    /**
     * Returns the possible files for the specified path of a coverage report. If the Go modules of the report are part
     * of the workspace, then the file is uniquely defined by the module. Otherwise, the leading segments of the import
     * path will be removed one after another, since the module name typically does not exist as a folder.
     *
     * @param path
     *         the path of the coverage report
     *
     * @return the possible files, the best match is the first element
     */
    List<String> findCandidates(final String path) {
        if (!isGoFile(path)) {
            return List.of();
        }
        if (files.isEmpty()) {
            return removeLeadingSegments(path);
        }
        return files.containsKey(path) ? List.of(files.get(path)) : List.of();
    }

    private List<String> removeLeadingSegments(final String path) {
        var segments = List.of(StringUtils.split(path, SLASH));

        return IntStream.rangeClosed(1, segments.size() - MINIMUM_SEGMENTS)
                .mapToObj(start -> String.join(SLASH, segments.subList(start, segments.size())))
                .toList();
    }

    private boolean isGoFile(final String path) {
        return path.endsWith(GO_SUFFIX);
    }
}
