package com.jmerge.reports;

import com.github.difflib.DiffUtils;
import com.github.difflib.UnifiedDiffUtils;
import com.github.difflib.patch.Patch;
import com.jmerge.core.DiffEngine;
import com.jmerge.core.FolderSyncEngine;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

public class ReportExporter {

    // --- Signature kompatibilitas scaffold ---

    public void exportHtml(Path out, String title, List<DiffEngine.DiffBlock> blocks) throws IOException {
        exportHtml(out, title, "Left", "Right", List.of(), List.of(), blocks);
    }

    public void exportHtmlSlideshow(Path out, String title, List<DiffEngine.DiffBlock> blocks) throws IOException {
        exportHtmlSlideshow(out, title, "Left", "Right", List.of(), List.of(), blocks);
    }

    public void exportXml(Path out, List<DiffEngine.DiffBlock> blocks) throws IOException {
        exportXml(out, "Left", "Right", List.of(), List.of(), blocks);
    }

    public void exportUnifiedDiff(Path out, String leftName, String rightName, List<String> left, List<String> right)
        throws IOException {
        exportUnifiedDiff(out, leftName, rightName, left, right, 3);
    }

    // --- Overload lengkap Prioritas 3 ---

    public void exportHtml(
        Path out,
        String title,
        String leftName,
        String rightName,
        List<String> leftLines,
        List<String> rightLines,
        List<DiffEngine.DiffBlock> blocks
    ) throws IOException {
        ensureParentDir(out);
        List<DiffEngine.DiffBlock> safeBlocks = blocks == null ? List.of() : blocks;
        List<String> safeLeft = leftLines == null ? List.of() : leftLines;
        List<String> safeRight = rightLines == null ? List.of() : rightLines;

        int changed = 0, inserted = 0, removed = 0;
        for (DiffEngine.DiffBlock b : safeBlocks) {
            if (b.type() == DiffEngine.ChangeType.CHANGED) changed++;
            else if (b.type() == DiffEngine.ChangeType.INSERTED) inserted++;
            else if (b.type() == DiffEngine.ChangeType.REMOVED) removed++;
        }

        StringBuilder sb = new StringBuilder(16384);
        sb.append("<!doctype html><html lang=\"id\"><head><meta charset=\"UTF-8\">")
          .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
          .append("<title>").append(escapeHtml(safeTitle(title))).append("</title>")
          .append("<style>")
          .append(":root{--bg:#121417;--panel:#1c2026;--text:#e6edf3;--muted:#8b949e;--border:#30363d;")
          .append("--ins:#173d27;--del:#491c22;--chg:#3e3214;--ins-b:#2ea043;--del-b:#f85149;--chg-b:#d29922}")
          .append("body.light{--bg:#f6f8fa;--panel:#ffffff;--text:#1f2328;--muted:#57606a;--border:#d0d7de;")
          .append("--ins:#e6ffec;--del:#ffebe9;--chg:#fff8c5;}")
          .append("body{font-family:system-ui,-apple-system,Segoe UI,sans-serif;background:var(--bg);color:var(--text);margin:0;padding:18px}")
          .append("header{display:flex;justify-content:space-between;align-items:center;gap:12px;flex-wrap:wrap;margin-bottom:14px}")
          .append(".meta{font-size:12px;color:var(--muted)}")
          .append(".badges{display:flex;gap:8px;flex-wrap:wrap;margin:10px 0}")
          .append(".badge{padding:4px 10px;border-radius:999px;font-size:12px;border:1px solid var(--border);background:var(--panel)}")
          .append("button{background:var(--panel);color:var(--text);border:1px solid var(--border);border-radius:6px;padding:6px 12px;cursor:pointer}")
          .append(".block{background:var(--panel);border:1px solid var(--border);border-radius:8px;margin-bottom:12px;overflow:hidden}")
          .append(".bhead{padding:6px 10px;font-size:12px;font-weight:600;border-bottom:1px solid var(--border);display:flex;justify-content:space-between}")
          .append(".bhead.INSERTED{background:var(--ins);border-left:4px solid var(--ins-b)}")
          .append(".bhead.REMOVED{background:var(--del);border-left:4px solid var(--del-b)}")
          .append(".bhead.CHANGED{background:var(--chg);border-left:4px solid var(--chg-b)}")
          .append("table{width:100%;border-collapse:collapse;table-layout:fixed;font-family:ui-monospace,SFMono-Regular,Consolas,monospace;font-size:12px}")
          .append("td{vertical-align:top;padding:3px 6px;border-bottom:1px solid var(--border);white-space:pre-wrap;word-break:break-word}")
          .append("td.ln{width:46px;text-align:right;color:var(--muted);user-select:none}")
          .append("td.left.REMOVED,td.left.CHANGED{background:var(--del)}")
          .append("td.right.INSERTED,td.right.CHANGED{background:var(--ins)}")
          .append("th{padding:5px 8px;text-align:left;background:var(--bg);border-bottom:1px solid var(--border);font-size:12px}")
          .append("</style></head><body>");

        sb.append("<header><div><h1 style=\"margin:0;font-size:20px\">").append(escapeHtml(safeTitle(title))).append("</h1>")
          .append("<div class=\"meta\">").append(escapeHtml(safeStr(leftName, "Left")))
          .append(" ↔ ").append(escapeHtml(safeStr(rightName, "Right")))
          .append(" • ").append(escapeHtml(nowFormatted())).append("</div></div>")
          .append("<button onclick=\"document.body.classList.toggle('light')\">Ganti Tema</button></header>");

        sb.append("<div class=\"badges\">")
          .append("<span class=\"badge\">Total Blok: ").append(safeBlocks.size()).append("</span>")
          .append("<span class=\"badge\">Changed: ").append(changed).append("</span>")
          .append("<span class=\"badge\">Inserted: ").append(inserted).append("</span>")
          .append("<span class=\"badge\">Removed: ").append(removed).append("</span>")
          .append("</div>");

        if (safeBlocks.isEmpty()) {
            sb.append("<div class=\"block\"><div class=\"bhead\">Tidak ada perbedaan terdeteksi.</div></div>");
        } else {
            boolean hasLineText = !safeLeft.isEmpty() || !safeRight.isEmpty();
            int idx = 1;
            for (DiffEngine.DiffBlock b : safeBlocks) {
                sb.append("<div class=\"block\">")
                  .append("<div class=\"bhead ").append(b.type().name()).append("\">")
                  .append("<span>#").append(idx++).append(" — ").append(b.type().name()).append("</span>")
                  .append("<span>L:").append(b.leftStart() + 1).append(" (").append(b.leftCount()).append(")  |  ")
                  .append("R:").append(b.rightStart() + 1).append(" (").append(b.rightCount()).append(")</span>")
                  .append("</div>");

                if (hasLineText) {
                    sb.append("<table><thead><tr>")
                      .append("<th style=\"width:46px\">#</th><th>").append(escapeHtml(safeStr(leftName, "Left"))).append("</th>")
                      .append("<th style=\"width:46px\">#</th><th>").append(escapeHtml(safeStr(rightName, "Right"))).append("</th>")
                      .append("</tr></thead><tbody>");
                    int maxRows = Math.max(b.leftCount(), b.rightCount());
                    for (int i = 0; i < maxRows; i++) {
                        int li = b.leftStart() + i;
                        int ri = b.rightStart() + i;
                        boolean showL = i < b.leftCount() && li >= 0 && li < safeLeft.size();
                        boolean showR = i < b.rightCount() && ri >= 0 && ri < safeRight.size();
                        String lClass = showL ? b.type().name() : "";
                        String rClass = showR ? b.type().name() : "";
                        sb.append("<tr>")
                          .append("<td class=\"ln\">").append(showL ? (li + 1) : "").append("</td>")
                          .append("<td class=\"left ").append(lClass).append("\">").append(showL ? escapeHtml(safeLeft.get(li)) : "").append("</td>")
                          .append("<td class=\"ln\">").append(showR ? (ri + 1) : "").append("</td>")
                          .append("<td class=\"right ").append(rClass).append("\">").append(showR ? escapeHtml(safeRight.get(ri)) : "").append("</td>")
                          .append("</tr>");
                    }
                    sb.append("</tbody></table>");
                }
                sb.append("</div>");
            }
        }
        sb.append("</body></html>");
        Files.writeString(out, sb.toString(), StandardCharsets.UTF_8);
    }

