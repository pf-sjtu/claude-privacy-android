package dev.phoneroot.claudeprivacy;

import dev.phoneroot.claudeprivacy.HookCoverage.Point;
import dev.phoneroot.claudeprivacy.HookCoverage.State;

public final class HookCoverageTest {
    public static void main(String[] args) {
        long current = VerifiedNetwork.VERSION;
        long newer = current + 1;
        int module = HookCoverage.MODULE_VERSION;
        HookCoverage coverage = new HookCoverage();
        coverage.record(Point.PICKER, true);
        coverage.record(Point.TLS_ENGINE, false);
        coverage.record(Point.REQUESTS, true);
        HookCoverage.Snapshot observed = coverage.snapshot(current);
        check(observed.state(Point.PICKER) == State.INSTALLED);
        check(observed.state(Point.TLS_ENGINE) == State.FAILED);
        check(observed.state(Point.DNS) == State.UNKNOWN);
        check(observed.state(Point.REQUESTS) == State.INSTALLED);
        check(observed.hasFailures());
        check(coverage.snapshot(newer).state(Point.REQUESTS) == State.UNVERIFIED_VERSION);
        check(coverage.snapshot(newer).state(Point.PICKER) == State.INSTALLED);
        coverage.record(Point.TLS_ENGINE, true);
        check(!coverage.snapshot(current).hasFailures());
        check(observed.state(Point.TLS_ENGINE) == State.FAILED);
        check(HookCoverage.valid(Point.PICKER.bit(), Point.PICKER.bit()));
        check(!HookCoverage.valid(0, Point.PICKER.bit()));
        check(!HookCoverage.valid(1L << 60, 0));
        check(HookCoverage.matchesVersion(1, module, current, module, current));
        check(!HookCoverage.matchesVersion(1, module - 1, current, module, current));
        check(!HookCoverage.matchesVersion(1, module, current, module, newer));
        check(!HookCoverage.matchesVersion(2, module, current, module, current));
        System.out.println("Hook snapshot tracks installation, failure, and version changes independently.");
    }

    private static void check(boolean okay) {
        if (!okay) throw new AssertionError("Unexpected hook snapshot state");
    }
}
