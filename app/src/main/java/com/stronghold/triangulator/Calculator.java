package com.stronghold.triangulator;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Stronghold finder for Minecraft Bedrock (plain Java, no Android classes).
 *
 * Each throw is two points: where you stood when you threw (A) and where you stood directly under the
 * hovering eye (B). The eye flies toward the north-west corner of the stronghold's starter staircase chunk;
 * the staircase itself is centered at 4, 4 in that chunk.
 *
 * One throw is enough. Every chunk gets a score:
 *   how likely a stronghold is there (VillageGrid: scattered squares and the village grid)
 *   x how likely nothing nearer to you is a stronghold (the eye points at the NEAREST one)
 *   x how well it lines up with each throw.
 * Chunks are then grouped by the village cell or scattered square they belong to (or, with the village grid off,
 * by blocks of 16 chunks). With two or more throws the
 * lines cross and one chunk wins clearly; with a single throw you get the most likely places along the line.
 *
 * The same math is in assets/index.html. Keep the two in step.
 */
public final class Calculator {

    private Calculator() {}

    public static final String[][] NAMES = {{"A", "B"}, {"C", "D"}, {"E", "F"}};

    private static final Pattern NUMBER = Pattern.compile("-?\\d+(?:\\.\\d+)?");

    /** The eye aims at this many blocks into the stronghold chunk (0 = its north-west corner). */
    static final double AIM = 0;
    /** Error of one coordinate in blocks: whole numbers are rounded, decimals still carry hand error. */
    static final double EPS_WHOLE = 0.5, EPS_DECIMAL = 0.15;
    /** Smallest angle error we believe, in radians. */
    static final double MIN_SIGMA = 0.002;
    /** How far from you we look for the stronghold, in chunks. */
    static final int RANGE = 500;
    /** Groups below this share are not listed. */
    static final double MIN_SHARE = 0.03;
    static final int MAX_LISTED = 5;
    /** With the village grid off every chunk is equally likely (chance per chunk), grouped in blocks of this many chunks. */
    static final double FLAT_DENSITY = 1e-5;
    static final int FLAT_BLOCK = 16;

    /** How far from spawn a ranked seed keeps its stronghold, in blocks. */
    static final double RANKED_LIMIT = 1200;

    /**
     * What the calculation assumes about the world.
     *  v116:    the 1.16 village grid (27 chunks), otherwise the 1.18.30+ grid (34 chunks).
     *  ranked:  ranked seeds keep the stronghold within RANKED_LIMIT blocks of spawn. Always uses the village grid.
     *  village: use the village grid and scattered squares. Off means a stronghold can be anywhere.
     *  spawn:   optional "x z" of the world spawn for ranked. Blank means near 0, 0.
     */
    public static final class Options {
        public final boolean v116, ranked, village;
        public final String spawn;
        public Options(boolean v116, boolean ranked, boolean village, String spawn) {
            this.v116 = v116; this.ranked = ranked; this.village = village;
            this.spawn = spawn == null ? "" : spawn;
        }
        boolean useGrid() { return village || ranked; }
        VillageGrid grid() { return v116 ? VillageGrid.OLD : VillageGrid.CURRENT; }
    }

    /** When the spawn is not given it is assumed to be near 0, 0, so the spawn limit gets this much slack. */
    static final double SPAWN_SLACK = 300;

    public static final class Point {
        public final double x, z;
        public final boolean whole;
        Point(double x, double z, boolean whole) { this.x = x; this.z = z; this.whole = whole; }
    }

    /** One measured throw: origin, a unit direction and the angle error (radians). */
    public static final class Line {
        public final int index;
        public final String name;
        public final double x, z, dx, dz, length, sigma;
        Line(int index, String name, double x, double z, double dx, double dz, double length, double sigma) {
            this.index = index; this.name = name; this.x = x; this.z = z;
            this.dx = dx; this.dz = dz; this.length = length; this.sigma = sigma;
        }
    }

    /** The chosen chunk and the staircase position in it. */
    public static final class Snap {
        public final int chunkX, chunkZ, stairX, stairZ;
        /** Blocks between the chunk corner and where the throws point (raw crossing, or the line for one throw). */
        public final double offset;
        Snap(int chunkX, int chunkZ, int stairX, int stairZ, double offset) {
            this.chunkX = chunkX; this.chunkZ = chunkZ; this.stairX = stairX; this.stairZ = stairZ;
            this.offset = offset;
        }
    }