    public void exportHtmlSlideshow(
        Path out,
        String title,
        String leftName,
        String rightName,
        List<String> leftLines,
        List<String> rightLines,
        List<DiffEngine.DiffBlock> blocks
    ) throws IOException {
        ensureParentDir(out);
        List<DiffEngine.DiffBlock> safeBlocks = blocks == null ? List.of() : blocks;
        List<String> safeLeft = leftLines == null ? List.of() : leftLines;
        List<String> safeRight = rightLines == null ? List.of() : rightLines;
        boolean hasLineText = !safeLeft.isEmpty() || !safeRight.isEmpty();

        StringBuilder sb = new StringBuilder(16384);
        sb.append("<!doctype html><html lang=\"id\"><head><meta charset=\"UTF-8\">")
          .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
          .append("<title>").append(escapeHtml(safeTitle(title))).append(" — Slideshow</title>")
          .append("<style>")
          .append("body{font-family:system-ui,-apple-system,Segoe UI,sans-serif;background:#0d1117;color:#e6edf3;margin:0;display:flex;flex-direction:column;min-height:100vh}")
          .append(".topbar{padding:12px 18px;background:#161b22;border-bottom:1px solid #30363d;display:flex;justify-content:space-between;align-items:center;gap:12px;flex-wrap:wrap}")
          .append(".progress{height:4px;background:#21262d;width:100%}.bar{height:100%;background:#58a6ff;width:0;transition:width .2s}")
          .append(".stage{flex:1;padding:18px;max-width:1280px;width:100%;box-sizing:border-box;margin:0 auto}")
          .append(".slide{display:none;background:#161b22;border:1px solid #30363d;border-radius:10px;overflow:hidden}")
          .append(".slide.active{display:block}")
          .append(".shead{padding:12px 16px;font-weight:600;border-bottom:1px solid #30363d;display:flex;justify-content:space-between}")
          .append(".shead.INSERTED{background:#173d27}.shead.REMOVED{background:#491c22}.shead.CHANGED{background:#3e3214}")
          .append("table{width:100%;border-collapse:collapse;table-layout:fixed;font-family:ui-monospace,Consolas,monospace;font-size:12.5px}")
          .append("td{vertical-align:top;padding:4px 8px;border-bottom:1px solid #21262d;white-space:pre-wrap;word-break:break-word}")
          .append("td.ln{width:46px;color:#8b949e;text-align:right}td.del{background:#491c22}td.ins{background:#173d27}")
          .append("th{padding:6px 8px;text-align:left;background:#0d1117;border-bottom:1px solid #30363d;font-size:12px}")
          .append(".controls{display:flex;gap:8px;align-items:center}")
          .append("button{background:#21262d;color:#e6edf3;border:1px solid #30363d;border-radius:6px;padding:6px 14px;cursor:pointer;font-size:13px}")
          .append("button:hover:not(:disabled){background:#30363d}button:disabled{opacity:.4;cursor:not-allowed}")
          .append(".hint{font-size:12px;color:#8b949e;text-align:center;padding:8px}")
          .append("</style></head><body>");

        sb.append("<div class=\"topbar\">")
          .append("<div><strong>").append(escapeHtml(safeTitle(title))).append("</strong>")
          .append(" <span style=\"color:#8b949e;font-size:12px\">(")
          .append(escapeHtml(safeStr(leftName, "Left"))).append(" ↔ ").append(escapeHtml(safeStr(rightName, "Right")))
          .append(")</span></div>")
          .append("<div class=\"controls\">")
          .append("<button id=\"prevBtn\">← Prev</button>")
          .append("<span id=\"counter\" style=\"font-size:13px;min-width:90px;text-align:center\">0 / 0</span>")
          .append("<button id=\"nextBtn\">Next →</button>")
          .append("</div></div>")
          .append("<div class=\"progress\"><div id=\"bar\" class=\"bar\"></div></div>")
          .append("<div class=\"stage\">");

        if (safeBlocks.isEmpty()) {
            sb.append("<div class=\"slide active\"><div class=\"shead\">Tidak ada perbedaan ditemukan.</div></div>");
        } else {
            for (int idx = 0; idx < safeBlocks.size(); idx++) {
                DiffEngine.DiffBlock b = safeBlocks.get(idx);
                sb.append("<div class=\"slide").append(idx == 0 ? " active" : "").append("\">")
                  .append("<div class=\"shead ").append(b.type().name()).append("\">")
                  .append("<span>Slide ").append(idx + 1).append(" / ").append(safeBlocks.size()).append(" — ").append(b.type().name()).append("</span>")
                  .append("<span>L:").append(b.leftStart() + 1).append(" (").append(b.leftCount()).append(")  |  ")
                  .append("R:").append(b.rightStart() + 1).append(" (").append(b.rightCount()).append(")</span>")
                  .append("</div>");
                if (hasLineText) {
                    sb.append("<table><thead><tr>")
                      .append("<th style=\"width:46px\">#</th><th>").append(escapeHtml(safeStr(leftName, "Left"))).append("</th>")
                      .append("<th style=\"width:46px\">#</th><th>").append(escapeHtml(safeStr(rightName, "Right"))).append("</th>")
                      .append("</tr></thead><tbody>");
                    int maxRows = Math.max(b.leftCount(), b.rightCount());
                    for (int i = 0; i < maxRows; i++) {
                        int li = b.leftStart() + i;
                        int ri = b.rightStart() + i;
                        boolean showL = i < b.leftCount() && li >= 0 && li < safeLeft.size();
                        boolean showR = i < b.rightCount() && ri >= 0 && ri < safeRight.size();
                        sb.append("<tr>")
                          .append("<td class=\"ln\">").append(showL ? (li + 1) : "").append("</td>")
                          .append("<td class=\"").append(showL ? "del" : "").append("\">").append(showL ? escapeHtml(safeLeft.get(li)) : "").append("</td>")
                          .append("<td class=\"ln\">").append(showR ? (ri + 1) : "").append("</td>")
                          .append("<td class=\"").append(showR ? "ins" : "").append("\">").append(showR ? escapeHtml(safeRight.get(ri)) : "").append("</td>")
                          .append("</tr>");
                    }
                    sb.append("</tbody></table>");
                }
                sb.append("</div>");
            }
        }

        sb.append("</div>")
          .append("<div class=\"hint\">Gunakan tombol panah kiri/kanan (← / →) atau Home/End untuk berpindah antar perubahan.</div>")
          .append("<script>")
          .append("const slides=[...document.querySelectorAll('.slide')];let i=0;")
          .append("const counter=document.getElementById('counter'),bar=document.getElementById('bar');")
          .append("const prev=document.getElementById('prevBtn'),next=document.getElementById('nextBtn');")
          .append("function show(n){if(!slides.length)return;i=Math.max(0,Math.min(slides.length-1,n));")
          .append("slides.forEach((s,idx)=>s.classList.toggle('active',idx===i));")
          .append("counter.textContent=(i+1)+' / '+slides.length;")
          .append("bar.style.width=((i+1)/slides.length*100)+'%';")
          .append("prev.disabled=i===0;next.disabled=i===slides.length-1;}")
          .append("prev.onclick=()=>show(i-1);next.onclick=()=>show(i+1);")
          .append("document.addEventListener('keydown',e=>{if(e.key==='ArrowRight')show(i+1);")
          .append("else if(e.key==='ArrowLeft')show(i-1);else if(e.key==='Home')show(0);")
          .append("else if(e.key==='End')show(slides.length-1);});")
          .append("show(0);</script></body></html>");

        Files.writeString(out, sb.toString(), StandardCharsets.UTF_8);
    }

