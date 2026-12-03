package com.astranautics.config;

import net.minecraftforge.common.ForgeConfigSpec;

/**
 * Common config, written to {@code config/astranautics-common.toml}.
 */
public final class AstraConfig {
    public static final ForgeConfigSpec SPEC;

    // Assembly (the physics switch detaches the connected structure)
    public static final ForgeConfigSpec.IntValue ASSEMBLY_RADIUS;
    public static final ForgeConfigSpec.IntValue MAX_BLOCKS;

    // Client rendering
    public static final ForgeConfigSpec.BooleanValue MESH_HULLS;
    public static final ForgeConfigSpec.IntValue HULL_RENDER_DISTANCE;

    // Interaction
    public static final ForgeConfigSpec.DoubleValue PUNCH_SPEED;

    // Rigid body solver
    public static final ForgeConfigSpec.DoubleValue GRAVITY;
    public static final ForgeConfigSpec.IntValue SUBSTEPS;
    public static final ForgeConfigSpec.DoubleValue FRICTION;
    public static final ForgeConfigSpec.DoubleValue RESTITUTION;
    public static final ForgeConfigSpec.DoubleValue LINEAR_DAMPING;
    public static final ForgeConfigSpec.DoubleValue ANGULAR_DAMPING;
    public static final ForgeConfigSpec.IntValue SOLVER_ITERATIONS;

    // Sleeping (idle ships are skipped entirely)
    public static final ForgeConfigSpec.DoubleValue SLEEP_LINEAR_THRESHOLD;
    public static final ForgeConfigSpec.DoubleValue SLEEP_ANGULAR_THRESHOLD;
    public static final ForgeConfigSpec.IntValue SLEEP_TICKS;

    // Hull splitting
    /** Small velocity nudge given to each half when one hull splits into several. */
    public static final ForgeConfigSpec.DoubleValue HULL_SPLIT_PUSH;

    // Collision layers
    public static final ForgeConfigSpec.BooleanValue ENABLE_SHIP_COLLISIONS;
    public static final ForgeConfigSpec.BooleanValue ENABLE_ENTITY_COLLISIONS;

    // Aerodynamics (lift, thrust, buoyancy, drag)
    public static final ForgeConfigSpec.BooleanValue ENABLE_AERODYNAMICS;
    public static final ForgeConfigSpec.DoubleValue BALLOON_LIFT;
    public static final ForgeConfigSpec.BooleanValue BALLOON_BURNER;
    public static final ForgeConfigSpec.DoubleValue BURNER_MAX_VOLUME;
    public static final ForgeConfigSpec.DoubleValue HOT_AIR_FILL_RATE;
    public static final ForgeConfigSpec.DoubleValue HOT_AIR_COOL_RATE;
    public static final ForgeConfigSpec.BooleanValue BALLOON_AIRTIGHT;
    public static final ForgeConfigSpec.DoubleValue BALLOON_LIFT_PER_VOLUME;
    public static final ForgeConfigSpec.DoubleValue PROPELLER_THRUST;
    public static final ForgeConfigSpec.DoubleValue AIR_DRAG;
    public static final ForgeConfigSpec.DoubleValue AIR_PRESSURE_FALLOFF;
    public static final ForgeConfigSpec.DoubleValue PROPELLER_AIRFLOW;
    public static final ForgeConfigSpec.DoubleValue BALLOON_DRAG;
    public static final ForgeConfigSpec.BooleanValue PROPELLER_TORQUE;

    public static final ForgeConfigSpec.BooleanValue ENABLE_ENGINES;
    public static final ForgeConfigSpec.DoubleValue ENGINE_RPM_PER_THROTTLE;
    public static final ForgeConfigSpec.DoubleValue ENGINE_RESPONSE;
    public static final ForgeConfigSpec.DoubleValue ENGINE_FLYWHEEL_RESPONSE;
    public static final ForgeConfigSpec.DoubleValue ENGINE_THRUST_BOOST;

