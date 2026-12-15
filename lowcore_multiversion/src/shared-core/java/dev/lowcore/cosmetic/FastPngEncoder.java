package dev.lowcore.cosmetic;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.ByteArrayOutputStream;
import java.util.zip.Adler32;
import java.util.zip.CRC32;

/**
 * Ultra-fast uncompressed (stored-block) PNG encoder for in-memory GPU texture uploads.
 * Avoids ImageIO's heavy DEFLATE compression overhead on the render thread (~100x faster).
 */
public final class FastPngEncoder {
    private static final byte[] PNG_SIG = {
            (byte) 137, 80, 78, 71, 13, 10, 26, 10
    };

    private FastPngEncoder() {
    }

    public static byte[] encode(BufferedImage image) {
        int w = image.getWidth();
        int h = image.getHeight();
        int[] argb = (image.getType() == BufferedImage.TYPE_INT_ARGB && image.getRaster().getDataBuffer() instanceof DataBufferInt dbi)
                ? dbi.getData()
                : image.getRGB(0, 0, w, h, null, 0, w);

        int stride = 1 + w * 4;
        int rawLen = stride * h;
        byte[] raw = new byte[rawLen];
        int src = 0;
        int dst = 0;
        for (int y = 0; y < h; y++) {
            raw[dst++] = 0; // filter type 0 (None)
            for (int x = 0; x < w; x++) {
                int p = argb[src++];
                raw[dst++] = (byte) ((p >>> 16) & 0xFF); // R
                raw[dst++] = (byte) ((p >>> 8) & 0xFF);  // G
                raw[dst++] = (byte) (p & 0xFF);          // B
                raw[dst++] = (byte) ((p >>> 24) & 0xFF); // A
            }
        }

        // Build uncompressed zlib stream (RFC 1950 + stored DEFLATE blocks)
        int maxBlock = 65535;
        int blockCount = (rawLen + maxBlock - 1) / maxBlock;
        int zlibLen = 2 + rawLen + blockCount * 5 + 4;
        byte[] zlib = new byte[zlibLen];
        int zp = 0;
        zlib[zp++] = 0x78; // CMF: deflate, 32K window
        zlib[zp++] = 0x01; // FLG: no dict, check bits valid (0x7801 % 31 == 0)

        Adler32 adler = new Adler32();
        adler.update(raw, 0, rawLen);

        int off = 0;
        while (off < rawLen) {
            int len = Math.min(maxBlock, rawLen - off);
            boolean last = (off + len) >= rawLen;
            zlib[zp++] = (byte) (last ? 0x01 : 0x00);
            zlib[zp++] = (byte) (len & 0xFF);
            zlib[zp++] = (byte) ((len >>> 8) & 0xFF);
            int nlen = (~len) & 0xFFFF;
            zlib[zp++] = (byte) (nlen & 0xFF);
            zlib[zp++] = (byte) ((nlen >>> 8) & 0xFF);
            System.arraycopy(raw, off, zlib, zp, len);
            zp += len;
            off += len;
        }
        int adlerVal = (int) adler.getValue();
        zlib[zp++] = (byte) ((adlerVal >>> 24) & 0xFF);
        zlib[zp++] = (byte) ((adlerVal >>> 16) & 0xFF);
        zlib[zp++] = (byte) ((adlerVal >>> 8) & 0xFF);
        zlib[zp++] = (byte) (adlerVal & 0xFF);

        ByteArrayOutputStream out = new ByteArrayOutputStream(PNG_SIG.length + 25 + zlibLen + 24);
        out.write(PNG_SIG, 0, PNG_SIG.length);

        byte[] ihdr = new byte[13];
        putInt(ihdr, 0, w);
        putInt(ihdr, 4, h);
        ihdr[8] = 8; // bit depth
        ihdr[9] = 6; // RGBA
        ihdr[10] = 0;
        ihdr[11] = 0;
        ihdr[12] = 0;
        writeChunk(out, 'I', 'H', 'D', 'R', ihdr, ihdr.length);
        writeChunk(out, 'I', 'D', 'A', 'T', zlib, zp);
        writeChunk(out, 'I', 'E', 'N', 'D', new byte[0], 0);
        return out.toByteArray();
    }

    private static void writeChunk(ByteArrayOutputStream out, char a, char b, char c, char d, byte[] data, int len) {
        byte[] lenBuf = new byte[4];
        putInt(lenBuf, 0, len);
        out.write(lenBuf, 0, 4);

        byte[] type = {(byte) a, (byte) b, (byte) c, (byte) d};
        out.write(type, 0, 4);
        if (len > 0) out.write(data, 0, len);

        CRC32 crc = new CRC32();
        crc.update(type);
        if (len > 0) crc.update(data, 0, len);
        byte[] crcBuf = new byte[4];
        putInt(crcBuf, 0, (int) crc.getValue());
        out.write(crcBuf, 0, 4);
    }

    private static void putInt(byte[] buf, int off, int v) {
        buf[off] = (byte) ((v >>> 24) & 0xFF);
        buf[off + 1] = (byte) ((v >>> 16) & 0xFF);
        buf[off + 2] = (byte) ((v >>> 8) & 0xFF);
        buf[off + 3] = (byte) (v & 0xFF);
    }
}
