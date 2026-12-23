package com.jmerge.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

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

    public List<String> preprocess(List<String> lines, FilterOptions opts) {
        List<String> out = new ArrayList<>(lines.size());
        for (String line : lines) {
            String cur = line == null ? "" : line;
            if (opts.normalizeLineEndings()) {
                cur = cur.replace("\r\n", "\n").replace("\r", "");
            }
            if (opts.regexRules() != null) {
                for (RegexRule rule : opts.regexRules()) {
                    if (rule.enabled() && rule.pattern() != null && !rule.pattern().isBlank()) {
                        cur = cur.replaceAll(rule.pattern(), rule.replacement() == null ? "" : rule.replacement());
                    }
                }
            }
            if (opts.ignoreAllWhitespace()) {
                cur = cur.replaceAll("\\s+", "");
            } else if (opts.ignoreWhitespace()) {
                cur = cur.trim().replaceAll("[ \\t]+", " ");
            }
            if (opts.caseInsensitive()) {
                cur = cur.toLowerCase();
            }
            if (opts.ignoreBlankLines() && cur.isBlank()) {
                continue;
            }
            out.add(cur);
        }
        return out;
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
}
