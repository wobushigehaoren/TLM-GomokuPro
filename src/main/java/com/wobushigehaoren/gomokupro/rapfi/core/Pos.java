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

/**
 * Pos/Direction helpers ported from {@code Rapfi/core/pos.h}.
 *
 * <p>{@code Pos} is not an object in the Java port: a position is the same packed
 * {@code int} as in C++ ({@code ((y + BOARD_BOUNDARY) << 5) | (x + BOARD_BOUNDARY)}),
 * so board cells can be indexed directly. All methods here are static helpers on that
 * int. This is a pure representation change (C++ {@code Pos} is itself a wrapper
 * around {@code int16_t}); see docs/JAVA_PORT_NOTES.md.
 */
public final class Pos
{
    private Pos() {}

    // -------------------------------------------------
    // Board size & limits

    public static final int FULL_BOARD_SIZE       = 32;
    public static final int BOARD_BOUNDARY        = 5;
    public static final int FULL_BOARD_CELL_COUNT = FULL_BOARD_SIZE * FULL_BOARD_SIZE;
    public static final int ACTUAL_BOARD_SIZE     = FULL_BOARD_SIZE - 2 * BOARD_BOUNDARY;
    public static final int MAX_MOVES             = ACTUAL_BOARD_SIZE * ACTUAL_BOARD_SIZE;

    public static final int NONE              = 0;
    public static final int PASS              = -1;
    public static final int FULL_BOARD_START  = 0;
    public static final int FULL_BOARD_END    = FULL_BOARD_CELL_COUNT;

    /** Construct a packed position from board coordinates. */
    public static int of(int x, int y)
    {
        return ((y + BOARD_BOUNDARY) << 5) | (x + BOARD_BOUNDARY);
    }

    public static int x(int pos) { return (pos & 31) - BOARD_BOUNDARY; }
    public static int y(int pos) { return (pos >> 5) - BOARD_BOUNDARY; }

    public static boolean valid(int pos) { return pos >= PASS && pos < FULL_BOARD_END; }

    public static int moveIndex(int pos) { return y(pos) * ACTUAL_BOARD_SIZE + x(pos); }

    /** Check whether the pos is inside a board with width and height. */
    public static boolean isInBoard(int pos, int boardWidth, int boardHeight)
    {
        int X = x(pos), Y = y(pos);
        return X >= 0 && X < boardWidth && Y >= 0 && Y < boardHeight;
    }

    /** Return the Chebyshev Distance between two pos (-1 if any pos is none/pass). */
    public static int distance(int p1, int p2)
    {
        if (p1 <= NONE || p2 <= NONE)
            return -1;

        int xDist = Math.abs(x(p1) - x(p2));
        int yDist = Math.abs(y(p1) - y(p2));
        return xDist < yDist ? yDist : xDist;
    }

    /** Return the line distance between the two pos (FULL_BOARD_SIZE if not in a line). */
    public static int lineDistance(int p1, int p2)
    {
        if (p1 <= NONE || p2 <= NONE)
            return -1;

        int xDelta = x(p1) - x(p2);
        int yDelta = y(p1) - y(p2);

        if (xDelta == 0)
            return Math.abs(yDelta);
        else if (yDelta == 0 || xDelta - yDelta == 0 || xDelta + yDelta == 0)
            return Math.abs(xDelta);
        else
            return FULL_BOARD_SIZE;
    }

    // -------------------------------------------------
    // Direction

    public static final int UP    = -FULL_BOARD_SIZE;
    public static final int LEFT  = -1;
    public static final int DOWN  = -UP;
    public static final int RIGHT = -LEFT;

    public static final int UP_LEFT    = UP + LEFT;
    public static final int UP_RIGHT   = UP + RIGHT;
    public static final int DOWN_LEFT  = DOWN + LEFT;
    public static final int DOWN_RIGHT = DOWN + RIGHT;

    /** The 4 line directions used by patterns. */
    public static final int[] DIRECTION = {RIGHT, DOWN, UP_RIGHT, DOWN_RIGHT};

    // -------------------------------------------------
    // Direction ranges (candidate area ranges)

    private static int[] squareRange(int dist)
    {
        // All cells with 0 < max(|dx|,|dy|) <= dist: a filled square minus the center.
        int   n   = (2 * dist + 1) * (2 * dist + 1) - 1;
        int[] out = new int[n];
        int   i   = 0;
        for (int dy = -dist; dy <= dist; dy++)
            for (int dx = -dist; dx <= dist; dx++)
                if (dx != 0 || dy != 0)
                    out[i++] = dy * FULL_BOARD_SIZE + dx;
        return out;
    }

    private static int[] withLines(int[] base, int[] ext)
    {
        int[] out = new int[base.length + ext.length];
        System.arraycopy(base, 0, out, 0, base.length);
        System.arraycopy(ext, 0, out, base.length, ext.length);
        return out;
    }

    private static int[] lineExt(int dist)
    {
        int[] out = new int[8];
        int   i   = 0;
        for (int d = 0; d < 4; d++)
            for (int s = -1; s <= 1; s += 2) {
                int dir   = DIRECTION[d];
                out[i++]  = dir * dist * s;
            }
        return out;
    }

    /** Range of a square with length 2 (24 cells). */
    public static final int[] RANGE_SQUARE2 = squareRange(2);
    /** Range of a square with length 2, plus 4 lines of length 3 (32 cells). */
    public static final int[] RANGE_SQUARE2_LINE3 = withLines(squareRange(2), lineExt(3));
    /** Range of a square with length 3 (48 cells). */
    public static final int[] RANGE_SQUARE3 = squareRange(3);
    /** Range of a square with length 3, plus 4 lines of length 4 (56 cells). */
    public static final int[] RANGE_SQUARE3_LINE4 = withLines(squareRange(3), lineExt(4));
    /** Range of a square with length 4 (80 cells). */
    public static final int[] RANGE_SQUARE4 = squareRange(4);
    /** Range of a square with length 2, plus 4 lines of length 4 (32 cells). */
    public static final int[] RANGE_SQUARE2_LINE4 = withLines(squareRange(2), lineExt(4));

    // -------------------------------------------------

    /** TransformType represents one of the eight transforms. */
    public static final int IDENTITY   = 0;  // (x, y) -> (x, y)
    public static final int ROTATE_90  = 1;  // (x, y) -> (y, s - x)
    public static final int ROTATE_180 = 2;  // (x, y) -> (s - x, s - y)
    public static final int ROTATE_270 = 3;  // (x, y) -> (s - y, x)
    public static final int FLIP_X     = 4;  // (x, y) -> (x, s - y)
    public static final int FLIP_Y     = 5;  // (x, y) -> (s - x, y)
    public static final int FLIP_XY    = 6;  // (x, y) -> (y, x)
    public static final int FLIP_YX    = 7;  // (x, y) -> (s - y, s - x)
    public static final int TRANS_NB   = 8;

    /** Apply a type of transform to the pos with a square board size. */
    public static int applyTransform(int pos, int boardsize, int trans)
    {
        int x = x(pos), y = y(pos);
        int s = boardsize - 1;

        switch (trans) {
        case ROTATE_90: return of(y, s - x);
        case ROTATE_180: return of(s - x, s - y);
        case ROTATE_270: return of(s - y, x);
        case FLIP_X: return of(x, s - y);
        case FLIP_Y: return of(s - x, y);
        case FLIP_XY: return of(y, x);
        case FLIP_YX: return of(s - y, s - x);
        default: return of(x, y);
        }
    }
}
