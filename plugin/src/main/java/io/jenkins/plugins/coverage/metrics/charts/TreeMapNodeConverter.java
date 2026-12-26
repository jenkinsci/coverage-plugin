package io.jenkins.plugins.coverage.metrics.charts;

import edu.hm.hafner.coverage.Coverage;
import edu.hm.hafner.coverage.FileNode;
import edu.hm.hafner.coverage.Metric;
import edu.hm.hafner.coverage.MetricAggregation;
import edu.hm.hafner.coverage.ModuleNode;
import edu.hm.hafner.coverage.Node;
import edu.hm.hafner.coverage.Rate;
import edu.hm.hafner.coverage.Value;
import edu.hm.hafner.echarts.ItemStyle;
import edu.hm.hafner.echarts.Label;
import edu.hm.hafner.echarts.LabeledTreeMapNode;
import edu.hm.hafner.echarts.TreeMapNode;
import hudson.Functions;
import io.jenkins.plugins.coverage.metrics.color.ColorProvider;
import io.jenkins.plugins.coverage.metrics.color.ColorProvider.DisplayColors;
import io.jenkins.plugins.coverage.metrics.color.ColorProviderFactory;
import io.jenkins.plugins.coverage.metrics.color.CoverageLevel;
import io.jenkins.plugins.coverage.metrics.color.ThresholdColorProvider;
import io.jenkins.plugins.coverage.metrics.model.ElementFormatter;
import io.jenkins.plugins.echarts.JenkinsPalette;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Converts a tree of {@link Node coverage nodes} to a corresponding tree of
 * {@link TreeMapNode ECharts tree map nodes}. The value of the tree map nodes is based on a given metric.
 *
 * @author Ullrich Hafner
 */
public class TreeMapNodeConverter {
    private static final ElementFormatter FORMATTER = new ElementFormatter();
    private static final double PERCENT = 100.0;
    private static final int NUMBER_OF_COMMON_VALUES = 2; // size and tooltip

    /**
     * Returns the numeric value of the specified value on the scale that is shown to the user. Metrics that are
     * rendered as percentage (e.g., class cohesion) are stored as a fraction in the interval [0, 1] and are scaled to
     * the interval [0, 100]. Coverage and {@link Rate} values are already provided in the interval [0, 100] and all
     * other values are absolute, so these values are returned as is.
     *
     * @param value
     *         the value to convert
     *
     * @return the numeric value as shown to the user
     */
    public static double asDisplayValue(final Value value) {
        if (isFraction(value)) {
            return value.asDouble() * PERCENT;
        }
        return value.asDouble();
    }

    /**
     * Returns whether the specified value is rendered as a percentage but is stored as a fraction in the interval
     * [0, 1] (e.g., class cohesion). Coverage and {@link Rate} values are already provided in the interval [0, 100].
     *
     * @param value
     *         the value to check
     *
     * @return {@code true} if the value needs to be scaled by 100 to get the percentage
     */
    public static boolean isFraction(final Value value) {
        return !(value instanceof Coverage || value instanceof Rate)
                && value.getMetric().getUnit().isPercentage();
    }

    /**
     * Returns the size of a tree map node for the specified value as a plain, locale independent number. ECharts
     * cannot handle localized or decorated text like {@code 1,234} or {@code 33.00%} as size of a tree map node.
     *
     * @param value the value to show as size of a tree map node
     * @return the tree node size
     */
    private static String asSize(final Value value) {
        var number = asDisplayValue(value);
        if (Double.isNaN(number) || Double.isInfinite(number)) {
            return "0";
        }
        return BigDecimal.valueOf(number)
                .setScale(2, RoundingMode.HALF_UP)
                .stripTrailingZeros()
                .toPlainString();
    }

    /**
     * Converts a coverage tree of {@link Node nodes} to an ECharts tree map of {@link TreeMapNode}.
     *
     * @param node
     *         The root node of the tree to be converted
     * @param metric
     *         The coverage metric that should be represented (line and branch coverage are available)
     * @param colorProvider
     *         Provides the colors to be used for highlighting the tree nodes
     *
     * @return the converted tree map representation
     */
    public LabeledTreeMapNode toTreeChartModel(
            final Node node, final Metric metric, final ColorProvider colorProvider) {
        var tree = mergePackages(node);
        var root =
                toTreeMapNode(tree, metric, colorProvider).orElse(new LabeledTreeMapNode(getId(node), node.getName()));
        for (LabeledTreeMapNode child : root.getChildren()) {
            child.collapseEmptyPackages();
        }

        return root;
    }

    private String getId(final Node node) {
        var id = node.getName();
        if (node.isRoot()) {
            return id;
        } else {
            return getId(node.getParent()) + '/' + id;
        }
    }

    private Node mergePackages(final Node root) {
        var node = skipEmptyModules(root);
        if (node instanceof ModuleNode) {
            var copy = (ModuleNode) node.copyTree();

            copy.splitPackages();

            return copy;
        }
        return root;
    }