    public static final ForgeConfigSpec.BooleanValue ENABLE_ROTATORS;
    public static final ForgeConfigSpec.DoubleValue ROTATOR_SPEED;
    /** Rotators also act as wings once air flows over them. */
    public static final ForgeConfigSpec.BooleanValue ENABLE_WINGS;
    public static final ForgeConfigSpec.DoubleValue WING_LIFT;
    public static final ForgeConfigSpec.DoubleValue WING_DRAG;
    public static final ForgeConfigSpec.DoubleValue WING_TRIM_LIMIT;
    public static final ForgeConfigSpec.DoubleValue WING_TRIM_RATE;
    public static final ForgeConfigSpec.DoubleValue ROTATOR_SNAP_SPEED;
    public static final ForgeConfigSpec.DoubleValue MASS_SCALE;

    public static final ForgeConfigSpec.DoubleValue HOOK_MAX_MASS;
    public static final ForgeConfigSpec.DoubleValue HOOK_STIFFNESS;
    public static final ForgeConfigSpec.DoubleValue HOOK_MAX_SPEED;
    public static final ForgeConfigSpec.DoubleValue HOOK_RANGE;
    public static final ForgeConfigSpec.DoubleValue HOOK_DISTANCE;
    public static final ForgeConfigSpec.DoubleValue WATER_DENSITY;
    public static final ForgeConfigSpec.DoubleValue WATER_DRAG;
    public static final ForgeConfigSpec.DoubleValue WATER_RIGHTING;
    public static final ForgeConfigSpec.DoubleValue CAVITY_BUOYANCY;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();

        builder.comment("Rigid body physics simulation").push("physics");
        ASSEMBLY_RADIUS = builder
                .comment("Radius (in blocks) around the physics switch that is scanned for the ship structure.",
                        "Anything of the build further than this from the switch stays in the world: a",
                        "long ship with the switch at one end needs a radius as long as the ship.")
                .defineInRange("assemblyRadius", 24, 1, 64);
        MAX_BLOCKS = builder
                .comment("Maximum number of blocks a single ship may contain.",
                        "Blocks past this stay in the world too. Bigger hulls cost more per tick,",
                        "so raise this only as far as your device can carry.")
                .defineInRange("maxBlocks", 1024, 1, 4096);
        PUNCH_SPEED = builder
                .comment("How fast (blocks/second) a punch can push a ship. Heavier ships move less.")
                .defineInRange("punchSpeed", 2.5D, 0.0D, 20.0D);
        GRAVITY = builder
                .comment("Gravity in blocks/second^2 (vanilla feels like ~32).")
                .defineInRange("gravity", 32.0D, 0.0D, 200.0D);
        SUBSTEPS = builder
                .comment("Physics substeps per game tick. Higher = more accurate and more expensive.")
                .defineInRange("substeps", 2, 1, 8);
        FRICTION = builder
                .comment("Coulomb friction coefficient between ships and the world.")
                .defineInRange("friction", 0.6D, 0.0D, 2.0D);
        RESTITUTION = builder
                .comment("Bounciness (0 = no bounce, 1 = perfectly elastic).")
                .defineInRange("restitution", 0.05D, 0.0D, 1.0D);
        LINEAR_DAMPING = builder
                .comment("Per-tick linear damping factor applied to velocity.")
                .defineInRange("linearDamping", 0.999D, 0.5D, 1.0D);
        ANGULAR_DAMPING = builder
                .comment("Per-tick angular damping factor applied to angular velocity.")
                .defineInRange("angularDamping", 0.995D, 0.5D, 1.0D);
        SOLVER_ITERATIONS = builder
                .comment("Solver iterations per substep. Lower is cheaper; impulses are warm started between steps.")
                .defineInRange("solverIterations", 4, 1, 16);
        MASS_SCALE = builder
                .comment("Multiplier on every block's density (see BlockMasses). Raise it to make ships",
                        "heavier across the board without changing the ratios between blocks.")
                .defineInRange("massScale", 0.55D, 0.01D, 20.0D);
        builder.pop();

