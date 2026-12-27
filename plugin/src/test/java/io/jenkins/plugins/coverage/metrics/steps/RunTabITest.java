package io.jenkins.plugins.coverage.metrics.steps;

import static io.jenkins.plugins.coverage.metrics.AbstractCoverageTest.JACOCO_ANALYSIS_MODEL_FILE;
import static org.assertj.core.api.Assertions.*;

import hudson.model.Run;
import hudson.model.User;
import io.jenkins.plugins.coverage.metrics.AbstractCoverageITest;
import io.jenkins.plugins.coverage.metrics.steps.CoverageTool.Parser;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import jenkins.model.experimentalflags.UserExperimentalFlagsProperty;
import org.htmlunit.html.DomElement;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junitpioneer.jupiter.Issue;
import org.xml.sax.SAXException;

/**
 * Integration tests for the {@link RunTab} that resolve the URLs of the tab in a running Jenkins instance.
 */
class RunTabITest extends AbstractCoverageITest {
    /**
     * Verifies that the pages of the coverage tab redirect to the run if the run has no coverage results. Such URLs
     * are created by the previous and next build links of a coverage page.
     *
     * @param page
     *         the page of the coverage tab, relative to the URL of the run
     *
     * @throws IOException
     *         if the page could not be requested
     * @throws SAXException
     *         if the page could not be parsed
     */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"coverage/overview", "coverage/overview/", "coverage/table"})
    @Issue("https://github.com/jenkinsci/jenkins/issues/27745")
    void shouldRedirectToRunIfRunHasNoCoverageResults(final String page) throws IOException, SAXException {
        Run<?, ?> run = buildSuccessfully(createFreeStyleProject());

        try (var webClient = getJenkins().createWebClient()) {
            var response = webClient.goTo(run.getUrl() + page).getWebResponse();

            assertThat(response.getStatusCode()).isEqualTo(200);
            assertThat(response.getWebRequest().getUrl().toString()).endsWith(run.getUrl());
        }
    }

    /**
     * Verifies that the side panel links to the trend as soon as two builds have results.
     *
     * @throws IOException
     *         if the page could not be requested
     * @throws SAXException
     *         if the page could not be parsed
     */
    @Test
    void shouldShowTrendLinkIfTwoBuildsHaveResults() throws IOException, SAXException {
        var project = createFreestyleJob(Parser.JACOCO, JACOCO_ANALYSIS_MODEL_FILE);
        Run<?, ?> first = buildSuccessfully(project);
        Run<?, ?> second = buildSuccessfully(project);

        assertThat(getLinks(first))
                .anyMatch(link -> link.endsWith("/treemap"))
                .noneMatch(link -> link.endsWith("/trend"));
        assertThat(getLinks(second))
                .anyMatch(link -> link.endsWith("/treemap"))
                .anyMatch(link -> link.endsWith("/trend"));
    }

    private List<String> getLinks(final Run<?, ?> run) throws IOException, SAXException {
        var jenkins = getJenkins();
        jenkins.jenkins.setSecurityRealm(jenkins.createDummySecurityRealm());
        User.getById("alice", true)
                .addProperty(new UserExperimentalFlagsProperty(Map.of("new-build-page.flag", "true")));

        try (var webClient =
                jenkins.createWebClient().withJavaScriptEnabled(false).withBasicCredentials("alice")) {
            return webClient.goTo(run.getUrl() + "coverage/overview").querySelectorAll("#side-panel a").stream()
                    .map(DomElement.class::cast)
                    .map(link -> link.getAttribute("href"))
                    .toList();
        }
    }
}
