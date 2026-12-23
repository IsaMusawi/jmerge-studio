package com.jmerge.parsers;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class BinaryParser {

    public String toHexDump(Path file, int maxBytes) throws IOException {
        byte[] data = Files.readAllBytes(file);
        int limit = Math.min(data.length, maxBytes);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < limit; i += 16) {
            sb.append(String.format("%08X  ", i));
            StringBuilder ascii = new StringBuilder();
            for (int j = 0; j < 16; j++) {
                if (i + j < limit) {
                    int v = data[i + j] & 0xFF;
                    sb.append(String.format("%02X ", v));
                    ascii.append((v >= 32 && v < 127) ? (char) v : '.');
                } else {
                    sb.append("   ");
                }
            }
            sb.append(" |").append(ascii).append("|\n");
        }
        return sb.toString();
    }
}