        builder.comment("Sleeping: settled ships skip physics entirely until something wakes them").push("sleeping");
        SLEEP_LINEAR_THRESHOLD = builder
                .comment("Linear speed (blocks/second) below which a ship counts as idle.")
                .defineInRange("linearThreshold", 0.05D, 0.0D, 1.0D);
        SLEEP_ANGULAR_THRESHOLD = builder
                .comment("Angular speed (radians/second) below which a ship counts as idle.")
                .defineInRange("angularThreshold", 0.05D, 0.0D, 1.0D);
        SLEEP_TICKS = builder
                .comment("Consecutive idle ticks before a ship falls asleep.")
                .defineInRange("idleTicks", 40, 1, 400);
        builder.pop();

        builder.comment("Hull splitting: a hull is one body only while its blocks stay connected")
                .push("hull");
        HULL_SPLIT_PUSH = builder
                .comment("How hard the halves are nudged apart (blocks/second) when one hull splits",
                        "into several. Purely cosmetic: it makes the split visible instead of the",
                        "pieces looking like they are sharing a body. Set 0 for a silent split.")
                .defineInRange("splitPush", 0.05D, 0.0D, 2.0D);
        builder.pop();

        builder.comment("Collision layers").push("collisions");
        ENABLE_SHIP_COLLISIONS = builder
                .comment("Ships collide with each other.")
                .define("shipVsShip", true);
        ENABLE_ENTITY_COLLISIONS = builder
                .comment("Entities are pushed out of ships and can stand on them.")
                .define("shipVsEntity", true);
        builder.pop();

