package com.jmerge.core;

import com.github.difflib.DiffUtils;
import com.github.difflib.patch.AbstractDelta;
import com.github.difflib.patch.DeltaType;
import com.github.difflib.patch.Patch;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class DiffEngine {

    public static final String VOID_FILLER = "";

    private static final int MAX_INLINE_LINES_PER_SIDE = 80;
    private static final int MAX_INLINE_CHARS_SINGLE_LINE = 2_500;
    private static final int MAX_INLINE_CHARS_MULTI_LINE = 8_000;

    public enum ChangeType { UNCHANGED, INSERTED, REMOVED, CHANGED, CONFLICT }

    public record DiffBlock(
        ChangeType type,
        int leftStart,
        int leftEnd,
        int rightStart,
        int rightEnd,
        int baseStart,
        int baseEnd
    ) {
        public int leftCount() {
            return Math.max(0, leftEnd - leftStart);
        }

        public int rightCount() {
            return Math.max(0, rightEnd - rightStart);
        }

        public int baseCount() {
            return Math.max(0, baseEnd - baseStart);
        }
    }

    public record MergeResult(List<String> mergedLines, List<DiffBlock> blocks, int conflictCount) {}

    public record InlineSpan(int lineOffset, int startCol, int endCol, ChangeType type) {}

    public record InlineDiffResult(List<InlineSpan> leftSpans, List<InlineSpan> rightSpans) {}

    public record AlignedTwoWay(
        List<String> leftAlignedLines,
        List<String> rightAlignedLines,
        List<DiffBlock> alignedBlocks,
        List<Boolean> leftIsFiller,
        List<Boolean> rightIsFiller
    ) {}

    public AlignedTwoWay buildAlignedTwoWay(
        List<String> leftRaw,
        List<String> rightRaw,
        List<DiffBlock> rawBlocks
    ) {
        List<String> safeLeft = leftRaw == null ? List.of() : leftRaw;
        List<String> safeRight = rightRaw == null ? List.of() : rightRaw;
        List<DiffBlock> blocks = rawBlocks == null ? List.of() : rawBlocks;

        List<String> leftOut = new ArrayList<>();
        List<String> rightOut = new ArrayList<>();
        List<Boolean> leftFiller = new ArrayList<>();
        List<Boolean> rightFiller = new ArrayList<>();
        List<DiffBlock> alignedBlocks = new ArrayList<>(blocks.size());

        int lCur = 0;
        int rCur = 0;

        for (DiffBlock b : blocks) {
            int lStart = Math.max(lCur, Math.min(b.leftStart(), safeLeft.size()));
            int lEnd = Math.max(lStart, Math.min(b.leftEnd(), safeLeft.size()));
            int rStart = Math.max(rCur, Math.min(b.rightStart(), safeRight.size()));
            int rEnd = Math.max(rStart, Math.min(b.rightEnd(), safeRight.size()));

            int common = Math.min(lStart - lCur, rStart - rCur);
            for (int k = 0; k < common; k++) {
                leftOut.add(safeLeft.get(lCur + k));
                rightOut.add(safeRight.get(rCur + k));
                leftFiller.add(false);
                rightFiller.add(false);
            }
            lCur += common;
            rCur += common;

            while (lCur < lStart || rCur < rStart) {
                if (lCur < lStart) {
                    leftOut.add(safeLeft.get(lCur++));
                    leftFiller.add(false);
                } else {
                    leftOut.add("");
                    leftFiller.add(true);
                }
                if (rCur < rStart) {
                    rightOut.add(safeRight.get(rCur++));
                    rightFiller.add(false);
                } else {
                    rightOut.add("");
                    rightFiller.add(true);
                }
            }

            int alignedStart = leftOut.size();
            int lCount = lEnd - lStart;
            int rCount = rEnd - rStart;
            int maxCount = Math.max(lCount, rCount);

            for (int i = 0; i < maxCount; i++) {
                if (i < lCount) {
                    leftOut.add(safeLeft.get(lStart + i));
                    leftFiller.add(false);
                } else {
                    leftOut.add("");
                    leftFiller.add(true);
                }
                if (i < rCount) {
                    rightOut.add(safeRight.get(rStart + i));
                    rightFiller.add(false);
                } else {
                    rightOut.add("");
                    rightFiller.add(true);
                }
            }

            int alignedEnd = leftOut.size();
            alignedBlocks.add(new DiffBlock(b.type(), alignedStart, alignedEnd, alignedStart, alignedEnd, b.baseStart(), b.baseEnd()));

            lCur = lEnd;
            rCur = rEnd;
        }

        while (lCur < safeLeft.size() || rCur < safeRight.size()) {
            if (lCur < safeLeft.size()) {
                leftOut.add(safeLeft.get(lCur++));
                leftFiller.add(false);
            } else {
                leftOut.add("");
                leftFiller.add(true);
            }
            if (rCur < safeRight.size()) {
                rightOut.add(safeRight.get(rCur++));
                rightFiller.add(false);
            } else {
                rightOut.add("");
                rightFiller.add(true);
            }
        }

        return new AlignedTwoWay(leftOut, rightOut, alignedBlocks, leftFiller, rightFiller);
    }

    public List<DiffBlock> diffTwoWay(
        List<String> leftRaw,
        List<String> rightRaw,
        LinePreProcessor preProcessor,
        LinePreProcessor.FilterOptions opts
    ) {
        return diffTwoWay(leftRaw, rightRaw, preProcessor, opts, List.of());
    }

    public List<DiffBlock> diffTwoWay(
        List<String> leftRaw,
        List<String> rightRaw,
        LinePreProcessor preProcessor,
        LinePreProcessor.FilterOptions opts,
        List<SyncLinkManager.SyncLink> syncLinks
    ) {
        List<String> safeLeft = leftRaw == null ? List.of() : leftRaw;
        List<String> safeRight = rightRaw == null ? List.of() : rightRaw;
        LinePreProcessor safePre = preProcessor == null ? new LinePreProcessor() : preProcessor;
        LinePreProcessor.FilterOptions safeOpts = opts == null ? LinePreProcessor.FilterOptions.defaults() : opts;

        List<SyncLinkManager.SyncLink> anchors = SyncLinkManager.getValidOrderedLinks(
            syncLinks, safeLeft.size(), safeRight.size()
        );
        if (anchors.isEmpty()) {
            return diffSegment(safeLeft, 0, safeLeft.size(), safeRight, 0, safeRight.size(), safePre, safeOpts);
        }

        List<DiffBlock> blocks = new ArrayList<>();
        int prevL = 0;
        int prevR = 0;

        for (SyncLinkManager.SyncLink anchor : anchors) {
            int aL = anchor.leftLine();
            int aR = anchor.rightLine();

            if (aL > prevL || aR > prevR) {
                blocks.addAll(diffSegment(safeLeft, prevL, aL, safeRight, prevR, aR, safePre, safeOpts));
            }

            List<String> lAnchor = safePre.preprocess(safeLeft.subList(aL, aL + 1), safeOpts);
            List<String> rAnchor = safePre.preprocess(safeRight.subList(aR, aR + 1), safeOpts);
            if (!lAnchor.equals(rAnchor)) {
                blocks.add(new DiffBlock(ChangeType.CHANGED, aL, aL + 1, aR, aR + 1, -1, -1));
            }

            prevL = aL + 1;
            prevR = aR + 1;
        }

        if (prevL < safeLeft.size() || prevR < safeRight.size()) {
            blocks.addAll(diffSegment(safeLeft, prevL, safeLeft.size(), safeRight, prevR, safeRight.size(), safePre, safeOpts));
        }
        return blocks;
    }

    private List<DiffBlock> diffSegment(
        List<String> leftFull,
        int leftOffset,
        int leftLimit,
        List<String> rightFull,
        int rightOffset,
        int rightLimit,
        LinePreProcessor preProcessor,
        LinePreProcessor.FilterOptions opts
    ) {
        List<String> leftSlice = leftFull.subList(leftOffset, leftLimit);
        List<String> rightSlice = rightFull.subList(rightOffset, rightLimit);

        if (leftSlice.isEmpty() && rightSlice.isEmpty()) {
            return List.of();
        }
        if (leftSlice.isEmpty()) {
            return List.of(new DiffBlock(ChangeType.INSERTED, leftOffset, leftOffset, rightOffset, rightLimit, -1, -1));
        }
        if (rightSlice.isEmpty()) {
            return List.of(new DiffBlock(ChangeType.REMOVED, leftOffset, leftLimit, rightOffset, rightOffset, -1, -1));
        }

        LinePreProcessor.ProcessedLines leftProc = preProcessor.preprocessWithMapping(leftSlice, opts);
        LinePreProcessor.ProcessedLines rightProc = preProcessor.preprocessWithMapping(rightSlice, opts);

        Patch<String> patch = DiffUtils.diff(leftProc.lines(), rightProc.lines());
        List<DiffBlock> blocks = new ArrayList<>();

        for (AbstractDelta<String> delta : patch.getDeltas()) {
            int lFilteredStart = delta.getSource().getPosition();
            int lFilteredSize = delta.getSource().size();
            int rFilteredStart = delta.getTarget().getPosition();
            int rFilteredSize = delta.getTarget().size();

            int lStart = leftOffset + mapRangeStart(lFilteredStart, leftProc.originalLineIndices(), leftSlice.size());
            int lEnd = leftOffset + mapRangeEnd(lFilteredStart, lFilteredSize, leftProc.originalLineIndices(), leftSlice.size());
            int rStart = rightOffset + mapRangeStart(rFilteredStart, rightProc.originalLineIndices(), rightSlice.size());
            int rEnd = rightOffset + mapRangeEnd(rFilteredStart, rFilteredSize, rightProc.originalLineIndices(), rightSlice.size());

            ChangeType type = mapDeltaType(delta.getType());
            blocks.add(new DiffBlock(type, lStart, lEnd, rStart, rEnd, -1, -1));
        }
        return blocks;
    }

    private int mapRangeStart(int filteredPos, int[] origIndices, int rawLen) {
        if (origIndices.length == 0) {
            return 0;
        }
        if (filteredPos <= 0) {
            return origIndices[0];
        }
        if (filteredPos >= origIndices.length) {
            return rawLen;
        }
        return origIndices[filteredPos];
    }

    private int mapRangeEnd(int filteredStart, int filteredSize, int[] origIndices, int rawLen) {
        if (filteredSize <= 0) {
            return mapRangeStart(filteredStart, origIndices, rawLen);
        }
        int lastIdx = filteredStart + filteredSize - 1;
        if (origIndices.length == 0) {
            return rawLen;
        }
        if (lastIdx < 0) {
            return origIndices[0];
        }
        if (lastIdx >= origIndices.length) {
            return rawLen;
        }
        return origIndices[lastIdx] + 1;
    }

    public InlineDiffResult diffInline(List<String> leftLines, List<String> rightLines) {
        if (leftLines == null || rightLines == null || leftLines.isEmpty() || rightLines.isEmpty()) {
            return new InlineDiffResult(List.of(), List.of());
        }
        if (leftLines.size() > MAX_INLINE_LINES_PER_SIDE || rightLines.size() > MAX_INLINE_LINES_PER_SIDE) {
            return new InlineDiffResult(List.of(), List.of());
        }

        List<InlineSpan> leftSpans = new ArrayList<>();
        List<InlineSpan> rightSpans = new ArrayList<>();

        if (leftLines.size() == rightLines.size()) {
            for (int row = 0; row < leftLines.size(); row++) {
                String l = leftLines.get(row) == null ? "" : leftLines.get(row);
                String r = rightLines.get(row) == null ? "" : rightLines.get(row);
                if (l.equals(r) || l.length() > MAX_INLINE_CHARS_SINGLE_LINE || r.length() > MAX_INLINE_CHARS_SINGLE_LINE) {
                    continue;
                }
                List<String> lChars = toCharStrings(l);
                List<String> rChars = toCharStrings(r);
                Patch<String> patch = DiffUtils.diff(lChars, rChars);
                for (AbstractDelta<String> d : patch.getDeltas()) {
                    int sStart = d.getSource().getPosition();
                    int sEnd = sStart + d.getSource().size();
                    int tStart = d.getTarget().getPosition();
                    int tEnd = tStart + d.getTarget().size();
                    switch (d.getType()) {
                        case DELETE -> {
                            if (sEnd > sStart) leftSpans.add(new InlineSpan(row, sStart, sEnd, ChangeType.REMOVED));
                        }
                        case INSERT -> {
                            if (tEnd > tStart) rightSpans.add(new InlineSpan(row, tStart, tEnd, ChangeType.INSERTED));
                        }
                        case CHANGE -> {
                            if (sEnd > sStart) leftSpans.add(new InlineSpan(row, sStart, sEnd, ChangeType.REMOVED));
                            if (tEnd > tStart) rightSpans.add(new InlineSpan(row, tStart, tEnd, ChangeType.INSERTED));
                        }
                        case EQUAL -> {}
                    }
                }
            }
            return new InlineDiffResult(leftSpans, rightSpans);
        }

        String leftJoined = String.join("\n", leftLines);
        String rightJoined = String.join("\n", rightLines);
        if (leftJoined.length() + rightJoined.length() > MAX_INLINE_CHARS_MULTI_LINE) {
            return new InlineDiffResult(List.of(), List.of());
        }

        int[] leftStarts = computeLineStarts(leftLines);
        int[] rightStarts = computeLineStarts(rightLines);
        Patch<String> patch = DiffUtils.diff(toCharStrings(leftJoined), toCharStrings(rightJoined));

        for (AbstractDelta<String> d : patch.getDeltas()) {
            int sStart = d.getSource().getPosition();
            int sEnd = sStart + d.getSource().size();
            int tStart = d.getTarget().getPosition();
            int tEnd = tStart + d.getTarget().size();
            switch (d.getType()) {
                case DELETE -> addSpansFromFlatRange(leftLines, leftStarts, sStart, sEnd, ChangeType.REMOVED, leftSpans);
                case INSERT -> addSpansFromFlatRange(rightLines, rightStarts, tStart, tEnd, ChangeType.INSERTED, rightSpans);
                case CHANGE -> {
                    addSpansFromFlatRange(leftLines, leftStarts, sStart, sEnd, ChangeType.REMOVED, leftSpans);
                    addSpansFromFlatRange(rightLines, rightStarts, tStart, tEnd, ChangeType.INSERTED, rightSpans);
                }
                case EQUAL -> {}
            }
        }
        return new InlineDiffResult(leftSpans, rightSpans);
    }

    private List<String> toCharStrings(String text) {
        int len = text.length();
        List<String> chars = new ArrayList<>(len);
        for (int i = 0; i < len; i++) {
            chars.add(String.valueOf(text.charAt(i)));
        }
        return chars;
    }

    private int[] computeLineStarts(List<String> lines) {
        int[] starts = new int[lines.size()];
        int pos = 0;
        for (int i = 0; i < lines.size(); i++) {
            starts[i] = pos;
            String s = lines.get(i) == null ? "" : lines.get(i);
            pos += s.length() + 1;
        }
        return starts;
    }

    private void addSpansFromFlatRange(
        List<String> lines,
        int[] lineStarts,
        int flatStart,
        int flatEnd,
        ChangeType type,
        List<InlineSpan> out
    ) {
        if (flatEnd <= flatStart) {
            return;
        }
        for (int row = 0; row < lines.size(); row++) {
            String line = lines.get(row) == null ? "" : lines.get(row);
            int lStart = lineStarts[row];
            int lEnd = lStart + line.length();
            if (lEnd <= flatStart) {
                continue;
            }
            if (lStart >= flatEnd) {
                break;
            }
            int interStart = Math.max(flatStart, lStart);
            int interEnd = Math.min(flatEnd, lEnd);
            if (interEnd > interStart) {
                out.add(new InlineSpan(row, interStart - lStart, interEnd - lStart, type));
            }
        }
    }

    public MergeResult mergeThreeWay(List<String> left, List<String> base, List<String> right) {
        List<String> safeLeft = left == null ? List.of() : left;
        List<String> safeBase = base == null ? List.of() : base;
        List<String> safeRight = right == null ? List.of() : right;

        Patch<String> patchL = DiffUtils.diff(safeBase, safeLeft);
        Patch<String> patchR = DiffUtils.diff(safeBase, safeRight);

        List<AbstractDelta<String>> deltasL = new ArrayList<>(patchL.getDeltas());
        List<AbstractDelta<String>> deltasR = new ArrayList<>(patchR.getDeltas());
        deltasL.sort(Comparator.comparingInt(d -> d.getSource().getPosition()));
        deltasR.sort(Comparator.comparingInt(d -> d.getSource().getPosition()));

        List<String> merged = new ArrayList<>(Math.max(safeBase.size(), Math.max(safeLeft.size(), safeRight.size())));
        List<DiffBlock> blocks = new ArrayList<>();
        int conflicts = 0;

        int i = 0;
        int j = 0;
        int baseCursor = 0;
        int offsetL = 0;
        int offsetR = 0;

        while (i < deltasL.size() || j < deltasR.size()) {
            boolean hasL = i < deltasL.size();
            boolean hasR = j < deltasR.size();

            if (hasL && hasR && deltasConflict(deltasL.get(i), deltasR.get(j))) {
                AbstractDelta<String> seedL = deltasL.get(i++);
                AbstractDelta<String> seedR = deltasR.get(j++);

                int clusterStart = Math.min(seedL.getSource().getPosition(), seedR.getSource().getPosition());
                int clusterEnd = Math.max(
                    seedL.getSource().getPosition() + seedL.getSource().size(),
                    seedR.getSource().getPosition() + seedR.getSource().size()
                );

                List<AbstractDelta<String>> groupL = new ArrayList<>();
                List<AbstractDelta<String>> groupR = new ArrayList<>();
                groupL.add(seedL);
                groupR.add(seedR);

                boolean expanded = true;
                while (expanded) {
                    expanded = false;
                    while (i < deltasL.size() && overlapsRange(deltasL.get(i), clusterStart, clusterEnd)) {
                        AbstractDelta<String> next = deltasL.get(i++);
                        groupL.add(next);
                        clusterEnd = Math.max(clusterEnd, next.getSource().getPosition() + next.getSource().size());
                        expanded = true;
                    }
                    while (j < deltasR.size() && overlapsRange(deltasR.get(j), clusterStart, clusterEnd)) {
                        AbstractDelta<String> next = deltasR.get(j++);
                        groupR.add(next);
                        clusterEnd = Math.max(clusterEnd, next.getSource().getPosition() + next.getSource().size());
                        expanded = true;
                    }
                }

                clusterStart = Math.max(baseCursor, Math.min(clusterStart, safeBase.size()));
                clusterEnd = Math.max(clusterStart, Math.min(clusterEnd, safeBase.size()));

                if (clusterStart > baseCursor) {
                    merged.addAll(safeBase.subList(baseCursor, clusterStart));
                }

                List<String> baseSlice = safeBase.subList(clusterStart, clusterEnd);
                List<String> leftSlice = reconstructSlice(safeBase, clusterStart, clusterEnd, groupL);
                List<String> rightSlice = reconstructSlice(safeBase, clusterStart, clusterEnd, groupR);

                int lStart = clusterStart + offsetL;
                int lEnd = lStart + leftSlice.size();
                int rStart = clusterStart + offsetR;
                int rEnd = rStart + rightSlice.size();
                int mStart = merged.size();

                if (leftSlice.equals(rightSlice)) {
                    merged.addAll(leftSlice);
                    blocks.add(new DiffBlock(ChangeType.CHANGED, lStart, lEnd, rStart, rEnd, mStart, merged.size()));
                } else if (leftSlice.equals(baseSlice)) {
                    merged.addAll(rightSlice);
                    blocks.add(new DiffBlock(ChangeType.INSERTED, lStart, lEnd, rStart, rEnd, mStart, merged.size()));
                } else if (rightSlice.equals(baseSlice)) {
                    merged.addAll(leftSlice);
                    blocks.add(new DiffBlock(ChangeType.CHANGED, lStart, lEnd, rStart, rEnd, mStart, merged.size()));
                } else {
                    conflicts++;
                    merged.add("<<<<<<< LEFT");
                    merged.addAll(leftSlice);
                    merged.add("||||||| BASE");
                    merged.addAll(baseSlice);
                    merged.add("=======");
                    merged.addAll(rightSlice);
                    merged.add(">>>>>>> RIGHT");
                    blocks.add(new DiffBlock(ChangeType.CONFLICT, lStart, lEnd, rStart, rEnd, mStart, merged.size()));
                }

                offsetL += leftSlice.size() - baseSlice.size();
                offsetR += rightSlice.size() - baseSlice.size();
                baseCursor = clusterEnd;
                continue;
            }

            boolean takeLeft;
            if (hasL && !hasR) {
                takeLeft = true;
            } else if (!hasL) {
                takeLeft = false;
            } else {
                AbstractDelta<String> dL = deltasL.get(i);
                AbstractDelta<String> dR = deltasR.get(j);
                int lPos = dL.getSource().getPosition();
                int rPos = dR.getSource().getPosition();
                int lEnd = lPos + dL.getSource().size();
                int rEnd = rPos + dR.getSource().size();
                takeLeft = lPos < rPos || (lPos == rPos && lEnd <= rEnd);
            }

            if (takeLeft) {
                AbstractDelta<String> dL = deltasL.get(i++);
                int bStart = Math.max(baseCursor, Math.min(dL.getSource().getPosition(), safeBase.size()));
                int bEnd = Math.max(bStart, Math.min(bStart + dL.getSource().size(), safeBase.size()));
                if (bStart > baseCursor) {
                    merged.addAll(safeBase.subList(baseCursor, bStart));
                }
                int mStart = merged.size();
                merged.addAll(dL.getTarget().getLines());
                int mEnd = merged.size();

                int lStart = dL.getTarget().getPosition();
                int lEnd = lStart + dL.getTarget().size();
                int rStart = bStart + offsetR;
                int rEnd = bEnd + offsetR;
                blocks.add(new DiffBlock(mapDeltaType(dL.getType()), lStart, lEnd, rStart, rEnd, mStart, mEnd));

                offsetL += dL.getTarget().size() - dL.getSource().size();
                baseCursor = bEnd;
            } else {
                AbstractDelta<String> dR = deltasR.get(j++);
                int bStart = Math.max(baseCursor, Math.min(dR.getSource().getPosition(), safeBase.size()));
                int bEnd = Math.max(bStart, Math.min(bStart + dR.getSource().size(), safeBase.size()));
                if (bStart > baseCursor) {
                    merged.addAll(safeBase.subList(baseCursor, bStart));
                }
                int mStart = merged.size();
                merged.addAll(dR.getTarget().getLines());
                int mEnd = merged.size();

                int lStart = bStart + offsetL;
                int lEnd = bEnd + offsetL;
                int rStart = dR.getTarget().getPosition();
                int rEnd = rStart + dR.getTarget().size();
                blocks.add(new DiffBlock(mapDeltaType(dR.getType()), lStart, lEnd, rStart, rEnd, mStart, mEnd));

                offsetR += dR.getTarget().size() - dR.getSource().size();
                baseCursor = bEnd;
            }
        }

        if (baseCursor < safeBase.size()) {
            merged.addAll(safeBase.subList(baseCursor, safeBase.size()));
        }

        return new MergeResult(merged, blocks, conflicts);
    }

    public List<DiffBlock> findConflictBlocks(List<String> lines) {
        if (lines == null || lines.isEmpty()) {
            return List.of();
        }
        List<DiffBlock> conflicts = new ArrayList<>();
        int start = -1;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line == null) continue;
            if (start < 0 && line.startsWith("<<<<<<< ")) {
                start = i;
            } else if (start >= 0 && line.startsWith(">>>>>>> ")) {
                int end = i + 1;
                conflicts.add(new DiffBlock(ChangeType.CONFLICT, start, end, start, end, start, end));
                start = -1;
            }
        }
        if (start >= 0) {
            conflicts.add(new DiffBlock(ChangeType.CONFLICT, start, lines.size(), start, lines.size(), start, lines.size()));
        }
        return conflicts;
    }

    private List<String> reconstructSlice(
        List<String> base,
        int start,
        int end,
        List<AbstractDelta<String>> group
    ) {
        List<String> out = new ArrayList<>();
        int cur = start;
        for (AbstractDelta<String> d : group) {
            int dStart = Math.max(cur, Math.min(d.getSource().getPosition(), end));
            int dEnd = Math.max(dStart, Math.min(d.getSource().getPosition() + d.getSource().size(), end));
            if (dStart > cur) {
                out.addAll(base.subList(cur, dStart));
            }
            out.addAll(d.getTarget().getLines());
            cur = dEnd;
        }
        if (cur < end) {
            out.addAll(base.subList(cur, end));
        }
        return out;
    }

    private boolean deltasConflict(AbstractDelta<String> a, AbstractDelta<String> b) {
        int aStart = a.getSource().getPosition();
        int aEnd = aStart + a.getSource().size();
        int bStart = b.getSource().getPosition();
        int bEnd = bStart + b.getSource().size();
        if (aEnd < bStart || bEnd < aStart) {
            return false;
        }
        if (aEnd == bStart || bEnd == aStart) {
            return a.getSource().size() == 0 || b.getSource().size() == 0;
        }
        return true;
    }

    private boolean overlapsRange(AbstractDelta<String> d, int cStart, int cEnd) {
        int dStart = d.getSource().getPosition();
        int dEnd = dStart + d.getSource().size();
        if (dEnd < cStart || cEnd < dStart) {
            return false;
        }
        if (dEnd == cStart || cEnd == dStart) {
            return d.getSource().size() == 0 || cStart == cEnd;
        }
        return true;
    }

    private ChangeType mapDeltaType(DeltaType type) {
        return switch (type) {
            case INSERT -> ChangeType.INSERTED;
            case DELETE -> ChangeType.REMOVED;
            case CHANGE -> ChangeType.CHANGED;
            case EQUAL -> ChangeType.UNCHANGED;
        };
    }

    public static String getCleanText(String rawText) {
        if (rawText == null) return "";
        return rawText;
    }

    public static String getCleanText(String rawText, List<Boolean> fillerMask) {
        if (rawText == null) return "";
        if (fillerMask == null || fillerMask.isEmpty()) return rawText;
        String[] lines = rawText.split("\n", -1);
        StringBuilder sb = new StringBuilder(rawText.length());
        for (int i = 0; i < lines.length; i++) {
            boolean isFiller = i < fillerMask.size() && Boolean.TRUE.equals(fillerMask.get(i));
            if (!isFiller) {
                sb.append(lines[i]).append('\n');
            }
        }
        if (sb.length() > 0) sb.setLength(sb.length() - 1);
        return sb.toString();
    }
}