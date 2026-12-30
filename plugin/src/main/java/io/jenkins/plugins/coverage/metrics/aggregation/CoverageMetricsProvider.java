package io.jenkins.plugins.coverage.metrics.aggregation;

import edu.hm.hafner.coverage.FileNode;
import edu.hm.hafner.coverage.Metric;
import edu.hm.hafner.coverage.Metric.MetricValueType;
import edu.hm.hafner.coverage.ModuleNode;
import edu.hm.hafner.coverage.Node;
import edu.hm.hafner.coverage.Value;
import edu.hm.hafner.util.FilteredLog;
import edu.hm.hafner.util.TreeString;
import edu.hm.hafner.util.VisibleForTesting;
import hudson.model.Run;
import io.jenkins.plugins.coverage.metrics.model.Baseline;
import io.jenkins.plugins.coverage.metrics.steps.CoverageBuildAction;
import io.jenkins.plugins.metrics.model.MetricsProvider;
import io.jenkins.plugins.metrics.model.PathMatcher;
import io.jenkins.plugins.metrics.model.PathPrefix;
import io.jenkins.plugins.util.JenkinsFacade;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.jenkinsci.plugins.variant.OptionalExtension;

/**
 * Provides the metrics of the coverage plugin: the code coverage, mutation coverage, tests, and the software metrics
 * (e.g., lines of code or complexity). The files of all coverage results of a build are matched by their paths (see {@link PathMatcher}) and merged into a
 * single tree.
 *
 * @author Ullrich Hafner
 */
@OptionalExtension(requirePlugins = "metrics-aggregation")
public class CoverageMetricsProvider extends MetricsProvider {
    static final String ID = "coverage";

    private final JenkinsFacade jenkins;

    /**
     * Creates a new provider.
     */
    public CoverageMetricsProvider() {
        this(new JenkinsFacade());
    }

    @VisibleForTesting
    CoverageMetricsProvider(final JenkinsFacade jenkins) {
        super();

        this.jenkins = jenkins;
    }

