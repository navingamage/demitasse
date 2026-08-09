package dev.navin.demitasse.classfile;

import java.nio.charset.StandardCharsets;

/**
 * A bounds-checked, big-endian cursor over a byte array.
 *
 * <p>Class files are big-endian and densely packed, so almost every parse bug
 * shows up as "read one field too many and everything after it is garbage".
 * Making the cursor the only way to touch bytes means a malformed file fails
 * at the offset that is actually wrong, not four structures later.
 */
public final class ByteReader {

    private final byte[] buf;
    private final int limit;
    private int pos;

    public ByteReader(byte[] buf) {
        this(buf, 0, buf.length);
    }

    public ByteReader(byte[] buf, int offset, int length) {
        if (offset < 0 || length < 0 || offset + length > buf.length) {
            throw new IndexOutOfBoundsException(
                    "slice [%d,+%d) outside buffer of %d".formatted(offset, length, buf.length));
        }
        this.buf = buf;
        this.pos = offset;
        this.limit = offset + length;
    }

    /** Current absolute offset, for error messages. */
    public int position() {
        return pos;
    }

    public void position(int newPos) {
        if (newPos < 0 || newPos > limit) {
            throw ClassFormatException.at(newPos, "seek outside buffer");
        }
        this.pos = newPos;
    }

    public int remaining() {
        return limit - pos;
    }

    public boolean hasRemaining() {
        return pos < limit;
    }

    private void require(int n) {
        if (limit - pos < n) {
            throw ClassFormatException.at(pos, "truncated: need %d byte(s), %d left".formatted(n, limit - pos));
        }
    }

    public int u1() {
        require(1);
        return buf[pos++] & 0xFF;
    }

    public int u2() {
        require(2);
        int v = ((buf[pos] & 0xFF) << 8) | (buf[pos + 1] & 0xFF);
        pos += 2;
        return v;
    }

    public long u4() {
        require(4);
        long v = ((long) (buf[pos] & 0xFF) << 24)
                | ((long) (buf[pos + 1] & 0xFF) << 16)
                | ((long) (buf[pos + 2] & 0xFF) << 8)
                | (buf[pos + 3] & 0xFF);
        pos += 4;
        return v;
    }

    public int s1() {
        require(1);
        return buf[pos++];
    }

    public int s2() {
        return (short) u2();
    }

    /** A 4-byte signed quantity, which is what {@code ldc}/{@code goto_w} actually want. */
    public int s4() {
        return (int) u4();
    }

    public float f4() {
        return Float.intBitsToFloat(s4());
    }

    public long s8() {
        return (u4() << 32) | (u4() & 0xFFFF_FFFFL);
    }

    public double f8() {
        return Double.longBitsToDouble(s8());
    }

    public byte[] bytes(int n) {
        require(n);
        byte[] out = new byte[n];
        System.arraycopy(buf, pos, out, 0, n);
        pos += n;
        return out;
    }

    public void skip(int n) {
        require(n);
        pos += n;
    }

    /**
     * Decodes a modified-UTF8 string (JVMS 4.4.7).
     *
     * <p>It is close enough to real UTF-8 that {@code new String(bytes, UTF_8)}
     * works for ASCII identifiers and then silently corrupts everything else:
     * NUL is encoded as two bytes, and non-BMP characters arrive as a surrogate
     * pair of three-byte sequences rather than one four-byte sequence.
     */
    public String utf8(int length) {
        require(length);
        int end = pos + length;
        // Fast path: pure ASCII, which is the overwhelming majority of a constant pool.
        boolean ascii = true;
        for (int i = pos; i < end; i++) {
            if (buf[i] <= 0) { // negative => high bit set; zero => NUL, illegal here
                ascii = false;
                break;
            }
        }
        if (ascii) {
            String s = new String(buf, pos, length, StandardCharsets.US_ASCII);
            pos = end;
            return s;
        }
        return decodeModifiedUtf8(end);
    }

    private String decodeModifiedUtf8(int end) {
        StringBuilder sb = new StringBuilder(end - pos);
        while (pos < end) {
            int b0 = buf[pos++] & 0xFF;
            if (b0 < 0x80) {
                if (b0 == 0) {
                    throw ClassFormatException.at(pos - 1, "bare NUL in modified UTF-8");
                }
                sb.append((char) b0);
            } else if ((b0 & 0xE0) == 0xC0) {
                int b1 = continuation(end);
                sb.append((char) (((b0 & 0x1F) << 6) | b1));
            } else if ((b0 & 0xF0) == 0xE0) {
                int b1 = continuation(end);
                int b2 = continuation(end);
                sb.append((char) (((b0 & 0x0F) << 12) | (b1 << 6) | b2));
            } else {
                throw ClassFormatException.at(pos - 1, "illegal modified UTF-8 lead byte 0x%02x".formatted(b0));
            }
        }
        return sb.toString();
    }

    private int continuation(int end) {
        if (pos >= end) {
            throw ClassFormatException.at(pos, "truncated modified UTF-8 sequence");
        }
        int b = buf[pos++] & 0xFF;
        if ((b & 0xC0) != 0x80) {
            throw ClassFormatException.at(pos - 1, "illegal continuation byte 0x%02x".formatted(b));
        }
        return b & 0x3F;
    }
}
