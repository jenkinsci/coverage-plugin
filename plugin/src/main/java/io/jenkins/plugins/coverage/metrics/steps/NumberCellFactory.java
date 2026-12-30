package io.jenkins.plugins.coverage.metrics.steps;

import static j2html.TagCreator.div;

import edu.hm.hafner.coverage.Metric;
import edu.hm.hafner.coverage.Value;
import io.jenkins.plugins.coverage.metrics.model.ElementFormatter;
import io.jenkins.plugins.datatables.DetailedCell;
import java.util.Locale;

/**
 * Creates the table cells for the values of metrics that are no coverage, e.g., the lines of code or the complexity.
 *
 * @author Ullrich Hafner
 */
final class NumberCellFactory {
    private static final ElementFormatter FORMATTER = new ElementFormatter();
    private static final String NUMBER_CELL = "text-end";
    private static final String RISKY_NUMBER_CELL = NUMBER_CELL + " jenkins-!-error-color";
    /** Methods with a higher CRAP score are considered as risky by the authors of this metric. */
    private static final double CRAP_THRESHOLD = 30;

    /**
     * Creates a table cell that shows the specified (non-coverage) value as a plain, right-aligned number. A CRAP
     * score that indicates a risky method is highlighted.
     *
     * @param value
     *         the value to show
     * @param locale
     *         the locale to use to render the value
     *
     * @return the created {@link DetailedCell}
     */
    static DetailedCell<?> createCell(final Value value, final Locale locale) {
        var cell = div().withClass(isRisky(value) ? RISKY_NUMBER_CELL : NUMBER_CELL)
                .withText(FORMATTER.format(value, locale))
                .render();
        return new DetailedCell<>(cell, value.asDouble());
    }

    private static boolean isRisky(final Value value) {
        return value.getMetric() == Metric.CRAP && value.asDouble() > CRAP_THRESHOLD;
    }

    private NumberCellFactory() {
        // prevents instantiation
    }
}
