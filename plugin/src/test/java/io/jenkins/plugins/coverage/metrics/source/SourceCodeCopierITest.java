package io.jenkins.plugins.coverage.metrics.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import edu.hm.hafner.coverage.FileNode;
import edu.hm.hafner.util.FilteredLog;
import hudson.FilePath;
import hudson.model.Run;
import io.jenkins.plugins.prism.SourceCodeRetention;
import io.jenkins.plugins.prism.SourceStore;
import io.jenkins.plugins.util.IntegrationTestWithJenkinsPerSuite;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junitpioneer.jupiter.Issue;

/**
 * Tests the class {@link SourceCodeCopier}. The files are stored in the {@link SourceStore} of the build and are read
 * with the {@link SourceCodeFacade}.
 *
 * @author Ullrich Hafner
 */
class SourceCodeCopierITest extends IntegrationTestWithJenkinsPerSuite {
    private static final Charset WINDOWS_1252 = Charset.forName("windows-1252");
    private static final String ID = "coverage";

    /**
     * Verifies that the source files are stored as UTF-8 files, even if the source files use another encoding.
     *
     * @param workspace
     *         the workspace with the source files
     * @param buildFolder
     *         the build folder on the controller
     *
     * @throws IOException
     *         if the files could not be read or written
     * @throws InterruptedException
     *         if copying has been interrupted
     */
    @Test
    void shouldStoreSourceFilesWithExtendedAsciiCharactersAsUtf8(
            @TempDir final Path workspace, @TempDir final Path buildFolder) throws IOException, InterruptedException {
        Files.write(
                workspace.resolve("Example.m"),
                List.of("function y = example()", "% Copyright 2026, Café Corporation", "y = 1;"),
                WINDOWS_1252);

        var log = copy(workspace, buildFolder, "windows-1252", SourceCodeRetention.LAST_BUILD, "Example.m");

        assertThat(log.getErrorMessages()).isEmpty();
        var facade = new SourceCodeFacade();
        assertThat(facade.hasSourceFile(buildFolder.toFile(), ID, "Example.m")).isTrue();
        assertThat(facade.canRead(buildFolder.toFile(), ID, "Example.m")).isTrue();
        assertThat(facade.readLines(buildFolder.toFile(), ID, "Example.m"))
                .containsExactly("function y = example()", "% Copyright 2026, Café Corporation", "y = 1;");
        assertThat(facade.hasStoredSourceCode(buildFolder.toFile(), ID)).isTrue();
        assertThat(facade.hasStoredSourceCode(buildFolder.toFile(), "other")).isFalse();
        assertThat(SourceStore.of(buildFolder).find("Example.m"))
                .hasValueSatisfying(file -> assertThat(file.getConsumers()).containsExactly("coverage:" + ID));
    }

    /**
     * Verifies that the default encoding of the agent is used if no encoding has been specified.
     *
     * @param workspace
     *         the workspace with the source files
     * @param buildFolder
     *         the build folder on the controller
     *
     * @throws IOException
     *         if the files could not be read or written
     * @throws InterruptedException
     *         if copying has been interrupted
     */
    @Test
    void shouldUseDefaultEncodingOfAgent(@TempDir final Path workspace, @TempDir final Path buildFolder)
            throws IOException, InterruptedException {
        Files.writeString(workspace.resolve("Foo.java"), "// Grüße aus München", Charset.defaultCharset());

        var log = copy(workspace, buildFolder, "", SourceCodeRetention.LAST_BUILD, "Foo.java");

        assertThat(log.getErrorMessages()).isEmpty();
        assertThat(new SourceCodeFacade().readLines(buildFolder.toFile(), ID, "Foo.java"))
                .containsExactly("// Grüße aus München");
    }

