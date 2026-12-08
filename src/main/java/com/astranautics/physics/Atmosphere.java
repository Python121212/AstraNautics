package com.astranautics.physics;

/**
 * 大気モデル（SI 単位）。
 *
 * <p>指数大気: {@code rho(h) = rho0 * exp(-h / H)}。
 * 揚力・推力・抗力・再突入加熱・真空判定はすべてここから導かれる
 * （docs/DESIGN.md §3.2）。</p>
 */
public final class Atmosphere {

    /** 海面の空気密度 [kg/m^3] */
    public static final double SEA_LEVEL_DENSITY = 1.225;
    /** スケールハイト [m]（地球: 約 8.5 km） */
    public static final double SCALE_HEIGHT = 8500.0;
    /** 惑星半径 [m]（地球） */
    public static final double PLANET_RADIUS = 6_371_000.0;
    /** 地表重力 [m/s^2] */
    public static final double SURFACE_GRAVITY = 9.80665;
    /** これ以下の密度は真空とみなす [kg/m^3] */
    public static final double VACUUM_THRESHOLD = 1.0e-6;
    /** Phase 0 における海面の Y 座標（バニラの海面） */
    public static final double SEA_LEVEL_Y = 64.0;

    private Atmosphere() {
    }

    /** 高度 [m] における空気密度 [kg/m^3]。 */
    public static double density(double altitude) {
        if (altitude <= 0.0) {
            return SEA_LEVEL_DENSITY;
        }
        return SEA_LEVEL_DENSITY * Math.exp(-altitude / SCALE_HEIGHT);
    }

    /** 高度 [m] における重力加速度 [m/s^2]（逆二乗則）。 */
    public static double gravity(double altitude) {
        double r = Math.max(PLANET_RADIUS + altitude, 1.0);
        double ratio = PLANET_RADIUS / r;
        return SURFACE_GRAVITY * ratio * ratio;
    }

    /** 真空かどうか。 */
    public static boolean isVacuum(double altitude) {
        return density(altitude) < VACUUM_THRESHOLD;
    }

    /** 抗力 [N] = 0.5 * rho * v^2 * Cd * A。 */
    public static double dragForce(double density, double speed, double area, double cd) {
        return 0.5 * density * speed * speed * area * cd;
    }

    /** 動圧 [Pa] = 0.5 * rho * v^2（再突入加熱の指標）。 */
    public static double dynamicPressure(double density, double speed) {
        return 0.5 * density * speed * speed;
    }
}