    /** One possible place for the stronghold. */
    public static final class Candidate {
        public final int chunkX, chunkZ, stairX, stairZ;
        /** Share of the total chance, 0 to 1. */
        public final double share;
        /** How spread out the chunks of this group are, in blocks. */
        public final double spread;
        /** True when this is a village cell, false for a scattered square or an open area (see anywhere). */
        public final boolean village;
        /** True when the village grid is off and this is just a stretch of the line. */
        public final boolean anywhere;
        Candidate(int chunkX, int chunkZ, double share, double spread, boolean village, boolean anywhere) {
            this.chunkX = chunkX; this.chunkZ = chunkZ;
            this.stairX = chunkX * 16 + 4; this.stairZ = chunkZ * 16 + 4;
            this.share = share; this.spread = spread; this.village = village; this.anywhere = anywhere;
        }
    }

    public enum Status { NEED_MORE, NO_MATCH, OK }

    public static final class Result {
        public final Status status;
        public final List<Line> lines;
        public final List<String> notes;
        public final List<Candidate> candidates;
        /** Raw crossing of the lines. Only valid when hasPoint. */
        public final boolean hasPoint;
        public final double x, z, rms;
        public final boolean behind, whole;
        public final Snap snap;
        public final double errorBlocks, distance, share, spread;
        Result(Status status, List<Line> lines, List<String> notes, List<Candidate> candidates, boolean hasPoint,
               double x, double z, double rms, boolean behind, Snap snap, double errorBlocks, double distance,
               boolean whole) {
            this.status = status; this.lines = lines; this.notes = notes; this.candidates = candidates;
            this.hasPoint = hasPoint; this.x = x; this.z = z; this.rms = rms; this.behind = behind;
            this.snap = snap; this.errorBlocks = errorBlocks; this.distance = distance; this.whole = whole;
            Candidate best = candidates.isEmpty() ? null : candidates.get(0);
            this.share = best == null ? 0 : best.share;
            this.spread = best == null ? 0 : best.spread;
        }
        public boolean single() { return lines.size() == 1; }
        /** True when the chunk guess should be treated as shaky. */
        public boolean uncertain() {
            if (snap == null || candidates.isEmpty()) return true;
            if (share < 0.6 || spread > 24 || errorBlocks > 8) return true;
            return hasPoint && snap.offset > 5;
        }
    }

    private static List<String> numbers(String text) {
        List<String> tokens = new ArrayList<>();
        if (text == null) return tokens;
        Matcher m = NUMBER.matcher(text.replace('−', '-'));
        while (m.find()) tokens.add(m.group());
        return tokens;
    }

    /** Accepts "x y z", "x, y, z", "Position: x, y, z" or just "x z". Only x and z are used. */
    public static Optional<Point> parse(String text) {
        List<String> t = numbers(text);
        boolean whole = true;
        for (String s : t) if (s.contains(".")) whole = false;
        if (t.size() >= 3) return Optional.of(new Point(Double.parseDouble(t.get(0)), Double.parseDouble(t.get(2)), whole));
        if (t.size() == 2) return Optional.of(new Point(Double.parseDouble(t.get(0)), Double.parseDouble(t.get(1)), whole));
        return Optional.empty();
    }

    /** For clipboard capture: exactly three numbers (x y z) or nothing. Returns them as "x y z". */
    public static Optional<String> normalizeCoordinate(String text) {
        List<String> t = numbers(text);
        return t.size() == 3 ? Optional.of(String.join(" ", t)) : Optional.empty();
    }

    public static Snap snap(double x, double z) {
        int cx = (int) Math.round(x / 16.0);
        int cz = (int) Math.round(z / 16.0);
        return new Snap(cx, cz, cx * 16 + 4, cz * 16 + 4, Math.hypot(x - cx * 16, z - cz * 16));
    }

    // ---- stronghold chance -----------------------------------------------------------------------------------

