package com.stronghold.triangulator;

/**
 * Where Bedrock strongholds can be, as a probability per chunk (plain Java, no Android classes).
 *
 * Two kinds of stronghold exist:
 *
 * 1. Scattered: the world is cut into 200 x 200 chunk squares. Each square has a 25 percent chance of one
 *    stronghold, placed uniformly in its middle 100 x 100 chunks (chunks 50 to 149 of the square).
 *
 * 2. Village: three strongholds near spawn that are each placed on a village start. Villages sit on a grid.
 *    Each grid cell can hold one village at a random spot in the first WIDTH x WIDTH chunks of the cell, so a
 *    village stronghold can never be in the remaining strip. The mass table holds the expected number of village
 *    strongholds per cell (x10000), found by simulating the placement rule over random village grids. Rows are
 *    the cell's x index, columns its z index, both starting at lo.
 *
 * Two grids are known:
 *   CURRENT: 34 chunks apart, villages in the first 25 chunks (no villages in the other 144 blocks). 1.18.30 onward.
 *   OLD:     27 chunks apart, villages in the first 17 chunks. Used by 1.16 ranked.
 */
final class VillageGrid {

    final int spacing, width, lo;
    private final int[][] mass;

    private VillageGrid(int spacing, int width, int lo, int[][] mass) {
        this.spacing = spacing; this.width = width; this.lo = lo; this.mass = mass;
    }

    static final int SCATTER_GRID = 200;
    static final int SCATTER_FROM = 50;
    static final int SCATTER_TO = 150;
    static final double SCATTER_DENSITY = 0.25 / (100.0 * 100.0);

    /** Chance per chunk that it is the stronghold chunk of its scattered square. */
    static double scattered(int cx, int cz) {
        int mx = Math.floorMod(cx, SCATTER_GRID);
        int mz = Math.floorMod(cz, SCATTER_GRID);
        boolean in = mx >= SCATTER_FROM && mx < SCATTER_TO && mz >= SCATTER_FROM && mz < SCATTER_TO;
        return in ? SCATTER_DENSITY : 0;
    }

    /** Index of the village cell a chunk is in. */
    int cell(int c) {
        return Math.floorDiv(c, spacing);
    }

    /** Chance per chunk that it is a village stronghold chunk. Zero outside the village start area of a cell. */
    double village(int cx, int cz) {
        int kx = cell(cx), kz = cell(cz);
        if (cx - kx * spacing >= width || cz - kz * spacing >= width) return 0;
        int i = kx - lo, j = kz - lo;
        if (i < 0 || j < 0 || i >= mass.length || j >= mass.length) return 0;
        return mass[i][j] / 10000.0 / (width * width);
    }

    static final VillageGrid CURRENT = new VillageGrid(34, 25, -13, new int[][] {
            {0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,5,0,0,0,0,0,0,0,0,0,0},
            {0,0,0,0,0,0,0,0,0,6,6,8,6,9,8,7,7,5,0,0,0,0,0,0,0,0},
            {0,0,0,0,0,0,5,6,8,11,10,12,10,12,13,11,11,9,7,6,5,0,0,0,0,0},
            {0,0,0,0,0,7,8,10,12,14,17,17,18,18,17,17,15,12,10,8,7,5,0,0,0,0},
            {0,0,0,0,8,8,11,16,16,19,24,26,25,29,27,25,21,20,14,11,8,7,6,0,0,0},
            {0,0,0,6,7,13,14,20,22,29,34,38,36,43,41,35,33,28,20,17,13,8,8,6,0,0},
            {0,0,0,7,9,14,23,23,37,43,47,57,56,61,58,53,44,36,29,22,16,12,9,6,0,0},
            {0,6,7,8,13,19,24,38,53,62,73,85,85,89,87,79,67,48,45,32,22,16,10,7,0,0},
            {0,0,8,12,19,25,34,47,70,80,102,115,129,128,127,109,87,73,52,40,27,17,13,9,0,0},
            {0,0,9,12,19,31,44,59,74,124,131,170,192,194,175,145,126,85,69,50,31,22,15,10,8,0},
            {0,7,11,14,26,32,48,76,106,136,189,232,270,282,248,212,145,118,82,57,42,30,19,11,7,6},
            {5,9,10,18,25,39,55,85,123,174,223,336,376,397,369,253,183,131,90,67,43,27,19,13,8,5},
            {0,8,12,19,23,38,62,88,122,185,270,382,45,9,345,299,209,144,93,62,42,27,17,12,7,0},
            {0,8,14,17,27,41,63,93,130,193,288,395,10,0,311,324,212,146,101,68,45,31,21,13,8,6},
            {0,9,13,17,29,41,60,89,132,183,247,366,347,301,409,269,186,137,95,70,44,32,20,14,9,6},
            {0,7,10,16,25,38,59,77,108,149,205,260,306,322,278,230,163,120,86,58,41,29,18,12,7,5},
            {0,7,10,16,23,30,43,66,86,120,155,191,204,229,201,153,141,88,73,49,36,25,14,11,6,0},
            {0,0,8,11,19,28,35,50,78,91,120,142,139,152,138,132,92,80,53,39,31,21,15,8,6,0},
            {0,0,7,10,13,22,29,44,51,70,81,91,104,103,97,90,68,53,49,29,21,16,11,9,6,0},
            {0,0,6,9,11,15,26,29,36,46,58,61,70,72,69,61,52,43,28,27,17,11,9,6,0,0},
            {0,0,5,6,9,14,15,23,27,35,38,42,45,50,45,43,35,29,26,18,15,9,7,5,0,0},
            {0,0,0,0,7,8,12,14,20,24,24,29,32,32,31,28,26,21,17,15,9,7,6,0,0,0},
            {0,0,0,0,0,6,8,11,14,16,17,20,20,23,21,19,20,14,10,10,7,0,0,0,0,0},
            {0,0,0,0,0,0,0,7,8,10,11,13,13,14,13,11,12,8,7,6,5,0,0,0,0,0},
            {0,0,0,0,0,0,0,5,5,6,7,10,8,9,8,6,7,6,0,0,0,0,0,0,0,0},
            {0,0,0,0,0,0,0,0,0,0,5,5,5,6,7,6,5,0,0,0,0,0,0,0,0,0}
    });

