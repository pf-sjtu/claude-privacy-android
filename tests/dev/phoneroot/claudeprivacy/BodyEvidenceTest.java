package dev.phoneroot.claudeprivacy;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public final class BodyEvidenceTest {
    public static void main(String[] args) {
        BodyEvidence evidence = new BodyEvidence();
        Object body = new String("synthetic");
        Object equalBody = new String("synthetic");
        Set<String> fields = new HashSet<>(Collections.singleton("SIFT_ADDRESSES"));
        evidence.record(body, fields);
        fields.clear();
        check(evidence.fields(body).equals(Collections.singletonList("SIFT_ADDRESSES")));
        check(evidence.fields(equalBody) == null);
        evidence.record(equalBody, Collections.emptySet());
        check(evidence.fields(equalBody).isEmpty());
        check(evidence.fields(body).size() == 1);
        check(evidence.take(equalBody).isEmpty());
        check(evidence.take(equalBody) == null);
        check(evidence.take(body).equals(Collections.singletonList("SIFT_ADDRESSES")));
        check(evidence.fields(body) == null);
        check(evidence.take(null) == null);
        Object[] active = new Object[65];
        for (int n = 0; n < active.length; n++) {
            active[n] = new Object();
            evidence.record(active[n], Collections.emptySet());
        }
        check(evidence.fields(active[0]) == null);
        check(evidence.fields(active[64]).isEmpty());
        System.out.println("Sift evidence links only identical live objects within the bounded window.");
    }

    private static void check(boolean result) {
        if (!result) throw new AssertionError("Unexpected body correlation");
    }
}
