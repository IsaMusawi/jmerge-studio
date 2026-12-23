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
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public class ReportExporter {

    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT);

    public void exportHtml(Path out, String title, List<DiffEngine.DiffBlock> blocks) throws IOException {
        exportHtml(out, title, "Left", "Right", List.of(), List.of(), blocks);
    }

    public void exportHtml(
        Path out,
        String title,
        String leftName,
        String rightName,
        List<String> leftLines,
        List<String> rightLines,
        List<DiffEngine.DiffBlock> blocks
    ) throws IOException {
        List<String> safeL = leftLines == null ? List.of() : leftLines;
        List<String> safeR = rightLines == null ? List.of() : rightLines;
        List<DiffEngine.DiffBlock> sorted = sortBlocks(blocks);
        BlockStats stats = countBlocks(sorted);
        String now = TS_FMT.format(LocalDateTime.now());

        StringBuilder html = new StringBuilder(16_384);
        html.append("""
            <!DOCTYPE html>
            <html lang="id">
            <head>
            <meta charset="UTF-8">
            <meta name="viewport" content="width=device-width, initial-scale=1.0">
            <title>""").append(escapeHtml(nonEmpty(title, "JMerge Studio Diff Report"))).append("""
            </title>
            <style>
            :root{--bg:#181a1f;--card:#21252b;--fg:#e6e8ec;--muted:#9aa3b2;--border:#323842;
            --ins-bg:#1c3b2a;--ins-ln:#2ea043;--rem-bg:#422026;--rem-ln:#e5534b;
            --chg-bg:#1f2e4d;--chg-ln:#4f8ff7;--cnf-bg:#452c16;--cnf-ln:#e39d3b;--empty-bg:#14161a;}
            body.light{--bg:#f6f8fa;--card:#ffffff;--fg:#1f2328;--muted:#57606a;--border:#d0d7de;
            --ins-bg:#dafbe1;--ins-ln:#1a7f37;--rem-bg:#ffebe9;--rem-ln:#cf222e;
            --chg-bg:#ddf4ff;--chg-ln:#0969da;--cnf-bg:#fff8c5;--cnf-ln:#9a6700;--empty-bg:#f0f2f5;}
            *{box-sizing:border-box}
            body{margin:0;padding:20px;font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;background:var(--bg);color:var(--fg)}
            header{background:var(--card);border:1px solid var(--border);border-radius:10px;padding:16px 20px;margin-bottom:14px}
            h1{margin:0 0 6px;font-size:20px}
            .meta{color:var(--muted);font-size:12px;margin-bottom:10px}
            .controls{display:flex;gap:10px;flex-wrap:wrap;align-items:center}
            .badge{display:inline-block;padding:3px 9px;border-radius:999px;font-size:12px;font-weight:600;border:1px solid var(--border)}
            .b-ins{background:var(--ins-bg);border-color:var(--ins-ln)}
            .b-rem{background:var(--rem-bg);border-color:var(--rem-ln)}
            .b-chg{background:var(--chg-bg);border-color:var(--chg-ln)}
            .b-cnf{background:var(--cnf-bg);border-color:var(--cnf-ln)}
            button{background:var(--card);color:var(--fg);border:1px solid var(--border);padding:5px 10px;border-radius:6px;cursor:pointer}
            label{font-size:13px;color:var(--muted);cursor:pointer;display:inline-flex;gap:5px;align-items:center}
            .table-wrap{background:var(--card);border:1px solid var(--border);border-radius:10px;overflow:auto}
            table{width:100%;border-collapse:collapse;font-family:ui-monospace,SFMono-Regular,Consolas,monospace;font-size:12.5px}
            th{position:sticky;top:0;background:var(--card);border-bottom:1px solid var(--border);padding:7px 8px;text-align:left;font-family:system-ui,sans-serif;font-size:12px}
            td{padding:2px 8px;vertical-align:top;white-space:pre-wrap;word-break:break-word;border-bottom:1px solid rgba(128,128,128,0.12)}
            td.ln{width:48px;text-align:right;color:var(--muted);user-select:none;border-right:1px solid var(--border)}
            td.code{width:calc(50% - 48px)}
            td.sep{border-left:1px solid var(--border)}
            tr.inserted td.r{background:var(--ins-bg)}
            tr.inserted td.l{background:var(--empty-bg)}
            tr.removed td.l{background:var(--rem-bg)}
            tr.removed td.r{background:var(--empty-bg)}
            tr.changed td{background:var(--chg-bg)}
            tr.conflict td{background:var(--cnf-bg)}
            body.only-diff tr.unchanged{display:none}
            .empty-note{padding:18px;text-align:center;color:var(--muted)}
            </style>
            </head>
            <body>
            <header>
            <h1>""").append(escapeHtml(nonEmpty(title, "JMerge Studio Diff Report"))).append("</h1>\n");

        html.append("<div class='meta'>Dibuat: ").append(escapeHtml(now))
            .append(" | Left: <strong>").append(escapeHtml(nonEmpty(leftName, "Left")))
            .append("</strong> | Right: <strong>").append(escapeHtml(nonEmpty(rightName, "Right")))
            .append("</strong></div>\n");

        html.append("<div class='controls'>")
            .append("<span class='badge'>Total Blok: ").append(sorted.size()).append("</span>")
            .append("<span class='badge b-ins'>Inserted: ").append(stats.inserted()).append("</span>")
            .append("<span class='badge b-rem'>Removed: ").append(stats.removed()).append("</span>")
            .append("<span class='badge b-chg'>Changed: ").append(stats.changed()).append("</span>");
        if (stats.conflict() > 0) {
            html.append("<span class='badge b-cnf'>Conflict: ").append(stats.conflict()).append("</span>");
        }
        html.append("<label><input type='checkbox' onchange=\"document.body.classList.toggle('only-diff',this.checked)\"> Hanya perubahan</label>")
            .append("<button onclick=\"document.body.classList.toggle('light')\">Tema Dark/Light</button>")
            .append("</div>\n</header>\n");

        html.append("<div class='table-wrap'>\n");
        if (safeL.isEmpty() && safeR.isEmpty()) {
            if (sorted.isEmpty()) {
                html.append("<div class='empty-note'>Tidak ada perbedaan ditemukan.</div>\n");
            } else {
                html.append("<table><thead><tr><th>Tipe</th><th>Left Range</th><th>Right Range</th></tr></thead><tbody>\n");
                for (DiffEngine.DiffBlock b : sorted) {
                    String cls = b.type().name().toLowerCase(Locale.ROOT);
                    html.append("<tr class='").append(cls).append("'><td>").append(b.type())
                        .append("</td><td>").append(formatRange(b.leftStart(), b.leftEnd()))
                        .append("</td><td>").append(formatRange(b.rightStart(), b.rightEnd()))
                        .append("</td></tr>\n");
                }
                html.append("</tbody></table>\n");
            }
        } else {
            html.append("<table><thead><tr><th>#</th><th>").append(escapeHtml(nonEmpty(leftName, "Left")))
                .append("</th><th>#</th><th>").append(escapeHtml(nonEmpty(rightName, "Right")))
                .append("</th></tr></thead><tbody>\n");
            int prevL = 0;
            int prevR = 0;
            for (DiffEngine.DiffBlock b : sorted) {
                int bLStart = Math.max(prevL, Math.min(b.leftStart(), safeL.size()));
                int bRStart = Math.max(prevR, Math.min(b.rightStart(), safeR.size()));
                int unchRows = Math.max(bLStart - prevL, bRStart - prevR);
                for (int k = 0; k < unchRows; k++) {
                    int li = prevL + k;
                    int ri = prevR + k;
                    appendSideBySideRow(
                        html, "unchanged",
                        li < bLStart ? (li + 1) : -1, li < bLStart ? safeL.get(li) : "",
                        ri < bRStart ? (ri + 1) : -1, ri < bRStart ? safeR.get(ri) : ""
                    );
                }

                int bLEnd = Math.max(bLStart, Math.min(b.leftEnd(), safeL.size()));
                int bREnd = Math.max(bRStart, Math.min(b.rightEnd(), safeR.size()));
                int blkRows = Math.max(bLEnd - bLStart, bREnd - bRStart);
                String cls = b.type().name().toLowerCase(Locale.ROOT);
                for (int k = 0; k < blkRows; k++) {
                    int li = bLStart + k;
                    int ri = bRStart + k;
                    appendSideBySideRow(
                        html, cls,
                        li < bLEnd ? (li + 1) : -1, li < bLEnd ? safeL.get(li) : "",
                        ri < bREnd ? (ri + 1) : -1, ri < bREnd ? safeR.get(ri) : ""
                    );
                }
                prevL = bLEnd;
                prevR = bREnd;
            }
            int tailRows = Math.max(safeL.size() - prevL, safeR.size() - prevR);
            for (int k = 0; k < tailRows; k++) {
                int li = prevL + k;
                int ri = prevR + k;
                appendSideBySideRow(
                    html, "unchanged",
                    li < safeL.size() ? (li + 1) : -1, li < safeL.size() ? safeL.get(li) : "",
                    ri < safeR.size() ? (ri + 1) : -1, ri < safeR.size() ? safeR.get(ri) : ""
                );
            }
            html.append("</tbody></table>\n");
        }
        html.append("</div>\n</body>\n</html>\n");
        writeUtf8(out, html.toString());
    }

    public void exportHtmlSlideshow(Path out, String title, List<DiffEngine.DiffBlock> blocks) throws IOException {
        exportHtmlSlideshow(out, title, "Left", "Right", List.of(), List.of(), blocks);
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
        List<String> safeL = leftLines == null ? List.of() : leftLines;
        List<String> safeR = rightLines == null ? List.of() : rightLines;
        List<DiffEngine.DiffBlock> sorted = sortBlocks(blocks);

        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < sorted.size(); i++) {
            if (i > 0) json.append(',');
            DiffEngine.DiffBlock b = sorted.get(i);
            String lSnippet = extractContextSnippet(safeL, b.leftStart(), b.leftEnd(), 2);
            String rSnippet = extractContextSnippet(safeR, b.rightStart(), b.rightEnd(), 2);
            json.append('{')
                .append("\"type\":\"").append(escapeJson(b.type().name())).append("\",")
                .append("\"leftRange\":\"").append(escapeJson(formatRange(b.leftStart(), b.leftEnd()))).append("\",")
                .append("\"rightRange\":\"").append(escapeJson(formatRange(b.rightStart(), b.rightEnd()))).append("\",")
                .append("\"left\":\"").append(escapeJson(lSnippet)).append("\",")
                .append("\"right\":\"").append(escapeJson(rSnippet)).append("\"")
                .append('}');
        }
        json.append(']');

        String safeTitle = nonEmpty(title, "JMerge Studio Slideshow");
        String html = """
            <!DOCTYPE html>
            <html lang="id">
            <head>
            <meta charset="UTF-8">
            <meta name="viewport" content="width=device-width, initial-scale=1.0">
            <title>""" + escapeHtml(safeTitle) + """
            </title>
            <style>
            :root{--bg:#121418;--card:#1d2129;--fg:#e8ebf0;--muted:#98a2b3;--border:#2e3440;
            --ins:#2ea043;--rem:#e5534b;--chg:#4f8ff7;--cnf:#e39d3b;}
            body{margin:0;padding:24px;font-family:system-ui,-apple-system,Segoe UI,sans-serif;background:var(--bg);color:var(--fg)}
            .wrap{max-width:1180px;margin:0 auto}
            .top{display:flex;justify-content:space-between;align-items:center;flex-wrap:wrap;gap:12px;margin-bottom:14px}
            h1{margin:0;font-size:20px}
            .controls{display:flex;gap:8px;align-items:center;flex-wrap:wrap}
            button{background:var(--card);color:var(--fg);border:1px solid var(--border);padding:7px 14px;border-radius:6px;cursor:pointer;font-size:13px}
            button:hover{border-color:#6e7681}
            .progress{height:6px;background:var(--card);border-radius:999px;overflow:hidden;margin-bottom:14px;border:1px solid var(--border)}
            .bar{height:100%;background:var(--chg);width:0%;transition:width .2s ease}
            .card{background:var(--card);border:1px solid var(--border);border-radius:10px;padding:16px}
            .head{display:flex;gap:10px;align-items:center;margin-bottom:12px;flex-wrap:wrap}
            .pill{padding:3px 10px;border-radius:999px;font-size:12px;font-weight:700;background:var(--chg);color:#fff}
            .pill.INSERTED{background:var(--ins)}.pill.REMOVED{background:var(--rem)}.pill.CONFLICT{background:var(--cnf)}
            .grid{display:grid;grid-template-columns:1fr 1fr;gap:12px}
            @media(max-width:760px){.grid{grid-template-columns:1fr}}
            .pane{background:#0f1115;border:1px solid var(--border);border-radius:8px;overflow:hidden}
            .pane h3{margin:0;padding:8px 12px;font-size:12px;color:var(--muted);border-bottom:1px solid var(--border)}
            pre{margin:0;padding:12px;overflow:auto;font-family:ui-monospace,Consolas,monospace;font-size:12.5px;min-height:140px;white-space:pre}
            .hint{margin-top:10px;font-size:12px;color:var(--muted)}
            </style>
            </head>
            <body>
            <div class="wrap">
              <div class="top">
                <h1>""" + escapeHtml(safeTitle) + """
            </h1>
                <div class="controls">
                  <button onclick="go(0)">|&lt;</button>
                  <button onclick="step(-1)">&lt; Prev</button>
                  <span id="counter" style="font-size:13px;min-width:70px;text-align:center">0 / 0</span>
                  <button onclick="step(1)">Next &gt;</button>
                  <button onclick="go(slides.length-1)">&gt;|</button>
                  <button id="playBtn" onclick="togglePlay()">Auto-Play</button>
                </div>
              </div>
              <div class="progress"><div class="bar" id="bar"></div></div>
              <div class="card" id="card">
                <div class="head">
                  <span class="pill" id="type">-</span>
                  <span id="ranges" style="font-size:13px;color:var(--muted)"></span>
                </div>
                <div class="grid">
                  <div class="pane"><h3>""" + escapeHtml(nonEmpty(leftName, "Left")) + """
            </h3><pre id="leftPre"></pre></div>
                  <div class="pane"><h3>""" + escapeHtml(nonEmpty(rightName, "Right")) + """
            </h3><pre id="rightPre"></pre></div>
                </div>
              </div>
              <div class="hint">Pintasan keyboard: Panah Kiri / Kanan untuk pindah slide, Spasi untuk Auto-Play / Pause.</div>
            </div>
            <script>
            const slides = """ + json + """
            ;
            let idx = 0, timer = null;
            function render() {
              const counter = document.getElementById('counter');
              const bar = document.getElementById('bar');
              const typeEl = document.getElementById('type');
              const ranges = document.getElementById('ranges');
              const leftPre = document.getElementById('leftPre');
              const rightPre = document.getElementById('rightPre');
              if (!slides.length) {
                counter.textContent = '0 / 0';
                bar.style.width = '100%';
                typeEl.textContent = 'IDENTIK';
                typeEl.className = 'pill INSERTED';
                ranges.textContent = 'Tidak ada perbedaan ditemukan.';
                leftPre.textContent = '';
                rightPre.textContent = '';
                return;
              }
              const s = slides[idx];
              counter.textContent = (idx + 1) + ' / ' + slides.length;
              bar.style.width = (((idx + 1) / slides.length) * 100) + '%';
              typeEl.textContent = s.type;
              typeEl.className = 'pill ' + s.type;
              ranges.textContent = 'Left [' + s.leftRange + ']  <-->  Right [' + s.rightRange + ']';
              leftPre.textContent = s.left || '(kosong / hanya metadata blok)';
              rightPre.textContent = s.right || '(kosong / hanya metadata blok)';
            }
            function go(n) {
              if (!slides.length) return;
              idx = ((n % slides.length) + slides.length) % slides.length;
              render();
            }
            function step(delta) { go(idx + delta); }
            function togglePlay() {
              const btn = document.getElementById('playBtn');
              if (timer) {
                clearInterval(timer); timer = null; btn.textContent = 'Auto-Play';
              } else {
                btn.textContent = 'Pause';
                timer = setInterval(() => step(1), 2500);
              }
            }
            document.addEventListener('keydown', (e) => {
              if (e.key === 'ArrowRight') step(1);
              else if (e.key === 'ArrowLeft') step(-1);
              else if (e.key === ' ') { e.preventDefault(); togglePlay(); }
            });
            render();
            </script>
            </body>
            </html>
            """;
        writeUtf8(out, html);
    }

    public void exportXml(Path out, List<DiffEngine.DiffBlock> blocks) throws IOException {
        exportXml(out, "JMerge Studio Diff Report", "Left", "Right", List.of(), List.of(), blocks);
    }

    public void exportXml(
        Path out,
        String title,
        String leftName,
        String rightName,
        List<String> leftLines,
        List<String> rightLines,
        List<DiffEngine.DiffBlock> blocks
    ) throws IOException {
        List<String> safeL = leftLines == null ? List.of() : leftLines;
        List<String> safeR = rightLines == null ? List.of() : rightLines;
        List<DiffEngine.DiffBlock> sorted = sortBlocks(blocks);
        BlockStats stats = countBlocks(sorted);

        StringBuilder xml = new StringBuilder(8_192);
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        xml.append("<diff-report title=\"").append(escapeXml(nonEmpty(title, "Diff Report")))
            .append("\" left=\"").append(escapeXml(nonEmpty(leftName, "Left")))
            .append("\" right=\"").append(escapeXml(nonEmpty(rightName, "Right")))
            .append("\" generatedAt=\"").append(escapeXml(TS_FMT.format(LocalDateTime.now())))
            .append("\">\n");
        xml.append("  <summary totalBlocks=\"").append(sorted.size())
            .append("\" inserted=\"").append(stats.inserted())
            .append("\" removed=\"").append(stats.removed())
            .append("\" changed=\"").append(stats.changed())
            .append("\" conflict=\"").append(stats.conflict())
            .append("\" />\n");
        xml.append("  <blocks>\n");
        for (DiffEngine.DiffBlock b : sorted) {
            xml.append("    <block type=\"").append(escapeXml(b.type().name()))
                .append("\" leftStart=\"").append(b.leftStart())
                .append("\" leftEnd=\"").append(b.leftEnd())
                .append("\" rightStart=\"").append(b.rightStart())
                .append("\" rightEnd=\"").append(b.rightEnd())
                .append("\" baseStart=\"").append(b.baseStart())
                .append("\" baseEnd=\"").append(b.baseEnd())
                .append("\">\n");
            appendXmlSide(xml, "left", safeL, b.leftStart(), b.leftEnd());
            appendXmlSide(xml, "right", safeR, b.rightStart(), b.rightEnd());
            xml.append("    </block>\n");
        }
        xml.append("  </blocks>\n");
        xml.append("</diff-report>\n");
        writeUtf8(out, xml.toString());
    }

    public void exportUnifiedDiff(Path out, String leftName, String rightName, List<String> left, List<String> right) throws IOException {
        exportUnifiedDiff(out, leftName, rightName, left, right, 3);
    }

    public void exportUnifiedDiff(
        Path out,
        String leftName,
        String rightName,
        List<String> left,
        List<String> right,
        int contextSize
    ) throws IOException {
        List<String> safeL = left == null ? List.of() : left;
        List<String> safeR = right == null ? List.of() : right;
        Patch<String> patch = DiffUtils.diff(safeL, safeR);
        List<String> unified = UnifiedDiffUtils.generateUnifiedDiff(
            nonEmpty(leftName, "a/left"),
            nonEmpty(rightName, "b/right"),
            safeL,
            patch,
            Math.max(0, contextSize)
        );
        String content = unified.isEmpty() ? "" : (String.join("\n", unified) + "\n");
        writeUtf8(out, content);
    }

    public void exportFolderHtml(
        Path out,
        String title,
        String sourcePath,
        String targetPath,
        List<FolderSyncEngine.CompareEntry> entries
    ) throws IOException {
        List<FolderSyncEngine.CompareEntry> safe = entries == null ? List.of() : entries;
        int changed = 0, inserted = 0, removed = 0, unchanged = 0, folders = 0;
        for (FolderSyncEngine.CompareEntry e : safe) {
            switch (e.status()) {
                case CHANGED -> changed++;
                case INSERTED -> inserted++;
                case REMOVED -> removed++;
                case UNCHANGED -> unchanged++;
                case FOLDER -> folders++;
            }
        }

        StringBuilder html = new StringBuilder(16_384);
        html.append("""
            <!DOCTYPE html>
            <html lang="id">
            <head>
            <meta charset="UTF-8">
            <meta name="viewport" content="width=device-width, initial-scale=1.0">
            <title>""").append(escapeHtml(nonEmpty(title, "JMerge Studio Folder Report"))).append("""
            </title>
            <style>
            :root{--bg:#181a1f;--card:#21252b;--fg:#e6e8ec;--muted:#9aa3b2;--border:#323842;
            --ins:#1c3b2a;--rem:#422026;--chg:#1f2e4d;}
            body.light{--bg:#f6f8fa;--card:#ffffff;--fg:#1f2328;--muted:#57606a;--border:#d0d7de;
            --ins:#dafbe1;--rem:#ffebe9;--chg:#ddf4ff;}
            body{margin:0;padding:20px;font-family:system-ui,-apple-system,Segoe UI,sans-serif;background:var(--bg);color:var(--fg)}
            header{background:var(--card);border:1px solid var(--border);border-radius:10px;padding:16px 20px;margin-bottom:14px}
            h1{margin:0 0 6px;font-size:20px}
            .meta{font-size:12px;color:var(--muted);margin-bottom:10px;word-break:break-all}
            .controls{display:flex;gap:8px;flex-wrap:wrap;align-items:center}
            input[type=search],button,select{background:var(--card);color:var(--fg);border:1px solid var(--border);padding:5px 10px;border-radius:6px;font-size:13px}
            .wrap{background:var(--card);border:1px solid var(--border);border-radius:10px;overflow:auto}
            table{width:100%;border-collapse:collapse;font-size:13px}
            th,td{padding:7px 10px;border-bottom:1px solid var(--border);text-align:left}
            td.num{text-align:right;font-family:ui-monospace,Consolas,monospace;white-space:nowrap}
            tr.CHANGED{background:var(--chg)}tr.INSERTED{background:var(--ins)}tr.REMOVED{background:var(--rem)}
            tr.FOLDER td:first-child{font-weight:600}
            </style>
            </head>
            <body>
            <header>
            <h1>""").append(escapeHtml(nonEmpty(title, "JMerge Studio Folder Report"))).append("</h1>\n");
        html.append("<div class='meta'>Dibuat: ").append(escapeHtml(TS_FMT.format(LocalDateTime.now())))
            .append(" | Source: <strong>").append(escapeHtml(nonEmpty(sourcePath, "-")))
            .append("</strong> | Target: <strong>").append(escapeHtml(nonEmpty(targetPath, "-")))
            .append("</strong></div>\n");
        html.append("<div class='controls'>")
            .append("<span>Total: <b>").append(safe.size()).append("</b></span>")
            .append("<span>Changed: <b>").append(changed).append("</b></span>")
            .append("<span>Inserted: <b>").append(inserted).append("</b></span>")
            .append("<span>Removed: <b>").append(removed).append("</b></span>")
            .append("<span>Unchanged: <b>").append(unchanged).append("</b></span>")
            .append("<span>Folder: <b>").append(folders).append("</b></span>")
            .append("<select id='flt' onchange='applyFlt()'>")
            .append("<option value='ALL'>Semua</option>")
            .append("<option value='DIFF'>Hanya Perbedaan</option>")
            .append("<option value='CHANGED'>Changed</option>")
            .append("<option value='INSERTED'>Inserted</option>")
            .append("<option value='REMOVED'>Removed</option>")
            .append("<option value='UNCHANGED'>Unchanged</option>")
            .append("</select>")
            .append("<input type='search' id='q' placeholder='Cari path...' oninput='applyFlt()'>")
            .append("<button onclick=\"document.body.classList.toggle('light')\">Tema Dark/Light</button>")
            .append("</div>\n</header>\n");

        html.append("<div class='wrap'><table id='tbl'><thead><tr><th>Path</th><th>Status</th><th>Source</th><th>Target</th></tr></thead><tbody>\n");
        for (FolderSyncEngine.CompareEntry e : safe) {
            html.append("<tr class='").append(e.status().name()).append("' data-status='").append(e.status().name()).append("'>")
                .append("<td>").append(escapeHtml(e.relativePath())).append("</td>")
                .append("<td>").append(e.status().name()).append("</td>")
                .append("<td class='num'>").append(e.status() == FolderSyncEngine.EntryStatus.FOLDER ? "-" : formatBytes(e.sourceSize())).append("</td>")
                .append("<td class='num'>").append(e.status() == FolderSyncEngine.EntryStatus.FOLDER ? "-" : formatBytes(e.targetSize())).append("</td>")
                .append("</tr>\n");
        }
        html.append("""
            </tbody></table></div>
            <script>
            function applyFlt(){
              const f=document.getElementById('flt').value;
              const q=document.getElementById('q').value.toLowerCase();
              for(const tr of document.querySelectorAll('#tbl tbody tr')){
                const st=tr.dataset.status;
                const txt=tr.cells[0].textContent.toLowerCase();
                let show=true;
                if(f==='DIFF') show=(st==='CHANGED'||st==='INSERTED'||st==='REMOVED');
                else if(f!=='ALL') show=(st===f);
                if(show && q) show=txt.includes(q);
                tr.style.display=show?'':'none';
              }
            }
            </script>
            </body></html>
            """);
        writeUtf8(out, html.toString());
    }

    public void exportFolderXml(
        Path out,
        String title,
        String sourcePath,
        String targetPath,
        List<FolderSyncEngine.CompareEntry> entries
    ) throws IOException {
        List<FolderSyncEngine.CompareEntry> safe = entries == null ? List.of() : entries;
        StringBuilder xml = new StringBuilder(8_192);
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        xml.append("<folder-report title=\"").append(escapeXml(nonEmpty(title, "Folder Report")))
            .append("\" source=\"").append(escapeXml(nonEmpty(sourcePath, "")))
            .append("\" target=\"").append(escapeXml(nonEmpty(targetPath, "")))
            .append("\" generatedAt=\"").append(escapeXml(TS_FMT.format(LocalDateTime.now())))
            .append("\" total=\"").append(safe.size()).append("\">\n");
        for (FolderSyncEngine.CompareEntry e : safe) {
            xml.append("  <entry path=\"").append(escapeXml(e.relativePath()))
                .append("\" status=\"").append(escapeXml(e.status().name()))
                .append("\" sourceSize=\"").append(e.sourceSize())
                .append("\" targetSize=\"").append(e.targetSize())
                .append("\" />\n");
        }
        xml.append("</folder-report>\n");
        writeUtf8(out, xml.toString());
    }

    private void appendSideBySideRow(StringBuilder html, String rowClass, int lNum, String lText, int rNum, String rText) {
        html.append("<tr class='").append(rowClass).append("'>")
            .append("<td class='ln l'>").append(lNum > 0 ? lNum : "").append("</td>")
            .append("<td class='code l'>").append(escapeHtml(lText)).append("</td>")
            .append("<td class='ln r sep'>").append(rNum > 0 ? rNum : "").append("</td>")
            .append("<td class='code r'>").append(escapeHtml(rText)).append("</td>")
            .append("</tr>\n");
    }

    private void appendXmlSide(StringBuilder xml, String tag, List<String> lines, int start, int end) {
        if (lines.isEmpty()) {
            return;
        }
        int from = Math.max(0, Math.min(start, lines.size()));
        int to = Math.max(from, Math.min(end, lines.size()));
        if (to <= from) {
            return;
        }
        xml.append("      <").append(tag).append(">\n");
        for (int i = from; i < to; i++) {
            xml.append("        <line num=\"").append(i + 1).append("\">")
                .append(escapeXml(lines.get(i)))
                .append("</line>\n");
        }
        xml.append("      </").append(tag).append(">\n");
    }

    private String extractContextSnippet(List<String> lines, int start, int end, int context) {
        if (lines.isEmpty()) {
            return "";
        }
        int s = Math.max(0, Math.min(start, lines.size()));
        int e = Math.max(s, Math.min(end, lines.size()));
        int ctxStart = Math.max(0, s - context);
        int ctxEnd = Math.min(lines.size(), e + context);
        StringBuilder sb = new StringBuilder();
        for (int i = ctxStart; i < ctxEnd; i++) {
            String marker = (i >= s && i < e) ? "> " : "  ";
            sb.append(String.format(Locale.ROOT, "%s%4d | %s\n", marker, i + 1, lines.get(i)));
        }
        return sb.toString();
    }

    private static List<DiffEngine.DiffBlock> sortBlocks(List<DiffEngine.DiffBlock> blocks) {
        if (blocks == null || blocks.isEmpty()) {
            return List.of();
        }
        List<DiffEngine.DiffBlock> copy = new ArrayList<>(blocks);
        copy.sort(Comparator.comparingInt(DiffEngine.DiffBlock::leftStart)
            .thenComparingInt(DiffEngine.DiffBlock::rightStart));
        return copy;
    }

    private static BlockStats countBlocks(List<DiffEngine.DiffBlock> blocks) {
        int ins = 0, rem = 0, chg = 0, cnf = 0;
        for (DiffEngine.DiffBlock b : blocks) {
            switch (b.type()) {
                case INSERTED -> ins++;
                case REMOVED -> rem++;
                case CHANGED -> chg++;
                case CONFLICT -> cnf++;
                case UNCHANGED -> {}
            }
        }
        return new BlockStats(ins, rem, chg, cnf);
    }

    private static String formatRange(int start, int end) {
        if (end <= start) {
            return "pos " + (start + 1);
        }
        return (start + 1) + "-" + end;
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format(Locale.ROOT, "%.2f MB", bytes / (1024.0 * 1024.0));
        return String.format(Locale.ROOT, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
    }

    private static void writeUtf8(Path out, String content) throws IOException {
        if (out.getParent() != null) {
            Files.createDirectories(out.getParent());
        }
        Files.writeString(out, content, StandardCharsets.UTF_8);
    }

    private static String nonEmpty(String value, String fallback) {
        return (value == null || value.isBlank()) ? fallback : value;
    }

    private static String escapeHtml(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '&' -> sb.append("&amp;");
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '"' -> sb.append("&quot;");
                case '\'' -> sb.append("&#39;");
                default -> sb.append(ch);
            }
        }
        return sb.toString();
    }

    private static String escapeXml(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch < 0x20 && ch != '\t' && ch != '\n' && ch != '\r') {
                continue;
            }
            switch (ch) {
                case '&' -> sb.append("&amp;");
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '"' -> sb.append("&quot;");
                case '\'' -> sb.append("&apos;");
                default -> sb.append(ch);
            }
        }
        return sb.toString();
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '\\' -> sb.append("\\\\");
                case '"' -> sb.append("\\\"");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                case '/' -> {
                    if (i > 0 && s.charAt(i - 1) == '<') {
                        sb.append("\\/");
                    } else {
                        sb.append('/');
                    }
                }
                case '\u2028' -> sb.append("\\u2028");
                case '\u2029' -> sb.append("\\u2029");
                default -> {
                    if (ch < 0x20) {
                        sb.append(String.format(Locale.ROOT, "\\u%04x", (int) ch));
                    } else {
                        sb.append(ch);
                    }
                }
            }
        }
        return sb.toString();
    }

    private record BlockStats(int inserted, int removed, int changed, int conflict) {}
}