    /**
     * Verifies that only the files of the coverage results with the same ID are shown: files of other consumers of
     * the {@link SourceStore} might refer to a different file in the workspace.
     *
     * @param workspace
     *         the workspace with the source files
     * @param buildFolder
     *         the build folder on the controller
     *
     * @throws IOException
     *         if the files could not be read or written
     * @throws InterruptedException
     *         if copying has been interrupted
     */
    @Test
    void shouldIgnoreFilesOfOtherConsumers(@TempDir final Path workspace, @TempDir final Path buildFolder)
            throws IOException, InterruptedException {
        Files.writeString(workspace.resolve("Foo.java"), "class Foo {}");

        Run<?, ?> build = mock(Run.class);
        when(build.getRootDir()).thenReturn(buildFolder.toFile());
        new SourceCodeCopier(build, new FilePath(workspace.toFile()), "other")
                .copySourceFiles(
                        List.of(new FileNode("", "Foo.java")),
                        StandardCharsets.UTF_8.name(),
                        SourceCodeRetention.LAST_BUILD,
                        new FilteredLog("Errors"));

        var facade = new SourceCodeFacade();
        assertThat(SourceStore.of(buildFolder).find("Foo.java")).isPresent();
        assertThat(facade.hasSourceFile(buildFolder.toFile(), "other", "Foo.java"))
                .isTrue();
        assertThat(facade.hasSourceFile(buildFolder.toFile(), ID, "Foo.java")).isFalse();
        assertThat(facade.canRead(buildFolder.toFile(), ID, "Foo.java")).isFalse();
        assertThat(facade.hasStoredSourceCode(buildFolder.toFile(), ID)).isFalse();
    }

    /**
     * Verifies that the source code is not available if the content of the stored files has been deleted.
     *
     * @param workspace
     *         the workspace with the source files
     * @param buildFolder
     *         the build folder on the controller
     *
     * @throws IOException
     *         if the files could not be read or written
     * @throws InterruptedException
     *         if copying has been interrupted
     */
    @Test
    void shouldNotReportDeletedFiles(@TempDir final Path workspace, @TempDir final Path buildFolder)
            throws IOException, InterruptedException {
        Files.writeString(workspace.resolve("Foo.java"), "class Foo {}");

        copy(workspace, buildFolder, StandardCharsets.UTF_8.name(), SourceCodeRetention.LAST_BUILD, "Foo.java");

        var facade = new SourceCodeFacade();
        assertThat(facade.hasStoredSourceCode(buildFolder.toFile(), ID)).isTrue();

        try (var files = Files.list(buildFolder.resolve(SourceStore.FOLDER))) {
            for (Path file : files.filter(file -> !file.endsWith("index.json")).toList()) {
                Files.delete(file);
            }
        }

        assertThat(facade.hasStoredSourceCode(buildFolder.toFile(), ID)).isFalse();
        assertThat(facade.canRead(buildFolder.toFile(), ID, "Foo.java")).isFalse();
    }

    /**
     * Verifies that files that are not found in the workspace are skipped.
     *
     * @param workspace
     *         the workspace with the source files
     * @param buildFolder
     *         the build folder on the controller
     *
     * @throws IOException
     *         if the files could not be read or written
     * @throws InterruptedException
     *         if copying has been interrupted
     */
    @Test
    void shouldSkipMissingSourceFiles(@TempDir final Path workspace, @TempDir final Path buildFolder)
            throws IOException, InterruptedException {
        Files.createDirectories(workspace.resolve("src"));
        Files.writeString(workspace.resolve("src/Foo.java"), "class Foo {}");

        var log = copy(
                workspace,
                buildFolder,
                StandardCharsets.UTF_8.name(),
                SourceCodeRetention.LAST_BUILD,
                "src/Foo.java",
                "src/Missing.java");

        assertThat(log.getInfoMessages()).anyMatch(message -> message.contains("1 not found"));
        var facade = new SourceCodeFacade();
        assertThat(facade.readLines(buildFolder.toFile(), ID, "src/Foo.java")).containsExactly("class Foo {}");
        assertThat(facade.canRead(buildFolder.toFile(), ID, "src/Missing.java")).isFalse();
    }

    /**
     * Regression test for issue #771: pre-existing workspace directories must not be deleted. The source store does
     * not create any files in the workspace.
     *
     * @param workspace
     *         the workspace with the source files
     * @param buildFolder
     *         the build folder on the controller
     *
     * @throws IOException
     *         if the files could not be written
     * @throws InterruptedException
     *         if copying has been interrupted
     */
    @Test
    @Issue("https://github.com/jenkinsci/coverage-plugin/issues/771")
    void shouldNotTouchTheWorkspace(@TempDir final Path workspace, @TempDir final Path buildFolder)
            throws IOException, InterruptedException {
        Path existingDir = workspace.resolve(ID);
        Files.createDirectories(existingDir);
        Path sentinelFile = existingDir.resolve("important-project-file.txt");
        Files.writeString(sentinelFile, "This file must not be deleted by the coverage plugin!");
        Files.writeString(workspace.resolve("Foo.java"), "class Foo {}");

        var log =
                copy(workspace, buildFolder, StandardCharsets.UTF_8.name(), SourceCodeRetention.LAST_BUILD, "Foo.java");

        assertThat(log.getErrorMessages()).isEmpty();
        assertThat(sentinelFile).exists().hasContent("This file must not be deleted by the coverage plugin!");
        try (var files = Files.list(workspace)) {
            assertThat(files.map(Path::getFileName).map(Path::toString)).containsExactlyInAnyOrder(ID, "Foo.java");
        }
    }

