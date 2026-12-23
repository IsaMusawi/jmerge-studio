package com.jmerge.reports;

import com.jmerge.core.DiffEngine;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public class ReportExporter {

    public void exportHtml(Path out, String title, List<DiffEngine.DiffBlock> blocks) throws IOException {
        StringBuilder html = new StringBuilder();
        html.append("<!DOCTYPE html><html><head><meta charset='UTF-8'><title>").append(escape(title))
            .append("</title><style>body{font-family:sans-serif;margin:24px}.b{padding:8px;margin:6px 0;border-left:4px solid #888}</style></head><body><h1>")
            .append(escape(title)).append("</h1>");
        for (DiffEngine.DiffBlock b : blocks) {
            html.append("<div class='b'>").append(b.type()).append(" L[").append(b.leftStart()).append("-").append(b.leftEnd())
                .append("] R[").append(b.rightStart()).append("-").append(b.rightEnd()).append("]</div>");
        }
        html.append("</body></html>");
        Files.writeString(out, html.toString(), StandardCharsets.UTF_8);
    }

    public void exportHtmlSlideshow(Path out, String title, List<DiffEngine.DiffBlock> blocks) throws IOException {
        StringBuilder html = new StringBuilder();
        html.append("<!DOCTYPE html><html><head><meta charset='UTF-8'><title>").append(escape(title))
            .append("</title></head><body><h2>").append(escape(title)).append(" Slideshow</h2><div id='s'></div><button onclick='prev()'>Prev</button><button onclick='next()'>Next</button><script>const items=[");
        for (DiffEngine.DiffBlock b : blocks) {
            html.append("'").append(b.type()).append(" L:").append(b.leftStart()).append(" R:").append(b.rightStart()).append("',");
        }
        html.append("];let i=0;function r(){document.getElementById('s').innerText=items[i]||'No changes';}function next(){i=(i+1)%Math.max(items.length,1);r();}function prev(){i=(i-1+Math.max(items.length,1))%Math.max(items.length,1);r();}r();</script></body></html>");
        Files.writeString(out, html.toString(), StandardCharsets.UTF_8);
    }

    public void exportXml(Path out, List<DiffEngine.DiffBlock> blocks) throws IOException {
        StringBuilder xml = new StringBuilder("<diff-report>\n");
        for (DiffEngine.DiffBlock b : blocks) {
            xml.append("  <block type='").append(b.type()).append("' leftStart='").append(b.leftStart())
               .append("' rightStart='").append(b.rightStart()).append("' />\n");
        }
        xml.append("</diff-report>\n");
        Files.writeString(out, xml.toString(), StandardCharsets.UTF_8);
    }

    public void exportUnifiedDiff(Path out, String leftName, String rightName, List<String> left, List<String> right) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("--- ").append(leftName).append("\n+++ ").append(rightName).append("\n");
        int max = Math.max(left.size(), right.size());
        for (int i = 0; i < max; i++) {
            String l = i < left.size() ? left.get(i) : null;
            String r = i < right.size() ? right.get(i) : null;
            if (l != null && l.equals(r)) {
                sb.append(" ").append(l).append("\n");
            } else {
                if (l != null) sb.append("-").append(l).append("\n");
                if (r != null) sb.append("+").append(r).append("\n");
            }
        }
        Files.writeString(out, sb.toString(), StandardCharsets.UTF_8);
    }

    private String escape(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
