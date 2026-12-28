package com.jmerge.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

public class LinePreProcessor {

    public record FilterOptions(
        boolean ignoreWhitespace,
        boolean ignoreAllWhitespace,
        boolean ignoreBlankLines,
        boolean normalizeLineEndings,
        boolean caseInsensitive,
        List<RegexRule> regexRules
    ) {
        public static FilterOptions defaults() {
            return new FilterOptions(false, false, false, true, false, List.of());
        }
    }

    public record RegexRule(String name, String pattern, String replacement, boolean enabled) {}

    public record ProcessedLines(List<String> lines, int[] originalLineIndices) {}

    private record CompiledRule(Pattern pattern, String replacement) {}

    public List<String> preprocess(List<String> lines, FilterOptions opts) {
        return preprocessWithMapping(lines, opts).lines();
    }

    public ProcessedLines preprocessWithMapping(List<String> lines, FilterOptions opts) {
        List<String> safeLines = lines == null ? List.of() : lines;
        FilterOptions safeOpts = opts == null ? FilterOptions.defaults() : opts;

        List<CompiledRule> compiledRules = compileEnabledRules(safeOpts.regexRules());
        List<String> out = new ArrayList<>(safeLines.size());
        int[] indexBuf = new int[safeLines.size()];
        int count = 0;

        for (int i = 0; i < safeLines.size(); i++) {
            String cur = safeLines.get(i);
            cur = cur == null ? "" : cur;

            if (safeOpts.normalizeLineEndings()) {
                cur = cur.replace("\r\n", "\n").replace("\r", "");
            }
            if (!compiledRules.isEmpty()) {
                for (CompiledRule rule : compiledRules) {
                    try {
                        cur = rule.pattern().matcher(cur).replaceAll(rule.replacement());
                    } catch (IllegalArgumentException | IndexOutOfBoundsException ex) {
                        cur = rule.pattern().matcher(cur).replaceAll(Matcher.quoteReplacement(rule.replacement()));
                    }
                }
            }
            if (safeOpts.ignoreAllWhitespace()) {
                cur = cur.replaceAll("\\s+", "");
            } else if (safeOpts.ignoreWhitespace()) {
                cur = cur.trim().replaceAll("[ \\t]+", " ");
            }
            if (safeOpts.caseInsensitive()) {
                cur = cur.toLowerCase(Locale.ROOT);
            }
            if (safeOpts.ignoreBlankLines() && cur.isBlank()) {
                continue;
            }
            out.add(cur);
            indexBuf[count++] = i;
        }

        int[] originalIndices = new int[count];
        System.arraycopy(indexBuf, 0, originalIndices, 0, count);
        return new ProcessedLines(out, originalIndices);
    }

    private List<CompiledRule> compileEnabledRules(List<RegexRule> rules) {
        if (rules == null || rules.isEmpty()) {
            return List.of();
        }
        List<CompiledRule> compiled = new ArrayList<>();
        for (RegexRule rule : rules) {
            if (rule == null || !rule.enabled() || rule.pattern() == null || rule.pattern().isBlank()) {
                continue;
            }
            try {
                compiled.add(new CompiledRule(
                    compileSafe(rule.pattern()),
                    rule.replacement() == null ? "" : rule.replacement()
                ));
            } catch (PatternSyntaxException ignored) {
                // Skip invalid regex rule without crashing diff computation
            }
        }
        return compiled;
    }

    public static List<RegexRule> builtinPresets() {
        return List.of(
            new RegexRule("ISO-8601 Timestamps", "\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?(Z|[+-]\\d{2}:?\\d{2})?", "<TS>", false),
            new RegexRule("UUID / GUID", "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}", "<UUID>", false),
            new RegexRule("Git Commit SHA-1", "\\b[0-9a-f]{7,40}\\b", "<SHA>", false),
            new RegexRule("Trailing Whitespace", "[ \\t]+$", "", false)
        );
    }

    public static Pattern compileSafe(String regex) {
        return Pattern.compile(regex);
    }

    public static String validateRegex(String regex) {
        if (regex == null || regex.isBlank()) {
            return "Pattern regex tidak boleh kosong.";
        }
        try {
            Pattern.compile(regex);
            return null;
        } catch (PatternSyntaxException ex) {
            return ex.getDescription() != null ? ex.getDescription() : ex.getMessage();
        }
    }
}