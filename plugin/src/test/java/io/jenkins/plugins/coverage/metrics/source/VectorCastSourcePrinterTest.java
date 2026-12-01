package io.jenkins.plugins.coverage.metrics.source;

import static org.assertj.core.api.Assertions.assertThat;

import edu.hm.hafner.coverage.FileNodeFixture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.xmlunit.assertj.XmlAssert;

@SuppressWarnings("PMD.ControlFlowInTest")
class VectorCastSourcePrinterTest {
    @ParameterizedTest
    @CsvSource({"0, 0, 3", "1, 0, 4", "0, 1, 4", "1, 1, 5"})
    void shouldAlignHeadersWithMetricColumns(final int calls, final int pairs, final int columns) {
        var file = new FileNodeFixture("example.c", "example.c")
                .withCounters(1, 1, 0)
                .withFunctionCallCounters(1, calls, 0)
                .withMcdcPairCounters(1, pairs, 0)
                .build();
        var printer = new VectorCastSourcePrinter(file);

        XmlAssert.assertThat(printer.getColumnHeader().replace("&nbsp;", "&#160;"))
                .nodesByXPath("/tr/td")
                .hasSize(columns);
        XmlAssert.assertThat(printer.renderLine(1, "statement;"))
                .nodesByXPath("/tr/td")
                .hasSize(columns);
        assertThat(printer.getColumnHeader().contains("FCall")).isEqualTo(calls > 0);
        assertThat(printer.getColumnHeader().contains("MC/DC")).isEqualTo(pairs > 0);
        if (calls > 0 && pairs > 0) {
            assertThat(printer.getColumnHeader().indexOf("FCall"))
                    .isLessThan(printer.getColumnHeader().indexOf("MC/DC"));
        }
    }

    @ParameterizedTest
    @CsvSource({
        "1, 0, 1, 0, 0, 1, coverNone",
        "1, 1, 1, 0, 1, 0, coverFull",
        "1, 0, 0, 1, 1, 1, coverPart",
        "0, 1, 1, 0, 0, 0, noCover"
    })
    void shouldColorMetricsIndependently(
            final int covered,
            final int missed,
            final int callsCovered,
            final int callsMissed,
            final int pairsCovered,
            final int pairsMissed,
            final String pairClass) {
        var file = new FileNodeFixture("example.c", "example.c")
                .withCounters(1, covered, missed)
                .withFunctionCallCounters(1, callsCovered, callsMissed)
                .withMcdcPairCounters(1, pairsCovered, pairsMissed)
                .withMcdcPairCounters(2, 1, 0)
                .build();
        var printer = new VectorCastSourcePrinter(file);
        var row = printer.renderLine(1, "if (check()) {}");

        XmlAssert.assertThat(row)
                .nodesByXPath("/tr/td[2]")
                .extractingAttribute("class")
                .containsExactly("hits " + (covered == 0 ? "coverNone" : missed == 0 ? "coverFull" : "coverPart"));
        XmlAssert.assertThat(row)
                .nodesByXPath("/tr/td[3]")
                .extractingAttribute("class")
                .containsExactly("hits " + (callsCovered == 0 ? "coverNone" : "coverFull"));
        XmlAssert.assertThat(row)
                .nodesByXPath("/tr/td[4]")
                .extractingAttribute("class")
                .containsExactly("hits " + pairClass);
    }

    @ParameterizedTest
    @CsvSource({
        "1, 0, Function calls covered: 1/1, MC/DC pairs covered: 1/1",
        "0, 1, Function calls not covered: 0/1, MC/DC pairs not covered: 0/1",
        "0, 2, No Function calls covered: 0/2, No MC/DC pairs covered: 0/2"
    })
    void shouldDescribeCoveredAndUncoveredItems(
            final int covered, final int missed, final String callTooltip, final String pairTooltip) {
        var file = new FileNodeFixture("example.c", "example.c")
                .withCounters(1, 1, 0)
                .withFunctionCallCounters(1, covered, missed)
                .withMcdcPairCounters(1, covered, missed)
                .build();
        var printer = new VectorCastSourcePrinter(file);
        var row = printer.renderLine(1, "if (check()) {}");

        XmlAssert.assertThat(row)
                .nodesByXPath("/tr/td[3]")
                .extractingAttribute("data-html-tooltip")
                .containsExactly(callTooltip);
        XmlAssert.assertThat(row)
                .nodesByXPath("/tr/td[4]")
                .extractingAttribute("data-html-tooltip")
                .containsExactly(pairTooltip);
        XmlAssert.assertThat(row)
                .nodesByXPath("/tr")
                .extractingAttribute("data-block-label")
                .containsExactly(printer.getTooltip(1));
        XmlAssert.assertThat(row).nodesByXPath("/tr/td[5]/@data-html-tooltip").hasSize(0);
        assertThat(printer.getTooltip(1)).contains(callTooltip, pairTooltip);
    }

    @Test
    void shouldLeaveInapplicableMetricsBlank() {
        var file = new FileNodeFixture("example.c", "example.c")
                .withCounters(1, 1, 0)
                .withCounters(2, 1, 0)
                .withFunctionCallCounters(1, 0, 0)
                .withMcdcPairCounters(1, 0, 0)
                .withFunctionCallCounters(2, 1, 0)
                .withMcdcPairCounters(2, 1, 0)
                .build();
        var printer = new VectorCastSourcePrinter(file);

        for (int line : new int[] {1, 3}) {
            var row = printer.renderLine(line, "statement;");
            XmlAssert.assertThat(row).nodesByXPath("/tr/td").hasSize(5);
            XmlAssert.assertThat(row)
                    .nodesByXPath("/tr/td[3] | /tr/td[4]")
                    .extractingText()
                    .containsExactly("", "");
            XmlAssert.assertThat(row)
                    .nodesByXPath("/tr/td[3] | /tr/td[4]")
                    .extractingAttribute("class")
                    .containsExactly("hits noCover", "hits noCover");
            XmlAssert.assertThat(row)
                    .nodesByXPath("/tr/td[3]/@data-html-tooltip | /tr/td[4]/@data-html-tooltip")
                    .hasSize(0);
        }
    }
}
