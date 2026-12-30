package io.jenkins.plugins.coverage.metrics.restapi;

import static io.jenkins.plugins.coverage.metrics.AbstractCoverageTest.JACOCO_ANALYSIS_MODEL_FILE;
import static io.jenkins.plugins.coverage.metrics.AbstractCoverageTest.JACOCO_CODING_STYLE_FILE;
import static net.javacrumbs.jsonunit.assertj.JsonAssertions.assertThatJson;

import edu.hm.hafner.coverage.Metric;
import hudson.model.Result;
import hudson.model.Run;
import io.jenkins.plugins.coverage.metrics.AbstractCoverageITest;
import io.jenkins.plugins.coverage.metrics.model.Baseline;
import io.jenkins.plugins.coverage.metrics.steps.CoverageQualityGate;
import io.jenkins.plugins.coverage.metrics.steps.CoverageRecorder;
import io.jenkins.plugins.coverage.metrics.steps.CoverageTool.Parser;
import io.jenkins.plugins.util.QualityGate.QualityGateCriticality;
import java.util.List;
import net.sf.json.JSON;
import org.junit.jupiter.api.Test;

/**
 * Tests the class {@link CoverageApi}.
 *
 * @author Ullrich Hafner
 */
class CoverageApiITest extends AbstractCoverageITest {
    @Test
    void shouldProvideRemoteApi() {
        var project = createFreestyleJob(Parser.JACOCO, JACOCO_ANALYSIS_MODEL_FILE);

        Run<?, ?> build = buildWithResult(project, Result.SUCCESS);

        var remoteApiResult = callRemoteApi(build);
        assertThatJson(remoteApiResult).node("projectStatistics").isEqualTo("""
                          {
                            "branch": "88.28%",
                            "crap": "196.91",
                            "cyclomatic-complexity": "2558",
                            "file": "99.67%",
                            "instruction": "96.11%",
                            "line": "95.39%",
                            "loc": "5798",
                            "method": "97.29%",
                            "module": "100.00%",
                            "package": "100.00%"}
                        """);
        assertThatJson(remoteApiResult).node("modifiedFilesStatistics").isEqualTo("{}");
        assertThatJson(remoteApiResult).node("modifiedLinesStatistics").isEqualTo("{}");
    }

    @Test
    void shouldShowQualityGatesInRemoteApi() {
        var qualityGate = new CoverageQualityGate(Metric.LINE);
        qualityGate.setThreshold(100);
        qualityGate.setBaseline(Baseline.PROJECT);
        qualityGate.setCriticality(QualityGateCriticality.UNSTABLE);
        var qualityGates = List.of(qualityGate);
        var project =
                createFreestyleJob(Parser.JACOCO, r -> r.setQualityGates(qualityGates), JACOCO_ANALYSIS_MODEL_FILE);

        Run<?, ?> build = buildWithResult(project, Result.UNSTABLE);

        var remoteApiResult = callRemoteApi(build);
        assertThatJson(remoteApiResult).node("qualityGates.overallResult").isEqualTo("WARNING");
        assertThatJson(remoteApiResult).node("qualityGates.resultItems").isEqualTo("""
                        [{
                          "qualityGate": "Whole project - Line Coverage",
                          "result": "UNSTABLE",
                          "threshold": 100.0,
                          "value": "95.39%"
                        }]
                        """);
    }

    @Test
    void shouldShowDeltaInRemoteApi() {
        var project = createFreestyleJob(Parser.JACOCO, JACOCO_ANALYSIS_MODEL_FILE, JACOCO_CODING_STYLE_FILE);

        var referenceBuild = buildSuccessfully(project);

        // update the parser pattern to pick only the coding style results
        project.getPublishersList()
                .get(CoverageRecorder.class)
                .getTools()
                .get(0)
                .setPattern(JACOCO_CODING_STYLE_FILE);
        var secondBuild = buildSuccessfully(project);

        var remoteApiResult = callRemoteApi(secondBuild);
        assertThatJson(remoteApiResult).node("projectDelta").isEqualTo("""
                        {
                          "branch": "+5.33%",
                          "crap": "-190.91",
                          "cyclomatic-complexity": "-2558",
                          "file": "-11.87%",
                          "instruction": "-2.63%",
                          "line": "-4.14%",
                          "loc": "-5798",
                          "method": "-2.06%",
                          "module": "±0%",
                          "package": "±0%"
                        }""");
        assertThatJson(remoteApiResult)
                .node("referenceBuild")
                .asString()
                .matches("<a href=\".*jenkins/job/%s/1/\".*>%s %s</a>"
                        .formatted(
                                project.getDisplayName(), project.getDisplayName(), referenceBuild.getDisplayName()));
    }

    private JSON callRemoteApi(final Run<?, ?> build) {
        return callJsonRemoteApi(build.getUrl() + "coverage/api/json").getJSONObject();
    }
}
