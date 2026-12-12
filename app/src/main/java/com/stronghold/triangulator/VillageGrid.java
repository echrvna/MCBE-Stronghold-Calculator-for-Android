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
 *   CURRENT: 34 chunks apart, villages in the first 26 chunks (no villages in the other 8 chunks). 1.21 (Bedrock Ranked).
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

    static final VillageGrid CURRENT = new VillageGrid(34, 26, -13, new int[][] {
            {0,0,0,0,0,0,0,0,0,0,0,0,0,0,5,6,0,0,0,0,0,0,0,0,0,0},
            {0,0,0,0,0,0,0,0,6,7,6,7,6,8,8,8,5,5,0,0,0,0,0,0,0,0},
            {0,0,0,0,0,0,0,6,7,10,10,10,11,12,13,12,9,8,8,5,0,0,0,0,0,0},
            {0,0,0,0,0,7,8,10,12,14,17,17,17,18,18,16,15,13,11,9,6,0,0,0,0,0},
            {0,0,0,0,8,8,13,15,17,21,25,25,26,28,28,25,21,20,15,11,8,8,0,0,0,0},
            {0,0,0,6,7,12,14,20,25,28,35,37,40,43,39,35,33,26,18,15,13,9,7,0,0,0},
            {0,0,0,7,11,15,23,25,37,44,51,60,58,61,58,51,50,35,29,26,16,12,8,6,0,0},
            {0,5,7,9,12,20,25,39,50,63,75,87,84,88,85,80,64,48,42,29,23,16,11,7,0,0},
            {0,0,8,13,17,24,35,48,70,77,104,121,130,133,125,108,89,71,53,41,26,20,12,8,6,0},
            {0,5,8,13,19,31,44,63,76,126,133,173,193,186,178,146,130,86,66,48,33,22,16,10,6,0},
            {0,7,10,15,24,33,50,74,107,136,195,234,277,282,243,212,145,114,80,57,38,27,18,11,7,5},
            {5,8,12,18,26,41,58,85,124,169,230,344,383,392,365,259,186,132,96,66,43,28,18,13,8,5},
            {0,7,12,18,26,38,61,85,123,181,280,374,38,11,346,299,207,143,93,64,46,29,18,12,8,5},
            {6,8,12,17,27,42,64,95,135,197,289,391,11,0,322,311,203,150,100,69,46,30,20,13,9,5},
            {0,8,11,18,27,39,59,88,126,181,246,377,346,311,403,268,188,140,91,66,44,31,23,14,9,6},
            {5,7,10,16,25,39,58,80,107,147,202,258,302,318,272,225,159,119,89,58,37,28,19,12,9,6},
            {0,7,10,16,21,30,43,66,86,126,156,188,204,225,194,153,136,93,71,50,38,21,14,10,6,0},
            {0,6,8,11,18,29,37,50,78,87,116,138,135,149,136,128,91,84,52,41,30,21,14,9,6,0},
            {0,5,7,10,16,22,30,42,51,69,81,92,101,98,96,87,72,53,49,32,23,15,11,8,5,0},
            {0,0,0,8,13,17,25,28,36,51,57,63,68,72,68,60,51,41,29,27,17,13,9,6,0,0},
            {0,0,0,7,9,14,15,22,26,34,38,46,44,48,44,39,37,29,23,17,15,9,7,5,0,0},
            {0,0,0,0,8,9,13,14,19,26,24,30,31,32,29,28,26,19,17,13,8,9,0,0,0,0},
            {0,0,0,0,0,8,8,11,14,16,18,19,20,20,19,17,17,13,11,9,7,5,0,0,0,0},
            {0,0,0,0,0,0,5,8,10,10,11,14,14,14,14,11,12,9,8,6,6,0,0,0,0,0},
            {0,0,0,0,0,0,0,5,6,7,7,9,8,9,8,7,7,5,0,0,0,0,0,0,0,0},
            {0,0,0,0,0,0,0,0,0,0,0,6,5,5,6,5,0,0,0,0,0,0,0,0,0,0}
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
