package dev.pitufos.client.modules.DrDonut;

/**
 * Finds where a player probably stays. Every scanned chunk gives its heat to all chunks within the server's
 * simulation distance, because whoever kept it ticking stood that close. The best spots are the peaks of the sum.
 * Grids are square, {@code side} chunks wide, indexed {@code x * side + z}.
 */
final class AreaHeat {
    private AreaHeat() {}

    /** Heat at the middle of each peak, 0 everywhere else. A vetoed chunk rules out everything within reach of it. */
    static int[] peaks(int side, int reach, int[] heat, boolean[] veto, boolean[] scanned, boolean[] hidden, int threshold) {
        int[] heatSum = sums(side, i -> heat[i]), vetoSum = sums(side, i -> veto[i] ? 1 : 0), seenSum = sums(side, i -> scanned[i] ? 1 : 0);
        int[] field = new int[side * side];
        for (int x = 0; x < side; x++) for (int z = 0; z < side; z++) {
            int i = x * side + z;
            // needs three scanned neighbours, so the edge of the loaded world does not count as a peak
            if (scanned[i] && around(vetoSum, side, x, z, reach) == 0 && around(seenSum, side, x, z, 1) > 3)
                field[i] = around(heatSum, side, x, z, reach);
        }
        int[] out = new int[side * side], stack = new int[side * side], group = new int[side * side];
        boolean[] done = new boolean[side * side];
        for (int start = 0; start < field.length; start++) {
            int value = field[start];
            if (value == 0 || done[start]) continue;
            // neighbours with the same heat are one find: report only the chunk nearest their middle
            int top = 0, size = 0;
            long sx = 0, sz = 0;
            boolean strong = false, peak = true;
            stack[top++] = start;
            done[start] = true;
            while (top > 0) {
                int i = stack[--top], x = i / side, z = i % side;
                group[size++] = i;
                sx += x;
                sz += z;
                strong |= value >= (hidden[i] ? 1 : threshold);
                peak = peak && highest(field, side, x, z, reach);
                for (int d = 0; d < 4; d++) {
                    int nx = x + (d == 0 ? 1 : d == 1 ? -1 : 0), nz = z + (d == 2 ? 1 : d == 3 ? -1 : 0);
                    if (nx < 0 || nz < 0 || nx >= side || nz >= side) continue;
                    int n = nx * side + nz;
                    if (done[n] || field[n] != value) continue;
                    done[n] = true;
                    stack[top++] = n;
                }
            }
            if (!strong || !peak) continue;
            int best = start;
            double bestDistance = Double.POSITIVE_INFINITY;
            for (int k = 0; k < size; k++) {
                double dx = group[k] / side - (double) sx / size, dz = group[k] % side - (double) sz / size;
                if (dx * dx + dz * dz < bestDistance) { bestDistance = dx * dx + dz * dz; best = group[k]; }
            }
            out[best] = value;
        }
        return out;
    }

    private static boolean highest(int[] field, int side, int x, int z, int reach) {
        int value = field[x * side + z];
        for (int nx = Math.max(0, x - reach); nx <= Math.min(side - 1, x + reach); nx++)
            for (int nz = Math.max(0, z - reach); nz <= Math.min(side - 1, z + reach); nz++)
                if (field[nx * side + nz] > value) return false;
        return true;
    }

    /** Summed-area table: any square around a chunk then costs four reads. */
    static int[] sums(int side, java.util.function.IntUnaryOperator value) {
        int w = side + 1;
        int[] sum = new int[w * w];
        for (int x = 0; x < side; x++) for (int z = 0; z < side; z++)
            sum[(x + 1) * w + z + 1] = value.applyAsInt(x * side + z) + sum[x * w + z + 1] + sum[(x + 1) * w + z] - sum[x * w + z];
        return sum;
    }

    static int around(int[] sum, int side, int x, int z, int reach) {
        int w = side + 1, x0 = Math.max(0, x - reach), z0 = Math.max(0, z - reach);
        int x1 = Math.min(side, x + reach + 1), z1 = Math.min(side, z + reach + 1);
        return sum[x1 * w + z1] - sum[x0 * w + z1] - sum[x1 * w + z0] + sum[x0 * w + z0];
    }
}