    public void exportXml(
        Path out,
        String leftName,
        String rightName,
        List<String> leftLines,
        List<String> rightLines,
        List<DiffEngine.DiffBlock> blocks
    ) throws IOException {
        ensureParentDir(out);
        List<DiffEngine.DiffBlock> safeBlocks = blocks == null ? List.of() : blocks;
        List<String> safeLeft = leftLines == null ? List.of() : leftLines;
        List<String> safeRight = rightLines == null ? List.of() : rightLines;

        StringBuilder sb = new StringBuilder(8192);
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        sb.append("<diffReport left=\"").append(escapeXml(safeStr(leftName, "Left")))
          .append("\" right=\"").append(escapeXml(safeStr(rightName, "Right")))
          .append("\" generatedAt=\"").append(escapeXml(nowFormatted()))
          .append("\" blockCount=\"").append(safeBlocks.size()).append("\">\n");

        for (DiffEngine.DiffBlock b : safeBlocks) {
            sb.append("  <block type=\"").append(b.type().name())
              .append("\" leftStart=\"").append(b.leftStart() + 1)
              .append("\" leftCount=\"").append(b.leftCount())
              .append("\" rightStart=\"").append(b.rightStart() + 1)
              .append("\" rightCount=\"").append(b.rightCount()).append("\">\n");
            if (!safeLeft.isEmpty() && b.leftCount() > 0) {
                sb.append("    <leftLines>\n");
                for (int i = 0; i < b.leftCount(); i++) {
                    int li = b.leftStart() + i;
                    if (li >= 0 && li < safeLeft.size()) {
                        sb.append("      <line number=\"").append(li + 1).append("\">")
                          .append(escapeXml(safeLeft.get(li))).append("</line>\n");
                    }
                }
                sb.append("    </leftLines>\n");
            }
            if (!safeRight.isEmpty() && b.rightCount() > 0) {
                sb.append("    <rightLines>\n");
                for (int i = 0; i < b.rightCount(); i++) {
                    int ri = b.rightStart() + i;
                    if (ri >= 0 && ri < safeRight.size()) {
                        sb.append("      <line number=\"").append(ri + 1).append("\">")
                          .append(escapeXml(safeRight.get(ri))).append("</line>\n");
                    }
                }
                sb.append("    </rightLines>\n");
            }
            sb.append("  </block>\n");
        }
        sb.append("</diffReport>\n");
        Files.writeString(out, sb.toString(), StandardCharsets.UTF_8);
    }

