package io.jenkins.plugins.coverage.metrics.steps;

import static io.jenkins.plugins.coverage.metrics.AbstractCoverageTest.JACOCO_ANALYSIS_MODEL_FILE;
import static org.assertj.core.api.Assertions.assertThat;

import hudson.model.FreeStyleProject;
import hudson.model.Run;
import io.jenkins.plugins.coverage.metrics.AbstractCoverageITest;
import io.jenkins.plugins.coverage.metrics.steps.CoverageTool.Parser;
import java.io.IOException;
import java.util.List;
import org.htmlunit.html.DomNode;
import org.htmlunit.html.HtmlPage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.xml.sax.SAXException;

/**
 * Verifies that the coverage trend is shown in a card next to the Coverage card on the new build page. If the new build page is on, the new job
 * page has no trend. Other job pages keep their trend chart.
 */
class TrendOnNewPagesITest extends AbstractCoverageITest {
    private static final String NEW_JOB_PAGE_FLAG = "new-job-page.flag.defaultValue";
    private static final String NEW_BUILD_PAGE_FLAG = "new-build-page.flag.defaultValue";

    @AfterEach
    void clearFlags() {
        System.clearProperty(NEW_JOB_PAGE_FLAG);
        System.clearProperty(NEW_BUILD_PAGE_FLAG);
    }

    @Test
    void shouldNotShowTrendOnNewJobPageWithNewBuildPage() throws IOException, SAXException {
        var project = createProjectWithTwoBuilds();
        System.setProperty(NEW_JOB_PAGE_FLAG, "true");
        System.setProperty(NEW_BUILD_PAGE_FLAG, "true");

        var page = getPage(project.getUrl());

        assertThat(page.querySelectorAll(".echarts-trend")).isEmpty();
        assertThat(page.querySelectorAll(".test-trend-caption")).isEmpty();
    }

    @Test
    void shouldShowTrendOnNewJobPageWithClassicBuildPage() throws IOException, SAXException {
        var project = createProjectWithTwoBuilds();
        System.setProperty(NEW_JOB_PAGE_FLAG, "true");

        var page = getPage(project.getUrl());

        assertThat(page.querySelectorAll(".echarts-trend")).isNotEmpty();
    }

    @Test
    void shouldShowTrendOnClassicJobPage() throws IOException, SAXException {
        var project = createProjectWithTwoBuilds();

        var page = getPage(project.getUrl());

        assertThat(page.querySelectorAll(".echarts-trend")).isNotEmpty();
    }

    @Test
    void shouldShowTrendInCardOfBuildPage() throws IOException, SAXException {
        var project = createProjectWithTwoBuilds();
        Run<?, ?> first = project.getBuildByNumber(1);
        Run<?, ?> second = project.getBuildByNumber(2);
        System.setProperty(NEW_BUILD_PAGE_FLAG, "true");

        var page = getPage(second.getUrl());
        assertThat(findCards(page, "Coverage")).hasSize(1);
        var card = findCards(page, "Coverage Trend");
        assertThat(card).hasSize(1);
        DomNode chart = card.get(0).querySelector(".echarts-card-trend");
        assertThat(chart).isNotNull();
        assertThat(chart.getAttributes().getNamedItem("data-configuration-id").getNodeValue())
                .isEqualTo("coverage-" + RunTab.URL);
        assertThat(chart.getAttributes().getNamedItem("data-url-name").getNodeValue())
                .isEqualTo(RunTab.URL);

        var firstPage = getPage(first.getUrl());
        assertThat(findCards(firstPage, "Coverage")).hasSize(1);
        assertThat(findCards(firstPage, "Coverage Trend")).isEmpty();

        assertThat(second.getAction(CoverageBuildAction.class).getTrendChart().getConfigurableBuildTrendModel("{}"))
                .contains("\"buildNumbers\":[1,2]");
        assertThat(first.getAction(CoverageBuildAction.class).getTrendChart().isTrendVisible())
                .isFalse();
    }

    private FreeStyleProject createProjectWithTwoBuilds() {
        var project = createFreestyleJob(Parser.JACOCO, JACOCO_ANALYSIS_MODEL_FILE);
        buildSuccessfully(project);
        buildSuccessfully(project);
        return project;
    }

    private HtmlPage getPage(final String url) throws IOException, SAXException {
        try (var webClient = getJenkins().createWebClient().withJavaScriptEnabled(false)) {
            return webClient.goTo(url);
        }
    }

    private List<DomNode> findCards(final HtmlPage page, final String title) {
        return page.querySelectorAll(".jenkins-card").stream()
                .filter(card -> card.querySelector(".jenkins-card__title")
                        .getTextContent()
                        .strip()
                        .equals(title))
                .toList();
    }
}
