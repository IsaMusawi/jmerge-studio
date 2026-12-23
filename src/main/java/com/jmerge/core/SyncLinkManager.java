package com.jmerge.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class SyncLinkManager {

    public record SyncLink(int leftLine, int rightLine, String note) {}

    private final List<SyncLink> links = new ArrayList<>();

    public synchronized void addLink(int leftLine, int rightLine, String note) {
        if (leftLine < 0 || rightLine < 0) {
            return;
        }
        // Keep 1-to-1 and strictly non-crossing anchors (newer link wins)
        links.removeIf(existing ->
            existing.leftLine() == leftLine
                || existing.rightLine() == rightLine
                || (existing.leftLine() < leftLine && existing.rightLine() > rightLine)
                || (existing.leftLine() > leftLine && existing.rightLine() < rightLine)
        );
        links.add(new SyncLink(leftLine, rightLine, note == null ? "" : note));
        links.sort(Comparator.comparingInt(SyncLink::leftLine).thenComparingInt(SyncLink::rightLine));
    }

    public synchronized boolean removeLinkAt(int leftLine, int rightLine) {
        return links.removeIf(l -> l.leftLine() == leftLine && l.rightLine() == rightLine);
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

    public synchronized int size() {
        return links.size();
    }

    public static List<SyncLink> getValidOrderedLinks(List<SyncLink> input, int leftLineCount, int rightLineCount) {
        if (input == null || input.isEmpty() || leftLineCount <= 0 || rightLineCount <= 0) {
            return List.of();
        }
        List<SyncLink> sorted = new ArrayList<>();
        for (SyncLink link : input) {
            if (link == null) continue;
            if (link.leftLine() >= 0 && link.leftLine() < leftLineCount
                && link.rightLine() >= 0 && link.rightLine() < rightLineCount) {
                sorted.add(link);
            }
        }
        sorted.sort(Comparator.comparingInt(SyncLink::leftLine).thenComparingInt(SyncLink::rightLine));

        List<SyncLink> valid = new ArrayList<>(sorted.size());
        int lastLeft = -1;
        int lastRight = -1;
        for (SyncLink link : sorted) {
            if (link.leftLine() > lastLeft && link.rightLine() > lastRight) {
                valid.add(link);
                lastLeft = link.leftLine();
                lastRight = link.rightLine();
            }
        }
        return valid;
    }
}