    private Node skipEmptyModules(final Node root) {
        var node = root;
        while (node.hasChildren()
                && node.getChildren().size() == 1
                && isTopLevel(node.getChildren().get(0))) {
            node = node.getChildren().get(0);
        }
        return node;
    }

    private boolean isTopLevel(final Node child) {
        return child.getMetric() == Metric.MODULE || child.getMetric() == Metric.CONTAINER;
    }

    private Optional<LabeledTreeMapNode> toTreeMapNode(
            final Node node, final Metric metric, final ColorProvider colorProvider) {
        var value = node.getValue(metric);
        if (value.isPresent()) {
            var rootValue = value.get();
            if (rootValue instanceof Coverage coverage) {
                return Optional.of(createCoverageTree(coverage, colorProvider, node, metric));
            }
            return Optional.of(createMetricsTree(rootValue, node, metric));
        }

        return Optional.empty();
    }

    private LabeledTreeMapNode createCoverageTree(
            final Coverage coverage, final ColorProvider colorProvider, final Node node, final Metric metric) {
        DisplayColors colors = CoverageLevel.getDisplayColorsOfCoverageLevel(coverage.asDouble(), colorProvider);

        var lineColor = colors.getLineColorAsRGBHex();
        var fillColor = colors.getFillColorAsRGBHex();

        var label = new Label(true, lineColor);

        if (node instanceof FileNode) { // stop recursion and create a colored leaf
            return createTreeNode(coverage, node, new ItemStyle(fillColor), label);
        }

        var boldFill = new ItemStyle(fillColor, fillColor, 4);
        var treeNode = createTreeNode(coverage, node, boldFill, label);

        node.getChildren().stream()
                .map(n -> toTreeMapNode(n, metric, colorProvider))
                .flatMap(Optional::stream)
                .forEach(treeNode::insertNode); // recursively build the tree

        return treeNode;
    }

    private LabeledTreeMapNode createTreeNode(
            final Coverage coverage, final Node node, final ItemStyle itemStyle, final Label label) {
        return new LabeledTreeMapNode(
                getId(node),
                node.getName(),
                itemStyle,
                label,
                label,
                String.valueOf(coverage.getTotal()),
                FORMATTER.getTooltip(coverage));
    }

    private LabeledTreeMapNode createMetricsTree(final Value value, final Node node, final Metric metric) {
        var label = new Label(true, JenkinsPalette.BLACK.normal());

        String fillColor = metric == Metric.TESTS ? JenkinsPalette.GREEN.light() : JenkinsPalette.ORANGE.normal();
        if (node instanceof FileNode) {
            return createValueNode(value, node, new ItemStyle(fillColor), label);
        }

        var treeNode = createValueNode(value, node, new ItemStyle(fillColor, fillColor, 4), label);

        node.getChildren().stream()
                .map(n -> toTreeMapNode(n, metric, ColorProviderFactory.createDefaultColorProvider()))
                .flatMap(Optional::stream)
                .forEach(treeNode::insertNode);

        return treeNode;
    }

    private LabeledTreeMapNode createValueNode(
            final Value value, final Node node, final ItemStyle itemStyle, final Label label) {
        return new LabeledTreeMapNode(
                getId(node),
                node.getName(),
                itemStyle,
                label,
                label,
                value.asText(Functions.getCurrentLocale()),
                FORMATTER.getTooltip(value));
    }

    /**
     * Converts a coverage tree of {@link Node nodes} to an ECharts tree map of {@link TreeMapNode}, coloring every
     * node (leaf and aggregate alike) by linearly interpolating between a red, a yellow, and a green color. Which
     * value is considered fully green (best) and fully red (worst) is configurable via the two threshold
     * parameters, so that the caller (rather than {@link Node#getValue(Metric)}'s percentage-to-color-step mapping)
     * decides where the good/bad boundaries lie. The three anchor colors themselves still come from the passed
     * {@link ColorProvider}, so the result stays consistent with the plugin's other (theme aware) colorization.
     *
     * @param node
     *         The root node of the tree to be converted
     * @param metric
     *         The coverage metric that should be represented
     * @param greenThreshold
     *         the value from which on a result is considered fully green (best)
     * @param redThreshold
     *         the value from which on a result is considered fully red (worst)
     * @param colorProvider
     *         provides the red/yellow/green anchor colors to interpolate between
     *
     * @return the converted tree map representation
     */
    public LabeledTreeMapNode toThresholdTreeChartModel(
            final Node node,
            final Metric metric,
            final double greenThreshold,
            final double redThreshold,
            final ColorProvider colorProvider) {
        return toThresholdTreeChartModel(
                node, metric, MetricAggregation.OVERALL, greenThreshold, redThreshold, colorProvider);
    }

