package io.jenkins.plugins.coverage.metrics.steps;

import static org.assertj.core.api.Assertions.*;

import hudson.model.Run;
import io.jenkins.plugins.coverage.metrics.AbstractCoverageITest;
import java.io.IOException;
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
    @Issue("jenkinsci/jenkins#27745")
    void shouldRedirectToRunIfRunHasNoCoverageResults(final String page) throws IOException, SAXException {
        Run<?, ?> run = buildSuccessfully(createFreeStyleProject());

        try (var webClient = getJenkins().createWebClient()) {
            var response = webClient.goTo(run.getUrl() + page).getWebResponse();

            assertThat(response.getStatusCode()).isEqualTo(200);
            assertThat(response.getWebRequest().getUrl().toString()).endsWith(run.getUrl());
        }
    }
}