    private static double density(VillageGrid g, boolean useGrid, int cx, int cz) {
        if (!useGrid) return FLAT_DENSITY;
        return VillageGrid.scattered(cx, cz) + g.village(cx, cz);
    }

    private static final double DR = 2;      // ring width in chunks
    private static final int ANGLES = 180;

    /**
     * Expected number of strongholds within r chunks of (ax, az) in chunk units, for r = 0, DR, 2 DR ...
     * Used for "nothing nearer than this is a stronghold".
     */
    private static double[] expectedCount(VillageGrid g, boolean useGrid, double ax, double az) {
        int bins = (int) (RANGE / DR);
        double[] cum = new double[bins + 1];
        double acc = 0, dTheta = 2 * Math.PI / ANGLES;
        for (int i = 0; i < bins; i++) {
            double r = (i + 0.5) * DR, ring = 0;
            for (int j = 0; j < ANGLES; j++) {
                double th = (j + 0.5) * dTheta;
                ring += density(g, useGrid, (int) Math.floor(ax + r * Math.cos(th)), (int) Math.floor(az + r * Math.sin(th)));
            }
            acc += ring * r * DR * dTheta;
            cum[i + 1] = acc;
        }
        return cum;
    }

    private static double survival(double[] cum, double d) {
        double f = d / DR;
        int i = (int) Math.floor(f);
        if (i >= cum.length - 1) return Math.exp(-cum[cum.length - 1]);
        double n = cum[i] + (cum[i + 1] - cum[i]) * (f - i);
        return Math.exp(-n);
    }

    private static final class Group {
        final boolean village, anywhere;
        double sum, sx, sz, sxx, szz, bestW;
        int bestX, bestZ;
        Group(boolean village, boolean anywhere) { this.village = village; this.anywhere = anywhere; }
    }

    /**
     * Scores every chunk near the lines and returns the groups of chunks, most likely first. A group is placed at its
     * average chunk for one throw (no single chunk stands out), or at its most likely chunk when the lines cross.
     */
    private static List<Candidate> rank(List<Line> lines, boolean crossing, VillageGrid grid, boolean useGrid,
                                        double limit, double spawnX, double spawnZ) {
        Line first = lines.get(0);
        Line main = first;
        for (Line l : lines) if (l.sigma < main.sigma) main = l;
        double[] cum = expectedCount(grid, useGrid, first.x / 16.0, first.z / 16.0);

        Map<String, Group> groups = new HashMap<>();
        double reach = RANGE * 16.0;
        boolean byX = Math.abs(main.dx) >= Math.abs(main.dz);
        double a0 = byX ? main.x : main.z, a1 = a0 + (byX ? main.dx : main.dz) * reach;
        int lo = (int) Math.floor(Math.min(a0, a1) / 16.0) - 1, hi = (int) Math.floor(Math.max(a0, a1) / 16.0) + 1;
        for (int c = lo; c <= hi; c++) {
            // distance along the main line at this column or row of chunk corners
            double t = ((c * 16.0 + AIM) - a0) / (byX ? main.dx : main.dz);
            if (t < -16 || t > reach + 16) continue;
            double half = 6 * main.sigma * Math.max(t, 0) + 24;
            double mid = byX ? main.z + main.dz * t : main.x + main.dx * t;
            double span = half / Math.abs(byX ? main.dx : main.dz);
            int d0 = (int) Math.floor((mid - span) / 16.0), d1 = (int) Math.floor((mid + span) / 16.0) + 1;
            for (int d = d0; d <= d1; d++) {
                int cx = byX ? c : d, cz = byX ? d : c;
                double dens = density(grid, useGrid, cx, cz);
                if (dens <= 0) continue;
                double tx = cx * 16.0 + AIM, tz = cz * 16.0 + AIM;
                if (limit > 0 && Math.hypot(tx - spawnX, tz - spawnZ) > limit) continue;
                double logL = 0;
                boolean ok = true;
                for (Line l : lines) {
                    double vx = tx - l.x, vz = tz - l.z;
                    double dot = vx * l.dx + vz * l.dz;
                    if (dot <= 0) { ok = false; break; }
                    double ang = Math.atan2(vx * l.dz - vz * l.dx, dot);
                    logL -= ang * ang / (2 * l.sigma * l.sigma);
                }
                if (!ok || logL < -18) continue;
                double dist = Math.hypot(tx - first.x, tz - first.z) / 16.0;
                double w = Math.exp(logL) * survival(cum, dist);
                boolean village = useGrid && grid.village(cx, cz) > 0;
                double wt = w * dens;
                if (wt <= 0) continue;
                String key = !useGrid
                        ? "F" + Math.floorDiv(cx, FLAT_BLOCK) + "," + Math.floorDiv(cz, FLAT_BLOCK)
                        : village
                        ? "V" + grid.cell(cx) + "," + grid.cell(cz)
                        : "S" + Math.floorDiv(cx, VillageGrid.SCATTER_GRID) + "," + Math.floorDiv(cz, VillageGrid.SCATTER_GRID);
                Group g = groups.get(key);
                if (g == null) { g = new Group(village, !useGrid); groups.put(key, g); }
                if (wt > g.bestW) { g.bestW = wt; g.bestX = cx; g.bestZ = cz; }
                g.sum += wt; g.sx += wt * cx; g.sz += wt * cz; g.sxx += wt * cx * (double) cx; g.szz += wt * cz * (double) cz;
            }
        }

        double total = 0;
        for (Group g : groups.values()) total += g.sum;
        List<Candidate> out = new ArrayList<>();
        if (total <= 0) return out;
        List<Group> sorted = new ArrayList<>(groups.values());
        Collections.sort(sorted, (p, q) -> Double.compare(q.sum, p.sum));
        for (Group g : sorted) {
            double share = g.sum / total;
            if (!out.isEmpty() && (share < MIN_SHARE || out.size() >= MAX_LISTED)) break;
            double mx = g.sx / g.sum, mz = g.sz / g.sum;
            double var = Math.max(0, g.sxx / g.sum - mx * mx) + Math.max(0, g.szz / g.sum - mz * mz);
            int px = crossing ? g.bestX : (int) Math.round(mx), pz = crossing ? g.bestZ : (int) Math.round(mz);
            out.add(new Candidate(px, pz, share, 16 * Math.sqrt(var), g.village, g.anywhere));
        }
        return out;
    }

