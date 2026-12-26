package io.jenkins.plugins.coverage.metrics.steps;

import edu.hm.hafner.util.VisibleForTesting;
import edu.umd.cs.findbugs.annotations.CheckForNull;
import hudson.model.Actionable;
import hudson.model.Run;
import io.jenkins.plugins.coverage.metrics.steps.CoverageViewModel.UsePropertyFacade;
import io.jenkins.plugins.util.QualityGateStatus;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.NoSuchElementException;
import jenkins.management.Badge;
import jenkins.model.Tab;
import org.kohsuke.stapler.HttpResponse;
import org.kohsuke.stapler.HttpResponses;
import org.kohsuke.stapler.verb.GET;

/**
 * Defines the coverage tab for a run.
 */
public class RunTab extends Tab {
    static final String URL = "coverage";

    private final UsePropertyFacade usePropertyFacade;

    /**
     * Creates a new {@link RunTab}.
     *
     * @param object
     *         the run to create the tab for
     */
    public RunTab(final Actionable object) {
        this(object, CoverageViewModel::isRunTabActive);
    }

    /**
     * Creates a new {@link RunTab} with a custom facade for the experimental flag of the new build page.
     *
     * @param object
     *         the run to create the tab for
     * @param usePropertyFacade
     *         the facade that determines whether the run tab is enabled
     */
    @VisibleForTesting
    RunTab(final Actionable object, final UsePropertyFacade usePropertyFacade) {
        super(object);

        this.usePropertyFacade = usePropertyFacade;
    }

    @Override
    public String getIconFileName() {
        if (getActions().isEmpty()) {
            return null;
        }

        return "symbol-footsteps-outline plugin-ionicons-api";
    }

    @Override
    public String getDisplayName() {
        return Messages.RunTab_displayName();
    }

    @Override
    public String getUrlName() {
        return URL;
    }

    /**
     * Returns the badge of the tab. The badge shows the number of missed quality gates (as danger if a quality gate
     * failed the step or the build, as warning otherwise). Without missed quality gates, the badge shows the number of
     * coverage metrics that decreased with respect to the reference build. If nothing got worse, no badge is shown.
     *
     * @return the badge, or {@code null} if no badge should be shown
     */
    @Override
    @CheckForNull
    public Badge getBadge() {
        var widget = getWidget();

        int missedQualityGates = widget.getMissedQualityGatesSize();
        if (missedQualityGates > 0) {
            var status = widget.getQualityGateStatus();
            return new Badge(
                    String.valueOf(missedQualityGates),
                    Messages.RunTab_badgeQualityGates(missedQualityGates),
                    status == QualityGateStatus.ERROR || status == QualityGateStatus.FAILED
                            ? Badge.Severity.DANGER
                            : Badge.Severity.WARNING);
        }

        int decreasedMetrics = widget.getDecreasedMetricsSize();
        if (decreasedMetrics > 0) {
            return new Badge(
                    String.valueOf(decreasedMetrics),
                    Messages.RunTab_badgeDecreasedMetrics(decreasedMetrics),
                    Badge.Severity.WARNING);
        }

        return null;
    }

    public List<CoverageBuildAction> getActions() {
        return getObject().getActions(CoverageBuildAction.class);
    }

    /**
     * Returns whether the trend of the specified coverage results can be shown. A trend needs at least two builds with
     * results.
     *
     * @param id
     *         the URL name of the coverage action
     *
     * @return {@code true} if the trend can be shown, {@code false} otherwise
     */
    public boolean hasTrend(final String id) {
        return getActions().stream()
                .filter(action -> id.equals(action.getUrlName()))
                .anyMatch(CoverageBuildAction::hasMultipleResults);
    }

    /**
     * Returns the overviews of all coverage results of the run, in the order of the results.
     *
     * @return the overviews
     */
    public List<OverviewModel> getOverviews() {
        return getActions().stream()
                .map(action -> new OverviewModel(action.getOwner(), action))
                .toList();
    }

    /**
     * Returns the widget that summarizes the coverage results on the build page.
     *
     * @return the widget
     */
    public Widget getWidget() {
        return new Widget(getOverviews());
    }

    /**
     * Returns the coverage action with the specified URL name. If the run has no such action (e.g., the previous or
     * next build links of a coverage page point to a build without coverage results), all requests below this URL
     * are redirected to the run, see {@link RunRedirect}.
     *
     * @param name
     *         the URL name of the coverage action
     *
     * @return the coverage action, or a redirect to the run if there is no such action
     * @throws NoSuchElementException
     *         if there is no such action and the tab does not belong to a run
     */
    public Object getDynamic(final String name) {
        for (CoverageBuildAction action : getActions()) {
            String urlName = action.getUrlName();
            if (name.equals(urlName)) {
                return action;
            }
        }

        if (getObject() instanceof Run<?, ?> run) {
            return new RunRedirect(run);
        }
        throw new NoSuchElementException("No coverage result found for name '" + name + "' and " + getObject());
    }

    /**
     * Redirects to the overview of the first coverage action if the new UI is enabled. Without this, opening the
     * "Coverage" tab landed on this tab's own root with no id chosen yet, leaving nothing selected in the sidebar. The
     * redirect target is derived from the URL of the run (and not from the request), and it is resolved via the
     * context path, so it is independent of whether the request URL ends with a slash.
     *
     * @return the redirect to the overview page of the first coverage action, or a 404 error if the new build page
     *         is disabled or if there are no coverage results
     */
    @GET
    public HttpResponse doIndex() {
        var actions = getActions();
        if (usePropertyFacade.isRunTabEnabled() && getObject() instanceof Run<?, ?> run && !actions.isEmpty()) {
            return HttpResponses.redirectViaContextPath(
                    run.getUrl() + actions.get(0).getUrlName() + "/" + CoverageViewModel.OVERVIEW_URL);
        }

        return HttpResponses.errorWithoutStack(
                HttpServletResponse.SC_NOT_FOUND, "This page requires the new build page UI to be enabled");
    }

    /**
     * Redirects all requests to the run. Stapler does not render an {@link HttpResponse} that is returned by
     * {@link #getDynamic(String)}, it resolves the remaining URL on that object. So the redirect needs to be part of a
     * web method that Stapler invokes for any remaining URL (similar to {@code Run.RedirectUp} in core). The redirect
     * target is derived from the URL of the run (and not from the request), and it is resolved via the context path,
     * so it is independent of whether the request URL ends with a slash.
     */
    public static final class RunRedirect {
        private final String runUrl;

        RunRedirect(final Run<?, ?> run) {
            runUrl = run.getUrl();
        }

        /**
         * Redirects any URL below this object to the run.
         *
         * @return the redirect to the run
         */
        public HttpResponse doDynamic() {
            return HttpResponses.redirectViaContextPath(runUrl);
        }
    }
}
