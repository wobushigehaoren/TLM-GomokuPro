// Ported from rapfi (https://github.com/dhbloo/rapfi) tag 230903, GPL-3.0.
// Original authors: dblue (dhbloo), sigmoid (hzyhhzy). Modifications: Java port.
/*
 *  Rapfi, a Gomoku/Renju playing engine supporting piskvork protocol.
 *  Copyright (C) 2022  Rapfi developers
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.wobushigehaoren.gomokupro.rapfi.core;

import java.io.IOException;
import java.io.InputStream;

/**
 * Minimal LZ4 frame decoder, replacing the {@code lz4_stream} based
 * {@code Compressor} used by Rapfi for its binary model files
 * ({@code LZ4F_blockLinked}, content checksum enabled, no dictionary).
 *
 * <p>Only the subset produced by Rapfi's {@code Compressor::Type::LZ4_DEFAULT} is
 * supported, but arbitrary frame sizes / block modes / optional fields are parsed.
 * The content checksum is parsed but not recomputed; see docs/JAVA_PORT_NOTES.md.
 */
public final class Lz4Frame
{
    private Lz4Frame() {}

    private static final long FRAME_MAGIC = 0x184D2204L;

    /** Decode a complete LZ4 frame from the stream. */
    public static byte[] decompress(InputStream in) throws IOException
    {
        // ---- Frame descriptor ----
        if (readLE32(in) != FRAME_MAGIC)
            throw new IOException("not an lz4 frame (bad magic)");

        int flg = in.read();
        int bd  = in.read();
        if (flg < 0 || bd < 0)
            throw new IOException("truncated lz4 frame header");

        int     version        = (flg >> 6) & 0x3;
        boolean blockIndep     = ((flg >> 5) & 0x1) != 0;
        boolean blockSum       = ((flg >> 4) & 0x1) != 0;
        boolean contentSize    = ((flg >> 3) & 0x1) != 0;
        boolean contentSum     = ((flg >> 2) & 0x1) != 0;
        boolean dictID         = (flg & 0x1) != 0;

        if (version != 1)
            throw new IOException("unsupported lz4 frame version " + version);

        int blockSizeId = (bd >> 4) & 0x7;
        int maxBlockSize;
        switch (blockSizeId) {
        case 4: maxBlockSize = 64 * 1024; break;
        case 5: maxBlockSize = 256 * 1024; break;
        case 6: maxBlockSize = 1024 * 1024; break;
        case 7: maxBlockSize = 4 * 1024 * 1024; break;
        default: throw new IOException("invalid lz4 block size id " + blockSizeId);
        }

        if (contentSize)
            skip(in, 8);
        if (dictID)
            skip(in, 4);
        in.read();  // header checksum (HC)

        Decoder dec = new Decoder();

        // ---- Blocks ----
        while (true) {
            long blockSize = readLE32(in) & 0xFFFFFFFFL;
            if (blockSize == 0)
                break;  // EndMark

            boolean uncompressed = (blockSize & 0x80000000L) != 0;
            int     size         = (int)(blockSize & 0x7FFFFFFFL);
            if (size > maxBlockSize)
                throw new IOException("lz4 block exceeds max size");

            if (uncompressed) {
                dec.ensure(size);
                readFully(in, dec.out, dec.len, size);
                dec.len += size;
            }
            else {
                byte[] block = new byte[size];
                readFully(in, block, 0, size);
                // In block-linked mode the dictionary is the previously decoded data,
                // which is exactly the content of 'out' before 'blockStart'.
                dec.decodeBlock(block, size, !blockIndep);
            }

            if (blockSum)
                skip(in, 4);
        }

        if (contentSum)
            skip(in, 4);

        byte[] result = new byte[dec.len];
        System.arraycopy(dec.out, 0, result, 0, dec.len);
        return result;
    }

    /** Growable output buffer plus the LZ4 block decoder. */
    private static final class Decoder
    {
        byte[] out = new byte[64 * 1024];
        int    len = 0;

        void ensure(int extra)
        {
            int needed = len + extra;
            if (needed <= out.length)
                return;
            int newLen = out.length;
            while (newLen < needed)
                newLen = Math.max(newLen * 2, needed);
            byte[] grown = new byte[newLen];
            System.arraycopy(out, 0, grown, 0, out.length);
            out = grown;
        }

        void decodeBlock(byte[] src, int srcLen, boolean linked) throws IOException
        {
            int blockStart = len;
            int ip         = 0;

            while (ip < srcLen) {
                int token = src[ip++] & 0xFF;

                // Literals
                int litLen = token >>> 4;
                if (litLen == 15) {
                    int b;
                    do {
                        if (ip >= srcLen)
                            throw new IOException("truncated lz4 literal length");
                        b = src[ip++] & 0xFF;
                        litLen += b;
                    } while (b == 255);
                }
                if (ip + litLen > srcLen)
                    throw new IOException("truncated lz4 literals");
                ensure(litLen);
                System.arraycopy(src, ip, out, len, litLen);
                ip += litLen;
                len += litLen;

                if (ip == srcLen)
                    break;  // last sequence contains literals only

                // Match
                if (ip + 2 > srcLen)
                    throw new IOException("truncated lz4 offset");
                int offset = (src[ip] & 0xFF) | ((src[ip + 1] & 0xFF) << 8);
                ip += 2;
                if (offset == 0)
                    throw new IOException("invalid lz4 offset 0");

                int matchLen = token & 0xF;
                if (matchLen == 15) {
                    int b;
                    do {
                        if (ip >= srcLen)
                            throw new IOException("truncated lz4 match length");
                        b = src[ip++] & 0xFF;
                        matchLen += b;
                    } while (b == 255);
                }
                matchLen += 4;  // MINMATCH

                int matchPos = len - offset;
                if (matchPos < 0 || (!linked && matchPos < blockStart))
                    throw new IOException("invalid lz4 match offset " + offset);

                ensure(matchLen);
                // Byte-by-byte copy: overlapping matches must reproduce the byte pattern.
                for (int i = 0; i < matchLen; i++)
                    out[len + i] = out[matchPos + i];
                len += matchLen;
            }
        }
    }

    private static long readLE32(InputStream in) throws IOException
    {
        int b0 = in.read(), b1 = in.read(), b2 = in.read(), b3 = in.read();
        if (b3 < 0)
            throw new IOException("truncated lz4 frame");
        return (long)(b0 | (b1 << 8) | (b2 << 16) | (b3 << 24)) & 0xFFFFFFFFL;
    }

    private static void readFully(InputStream in, byte[] dst, int off, int len) throws IOException
    {
        int read = 0;
        while (read < len) {
            int n = in.read(dst, off + read, len - read);
            if (n < 0)
                throw new IOException("truncated lz4 frame");
            read += n;
        }
    }

    private static void skip(InputStream in, int n) throws IOException
    {
        for (int i = 0; i < n; i++)
            if (in.read() < 0)
                throw new IOException("truncated lz4 frame");
    }
}
