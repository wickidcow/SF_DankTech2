package io.github.sefiraat.danktech2.diagnostics;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPInputStream;

/**
 * Narrow native NBT proof for an observed historical array codec behavior:
 * only the ordering of entries in the root components compound may differ.
 * Every component entry (including its type, name and complete nested bytes),
 * root field, list, primitive and typed PDC must otherwise be byte-identical.
 * Not an item matcher, serializer, or migration permission.
 */
final class NativeComponentOrderProof {
    private static final int MAX_COMPRESSED = 1024 * 1024;
    private static final int MAX_RAW = 4 * 1024 * 1024;
    private static final int MAX_DEPTH = 64;
    private static final int MAX_NODES = 131_072;

    private NativeComponentOrderProof() {}

    static boolean onlyComponentOrderDiffers(byte[] expected, byte[] actual) {
        try {
            Parsed a = parse(expected);
            Parsed b = parse(actual);
            if (a.components == null || b.components == null || !Arrays.equals(a.root, b.root)
                    || a.components.size() != b.components.size()
                    || new ArrayList<>(a.components.keySet()).equals(new ArrayList<>(b.components.keySet()))) return false;
            for (var entry : a.components.entrySet()) {
                if (!Arrays.equals(entry.getValue(), b.components.get(entry.getKey()))) return false;
            }
            return true;
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }

    private record Parsed(byte[] root, Map<String, byte[]> components) {}

    private static Parsed parse(byte[] compressed) throws IOException {
        if (compressed == null || compressed.length == 0 || compressed.length > MAX_COMPRESSED) throw invalid();
        byte[] raw;
        try (var in = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
            raw = in.readNBytes(MAX_RAW + 1);
        }
        if (raw.length > MAX_RAW) throw invalid();
        Cursor c = new Cursor(raw);
        if (c.u8() != 10) throw invalid();
        c.name();
        Set<String> rootNames = new HashSet<>();
        Map<String, byte[]> components = null;
        int bodyStart = -1;
        int bodyEnd = -1;
        while (true) {
            int tag = c.u8();
            if (tag == 0) break;
            String name = c.name();
            if (!rootNames.add(name)) throw invalid();
            if (name.equals("components")) {
                if (tag != 10) throw invalid();
                bodyStart = c.pos;
                components = new LinkedHashMap<>();
                while (true) {
                    int start = c.pos;
                    int componentTag = c.u8();
                    if (componentTag == 0) break;
                    String key = c.name();
                    c.payload(componentTag, 1);
                    if (components.putIfAbsent(key, Arrays.copyOfRange(raw, start, c.pos)) != null) throw invalid();
                }
                bodyEnd = c.pos;
            } else c.payload(tag, 1);
        }
        if (c.pos != raw.length || components == null) throw invalid();
        // Keep the root header, components tag/name and every other root field
        // exactly. Remove only the components compound body for map comparison.
        byte[] root = new byte[raw.length - (bodyEnd - bodyStart)];
        System.arraycopy(raw, 0, root, 0, bodyStart);
        System.arraycopy(raw, bodyEnd, root, bodyStart, raw.length - bodyEnd);
        return new Parsed(root, components);
    }

    private static IOException invalid() { return new IOException("Unqualified native NBT stream"); }

    private static final class Cursor {
        private final byte[] raw;
        private int pos;
        private int nodes;
        Cursor(byte[] raw) { this.raw = raw; }
        int u8() throws IOException { require(1); return raw[pos++] & 255; }
        int i32() throws IOException { return (u8() << 24) | (u8() << 16) | (u8() << 8) | u8(); }
        void require(long size) throws IOException { if (size < 0 || size > raw.length - pos) throw invalid(); }
        void skip(long size) throws IOException { require(size); pos += (int) size; }
        String name() throws IOException {
            int start = pos;
            int length = (u8() << 8) | u8();
            skip(length);
            try (var input = new DataInputStream(new ByteArrayInputStream(raw, start, length + 2))) {
                return input.readUTF();
            }
        }
        void payload(int tag, int depth) throws IOException {
            if (depth > MAX_DEPTH || ++nodes > MAX_NODES) throw invalid();
            switch (tag) {
                case 1 -> skip(1);
                case 2 -> skip(2);
                case 3, 5 -> skip(4);
                case 4, 6 -> skip(8);
                case 7, 11, 12 -> {
                    int length = i32();
                    skip((long) length * (tag == 7 ? 1 : tag == 11 ? 4 : 8));
                }
                case 8 -> name();
                case 9 -> {
                    int element = u8();
                    int length = i32();
                    if (element > 12 || length < 0 || length > MAX_NODES || (element == 0 && length != 0)) throw invalid();
                    for (int i = 0; i < length; i++) payload(element, depth + 1);
                }
                case 10 -> {
                    Set<String> names = new HashSet<>();
                    while (true) {
                        int type = u8();
                        if (type == 0) break;
                        if (!names.add(name())) throw invalid();
                        payload(type, depth + 1);
                    }
                }
                default -> throw invalid();
            }
        }
    }
}
