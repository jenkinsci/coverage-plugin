package io.jenkins.plugins.coverage.metrics.steps;

import static io.jenkins.plugins.coverage.metrics.AbstractCoverageTest.JACOCO_ANALYSIS_MODEL_FILE;
import static org.assertj.core.api.Assertions.assertThat;

import hudson.model.FreeStyleProject;
import hudson.model.User;
import io.jenkins.plugins.coverage.metrics.AbstractCoverageITest;
import io.jenkins.plugins.coverage.metrics.steps.CoverageTool.Parser;
import java.io.IOException;
import java.util.Map;
import jenkins.model.Jenkins;
import jenkins.model.experimentalflags.UserExperimentalFlagsProperty;
import org.htmlunit.html.HtmlPage;
import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.JenkinsRule.WebClient;
import org.jvnet.hudson.test.MockAuthorizationStrategy;
import org.xml.sax.SAXException;

/**
 * Verifies that the job page has no coverage trend chart if the new job page and the new build page are on: the
 * Trends tab of the metrics-aggregation plugin shows this trend.
 */
class TrendChartOnNewPagesITest extends AbstractCoverageITest {
    private static final String TREND_CHART = ".echarts-trend";

    @Test
    void shouldHideTrendChartWithNewJobAndBuildPages() throws IOException, SAXException {
        var project = createProjectWithTwoBuilds();

        assertThat(getJobPage(project, "true", "true").querySelectorAll(TREND_CHART))
                .isEmpty();
    }

    @Test
    void shouldShowTrendChartWithNewJobPageOnly() throws IOException, SAXException {
        var project = createProjectWithTwoBuilds();

        assertThat(getJobPage(project, "true", "false").querySelectorAll(TREND_CHART))
                .hasSize(1);
    }

    @Test
    void shouldShowTrendChartOnClassicPages() throws IOException, SAXException {
        var project = createProjectWithTwoBuilds();

        assertThat(getJobPage(project, "false", "false").querySelectorAll(TREND_CHART))
                .hasSize(1);
    }

    private FreeStyleProject createProjectWithTwoBuilds() {
        var project = createFreestyleJob(Parser.JACOCO, JACOCO_ANALYSIS_MODEL_FILE);

        buildSuccessfully(project);
        buildSuccessfully(project);

        return project;
    }

    private HtmlPage getJobPage(final FreeStyleProject project, final String newJobPage, final String newBuildPage)
            throws IOException, SAXException {
        var jenkins = getJenkins();
        jenkins.jenkins.setSecurityRealm(jenkins.createDummySecurityRealm());
        jenkins.jenkins.setAuthorizationStrategy(new MockAuthorizationStrategy()
                .grant(Jenkins.ADMINISTER)
                .everywhere()
                .to("alice"));
        User.getById("alice", true)
                .addProperty(new UserExperimentalFlagsProperty(
                        Map.of("new-job-page.flag", newJobPage, "new-build-page.flag", newBuildPage)));

        try (WebClient webClient =
                jenkins.createWebClient().withJavaScriptEnabled(false).withBasicCredentials("alice")) {
            return webClient.getPage(project);
        }
    }
}