        builder.comment("Aerodynamics: balloon lift, propeller thrust, water buoyancy and drag")
                .push("aerodynamics");
        ENABLE_AERODYNAMICS = builder
                .comment("Master switch for lift, thrust, buoyancy and drag.")
                .define("enabled", true);
        BALLOON_AIRTIGHT = builder
                .comment("Balloons are shells, like Create: Aeronautics: what lifts is the air",
                        "sealed inside them, so the envelope has to close. A balloon with a hole",
                        "in it lifts nothing. Set this to false to go back to the old",
                        "one-block-one-lift model (balloonLift).")
                .define("balloonAirtight", true);
        BALLOON_LIFT = builder
                .comment("Legacy: mass units one balloon BLOCK holds up, used only when",
                        "balloonAirtight is false.")
                .defineInRange("balloonLift", 1.5D, 0.0D, 100.0D);
        BALLOON_BURNER = builder
                .comment("A balloon only lifts the hot air a burner has put into it, like",
                        "Create: Aeronautics: an envelope on its own is a bag of cold air.",
                        "Power a hot air burner (or several) and the envelopes fill up.",
                        "Set this to false to treat every envelope as full, which is how",
                        "balloons behaved before burners existed.")
                .define("balloonBurner", true);
        BURNER_MAX_VOLUME = builder
                .comment("Largest volume one hot air burner can fill, in cubic metres.",
                        "Create: Aeronautics allows 5 to 500 on the burner's own panel; this is",
                        "the default, and the volume actually filled scales with the redstone",
                        "signal strength: at 500 m3 a signal of 1 already fills a 25 m3",
                        "balloon, exactly like theirs.")
                .defineInRange("burnerMaxVolume", 500.0D, 5.0D, 500.0D);
        HOT_AIR_FILL_RATE = builder
                .comment("Cubic metres of hot air a burner adds per second (per burner: two",
                        "burners heat twice as fast, as in Create: Aeronautics).")
                .defineInRange("hotAirFillRate", 40.0D, 0.0D, 1000.0D);
        HOT_AIR_COOL_RATE = builder
                .comment("Cubic metres of hot air a balloon loses per second once the burners",
                        "stop. Slower than heating, so a balloon coasts before it sinks.")
                .defineInRange("hotAirCoolRate", 10.0D, 0.0D, 1000.0D);
        BALLOON_LIFT_PER_VOLUME = builder
                .comment("Mass units one cubic metre of sealed hot air holds up at sea level.",
                        "A 5x5x5 envelope holds 27 m3, which lifts 54 mass units - about 45",
                        "planks, or 44 blocks of stone once the shell's own weight is paid.")
                .defineInRange("balloonLiftPerVolume", 2.0D, 0.0D, 100.0D);
        PROPELLER_THRUST = builder
                .comment("Push of one powered propeller, in mass units * blocks/second^2.",
                        "Two propellers at 80 accelerate a 30 unit hull at roughly 5 blocks/s^2.")
                .defineInRange("propellerThrust", 80.0D, 0.0D, 10000.0D);
        AIR_DRAG = builder
                .comment("Air drag coefficient (F = -k * area * speed^2). Bigger = lower top speed.")
                .defineInRange("airDrag", 0.01D, 0.0D, 1.0D);
        AIR_PRESSURE_FALLOFF = builder
                .comment("Air pressure falls as e^(-falloff * (y - 63)), like Create: Aeronautics.",
                        "Lift, thrust and drag all scale with pressure, so a ship settles at the",
                        "altitude where its lift equals its weight and cannot climb past the point",
                        "where there is no lift left. 0 disables the altitude effect.")
                .defineInRange("pressureFalloff", 0.004D, 0.0D, 0.05D);
        PROPELLER_AIRFLOW = builder
                .comment("Speed (blocks/second) at which a propeller stops pushing: thrust falls",
                        "linearly to zero there, which sets the ship's top speed.")
                .defineInRange("propellerAirflow", 24.0D, 1.0D, 200.0D);
        BALLOON_DRAG = builder
                .comment("Drag per balloon block per block/second (Aeronautics uses 0.33).",
                        "Bulky envelopes are why a big balloon ship is slow.")
                .defineInRange("balloonDrag", 0.33D, 0.0D, 10.0D);
        PROPELLER_TORQUE = builder
                .comment("Apply propeller thrust off-centre so engines also turn the hull.",
                        "Off by default: Create: Aeronautics exempts propellers from torque so",
                        "aircraft do not roll from their own engines.")
                .define("propellerTorque", false);
        WATER_DENSITY = builder
                .comment("Mass of one block of displaced water. Buoyancy = displaced * density.",
                        "Sealed air inside the hull counts as displaced volume too.")
                .defineInRange("waterDensity", 1.0D, 0.0D, 100.0D);
        WATER_DRAG = builder
                .comment("Extra linear damping while the hull is under water.",
                        "Vertical motion (heave) is damped 2.5x harder: that is the axis that bobs.")
                .defineInRange("waterDrag", 3.0D, 0.0D, 50.0D);
        CAVITY_BUOYANCY = builder
                .comment("How much the air sealed inside a hull pushes it up (hollow ships float).",
                        "The cavity counts as displaced water as soon as the waterline is inside",
                        "the hull. Create: Aeronautics does not count hollow space, so 0 is the",
                        "faithful setting; 1.0 makes a cabin hold its ship up.")
                .defineInRange("cavityBuoyancy", 1.0D, 0.0D, 4.0D);
        WATER_RIGHTING = builder
                .comment("How strongly the water turns a floating hull upright (per second).",
                        "0 (default) is Create: Aeronautics' behaviour: the hull tilts as its",
                        "buoyancy says and is not straightened. Raise it (1.0-2.0) for a boat",
                        "that always comes back to level.")
                .defineInRange("waterRighting", 0.0D, 0.0D, 20.0D);
        builder.pop();

        builder.push("hook");
        HOOK_MAX_MASS = builder
                .comment("Heaviest hull a hook block can lift.")
                .defineInRange("maxMass", 120.0D, 0.1D, 100000.0D);
        HOOK_STIFFNESS = builder
                .comment("How hard the hook pulls. Higher = the hull follows you more tightly.")
                .defineInRange("stiffness", 6.0D, 0.5D, 60.0D);
        HOOK_MAX_SPEED = builder
                .comment("Speed limit while carried, in blocks per second.")
                .defineInRange("maxSpeed", 14.0D, 0.5D, 100.0D);
        HOOK_RANGE = builder
                .comment("Distance at which a carried hull slips off the hook.")
                .defineInRange("range", 9.0D, 1.0D, 64.0D);
        HOOK_DISTANCE = builder
                .comment("How far in front of the player a carried hull hangs.")
                .defineInRange("distance", 3.5D, 1.0D, 16.0D);
        builder.pop();

