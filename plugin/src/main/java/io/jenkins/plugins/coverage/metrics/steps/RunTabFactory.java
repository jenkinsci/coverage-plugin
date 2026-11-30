package io.jenkins.plugins.coverage.metrics.steps;

import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.Extension;
import hudson.model.Run;
import java.util.Collection;
import java.util.List;
import jenkins.model.Tab;
import jenkins.model.TransientActionFactory;

/**
 * Adds a coverage tab to the run page.
 *
 * <p>
 * The transient tabs and their widgets on the run page are shown in the order of the extensions, highest ordinal
 * first. The ordinal of the coverage tab is higher than the ordinal of the Warnings tab, so the coverage tab is shown
 * before the Warnings tab (as in the build history).
 * </p>
 */
@Extension(ordinal = -10)
public class RunTabFactory extends TransientActionFactory<Run<?, ?>> {
    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public Class<Run<?, ?>> type() {
        return (Class) Run.class;
    }

    @NonNull
    @Override
    public Collection<? extends Tab> createFor(@NonNull final Run<?, ?> target) {
        return List.of(new RunTab(target));
    }
}