    static final VillageGrid OLD = new VillageGrid(27, 17, -12, new int[][] {
            {0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0},
            {0,0,0,0,0,0,0,0,7,7,7,6,8,8,9,5,0,0,0,0,0,0,0,0},
            {0,0,0,0,0,0,5,6,10,11,12,13,13,14,10,9,8,6,0,0,0,0,0,0},
            {0,0,0,0,6,6,9,11,15,19,21,20,22,24,18,15,14,9,8,7,0,0,0,0},
            {0,0,0,0,8,10,13,17,24,36,31,36,40,34,33,24,22,14,10,7,6,0,0,0},
            {0,0,0,7,10,20,16,29,36,46,52,61,65,61,53,42,28,21,20,11,8,6,0,0},
            {0,0,5,8,15,19,35,42,61,67,90,93,97,102,75,65,44,39,22,16,9,6,0,0},
            {0,5,8,14,21,29,39,65,81,107,137,147,153,142,122,95,73,52,33,23,15,8,5,0},
            {0,6,12,18,24,43,59,78,131,160,192,222,226,208,172,141,96,63,44,26,17,15,6,0},
            {0,7,9,19,33,51,73,122,168,218,277,328,326,299,239,182,121,79,57,42,24,13,9,5},
            {0,8,14,24,37,57,97,146,203,279,375,338,282,398,303,238,172,106,65,39,26,16,8,5},
            {5,9,14,19,36,65,95,136,233,361,315,0,0,158,389,256,170,117,77,45,23,15,10,5},
            {6,9,13,26,35,56,113,177,227,326,284,0,0,89,391,257,190,119,76,50,27,16,11,6},
            {0,9,13,23,36,62,99,151,229,316,422,151,84,359,350,237,177,125,70,40,30,18,9,6},
            {0,6,14,20,31,66,85,126,170,253,303,376,410,337,276,210,141,100,64,41,24,13,10,6},
            {0,8,9,20,33,45,63,99,138,177,223,263,287,231,203,170,100,76,54,31,20,14,8,0},
            {0,5,9,13,21,34,48,73,99,130,152,178,165,173,152,107,90,55,32,26,18,9,6,0},
            {0,0,5,11,17,25,37,53,66,88,95,119,108,109,91,77,58,45,24,19,11,7,6,0},
            {0,0,0,8,11,17,26,33,45,60,66,66,84,67,56,50,40,27,26,12,8,5,0,0},
            {0,0,0,5,8,11,16,20,32,31,43,45,47,41,39,29,24,22,15,11,7,0,0,0},
            {0,0,0,0,0,9,11,15,17,22,24,30,24,29,24,19,14,12,10,8,0,0,0,0},
            {0,0,0,0,0,6,6,8,9,13,14,15,17,15,12,14,8,6,6,0,0,0,0,0},
            {0,0,0,0,0,0,0,5,6,7,9,8,8,9,9,7,6,0,0,0,0,0,0,0},
            {0,0,0,0,0,0,0,0,0,0,0,0,0,5,0,0,0,0,0,0,0,0,0,0}
    });
}
