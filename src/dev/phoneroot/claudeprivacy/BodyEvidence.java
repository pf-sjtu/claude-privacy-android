package dev.phoneroot.claudeprivacy;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;

/** Links fixed evidence to body objects without retaining bytes or using content equality. */
final class BodyEvidence {
    private static final int LIMIT = 64;
    private final List<Entry> entries = new ArrayList<>();

    synchronized void record(Object body, Collection<String> fields) {
        if (body == null) return;
        for (Iterator<Entry> it = entries.iterator(); it.hasNext();) {
            Object key = it.next().body.get();
            if (key == null || key == body) it.remove();
        }
        if (entries.size() == LIMIT) entries.remove(0);
        entries.add(new Entry(body, fields));
    }

    synchronized List<String> fields(Object body) {
        if (body == null) return null;
        for (Entry entry : entries) {
            if (entry.body.get() == body) return entry.fields;
        }
        return null;
    }

    synchronized List<String> take(Object body) {
        if (body == null) return null;
        for (Iterator<Entry> it = entries.iterator(); it.hasNext();) {
            Entry entry = it.next();
            if (entry.body.get() == body) {
                it.remove();
                return entry.fields;
            }
        }
        return null;
    }

    private static final class Entry {
        final WeakReference<Object> body;
        final List<String> fields;

        Entry(Object body, Collection<String> fields) {
            this.body = new WeakReference<>(body);
            this.fields = Collections.unmodifiableList(new ArrayList<>(fields));
        }
    }
}
