/* global $, proxy, echarts, echartsJenkinsApi, CoverageColorScale, CoverageMetricIcons */

(function ($) {
    const CHART_ID = 'hierarchy-tree';
    const CHART_SELECTOR = '#' + CHART_ID;
    const DETAILS_ID = 'hierarchy-details';
    const SELECT_SELECTOR = '#hierarchy-metric-select';
    const AGGREGATION_SELECTOR = '#hierarchy-aggregation-select';
    const OVERALL = 'OVERALL';
    const GREEN_INPUT_SELECTOR = '#hierarchy-green-threshold';
    const RED_INPUT_SELECTOR = '#hierarchy-red-threshold';
    const FOOTER_SELECTOR = '.page-footer';
    const MIN_CHART_HEIGHT = 300;
    const BOTTOM_MARGIN = 40;
    const SHADOW_MARGIN = 4;
    let resizeTimeout;

    // The chart is reused for every metric the user picks in the selector. The report id (read from the chart's
    // data-report-id attribute, set in index.jelly from ${it.id}) is used to remember the last selected metric,
    // independently for each report type (e.g. "coverage", "pit"), and the last configured green/red thresholds --
    // per metric, since the thresholds are only meaningful in the value range of one particular metric, except for
    // metrics that share the Overview tab's thresholds instead (see sharesOverviewThresholds below).
    function getReportId() {
        const element = document.querySelector(CHART_SELECTOR);
        const reportId = element ? element.getAttribute('data-report-id') : null;
        return reportId || 'default';
    }

    function metricStorageKey() {
        return 'jenkins-coverage-hierarchy-metric-' + getReportId();
    }

    function aggregationStorageKey() {
        return 'jenkins-coverage-hierarchy-aggregation-' + getReportId();
    }

    // The thresholds of the overall values are stored without a suffix (so previously stored thresholds are still
    // used), the thresholds of the other aggregations get the aggregation as suffix, since e.g. the maximum
    // complexity of the methods of a file is on a completely different scale than the total complexity of a file.
    function thresholdStorageKey(metricTagName, aggregation) {
        const key = 'jenkins-coverage-hierarchy-thresholds-' + getReportId() + '-' + metricTagName;
        return aggregation === OVERALL ? key : key + '-' + aggregation.toLowerCase();
    }

    // Metrics that visualize a 0-100% coverage-style value (see the "data-shares-overview-thresholds" attribute
    // set on the corresponding <option> in index.jelly, from TreeMapModel#sharesOverviewThresholds on the server)
    // share the same green/red thresholds as the Overview tab's gauge cards -- and the build-summary widget's
    // badges -- instead of their own, metric-specific thresholds, so a change made in any of those places stays
    // in sync everywhere it applies. All other metrics (e.g. Complexity, LOC) are not on that 0-100 scale and
    // keep their own per-metric, per-report thresholds, same as before.
    function sharesOverviewThresholds(option) {
        return !!option && option.getAttribute('data-shares-overview-thresholds') === 'true';
    }

    function getFooterHeight() {
        const footer = document.querySelector(FOOTER_SELECTOR);
        if (!footer) {
            return 0;
        }
        return footer.getBoundingClientRect().height;
    }

    function fitChartToViewport() {
        const element = document.querySelector(CHART_SELECTOR);
        if (!element) {
            return;
        }
        const top = element.getBoundingClientRect().top;
        const availableHeight = window.innerHeight - top - getFooterHeight() - BOTTOM_MARGIN;
        element.style.height = Math.max(availableHeight, MIN_CHART_HEIGHT) + 'px';
    }

    function resizeChart() {
        if (document.querySelector(CHART_SELECTOR)) {
            $(CHART_SELECTOR)[0].echart.resize();
        }
    }

    function getLevelOption() {
        return [
            {
                itemStyle: {
                    borderWidth: 0,
                    gapWidth: 5
                },
                upperLabel: {
                    show: false
                }
            },
            {
                itemStyle: {
                    gapWidth: 3
                }
            },
            {
                itemStyle: {
                    gapWidth: 1
                }
            },
            {
                itemStyle: {
                    gapWidth: 1
                }
            },
            {
                itemStyle: {
                    gapWidth: 1
                }
            },
            {
                itemStyle: {
                    gapWidth: 1
                }
            },
            {
                itemStyle: {
                    gapWidth: 1
                }
            },
            {
                itemStyle: {
                    gapWidth: 1
                }
            },
            {
                itemStyle: {
                    gapWidth: 1
                }
            },
            {
                itemStyle: {
                    gapWidth: 1
                }
            }
        ];
    }

    // Returns the details of a file. The values of a file are the size, the tooltip, the hash code of the path, and the
    // path, see TreeMapNodeConverter. Packages have no details, unless they are merged with their only file.
    function getDetails(node) {
        const [, , hash, path] = node.value;
        if (!hash || (node.children && node.children.length > 0)) {
            return undefined;
        }
        return {
            name: path.substring(path.lastIndexOf('/') + 1),
            url: document.querySelector(CHART_SELECTOR).getAttribute('data-base-url') + encodeURIComponent(hash),
            tooltip: path
        };
    }

    function createHierarchyTreeMap(coverageTree, coverageMetric) {
        const treeChartDiv = $(CHART_SELECTOR);
        const treeChart = treeChartDiv[0].echart || echarts.init(treeChartDiv[0]);
        treeChartDiv[0].echart = treeChart;

        const formatUtil = echarts.format;

        const option = {
            tooltip: {
                formatter: function (info) {
                    const treePathInfo = info.treePathInfo;
                    const treePath = [];
                    for (let i = 2; i < treePathInfo.length; i++) {
                        treePath.push(treePathInfo[i].name);
                    }
                    const values = info.value;
                    const total = values[0];
                    const tooltip = values[1];

                    const title = '<div class="jenkins-tooltip healthReportDetails jenkins-tooltip--table-wrapper">' + formatUtil.encodeHTML(treePath.join('.')) + '</div>';
                    if (total === 0) {
                        return [title, coverageMetric + ': n/a'].join('');
                    }
                    return [title, tooltip].join('');
                }
            },
            series: [
                {
                    name: coverageMetric,
                    type: 'treemap',
                    breadcrumb: {
                        itemStyle: {
                            color: '#A4A4A4'
                        },
                        emphasis: {
                            itemStyle: {
                                opacity: 0.6
                            }
                        }
                    },
                    // Leave a small margin, otherwise the shadow of the outer elements is clipped at the canvas
                    // border (e.g., the top line of the first row)
                    left: SHADOW_MARGIN,
                    right: SHADOW_MARGIN,
                    top: SHADOW_MARGIN,
                    bottom: SHADOW_MARGIN,
                    label: {
                        show: true,
                        formatter: '{b}'
                    },
                    upperLabel: {
                        show: true,
                        height: 30
                    },
                    itemStyle: {
                        shadowColor: '#000',
                        shadowBlur: 3
                    },
                    levels: getLevelOption(),
                    data: [coverageTree]
                }
            ]
        };
        treeChart.setOption(option, {notMerge: true});
        echartsJenkinsApi.showTreeMapDetailsLink(treeChart, DETAILS_ID, getDetails);
        treeChart.resize();
    }

    function getSelectedOption() {
        const select = document.querySelector(SELECT_SELECTOR);
        return select ? select.options[select.selectedIndex] : null;
    }

    function readThresholds() {
        const green = parseFloat(document.querySelector(GREEN_INPUT_SELECTOR).value);
        const red = parseFloat(document.querySelector(RED_INPUT_SELECTOR).value);
        return {
            green: isNaN(green) ? 0 : green,
            red: isNaN(red) ? 0 : red
        };
    }

    // Container metrics (e.g. the number of packages or files) do not support aggregations, the server then always
    // uses the overall value. The aggregation select is disabled for these metrics.
    function isContainer(option) {
        return !!option && option.getAttribute('data-container') === 'true';
    }

    function getSelectedAggregation(option) {
        const select = document.querySelector(AGGREGATION_SELECTOR);
        if (!select || isContainer(option)) {
            return OVERALL;
        }
        return select.value || OVERALL;
    }

    function updateAggregationSelect(option) {
        const select = document.querySelector(AGGREGATION_SELECTOR);
        if (select) {
            select.disabled = isContainer(option);
        }
    }

    function persistThresholds(option, thresholds) {
        if (sharesOverviewThresholds(option)) {
            CoverageColorScale.persistThresholds(getReportId(), thresholds);
            return;
        }
        localStorage.setItem(thresholdStorageKey(option.value, getSelectedAggregation(option)),
            JSON.stringify(thresholds));
    }

    function readPersistedThresholds(option) {
        if (sharesOverviewThresholds(option)) {
            return CoverageColorScale.readStoredThresholds(getReportId());
        }
        const stored = localStorage.getItem(thresholdStorageKey(option.value, getSelectedAggregation(option)));
        if (!stored) {
            return null;
        }
        try {
            const parsed = JSON.parse(stored);
            if (typeof parsed.green === 'number' && typeof parsed.red === 'number') {
                return parsed;
            }
        }
        catch (e) {
            // ignore malformed entries and fall back to the defaults
        }
        return null;
    }

    function renderChart() {
        const option = getSelectedOption();
        if (!option) {
            return;
        }
        const metricTagName = option.value;
        const aggregation = getSelectedAggregation(option);
        const thresholds = readThresholds();

        fitChartToViewport();

        proxy.getThresholdCoverageTree(metricTagName, aggregation, thresholds.green, thresholds.red, function (t) {
            createHierarchyTreeMap(t.responseObject(), option.textContent.trim());
            fitChartToViewport();
            resizeChart();
        });
    }

    function applyThresholds(metricTagName, thresholds) {
        document.querySelector(GREEN_INPUT_SELECTOR).value = thresholds.green;
        document.querySelector(RED_INPUT_SELECTOR).value = thresholds.red;
    }

    // Loads the thresholds for the currently selected metric: either the values the user has previously configured
    // for this metric (persisted per report and metric), or - the first time a metric is shown - the current
    // minimum/maximum value of that metric across all files, assigned to the green/red field according to the
    // metric's tendency (e.g. for a "smaller is better" metric such as Complexity, the minimum is the green/best
    // value and the maximum is the red/worst value).
    function loadThresholdsAndRender() {
        const option = getSelectedOption();
        if (!option) {
            return;
        }
        const metricTagName = option.value;
        updateAggregationSelect(option);

        const persisted = readPersistedThresholds(option);
        if (persisted) {
            applyThresholds(metricTagName, persisted);
            renderChart();
            return;
        }

        if (sharesOverviewThresholds(option)) {
            // No override stored yet (on the Overview tab or here) for this report -- fall back to the same
            // defaults the Overview tab uses, rather than an auto-detected value range, since that range would
            // not track "coverage" as a shared concept the way a fixed green/red pair does. Left unpersisted,
            // same as the Overview tab does until the user actually changes a threshold.
            const defaults = {green: CoverageColorScale.DEFAULT_GREEN, red: CoverageColorScale.DEFAULT_RED};
            applyThresholds(metricTagName, defaults);
            renderChart();
            return;
        }

        proxy.getMetricValueRange(metricTagName, getSelectedAggregation(option), function (t) {
            const range = t.responseObject();
            const isAscending = option.getAttribute('data-order') === 'LARGER_IS_BETTER';
            const defaults = isAscending
                ? {green: range[1], red: range[0]}
                : {green: range[0], red: range[1]};

            applyThresholds(metricTagName, defaults);
            persistThresholds(option, defaults);
            renderChart();
        });
    }

    function onThresholdInputChanged() {
        const option = getSelectedOption();
        if (!option) {
            return;
        }
        persistThresholds(option, readThresholds());
        renderChart();
    }

    function initializeMetricSelect() {
        const select = document.querySelector(SELECT_SELECTOR);
        if (!select) {
            return;
        }

        const stored = localStorage.getItem(metricStorageKey());
        if (stored && select.querySelector('option[value="' + stored + '"]')) {
            select.value = stored;
        }
        CoverageMetricIcons.update(select);

        select.addEventListener('change', function () {
            localStorage.setItem(metricStorageKey(), select.value);
            loadThresholdsAndRender();
        });
    }

    function initializeAggregationSelect() {
        const select = document.querySelector(AGGREGATION_SELECTOR);
        if (!select) {
            return;
        }

        const stored = localStorage.getItem(aggregationStorageKey());
        if (stored && select.querySelector('option[value="' + stored + '"]')) {
            select.value = stored;
        }

        select.addEventListener('change', function () {
            localStorage.setItem(aggregationStorageKey(), select.value);
            loadThresholdsAndRender();
        });
    }

    function initializeThresholdInputs() {
        document.querySelector(GREEN_INPUT_SELECTOR).addEventListener('change', onThresholdInputChanged);
        document.querySelector(RED_INPUT_SELECTOR).addEventListener('change', onThresholdInputChanged);
    }

    // Loads the current Jenkins theme colors and hands their hex values to the server (setJenkinsColors), so
    // that the server-side red/yellow/green interpolation (see getThresholdCoverageTree) follows the currently
    // active Jenkins theme, exactly like the other coverage charts do.
    function getJenkinsColors(colorIds) { // NOPMD
        // TODO: also handle HSL colors and parse them to hex in order to use dark mode colors
        const colorHexMapping = new Map;
        colorIds.forEach(function (jenkinsId) {
            const colorHex = getComputedStyle(document.body).getPropertyValue(jenkinsId);
            if (colorHex.match(/^#[a-fA-F0-9]{6}$/) !== null) {
                colorHexMapping.set(jenkinsId, colorHex);
            }
        });
        return colorHexMapping;
    }

    function initializeJenkinsColorsAndRender() {
        proxy.getJenkinsColorIDs(function (colors) {
            const jenkinsColors = getJenkinsColors(colors.responseObject());
            const colorJson = JSON.stringify(Object.fromEntries(jenkinsColors));
            proxy.setJenkinsColors(colorJson);

            loadThresholdsAndRender();
        });
    }

    $(document).ready(function () {
        initializeMetricSelect();
        initializeAggregationSelect();
        initializeThresholdInputs();

        initializeJenkinsColorsAndRender();

        window.addEventListener('resize', function () {
            clearTimeout(resizeTimeout);
            resizeTimeout = setTimeout(function () {
                fitChartToViewport();
                resizeChart();
            }, 150);
        });
    });
})(jQuery3);
