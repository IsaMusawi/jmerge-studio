package com.jmerge.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class SyncLinkManager {

    public record SyncLink(int leftLine, int rightLine, String note) {}

    private final List<SyncLink> links = new ArrayList<>();

    public synchronized void addLink(int leftLine, int rightLine, String note) {
        links.add(new SyncLink(leftLine, rightLine, note));
    }

    public synchronized void removeLink(int index) {
        if (index >= 0 && index < links.size()) {
            links.remove(index);
        }
    }

    public synchronized void clear() {
        links.clear();
    }

    public synchronized List<SyncLink> getLinks() {
        return Collections.unmodifiableList(new ArrayList<>(links));
    }
}