    /**
     * Returns the software metrics of the specified build that are reported by another provider as well. E.g., the
     * software metrics that have been recorded with the step {@code recordMetrics} of the metrics aggregation plugin
     * are also part of the coverage results if the reports have been recorded with the parser {@code METRICS}. These
     * metrics are skipped by this provider, so they are not reported twice.
     *
     * @param run
     *         the build to check
     * @return the metrics that are reported by another provider
     */
    Set<Metric> getMetricsOfOtherProviders(final Run<?, ?> run) {
        var others = jenkins.getExtensionsFor(MetricsProvider.class).stream()
                .filter(provider -> !ID.equals(provider.getId()))
                .toList();
        return getProvidedMetrics().stream()
                .filter(metric -> metric.getType() != MetricValueType.COVERAGE)
                .filter(metric -> others.stream().anyMatch(provider -> provider.reportsMetric(run, metric)))
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(Metric.class)));
    }

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public String getDisplayName() {
        return Messages.Coverage_displayName();
    }

    @Override
    public Set<Metric> getProvidedMetrics() {
        return Arrays.stream(Metric.values())
                .filter(metric -> !metric.isContainer())
                .filter(metric -> metric.getType() != MetricValueType.FILE_METRIC)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(Metric.class)));
    }

    /**
     * Returns whether one of the coverage results of the specified build contains values of the specified metric. E.g.,
     * the coverage results contain tests if the JUnit reports have been recorded with the coverage plugin.
     *
     * @param run the run to get the coverage results from
     * @param metric the metric to check
     * @return {@code true} if the coverage results contain the metric, {@code false} otherwise
     */
    @Override
    public boolean reportsMetric(final Run<?, ?> run, final Metric metric) {
        return run.getActions(CoverageBuildAction.class).stream()
                .map(action -> action.getAllValues(Baseline.PROJECT))
                .flatMap(Collection::stream)
                .map(Value::getMetric)
                .anyMatch(metric::equals);
    }

    /**
     * Creates the tree with the files of all coverage results of the build. The results of different coverage steps
     * (e.g., code coverage, software metrics, and mutation coverage) usually contain the same files. Since the roots of
     * these results have different names, {@link Node#merge(List)} would not merge them but put them side by side into
     * a container. Therefore, the files of all results are merged by their path. Paths that are relative to different
     * folders (e.g., JaCoCo did not find the source files, but the metrics parser did) are matched by the
     * {@link PathMatcher} first. Coverage metrics (e.g., line
     * coverage) that are reported for the same file by several results are logged as errors, for the software metrics
     * the worse value is used silently (e.g., the cyclomatic complexity is reported by JaCoCo and by the metrics
     * parser). The line coverage of mutation results (e.g., PIT) is derived from the mutations. It is skipped if
     * another coverage result of the build (e.g., JaCoCo) reports the line coverage as well.
     *
     * @param run the run to get the coverage results from
     * @param log the logger for messages and errors
     * @return the tree with the merged files of all coverage results
     */
    @Override
    public Node createTree(final Run<?, ?> run, final FilteredLog log) {
        var actions = run.getActions(CoverageBuildAction.class);
        var skippedOfResults = getSkippedMetricsOfResults(actions, getMetricsOfOtherProviders(run), log);
        var results = getFilesOfResults(actions, skippedOfResults);
        var matcher = new PathMatcher(results.stream()
                .map(filesOfResult -> filesOfResult.stream().map(this::getPath).collect(Collectors.toSet()))
                .toList());

        Map<String, FileNode> files = new TreeMap<>();
        Map<String, String> packages = new HashMap<>();
        int mapped = 0;
        int prefixed = 0;
        for (int result = 0; result < results.size(); result++) {
            Map<String, String> mappings = new TreeMap<>();
            for (FileNode file : results.get(result)) {
                var original = getPath(file);
                var path = matcher.match(result, original, log);
                if (!path.equals(original)) {
                    mappings.put(original, path);
                }
            }
            mapped += mappings.size();
            var prefix = PathPrefix.find(mappings);
            for (FileNode file : results.get(result)) {
                var original = getPath(file);
                var path = mappings.getOrDefault(original, original);
                if (prefix.isPresent() && !mappings.containsKey(original)) {
                    path = prefix.get() + original;
                    prefixed++;
                }
                var copy = copyWithout(file, skippedOfResults.get(result));
                copy.setRelativePath(TreeString.valueOf(path));
                packages.putIfAbsent(path, file.getParentName());
                files.merge(path, copy, (existing, added) -> merge(existing, added, log));
            }
        }
        if (mapped > 0) {
            log.logInfo("mapped %d paths to the paths of other coverage results", mapped);
        }
        if (prefixed > 0) {
            log.logInfo("added the source folder to the %d other paths of these coverage results", prefixed);
        }

        var root = new ModuleNode(getDisplayName());
        files.forEach(
                (path, file) -> root.findOrCreatePackageNode(packages.get(path)).addChild(file));
        return root;
    }

    // the metrics to skip for each coverage result: the line coverage of mutation results is derived from the
    // mutations, so it is secondary to the line coverage of a code coverage result
    private List<Set<Metric>> getSkippedMetricsOfResults(
            final List<CoverageBuildAction> actions, final Set<Metric> skipped, final FilteredLog log) {
        if (!skipped.isEmpty()) {
            log.logInfo("Skipping the metrics %s: they are reported by another provider", skipped);
        }
        var hasLineCoverage =
                actions.stream().anyMatch(action -> !isMutationResult(action) && reportsMetric(action, Metric.LINE));
        List<Set<Metric>> skippedOfResults = new ArrayList<>();
        boolean skipsDerivedLines = false;
        for (CoverageBuildAction action : actions) {
            var skippedOfResult = EnumSet.noneOf(Metric.class);
            skippedOfResult.addAll(skipped);
            if (hasLineCoverage && isMutationResult(action) && reportsMetric(action, Metric.LINE)) {
                skippedOfResult.add(Metric.LINE);
                skipsDerivedLines = true;
            }
            skippedOfResults.add(skippedOfResult);
        }
        if (skipsDerivedLines) {
            log.logInfo("Skipping the line coverage of the mutation results: "
                    + "it is derived from the mutations and reported by another coverage result");
        }
        return skippedOfResults;
    }

    private boolean isMutationResult(final CoverageBuildAction action) {
        return reportsMetric(action, Metric.MUTATION);
    }

    private boolean reportsMetric(final CoverageBuildAction action, final Metric metric) {
        return action.getResult().getValue(metric).isPresent();
    }

    // the files of each coverage result
    private List<List<FileNode>> getFilesOfResults(
            final List<CoverageBuildAction> actions, final List<Set<Metric>> skippedOfResults) {
        List<List<FileNode>> results = new ArrayList<>();
        for (int result = 0; result < actions.size(); result++) {
            var skipped = skippedOfResults.get(result);
            results.add(actions.get(result).getResult().getAllFileNodes().stream()
                    .filter(file -> skipped.isEmpty() || hasOtherMetrics(file, skipped))
                    .toList());
        }
        return results;
    }

    // files that contain only skipped metrics (e.g., the results of the parser METRICS) are skipped completely
    private boolean hasOtherMetrics(final FileNode file, final Set<Metric> skipped) {
        var metrics = file.getValueMetrics();
        metrics.removeAll(skipped);
        return !metrics.isEmpty();
    }

    // copies the file and its classes and methods without the values of the specified metrics
    private FileNode copyWithout(final FileNode file, final Set<Metric> skipped) {
        return (FileNode) copyWithout((Node) file, skipped);
    }

    private Node copyWithout(final Node node, final Set<Metric> skipped) {
        var copy = node.copy();
        node.getValues().stream()
                .filter(value -> !skipped.contains(value.getMetric()))
                .forEach(copy::addValue);
        if (node.getMetric() == Metric.METHOD && skipped.contains(Metric.CYCLOMATIC_COMPLEXITY)) {
            // the score is derived from the skipped complexity, so it cannot be computed anymore
            node.getValue(Metric.CRAP).ifPresent(copy::replaceValue);
        }
        node.getChildren().forEach(child -> copy.addChild(copyWithout(child, skipped)));
        return copy;
    }

    // Coverage results use different root folders for their paths (e.g., the software metrics might contain paths
    // relative to the workspace, while JaCoCo uses paths relative to the source folder)
    private String getPath(final FileNode file) {
        return StringUtils.defaultIfBlank(file.getRelativePath(), file.getName());
    }

    private FileNode merge(final FileNode existing, final FileNode added, final FilteredLog log) {
        var path = existing.getRelativePath();
        if (!existing.getName().equals(added.getName())) {
            log.logError(
                    "Skipping coverage of file '%s': the file names '%s' and '%s' do not match",
                    path, existing.getName(), added.getName());
            return existing;
        }
        var duplicates = getCoverageMetrics(existing);
        duplicates.retainAll(getCoverageMetrics(added));
        if (!duplicates.isEmpty()) {
            log.logError(
                    "Coverage %s of file '%s' is reported by several coverage results, using the worse values",
                    duplicates, path);
        }
        return (FileNode) existing.merge(added);
    }

    private Set<Metric> getCoverageMetrics(final FileNode file) {
        return file.getMetrics().stream()
                .filter(metric -> !metric.isContainer())
                .filter(metric -> metric.getType() == MetricValueType.COVERAGE)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(Metric.class)));
    }
}