    /**
     * Verifies that no source files are stored if the retention strategy is {@link SourceCodeRetention#NEVER}.
     *
     * @param workspace
     *         the workspace with the source files
     * @param buildFolder
     *         the build folder on the controller
     *
     * @throws IOException
     *         if the files could not be written
     * @throws InterruptedException
     *         if copying has been interrupted
     */
    @Test
    void shouldNotStoreSourceFilesIfRetentionIsNever(@TempDir final Path workspace, @TempDir final Path buildFolder)
            throws IOException, InterruptedException {
        Files.writeString(workspace.resolve("Foo.java"), "class Foo {}");

        var log = copy(workspace, buildFolder, StandardCharsets.UTF_8.name(), SourceCodeRetention.NEVER, "Foo.java");

        assertThat(log.getErrorMessages()).isEmpty();
        assertThat(buildFolder.resolve(SourceStore.FOLDER)).doesNotExist();
        assertThat(buildFolder.resolve(SourceCodeFacade.COVERAGE_SOURCES_DIRECTORY))
                .doesNotExist();
        assertThat(new SourceCodeFacade().hasStoredSourceCode(buildFolder.toFile(), ID))
                .isFalse();
    }

    /**
     * Verifies that the source files of a previous build are removed if the retention is
     * {@link SourceCodeRetention#LAST_BUILD}: both the files in the {@link SourceStore} and the files in the folder of
     * older versions of the plugin.
     *
     * @param workspace
     *         the workspace with the source files
     * @param previousFolder
     *         the build folder of the previous build
     * @param buildFolder
     *         the build folder of the current build
     *
     * @throws IOException
     *         if the files could not be written
     * @throws InterruptedException
     *         if copying has been interrupted
     */
    @Test
    void shouldRemoveFilesOfPreviousBuild(
            @TempDir final Path workspace, @TempDir final Path previousFolder, @TempDir final Path buildFolder)
            throws IOException, InterruptedException {
        Files.writeString(workspace.resolve("Foo.java"), "class Foo {}");
        copy(workspace, previousFolder, StandardCharsets.UTF_8.name(), SourceCodeRetention.EVERY_BUILD, "Foo.java");
        var legacyFolder = previousFolder.resolve(SourceCodeFacade.getCoverageSourcesDirectory(ID));
        Files.createDirectories(legacyFolder);
        Files.writeString(legacyFolder.resolve("Foo.java.zip"), "zipped");

        Run<?, ?> previous = mock(Run.class);
        when(previous.getRootDir()).thenReturn(previousFolder.toFile());
        when(previous.getDisplayName()).thenReturn("#1");
        Run<?, ?> build = mock(Run.class);
        when(build.getRootDir()).thenReturn(buildFolder.toFile());
        doReturn(previous).when(build).getPreviousCompletedBuild();

        var log = new FilteredLog("Errors");
        new SourceCodeCopier(build, new FilePath(workspace.toFile()), ID)
                .copySourceFiles(
                        List.of(new FileNode("", "Foo.java")),
                        StandardCharsets.UTF_8.name(),
                        SourceCodeRetention.LAST_BUILD,
                        log);

        assertThat(log.getErrorMessages()).isEmpty();
        var facade = new SourceCodeFacade();
        assertThat(facade.hasStoredSourceCode(previousFolder.toFile(), ID)).isFalse();
        assertThat(legacyFolder).doesNotExist();
        assertThat(facade.hasStoredSourceCode(buildFolder.toFile(), ID)).isTrue();
    }

    private FilteredLog copy(
            final Path workspace,
            final Path buildFolder,
            final String encoding,
            final SourceCodeRetention retention,
            final String... paths)
            throws InterruptedException {
        Run<?, ?> build = mock(Run.class);
        when(build.getRootDir()).thenReturn(buildFolder.toFile());
        var log = new FilteredLog("Errors");

        new SourceCodeCopier(build, new FilePath(workspace.toFile()), ID)
                .copySourceFiles(
                        Arrays.stream(paths).map(path -> new FileNode("", path)).toList(), encoding, retention, log);
        return log;
    }
}
