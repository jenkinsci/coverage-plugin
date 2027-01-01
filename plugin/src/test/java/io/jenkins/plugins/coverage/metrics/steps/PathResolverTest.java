package io.jenkins.plugins.coverage.metrics.steps;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;
import static org.mockito.Mockito.mock;

import hudson.remoting.VirtualChannel;
import io.jenkins.plugins.coverage.metrics.steps.PathResolver.AgentPathResolver;
import io.jenkins.plugins.util.RemoteResultWrapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junitpioneer.jupiter.Issue;

/** Tests the class {@link PathResolver}. */
class PathResolverTest {
    @Test
    void shouldResolveFilesInWorkspaceAndSourceDirectories(@TempDir final Path workspace) throws IOException {
        createFile(workspace, "Root.java");
        createFile(workspace, "src/main/java/com/example/Foo.java");

        var result = resolve(workspace, Set.of("src/main/java"), "Root.java", "com/example/Foo.java", "Missing.java");

        assertThat(result.getResult())
                .containsExactly(entry("com/example/Foo.java", "src/main/java/com/example/Foo.java"));
        assertThat(result.getErrorMessages()).contains("- Source file 'Missing.java' not found");
        assertThat(result.getInfoMessages())
                .contains("-> finished resolving of absolute paths (found: 2, not found: 1)");
    }

    /**
     * Resolves the files of the <a href="https://github.com/egonelbre/exp/tree/main/coverage_example/demo">demo
     * project</a> of the issue.
     *
     * @param workspace
     *         the workspace with the module files
     *
     * @throws IOException
     *         if the files could not be created
     */
    @Test
    @Issue("https://github.com/jenkinsci/coverage-model/issues/263")
    void shouldResolveFilesOfGoModules(@TempDir final Path workspace) throws IOException {
        createModule(workspace, "", "hello.test");
        createModule(workspace, "hack/ext/", "ext");
        createModule(workspace, "hack/extsub/", "ext/sub");
        createFile(workspace, "main.go");
        createFile(workspace, "cpu/main.go");
        createFile(workspace, "hack/ext/sum.go");
        createFile(workspace, "hack/ext/stat/minmax.go");
        createFile(workspace, "hack/extsub/sub.go");

        var result = resolve(
                workspace,
                Set.of(),
                "hello.test/main.go",
                "hello.test/cpu/main.go",
                "ext/sum.go",
                "ext/stat/minmax.go",
                "ext/sub/sub.go");

        assertThat(result.getResult())
                .containsOnly(
                        entry("hello.test/main.go", "main.go"),
                        entry("hello.test/cpu/main.go", "cpu/main.go"),
                        entry("ext/sum.go", "hack/ext/sum.go"),
                        entry("ext/stat/minmax.go", "hack/ext/stat/minmax.go"),
                        entry("ext/sub/sub.go", "hack/extsub/sub.go"));
        assertThat(result.getErrorMessages()).isEmpty();
    }

    @Test
    void shouldNotGuessFilesOfExternalGoModules(@TempDir final Path workspace) throws IOException {
        createModule(workspace, "", "example.com/project");
        createFile(workspace, "pkg/file.go");

        var result = resolve(
                workspace, Set.of(), "example.com/project/pkg/file.go", "github.com/external/library/pkg/file.go");

        assertThat(result.getResult()).containsExactly(entry("example.com/project/pkg/file.go", "pkg/file.go"));
        assertThat(result.getErrorMessages())
                .contains("- Source file 'github.com/external/library/pkg/file.go' not found");
    }

    @Test
    void shouldRemoveLeadingSegmentsIfThereAreNoGoModules(@TempDir final Path workspace) throws IOException {
        createFile(workspace, "pkg/db/file.go");
        createFile(workspace, "db/file.go");
        createFile(workspace, "backend/cmd/main.go");
        createFile(workspace, "file.go");

        var result = resolve(
                workspace,
                Set.of("backend"),
                "github.com/example/project/pkg/db/file.go",
                "github.com/example/project/cmd/main.go",
                "github.com/example/project/other/file.go");

        assertThat(result.getResult())
                .containsOnly(
                        entry("github.com/example/project/pkg/db/file.go", "pkg/db/file.go"),
                        entry("github.com/example/project/cmd/main.go", "backend/cmd/main.go"));
        assertThat(result.getErrorMessages())
                .contains("- Source file 'github.com/example/project/other/file.go' not found");
    }

    private RemoteResultWrapper<HashMap<String, String>> resolve(
            final Path workspace, final Set<String> sourceDirectories, final String... paths) throws IOException {
        var realPath = workspace.toRealPath(); // the temporary folder might contain short names on Windows (RUNNER~1)

        return new AgentPathResolver(Set.of(paths), Set.of(), sourceDirectories)
                .invoke(realPath.toFile(), mock(VirtualChannel.class));
    }

    private void createModule(final Path workspace, final String folder, final String name) throws IOException {
        createFile(workspace, folder + "go.mod", "module " + name + "\n");
    }

    private void createFile(final Path workspace, final String fileName) throws IOException {
        createFile(workspace, fileName, "content");
    }

    private void createFile(final Path workspace, final String fileName, final String content) throws IOException {
        var file = workspace.resolve(fileName);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
