package com.aetheria.buildernature;

/** Ruido de valor 3D (suave) para mezclas y terreno natural. */
public final class Noise {
    private Noise() {
    }

    private static double hash(int x, int y, int z, long seed) {
        long h = x * 374761393L + y * 668265263L + z * 2147483647L + seed * 1274126177L;
        h = (h ^ (h >>> 13)) * 1274126177L;
        h ^= h >>> 16;
        return (h & 0xffffff) / (double) 0x1000000;
    }

    private static double s(double t) {
        return t * t * (3 - 2 * t);
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    public static double value(double x, double y, double z, long seed) {
        int xi = (int) Math.floor(x), yi = (int) Math.floor(y), zi = (int) Math.floor(z);
        double fx = s(x - xi), fy = s(y - yi), fz = s(z - zi);
        double c00 = lerp(hash(xi, yi, zi, seed), hash(xi + 1, yi, zi, seed), fx);
        double c10 = lerp(hash(xi, yi + 1, zi, seed), hash(xi + 1, yi + 1, zi, seed), fx);
        double c01 = lerp(hash(xi, yi, zi + 1, seed), hash(xi + 1, yi, zi + 1, seed), fx);
        double c11 = lerp(hash(xi, yi + 1, zi + 1, seed), hash(xi + 1, yi + 1, zi + 1, seed), fx);
        return lerp(lerp(c00, c10, fy), lerp(c01, c11, fy), fz);
    }

    /** 0..1, varias octavas. */
    public static double fbm(double x, double y, double z, long seed) {
        double v = 0, a = 0.5, f = 1, n = 0;
        for (int i = 0; i < 3; i++) {
            v += a * value(x * f, y * f, z * f, seed + i * 31L);
            n += a;
            a *= 0.5;
            f *= 2;
        }
        return v / n;
    }
}