        builder.push("engines");
        ENABLE_ENGINES = builder
                .comment("Steam engines, shafts, gears and flywheels: a drivetrain boosts the",
                        "propellers it is connected to. Turn this off to have propellers work",
                        "on their own base thrust only.")
                .define("enabled", true);
        ENGINE_RPM_PER_THROTTLE = builder
                .comment("RPM per throttle notch. Throttle 4 (the maximum) is 4x this value.")
                .defineInRange("rpmPerThrottle", 32.0D, 1.0D, 1000.0D);
        ENGINE_RESPONSE = builder
                .comment("Seconds an engine takes to reach a new throttle setting.")
                .defineInRange("response", 0.35D, 0.0D, 10.0D);
        ENGINE_FLYWHEEL_RESPONSE = builder
                .comment("Extra seconds of response per flywheel on the drivetrain.")
                .defineInRange("flywheelResponse", 0.45D, 0.0D, 10.0D);
        ENGINE_THRUST_BOOST = builder
                .comment("Extra thrust a propeller gets at full RPM, as a multiple of its base",
                        "thrust (2.0 = up to three times as much).")
                .defineInRange("thrustBoost", 2.0D, 0.0D, 20.0D);
        builder.pop();

        builder.push("rotators");
        ENABLE_ROTATORS = builder
                .comment("Yaw / pitch rotator blocks: while one sees a redstone signal, the hull",
                        "turns towards the angle its dial was set to.")
                .define("enabled", true);
        ROTATOR_SPEED = builder
                .comment("Turning speed in degrees per second.")
                .defineInRange("speed", 90.0D, 1.0D, 1440.0D);
        ROTATOR_SNAP_SPEED = builder
                .comment("Below this speed (blocks/second) a powered rotator turns the hull to",
                        "its dial angle like a turntable, which is how you aim a parked ship.",
                        "Faster than this the dial is the wing's hinge angle instead, and the",
                        "air decides where the hull ends up.")
                .defineInRange("snapSpeed", 1.5D, 0.0D, 100.0D);
        builder.pop();

        builder.push("wings");
        ENABLE_WINGS = builder
                .comment("Rotator blocks are wings, like Create: Aeronautics' symmetric sails:",
                        "a flat panel at zero angle of attack lifts nothing, tilt it and the air",
                        "pushes on it. Turn this off to get the old pure-turntable rotators.")
                .define("enabled", true);
        WING_LIFT = builder
                .comment("Force across the flow per rotator per unit of dynamic pressure",
                        "(pressure * speed^2). One block holds about 36 mass units at 20 m/s",
                        "and 81 at 30 m/s, so a heavy hull needs more wings or more speed.")
                .defineInRange("lift", 2.9D, 0.0D, 60.0D);
        WING_DRAG = builder
                .comment("Force along the flow per rotator per unit of dynamic pressure. This is",
                        "what a panel broadside to the airflow costs.")
                .defineInRange("drag", 0.15D, 0.0D, 20.0D);
        WING_TRIM_LIMIT = builder
                .comment("How far the rider's keys may turn a dial away from where it was set,",
                        "in degrees. The dial is the panel's hinge angle, so this is the",
                        "elevator / rudder throw available from the keyboard.")
                .defineInRange("trimLimit", 45.0D, 0.0D, 180.0D);
        WING_TRIM_RATE = builder
                .comment("Dial change per tick while a steering key is held, in degrees.")
                .defineInRange("trimRate", 1.5D, 0.05D, 30.0D);
        builder.pop();

        builder.comment("Client rendering").push("client");
        MESH_HULLS = builder
                .comment("Experimental: bake each hull into graphics buffers instead of drawing it",
                        "block by block. On some devices the baked hulls come out black, so this is",
                        "off by default and the hull is drawn block by block, which is always right.",
                        "Turn it on to try it; the renderer falls back on its own if it fails.")
                .define("meshHulls", false);
        HULL_RENDER_DISTANCE = builder
                .comment("Hulls further away than this (in blocks) are not drawn at all. Ships cost",
                        "per frame in proportion to their blocks, so on a weak device lowering",
                        "this is the cheapest way to get frames back. 0 draws every hull.")
                .defineInRange("hullRenderDistance", 96, 0, 512);
        builder.pop();

        SPEC = builder.build();
    }

    private AstraConfig() {
    }

}
