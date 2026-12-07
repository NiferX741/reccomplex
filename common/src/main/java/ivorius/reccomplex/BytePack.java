package ivorius.reccomplex;

/** Bit packer used by IvToolkit (Apache-2.0, Lukas Tenbrink) to store structure palettes. */
public final class BytePack {
    private BytePack() {}

    public static int[] unpack(byte[] packed, int bitLength, int count) {
        int[] values = new int[count];
        int index = 0;
        long current = 0L;
        int saved = 0;
        for (int i = 0; i < packed.length; i++) {
            current = (current << 8) | moveMsb(packed[i]);
            saved += 8;
            while (saved >= bitLength && index < count) {
                values[index] = (int) (current >>> (saved - bitLength));
                saved -= bitLength;
                current = deleteLeft(current, 64 - saved);
                index++;
            }
        }
        return values;
    }

    private static long moveMsb(byte value) {
        long widened = value;
        return ((widened >>> (Long.SIZE - 8)) & 128L) | (widened & 127L);
    }

    private static long deleteLeft(long val, int bits) {
        return bits >= 64 ? 0L : ((val << bits) >>> bits);
    }
}