    /**
     * Converts a coverage tree of {@link Node nodes} to an ECharts tree map of {@link TreeMapNode}, see
     * {@link #toThresholdTreeChartModel(Node, Metric, double, double, ColorProvider)}. The color and the label of each
     * node are derived from the value of the specified aggregation (e.g., the maximum cyclomatic complexity of all
     * methods of a file), while the size of each node is still derived from the overall value of the metric. Container
     * metrics do not support aggregations, so these metrics always use the overall value.
     *
     * <p>
     * The values of a node are the size and the tooltip. The values of a file additionally contain the hash code of the
     * path (i.e., the URL of the details of the file) and the path.
     * </p>
     *
     * @param node
     *         The root node of the tree to be converted
     * @param metric
     *         The coverage metric that should be represented
     * @param aggregation
     *         the aggregation that is used to compute the value of each node
     * @param greenThreshold
     *         the value from which on a result is considered fully green (best)
     * @param redThreshold
     *         the value from which on a result is considered fully red (worst)
     * @param colorProvider
     *         provides the red/yellow/green anchor colors to interpolate between
     *
     * @return the converted tree map representation
     */
    public LabeledTreeMapNode toThresholdTreeChartModel(
            final Node node,
            final Metric metric,
            final MetricAggregation aggregation,
            final double greenThreshold,
            final double redThreshold,
            final ColorProvider colorProvider) {
        var tree = mergePackages(node);
        var effectiveAggregation = metric.isContainer() ? MetricAggregation.OVERALL : aggregation;
        var root = toThresholdTreeMapNode(
                        tree, metric, effectiveAggregation, greenThreshold, redThreshold, colorProvider)
                .orElse(new LabeledTreeMapNode(getId(node), node.getName()));
        for (LabeledTreeMapNode child : root.getChildren()) {
            child.collapseEmptyPackages();
        }

        return root;
    }

    private Optional<LabeledTreeMapNode> toThresholdTreeMapNode(
            final Node node,
            final Metric metric,
            final MetricAggregation aggregation,
            final double greenThreshold,
            final double redThreshold,
            final ColorProvider colorProvider) {
        var value = node.getValue(metric, aggregation);
        if (value.isPresent()) {
            return Optional.of(createThresholdTree(
                    value.get(), node, metric, aggregation, greenThreshold, redThreshold, colorProvider));
        }

        return Optional.empty();
    }

    private LabeledTreeMapNode createThresholdTree(
            final Value value,
            final Node node,
            final Metric metric,
            final MetricAggregation aggregation,
            final double greenThreshold,
            final double redThreshold,
            final ColorProvider colorProvider) {
        var fillColor = ThresholdColorProvider.getFillColorAsHex(
                asDisplayValue(value), metric.getTendency(), greenThreshold, redThreshold, colorProvider);
        var textColor = ThresholdColorProvider.getTextColorAsHex(fillColor);
        var label = new Label(true, textColor);

        var overallValue = aggregation == MetricAggregation.OVERALL
                ? value
                : node.getValue(metric).orElse(value);
        String sizeValue;
        if (overallValue instanceof Coverage coverage) {
            sizeValue = String.valueOf(coverage.getTotal());
        } else {
            sizeValue = asSize(overallValue);
        }
        var tooltip = getTooltip(value, aggregation);

        if (node instanceof FileNode file) { // stop recursion and create a colored leaf
            var path = file.getRelativePath();
            return new LabeledTreeMapNode(
                    getId(node),
                    node.getName(),
                    new ItemStyle(fillColor),
                    label,
                    label,
                    sizeValue,
                    tooltip,
                    String.valueOf(path.hashCode()),
                    path);
        }

        var children = node.getChildren().stream()
                .map(n -> toThresholdTreeMapNode(n, metric, aggregation, greenThreshold, redThreshold, colorProvider))
                .flatMap(Optional::stream)
                .toList(); // recursively build the tree

        var boldFill = new ItemStyle(fillColor, fillColor, 4);
        var treeNode = new LabeledTreeMapNode(
                getId(node),
                node.getName(),
                boldFill,
                label,
                label,
                sizeValue,
                Stream.concat(Stream.of(tooltip), getDetailsOfSingleFile(children).stream())
                        .toArray(String[]::new));
        children.forEach(treeNode::insertNode);

        return treeNode;
    }

    // A package that contains only a single file is merged with this file, see
    // LabeledTreeMapNode#collapseEmptyPackages: the values of the package are preserved, so it must provide the hash
    // code and the path of the file as well.
    private List<String> getDetailsOfSingleFile(final List<LabeledTreeMapNode> children) {
        if (children.size() == 1) {
            var values = children.get(0).getValue();
            return values.subList(NUMBER_OF_COMMON_VALUES, values.size());
        }
        return List.of();
    }

    private String getTooltip(final Value value, final MetricAggregation aggregation) {
        var tooltip = FORMATTER.getTooltip(value);
        if (aggregation == MetricAggregation.OVERALL) {
            return tooltip;
        }
        return "%s (%s)".formatted(tooltip, FORMATTER.getDisplayName(aggregation));
    }
}
