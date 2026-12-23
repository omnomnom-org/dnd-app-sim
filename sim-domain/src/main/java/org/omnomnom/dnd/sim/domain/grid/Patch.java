package org.omnomnom.dnd.sim.domain.grid;

/**
 * A rectangle of cells as a search sees it under one {@link Passage}: for each cell whether it can be entered, what
 * entering it costs, and whether it can be stopped on. A search names a cell by its index. The cells are laid out row
 * by row (y ascending, then x ascending), so a lower index is a lower y, then a lower x. Round the rectangle lies a
 * border of one cell that can never be entered, so a search may look at all eight neighbours of any cell of the
 * rectangle without testing for the edge.
 */
final class Patch {

    /** How many neighbours a cell has. */
    static final int NEIGHBOURS = 8;

    /** How many of the neighbours, counted from the first, are straight steps away; the rest are diagonal. */
    static final int STRAIGHT = 4;

    /** The neighbours of a cell as offsets from it, in the order ties are broken: N, W, E, S, NW, NE, SW, SE. */
    private static final int[] DX = {0, -1, 1, 0, -1, 1, -1, 1};

    private static final int[] DY = {-1, 0, 0, 1, -1, -1, 1, 1};

    /** The bits of a cell's code that hold what entering it costs, in cells: 0 when it cannot be entered. */
    private static final int COST = 3;

    /** The bit of a cell's code that says it can be stopped on. */
    private static final int STOP = 4;

    private final int left;
    private final int top;
    private final int width;
    private final int height;
    private final int stride;
    private final byte[] code;
    private final int[] offset = new int[NEIGHBOURS];

    /** A rectangle none of whose cells can be entered yet. */
    Patch(int left, int top, int width, int height) {
        this.left = left;
        this.top = top;
        this.width = width;
        this.height = height;
        this.stride = width + 2;
        this.code = new byte[Math.multiplyExact(stride, height + 2)];
        for (int d = 0; d < NEIGHBOURS; d++) {
            offset[d] = DY[d] * stride + DX[d];
        }
    }

    static int dx(int direction) {
        return DX[direction];
    }

    static int dy(int direction) {
        return DY[direction];
    }

    /** Whether the rectangle holds the cell at ({@code x}, {@code y}). */
    boolean holds(long x, long y) {
        return x >= left && y >= top && x - left < width && y - top < height;
    }

    /** Makes a cell one that can be entered and stopped on, at double cost on difficult ground. */
    void open(int index, boolean difficult) {
        code[index] = (byte) (STOP | (difficult ? 2 : 1));
    }

    /** Makes a cell that can be entered one that cannot be stopped on, at double cost when {@code slow}. */
    void share(int index, boolean slow) {
        code[index] = (byte) (slow ? 2 : code[index] & COST);
    }

    /** Makes a cell one that cannot be entered. */
    void close(int index) {
        code[index] = 0;
    }

    /** How many indexes there are, the border included. */
    int size() {
        return code.length;
    }

    int left() {
        return left;
    }

    int top() {
        return top;
    }

    /** The x of the last column of the rectangle. */
    int right() {
        return left + width - 1;
    }

    /** The y of the last row of the rectangle. */
    int bottom() {
        return top + height - 1;
    }

    /** The index of the cell at ({@code x}, {@code y}), or -1 when the rectangle does not hold it. */
    int index(int x, int y) {
        long column = (long) x - left;
        long row = (long) y - top;
        if (column < 0 || row < 0 || column >= width || row >= height) {
            return -1;
        }
        return (int) ((row + 1) * stride + column + 1);
    }

    int x(int index) {
        return left + index % stride - 1;
    }

    int y(int index) {
        return top + index / stride - 1;
    }

    Cell cell(int index) {
        return new Cell(x(index), y(index));
    }

    /** What a step to the neighbour in each of the eight directions adds to an index. */
    int[] offsets() {
        return offset.clone();
    }

    /** What entering the cell costs, in cells: 1, or 2 when it is slow going; 0 when it cannot be entered. */
    int cost(int index) {
        return code[index] & COST;
    }

    boolean canStop(int index) {
        return (code[index] & STOP) != 0;
    }
}
