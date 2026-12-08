package com.astranautics.physics;

public class AtmosphereHelper {
    // 高度 1500 で宇宙（真空開始）
    private static final double SPACE_ALTITUDE = 1500.0;
    private static final double SEA_LEVEL_DENSITY = 1.225; // kg/m3（近似）
    private static final double SCALE_HEIGHT = 300.0; // スケールハイト（指数関数減衰）
    private static final double EARTH_RADIUS = 6371000.0; // 地球半径（近似）
    private static final double G0 = 9.8; // 地上重力

    // 大気密度（指数関数減衰）
    public static double getDensity(double altitude) {
        if (altitude >= SPACE_ALTITUDE) {
            return 0.0; // 真空
        }
        // rho = rho0 * exp(-y / H)
        return SEA_LEVEL_DENSITY * Math.exp(-altitude / SCALE_HEIGHT);
    }

    // 重力（逆二乗）
    public static double getGravity(double altitude) {
        // g = g0 * (R / (R + y))²
        return G0 * Math.pow(EARTH_RADIUS / (EARTH_RADIUS + altitude), 2);
    }

    // 高度レイヤー（イメージ）
    public static String getLayer(double altitude) {
        if (altitude >= SPACE_ALTITUDE) {
            return "宇宙（真空）";
        } else if (altitude >= 1000) {
            return "遷移層（ほぼ真空）";
        } else if (altitude >= 500) {
            return "薄い大気";
        } else {
            return "濃い大気";
        }
    }
}
