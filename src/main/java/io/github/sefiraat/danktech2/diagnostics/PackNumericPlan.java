package io.github.sefiraat.danktech2.diagnostics;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** Exact, bounded input to a detached numeric preparation. Not a publication permit. */
public final class PackNumericPlan {
    private static final int MAX_BYTES = 1024 * 1024;
    public record Edit(int index, byte[] source, String registeredId, Float expectedFirst, int model) {
        public Edit {
            source = checkedBytes(source);
            if (index < 0 || index >= 18 || registeredId == null || registeredId.isBlank()
                    || model <= 0 || model > 16_777_216
                    || (expectedFirst != null && !Float.isFinite(expectedFirst))) {
                throw new IllegalArgumentException("Invalid numeric pack edit");
            }
        }

        @Override
        public byte[] source() { return source.clone(); }
    }

    private final byte[] source;
    private final List<Edit> edits;

    public PackNumericPlan(byte[] source, List<Edit> edits) {
        this.source = checkedBytes(source);
        this.edits = List.copyOf(edits);
        if (this.edits.isEmpty() || this.edits.size() > 18) {
            throw new IllegalArgumentException("Expected one to eighteen planned edits");
        }
        boolean[] seen = new boolean[18];
        for (Edit edit : this.edits) {
            if (seen[edit.index()]) throw new IllegalArgumentException("Duplicate pack slot");
            seen[edit.index()] = true;
        }
    }

    public boolean matches(byte[] current) { return Arrays.equals(source, current); }
    public byte[] source() { return source.clone(); }
    public List<Edit> edits() { return edits; }

    static byte[] checkedBytes(byte[] bytes) {
        Objects.requireNonNull(bytes, "native bytes");
        if (bytes.length == 0 || bytes.length > MAX_BYTES) {
            throw new IllegalArgumentException("Unqualified native pack payload");
        }
        return bytes.clone();
    }
}