    public void exportUnifiedDiff(
        Path out,
        String leftName,
        String rightName,
        List<String> left,
        List<String> right,
        int contextLines
    ) throws IOException {
        ensureParentDir(out);
        List<String> safeLeft = left == null ? List.of() : left;
        List<String> safeRight = right == null ? List.of() : right;
        String safeLName = safeStr(leftName, "left");
        String safeRName = safeStr(rightName, "right");

        Patch<String> patch = DiffUtils.diff(safeLeft, safeRight);
        List<String> unified = UnifiedDiffUtils.generateUnifiedDiff(
            safeLName,
            safeRName,
            safeLeft,
            patch,
            Math.max(0, contextLines)
        );
        if (unified.isEmpty()) {
            unified = List.of("--- " + safeLName, "+++ " + safeRName);
        }
        Files.writeString(out, String.join("\n", unified) + "\n", StandardCharsets.UTF_8);
    }

    public void exportFolderHtml(
        Path out,
        String title,
        String sourceName,
        String targetName,
        List<FolderSyncEngine.CompareEntry> entries
    ) throws IOException {
        ensureParentDir(out);
        List<FolderSyncEngine.CompareEntry> safeEntries = entries == null ? List.of() : entries;

        int changed = 0, inserted = 0, removed = 0, unchanged = 0;
        for (FolderSyncEngine.CompareEntry e : safeEntries) {
            switch (e.status()) {
                case CHANGED -> changed++;
                case INSERTED -> inserted++;
                case REMOVED -> removed++;
                case UNCHANGED -> unchanged++;
                default -> {}
            }
        }

        StringBuilder sb = new StringBuilder(16384);
        sb.append("<!doctype html><html lang=\"id\"><head><meta charset=\"UTF-8\">")
          .append("<title>").append(escapeHtml(safeTitle(title))).append("</title>")
          .append("<style>")
          .append("body{font-family:system-ui,-apple-system,Segoe UI,sans-serif;background:#121417;color:#e6edf3;padding:20px;margin:0}")
          .append(".meta{font-size:12px;color:#8b949e;margin-bottom:12px}")
          .append("table{width:100%;border-collapse:collapse;background:#1c2026;border:1px solid #30363d;font-size:13px}")
          .append("th,td{padding:7px 10px;border-bottom:1px solid #30363d;text-align:left}")
          .append("th{background:#0d1117}")
          .append(".st{font-weight:600}.CHANGED{color:#d29922}.INSERTED{color:#3fb950}.REMOVED{color:#f85149}.UNCHANGED{color:#8b949e}")
          .append("</style></head><body>")
          .append("<h1 style=\"margin:0 0 4px\">").append(escapeHtml(safeTitle(title))).append("</h1>")
          .append("<div class=\"meta\">Source: ").append(escapeHtml(safeStr(sourceName, "Source")))
          .append(" | Target: ").append(escapeHtml(safeStr(targetName, "Target")))
          .append(" | Changed: ").append(changed).append(" | Inserted: ").append(inserted)
          .append(" | Removed: ").append(removed).append(" | Unchanged: ").append(unchanged)
          .append(" | ").append(escapeHtml(nowFormatted())).append("</div>")
          .append("<table><thead><tr><th>Path</th><th>Status</th><th>Source (bytes)</th><th>Target (bytes)</th></tr></thead><tbody>");

        for (FolderSyncEngine.CompareEntry e : safeEntries) {
            sb.append("<tr><td>").append(escapeHtml(e.relativePath())).append("</td>")
              .append("<td class=\"st ").append(e.status().name()).append("\">").append(e.status().name()).append("</td>")
              .append("<td>").append(e.sourceSize()).append("</td>")
              .append("<td>").append(e.targetSize()).append("</td></tr>");
        }
        sb.append("</tbody></table></body></html>");
        Files.writeString(out, sb.toString(), StandardCharsets.UTF_8);
    }

