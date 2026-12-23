package com.jmerge.core;

import com.github.difflib.DiffUtils;
import com.github.difflib.patch.AbstractDelta;
import com.github.difflib.patch.DeltaType;
import com.github.difflib.patch.Patch;

import java.util.ArrayList;
import java.util.List;

public class DiffEngine {

    public enum ChangeType { UNCHANGED, INSERTED, REMOVED, CHANGED, CONFLICT }

    public record DiffBlock(ChangeType type, int leftStart, int leftEnd, int rightStart, int rightEnd, int baseStart, int baseEnd) {}

    public record MergeResult(List<String> mergedLines, List<DiffBlock> blocks, int conflictCount) {}

    public List<DiffBlock> diffTwoWay(List<String> leftRaw, List<String> rightRaw, LinePreProcessor preProcessor, LinePreProcessor.FilterOptions opts) {
        List<String> left = preProcessor.preprocess(leftRaw, opts);
        List<String> right = preProcessor.preprocess(rightRaw, opts);
        Patch<String> patch = DiffUtils.diff(left, right);

        List<DiffBlock> blocks = new ArrayList<>();
        for (AbstractDelta<String> delta : patch.getDeltas()) {
            int lStart = delta.getSource().getPosition();
            int lEnd = lStart + delta.getSource().size();
            int rStart = delta.getTarget().getPosition();
            int rEnd = rStart + delta.getTarget().size();

            ChangeType type = switch (delta.getType()) {
                case INSERT -> ChangeType.INSERTED;
                case DELETE -> ChangeType.REMOVED;
                case CHANGE -> ChangeType.CHANGED;
                case EQUAL -> ChangeType.UNCHANGED;
            };
            blocks.add(new DiffBlock(type, lStart, lEnd, rStart, rEnd, -1, -1));
        }
        return blocks;
    }

    public MergeResult mergeThreeWay(List<String> left, List<String> base, List<String> right) {
        Patch<String> patchL = DiffUtils.diff(base, left);
        Patch<String> patchR = DiffUtils.diff(base, right);

        List<String> merged = new ArrayList<>(base);
        List<DiffBlock> blocks = new ArrayList<>();
        int conflicts = 0;

        // Simple non-overlapping auto-merge pass + overlap conflict detection
        for (AbstractDelta<String> dL : patchL.getDeltas()) {
            boolean overlaps = patchR.getDeltas().stream().anyMatch(dR -> rangesOverlap(
                dL.getSource().getPosition(), dL.getSource().getPosition() + dL.getSource().size(),
                dR.getSource().getPosition(), dR.getSource().getPosition() + dR.getSource().size()
            ));
            if (overlaps) {
                conflicts++;
                blocks.add(new DiffBlock(ChangeType.CONFLICT,
                    dL.getTarget().getPosition(), dL.getTarget().getPosition() + dL.getTarget().size(),
                    0, 0,
                    dL.getSource().getPosition(), dL.getSource().getPosition() + dL.getSource().size()));
            }
        }

        try {
            merged = patchL.applyTo(merged);
        } catch (Exception ignored) {
        }
        return new MergeResult(merged, blocks, conflicts);
    }

    private boolean rangesOverlap(int aStart, int aEnd, int bStart, int bEnd) {
        return Math.max(aStart, bStart) < Math.min(Math.max(aEnd, aStart + 1), Math.max(bEnd, bStart + 1));
    }

    public static String getCleanText(String rawWithVoidFillers) {
        if (rawWithVoidFillers == null) return "";
        StringBuilder sb = new StringBuilder(rawWithVoidFillers.length());
        for (String line : rawWithVoidFillers.split("\n", -1)) {
            if (!line.equals("\u0000VOID_FILLER\u0000")) {
                sb.append(line).append('\n');
            }
        }
        if (sb.length() > 0) sb.setLength(sb.length() - 1);
        return sb.toString();
    }
}
