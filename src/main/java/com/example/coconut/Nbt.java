package com.example.coconut;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/** Tiny NBT reader (plain or gzip). Returns Maps, Lists, Numbers, Strings and arrays. Used for schematic files. */
final class Nbt {
    private Nbt() {
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> readRoot(InputStream raw) throws IOException {
        BufferedInputStream buf = new BufferedInputStream(raw);
        buf.mark(2);
        int b1 = buf.read();
        int b2 = buf.read();
        buf.reset();
        InputStream src = (b1 == 0x1f && b2 == 0x8b) ? new GZIPInputStream(buf) : buf;
        DataInputStream in = new DataInputStream(new BufferedInputStream(src));
        byte type = in.readByte();
        if (type != 10) throw new IOException("Not an NBT compound file");
        in.readUTF();
        return (Map<String, Object>) payload(in, type);
    }

    private static Object payload(DataInputStream in, byte type) throws IOException {
        switch (type) {
            case 1:
                return in.readByte();
            case 2:
                return in.readShort();
            case 3:
                return in.readInt();
            case 4:
                return in.readLong();
            case 5:
                return in.readFloat();
            case 6:
                return in.readDouble();
            case 7: {
                int n = in.readInt();
                byte[] a = new byte[n];
                in.readFully(a);
                return a;
            }
            case 8:
                return in.readUTF();
            case 9: {
                byte t = in.readByte();
                int n = in.readInt();
                List<Object> l = new ArrayList<>(Math.max(0, Math.min(n, 1 << 20)));
                for (int i = 0; i < n; i++) l.add(payload(in, t));
                return l;
            }
            case 10: {
                Map<String, Object> m = new HashMap<>();
                while (true) {
                    byte t = in.readByte();
                    if (t == 0) break;
                    String name = in.readUTF();
                    m.put(name, payload(in, t));
                }
                return m;
            }
            case 11: {
                int n = in.readInt();
                int[] a = new int[n];
                for (int i = 0; i < n; i++) a[i] = in.readInt();
                return a;
            }
            case 12: {
                int n = in.readInt();
                long[] a = new long[n];
                for (int i = 0; i < n; i++) a[i] = in.readLong();
                return a;
            }
            default:
                throw new IOException("Unknown NBT tag " + type);
        }
    }
}