    public void exportFolderXml(
        Path out,
        String sourceName,
        String targetName,
        List<FolderSyncEngine.CompareEntry> entries
    ) throws IOException {
        ensureParentDir(out);
        List<FolderSyncEngine.CompareEntry> safeEntries = entries == null ? List.of() : entries;
        StringBuilder sb = new StringBuilder(8192);
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        sb.append("<folderCompareReport source=\"").append(escapeXml(safeStr(sourceName, "Source")))
          .append("\" target=\"").append(escapeXml(safeStr(targetName, "Target")))
          .append("\" generatedAt=\"").append(escapeXml(nowFormatted()))
          .append("\" count=\"").append(safeEntries.size()).append("\">\n");
        for (FolderSyncEngine.CompareEntry e : safeEntries) {
            sb.append("  <entry path=\"").append(escapeXml(e.relativePath()))
              .append("\" status=\"").append(e.status().name())
              .append("\" sourceSize=\"").append(e.sourceSize())
              .append("\" targetSize=\"").append(e.targetSize()).append("\"/>\n");
        }
        sb.append("</folderCompareReport>\n");
        Files.writeString(out, sb.toString(), StandardCharsets.UTF_8);
    }

    private void ensureParentDir(Path out) throws IOException {
        Path parent = out.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
    }

    private static String safeTitle(String title) {
        return (title == null || title.isBlank()) ? "JMerge Studio Report" : title;
    }

    private static String safeStr(String value, String fallback) {
        return (value == null || value.isBlank()) ? fallback : value;
    }

    private static String nowFormatted() {
        return ZonedDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z"));
    }

    private static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    private static String escapeXml(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '\t' || ch == '\n' || ch == '\r' || ch >= 0x20) {
                switch (ch) {
                    case '&' -> sb.append("&amp;");
                    case '<' -> sb.append("&lt;");
                    case '>' -> sb.append("&gt;");
                    case '"' -> sb.append("&quot;");
                    case '\'' -> sb.append("&apos;");
                    default -> sb.append(ch);
                }
            }
        }
        return sb.toString();
    }
}