    // ---- solve -----------------------------------------------------------------------------------------------

    /** inputs: one {A, B} text pair per throw; blank pairs are skipped. One throw is enough. */
    public static Result solve(List<String[]> inputs) {
        return solve(inputs, new Options(false, false, true, ""));
    }

    public static Result solve(List<String[]> inputs, Options options) {
        final boolean useGrid = options.useGrid();
        final VillageGrid grid = options.grid();
        List<Line> lines = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        boolean whole = true;

        for (int i = 0; i < inputs.size() && i < NAMES.length; i++) {
            String[] names = NAMES[i];
            Optional<Point> a = parse(inputs.get(i)[0]);
            Optional<Point> b = parse(inputs.get(i)[1]);
            if (!a.isPresent() && !b.isPresent()) continue;
            if (!a.isPresent() || !b.isPresent()) {
                notes.add("Throw " + (i + 1) + ": enter both " + names[0] + " and " + names[1] + ".");
                continue;
            }
            double dx = b.get().x - a.get().x;
            double dz = b.get().z - a.get().z;
            double len = Math.hypot(dx, dz);
            if (len < 1) {
                notes.add("Throw " + (i + 1) + ": " + names[0] + " and " + names[1]
                        + " are less than 1 block apart, so there is no direction to measure.");
                continue;
            }
            if (!a.get().whole || !b.get().whole) whole = false;
            double eps = (a.get().whole || b.get().whole) ? EPS_WHOLE : EPS_DECIMAL;
            double sigma = Math.max(MIN_SIGMA, eps * Math.sqrt(2) / len);
            lines.add(new Line(i, names[0], a.get().x, a.get().z, dx / len, dz / len, len, sigma));
            if (len < 6) {
                notes.add(String.format("Throw %d: only %.1f blocks between %s and %s, so the direction is rough. "
                        + "The eye flies about 12 blocks, so stand directly under it.", i + 1, len, names[0], names[1]));
            }
        }

        List<Candidate> none = new ArrayList<>();
        if (lines.isEmpty()) {
            return new Result(Status.NEED_MORE, lines, notes, none, false, 0, 0, 0, false, null, 0, 0, whole);
        }

        // Raw crossing: least squares, minimising the summed squared distance to every line.
        boolean hasPoint = false;
        boolean behind = false;
        double x = 0, z = 0, rms = 0;
        if (lines.size() >= 2) {
            double a11 = 0, a12 = 0, a22 = 0, r1 = 0, r2 = 0;
            for (Line l : lines) {
                double m11 = 1 - l.dx * l.dx;
                double m12 = -l.dx * l.dz;
                double m22 = 1 - l.dz * l.dz;
                a11 += m11; a12 += m12; a22 += m22;
                r1 += m11 * l.x + m12 * l.z;
                r2 += m12 * l.x + m22 * l.z;
            }
            double det = a11 * a22 - a12 * a12;
            // For two lines det = sin^2(angle between them); under ~1 degree they act like one throw.
            if (det < 3e-4) {
                notes.add("The throws are almost parallel, so they act like one throw. "
                        + "Throw again from a spot further to the side to pin it down.");
            } else {
                hasPoint = true;
                x = (a22 * r1 - a12 * r2) / det;
                z = (a11 * r2 - a12 * r1) / det;
                double sq = 0;
                for (Line l : lines) {
                    if ((x - l.x) * l.dx + (z - l.z) * l.dz < 0) behind = true;
                    double perp = (x - l.x) * l.dz - (z - l.z) * l.dx;
                    sq += perp * perp;
                }
                rms = Math.sqrt(sq / lines.size());
            }
        }

        // Ranked seeds keep the stronghold within a set distance of spawn.
        double limit = options.ranked ? RANKED_LIMIT : 0, spawnX = 0, spawnZ = 0;
        if (limit > 0) {
            Optional<Point> sp = parse(options.spawn);
            if (sp.isPresent()) { spawnX = sp.get().x; spawnZ = sp.get().z; }
            else limit += SPAWN_SLACK;
        }
        List<Candidate> cands;
        if (!useGrid && hasPoint) {
            // No village grid and the lines cross: plain triangulation, the crossing snapped to the nearest chunk.
            Snap raw = snap(x, z);
            cands = new ArrayList<>();
            cands.add(new Candidate(raw.chunkX, raw.chunkZ, 1.0, 0, false, true));
        } else {
            cands = rank(lines, hasPoint, grid, useGrid, limit, spawnX, spawnZ);
        }
        if (cands.isEmpty() && limit > 0) {
            cands = rank(lines, hasPoint, grid, useGrid, 0, 0, 0);
            if (!cands.isEmpty()) notes.add("Nothing that lines up is within the spawn limit, so the spawn limit was ignored. Check the spawn and your throws.");
        }
        Line last = lines.get(lines.size() - 1);
        Snap snap;
        if (!cands.isEmpty()) {
            Candidate best = cands.get(0);
            double offset;
            if (hasPoint) {
                offset = Math.hypot(x - best.chunkX * 16.0, z - best.chunkZ * 16.0);
            } else {
                Line f = lines.get(0);
                offset = Math.abs((best.chunkX * 16.0 - f.x) * f.dz - (best.chunkZ * 16.0 - f.z) * f.dx);
            }
            snap = new Snap(best.chunkX, best.chunkZ, best.stairX, best.stairZ, offset);
        } else if (hasPoint) {
            snap = snap(x, z);
            notes.add("That does not line up with any place a stronghold can generate, so this is just the nearest chunk to where the lines cross.");
        } else {
            return new Result(Status.NO_MATCH, lines, notes, none, false, 0, 0, 0, false, null, 0, 0, whole);
        }

        // Rough error across the line: each coordinate is off a little, and that is worse the further you are.
        double error = 0;
        for (Line l : lines) {
            double dist = Math.hypot(snap.stairX - l.x, snap.stairZ - l.z);
            error = Math.max(error, dist * l.sigma);
        }
        double distance = Math.hypot(snap.stairX - last.x, snap.stairZ - last.z);
        return new Result(Status.OK, lines, notes, cands, hasPoint, x, z, rms, behind, snap, error, distance, whole);
    }
}
