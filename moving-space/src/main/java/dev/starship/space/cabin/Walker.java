package dev.starship.space.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Point;
import dev.starship.space.cabin.Deck.Axis;

/** Deterministic movement in metres per game tick, shared by player prediction and the server. */
public final class Walker {
    public static final double RADIUS = .3, HEIGHT = 1.8, CROUCH_HEIGHT = 1.5;
    public static final int FORWARD = 1, BACK = 2, LEFT = 4, RIGHT = 8, JUMP = 16, SNEAK = 32, SPRINT = 64;
    public static final int KEYS = FORWARD | BACK | LEFT | RIGHT | JUMP | SNEAK | SPRINT;
    private static final double MAX_STEP = .6, EPS = 1e-7;
    private static final double AIR_DRAG = .91;
    private final double radius;
    private final boolean item;
    private double x, y, z, vx, vy, vz, size;
    private boolean supported, crouching, sprinting;
    private int jumpDelay;
    private PistonLimit piston;
    private Footing.Sampler surfaces;

    public record State(Point feet, double vx, double vy, double vz, boolean supported,
                        boolean crouching, boolean sprinting, int jumpDelay) {
        public Box playerBounds() {
            return new Box(feet.x() - RADIUS, feet.y(), feet.z() - RADIUS,
                    feet.x() + RADIUS, feet.y() + (crouching ? CROUCH_HEIGHT : HEIGHT), feet.z() + RADIUS);
        }
    }

    public Walker(Point p) { this(p, false, RADIUS, HEIGHT); }
    public static Walker item(Point p) { return cargo(p, .25, .25); }

    public static Walker cargo(Point p, double width, double height) {
        if (!(width > 0 && width <= 2 && height > 0 && height <= 2))
            throw new IllegalArgumentException("Invalid cargo dimensions");
        return new Walker(p, true, width * .5, height);
    }

    private Walker(Point p, boolean item, double radius, double height) {
        this.item = item;
        this.radius = radius;
        size = height;
        x = p.x();
        y = p.y();
        z = p.z();
    }

    public State state() {
        return new State(feet(), vx, vy, vz, supported, crouching, sprinting, jumpDelay);
    }

    public void restore(State state) {
        x = state.feet.x();
        y = state.feet.y();
        z = state.feet.z();
        vx = state.vx;
        vy = state.vy;
        vz = state.vz;
        supported = state.supported;
        crouching = state.crouching;
        sprinting = state.sprinting;
        jumpDelay = state.jumpDelay;
        if (!item) size = crouching ? CROUCH_HEIGHT : HEIGHT;
    }

    public Point feet() { return new Point(x, y, z); }
    public boolean supported() { return supported; }
    public boolean crouching() { return crouching; }
    public boolean sprinting() { return sprinting; }

    public Box bounds() {
        return new Box(x - radius, y, z - radius, x + radius, y + size, z + radius);
    }

    /** Compare the two current poses in deck coordinates. No query of hull size or world position. */
    public boolean overlaps(Walker other) {
        return this != other && !item && !other.item && Math.abs(x - other.x) < radius + other.radius - EPS
                && Math.abs(z - other.z) < radius + other.radius - EPS
                && y < other.y + other.size - EPS && other.y < y + size - EPS;
    }

    /**
     * One symmetric vanilla-style contact per pair. Edges, treads and sneaking are handled by
     * the next regular step. Never translate either player directly or add the ship's velocity.
     */
    public void pushApart(Walker other) {
        if (!overlaps(other)) return;
        double dx = other.x - x, dz = other.z - z;
        double separation = Math.max(Math.abs(dx), Math.abs(dz));
        if (separation < .01f) return;
        // Both bodies are narrower than a block. The long-distance branch of vanilla push is unreachable.
        double scale = .05f / Math.sqrt(separation);
        double ix = dx * scale, iz = dz * scale;
        // Bound impulses from a crowd during a jump. Scale the pair together to conserve momentum.
        double limit = Math.min(room(vx, -ix), room(other.vx, ix));
        limit = Math.min(limit, Math.min(room(vz, -iz), room(other.vz, iz)));
        vx -= ix * limit;
        vz -= iz * limit;
        other.vx += ix * limit;
        other.vz += iz * limit;
    }

    private static double room(double velocity, double impulse) {
        if (Math.abs(velocity + impulse) <= .7 || impulse == 0) return 1;
        return Math.clamp((Math.copySign(.7, impulse) - velocity) / impulse, 0, 1);
    }

    public boolean fits(Deck deck) { return deck.fits(x, y, z, radius, size); }

    private double clip(Deck deck, Axis axis, double distance) {
        return deck.clip(axis, x, y, z, radius, size, distance);
    }

    public boolean onSupport(Deck deck) { return grounded(deck); }

    /** Mechanical motion is separate from walking velocity and from the carrier transform. */
    public void launch(int dx, int dy, int dz) {
        switch (driveAxis(dx, dy, dz)) {
            case X -> vx = dx;
            case Y -> {
                vy = dy;
                if (dy > 0) supported = false;
            }
            case Z -> vz = dz;
            default -> throw new IllegalArgumentException("Invalid impulse");
        }
    }

    public boolean clearance(Deck deck, int dx, int dy, int dz, double distance) {
        return clearance(deck, dx, dy, dz, distance, null);
    }

    public boolean clearance(Deck deck, int dx, int dy, int dz, double distance, Deck.ContactShape contact) {
        var axis = driveAxis(dx, dy, dz);
        if (!(distance >= 0 && Double.isFinite(distance))) throw new IllegalArgumentException("Bad displacement");
        var requested = (dx + dy + dz) * distance;
        return Math.abs(deck.clip(axis, x, y, z, radius, size, requested, contact) - requested) <= EPS;
    }

    public double displace(Deck deck, int dx, int dy, int dz, double distance, long gameTime) {
        return displace(deck, dx, dy, dz, distance, gameTime, null);
    }

    public double displace(Deck deck, int dx, int dy, int dz, double distance, long gameTime,
                           Deck.ContactShape contact) {
        var axis = driveAxis(dx, dy, dz);
        if (!(distance >= 0 && Double.isFinite(distance))) throw new IllegalArgumentException("Bad displacement");
        if (piston == null) piston = new PistonLimit();
        double delta = piston.clip(axis, (dx + dy + dz) * distance, gameTime);
        if (Math.abs(delta) <= 1e-5) return 0;
        double moved = deck.clip(axis, x, y, z, radius, size, delta, contact);
        if (dx != 0) x += moved;
        else if (dy != 0) y += moved;
        else z += moved;
        supported = grounded(deck);
        return moved;
    }

    private static Axis driveAxis(int dx, int dy, int dz) {
        if (Math.abs((long) dx) + Math.abs((long) dy) + Math.abs((long) dz) != 1)
            throw new IllegalArgumentException("Not a unit direction");
        return dx != 0 ? Axis.X : dy != 0 ? Axis.Y : Axis.Z;
    }

    private static final class PistonLimit {
        private long last;
        private final double[] totals = new double[3];

        double clip(Axis axis, double delta, long gameTime) {
            if (last != gameTime) {
                java.util.Arrays.fill(totals, 0);
                last = gameTime;
            }
            int i = axis.ordinal();
            double old = totals[i];
            totals[i] = Math.clamp(old + delta, -.51, .51);
            return totals[i] - old;
        }
    }

    private boolean grounded(Deck deck) {
        return vy <= 0 && (y <= EPS || clip(deck, Axis.Y, -1e-5) > -EPS);
    }

    /**
     * The entity already computed its motion, including gravity and attraction. Supply only
     * the swept deck collision. The result is its velocity with the blocked axes removed.
     */
    public Point moveCargo(Deck deck, Point velocity) {
        if (!item) throw new IllegalStateException("Expected cargo");
        vx = velocity.x();
        vy = velocity.y();
        vz = velocity.z();
        sweep(deck);
        // Crossing the handoff limit is not a collision. Stop the sweep near the ship,
        // but preserve launch velocity for the following tick in world coordinates.
        if (deck.opening() != null && deck.opening().outside(feet()) && velocity.z() < 0)
            vz = velocity.z();
        supported = grounded(deck);
        return new Point(vx, vy, vz);
    }

    private void sweep(Deck deck) {
        double up = clip(deck, Axis.Y, vy);
        y += up;
        if (Math.abs(up - vy) > EPS) vy = 0;
        if (vx != 0 || vz != 0) horizontal(deck);
    }

    /** Optional host callback. Never part of snapshots, never used for cargo. */
    public void surfaces(Footing.Sampler sampler) { surfaces = sampler; }

    private Footing footing(Deck deck) {
        return surfaces == null || item ? Footing.PLAIN : surfaces.sample(deck, x, y, z, supported);
    }

    public void step(Deck deck, int keys, double yaw) {
        if (!Double.isFinite(yaw)) throw new IllegalArgumentException("Bad yaw");
        if (!item && deck.opening() != null && deck.opening().outside(feet())) return;
        if (item) keys = 0;
        supported = grounded(deck);
        // MotionInbox keeps the original edge for floor selection. Neither prediction
        // nor the server should apply an extra jump or duck on a supported lift pad.
        if (!item && supported && (keys & (JUMP | SNEAK)) != 0 && deck.onLift(feet())) keys &= ~(JUMP | SNEAK);
        boolean wasCrouching = crouching;
        double flight = item || surfaces == null ? 0 : surfaces.flyingSpeed();
        if (!item) {
            crouching = (flight <= 0 && (keys & SNEAK) != 0) || (crouching && !deck.fits(x, y, z, radius, HEIGHT));
            size = crouching ? CROUCH_HEIGHT : HEIGHT;
        }
        sprinting = (keys & SPRINT) != 0 && (keys & (FORWARD | BACK)) == FORWARD && !crouching;
        if (flight > 0 && Double.isFinite(flight)) {
            // Flight is a vanilla ability, never a client-provided privilege or velocity.
            double speed = Math.min(.5, flight);
            jumpDelay = 0;
            supported = false;
            steer(keys, yaw, speed * (sprinting ? 2 : 1), 1, 0);
            vy += (bit(keys, JUMP) - bit(keys, SNEAK)) * speed * 3;
            sweep(deck);
            supported = grounded(deck);
            vx = residual(vx * AIR_DRAG);
            vy = residual(vy * .6);
            vz = residual(vz * AIR_DRAG);
            return;
        }
        boolean jumping = (keys & JUMP) != 0;
        if (!jumping) jumpDelay = 0;
        if (jumpDelay > 0) jumpDelay--;
        if (!item) {
            var fluid = deck.fluid(x, y, z, radius, size);
            if (fluid != null) {
                wade(deck, keys, yaw, fluid);
                return;
            }
        }
        var start = footing(deck);
        boolean launch = jumping && supported && jumpDelay == 0 && start.jump() > 0;
        double drag = supported ? start.friction() * AIR_DRAG : AIR_DRAG;
        // The previous pose controls key speed, the current pose controls clearance.
        double acceleration = (supported ? .1 * start.acceleration() : .02) * (sprinting ? 1.3 : 1);
        steer(keys, yaw, acceleration, wasCrouching ? .3 : 1, launch && sprinting ? .2 : 0);
        if (launch) {
            vy = Math.min(1, .42 * start.jump());
            jumpDelay = 10;
            supported = false;
        }
        if (start.climb() != Footing.Climb.NONE) {
            vx = Math.clamp(vx, -.15, .15);
            vz = Math.clamp(vz, -.15, .15);
            vy = Math.max(vy, crouching && start.climb() == Footing.Climb.LADDER ? 0 : -.15);
        }
        double oldX = x, oldY = y, oldZ = z;
        double impact = 0;
        if (!supported) {
            double up = clip(deck, Axis.Y, vy);
            y += up;
            if (Math.abs(up - vy) > EPS) {
                impact = Math.max(0, -vy);
                vy = 0;
            }
            supported = grounded(deck);
        }
        boolean blocked = false;
        if (vx != 0 || vz != 0) {
            if (crouching && supported) trimLedge(deck);
            double forwardX = vx, forwardZ = vz;
            horizontal(deck);
            blocked = vx != forwardX || vz != forwardZ;
        }
        supported = grounded(deck);
        var end = oldX == x && oldY == y && oldZ == z && impact == 0 ? start : footing(deck);
        boolean rebounding = supported && impact > 0 && end.bounce() > 0 && !crouching;
        if (rebounding) vy = impact * end.bounce();
        if (supported && end.sticky() && !crouching && vy < .1) drag *= .4 + vy * .2;
        boolean climbing = (jumping || blocked) && end.climb() != Footing.Climb.NONE;
        if (climbing) vy = .2;
        // Ground drag belongs to the takeoff surface. Speed modifiers belong to the landing surface.
        vx = residual(vx * end.speed() * drag);
        vz = residual(vz * end.speed() * drag);
        if (vx == 0 && vz == 0) sprinting = false;
        vy = supported && !rebounding && !climbing ? 0 : Math.clamp((vy - .08) * .98, -1, 1);
        if (supported && vy > EPS) supported = false;
        else if (supported) vy = 0;
    }

    /** Upright movement. Flow acts in deck coordinates and is replayed by client prediction. */
    private void wade(Deck deck, int keys, double yaw, FluidContact fluid) {
        steer(keys, yaw, .02, 1, 0);
        vx += fluid.x();
        vz += fluid.z();
        vy += fluid.y();
        boolean shallow = fluid.depth() <= .4;
        if ((keys & JUMP) != 0) {
            if (!supported || !shallow) vy += .04;
            else if (jumpDelay == 0) {
                vy = .42;
                jumpDelay = 10;
            }
        }
        if ((keys & SNEAK) != 0) vy -= .04;
        boolean descending = vy <= 0;
        double up = clip(deck, Axis.Y, vy);
        y += up;
        if (Math.abs(up - vy) > EPS) vy = 0;
        supported = grounded(deck);
        double ax = vx, az = vz;
        if (vx != 0 || vz != 0) horizontal(deck);
        boolean blocked = Math.abs(ax - vx) > EPS || Math.abs(az - vz) > EPS;
        double drag = fluid.lava() ? .5 : sprinting ? .9 : .8;
        vx = residual(vx * drag);
        vz = residual(vz * drag);
        vy *= fluid.lava() && !shallow ? .5 : .8;
        if (!sprinting && (!fluid.lava() || shallow))
            vy = descending && Math.abs(vy - .005) < .003 ? -.003 : vy - .005;
        if (fluid.lava()) vy -= .02;
        if (blocked && deck.fits(x + vx, y + .6 - up + vy, z + vz, radius, size)
                && deck.fluid(x + vx, y + .6 - up + vy, z + vz, radius, size) == null) vy = .3;
        supported = grounded(deck);
        if (supported) vy = 0;
    }

    private void steer(int keys, double yaw, double acceleration, double movement, double boost) {
        int side = bit(keys, LEFT) - bit(keys, RIGHT);
        int forward = bit(keys, FORWARD) - bit(keys, BACK);
        if (side == 0 && forward == 0) return;
        double angle = Math.toRadians(yaw);
        double sin = Math.sin(angle), cos = Math.cos(angle);
        double input = .98 * movement;
        if (surfaces != null && surfaces.usingItem()) input *= .2;
        if (side != 0 && forward != 0) input = Math.min(input, Math.sqrt(.5));
        double scale = input * acceleration;
        vx += side * scale * cos - (forward * scale + boost) * sin;
        vz += side * scale * sin + (forward * scale + boost) * cos;
    }

    // The crew protocol permits one block per tick on each axis. In particular, an
    // accelerating mod block must not produce an unbounded ledge sweep or an invalid packet.
    private static double residual(double v) { return Math.abs(v) < .003 ? 0 : Math.clamp(v, -1, 1); }

    private boolean beyond(Deck deck, double dx, double dz) {
        return deck.clip(Axis.Y, x + dx, y, z + dz, radius, size, -MAX_STEP) <= -MAX_STEP + EPS;
    }

    private void trimLedge(Deck deck) {
        if (deck.opening() != null && vz < 0) {
            double edge = deck.opening().edge();
            if (z + vz < edge) vz = Math.min(0, edge - z);
        }
        if (y < MAX_STEP) return;
        while (vx != 0 && beyond(deck, vx, 0)) vx = shrink(vx);
        while (vz != 0 && beyond(deck, 0, vz)) vz = shrink(vz);
        while (vx != 0 && vz != 0 && beyond(deck, vx, vz)) {
            vx = shrink(vx);
            vz = shrink(vz);
        }
    }

    private static double shrink(double value) {
        return Math.abs(value) <= .01 ? 0 : value - Math.copySign(.01, value);
    }

    private void horizontal(Deck deck) {
        double x0 = x, y0 = y, z0 = z;
        slide(deck);
        if (supported && !item && (Math.abs(x - x0 - vx) > EPS || Math.abs(z - z0 - vz) > EPS)) {
            // Compare a normal slide with one whole step, never one step per axis.
            double flatX = x, flatZ = z;
            x = x0;
            z = z0;
            double rise = clip(deck, Axis.Y, MAX_STEP);
            y += rise;
            slide(deck);
            y += clip(deck, Axis.Y, -rise);
            if (square(x - x0) + square(z - z0) <= square(flatX - x0) + square(flatZ - z0) + EPS) {
                x = flatX;
                y = y0;
                z = flatZ;
            }
        }
        if (Math.abs(x - x0 - vx) > EPS) vx = 0;
        if (Math.abs(z - z0 - vz) > EPS) vz = 0;
    }

    private void slide(Deck deck) {
        if (Math.abs(vx) >= Math.abs(vz)) {
            x += clip(deck, Axis.X, vx);
            z += clip(deck, Axis.Z, vz);
        } else {
            z += clip(deck, Axis.Z, vz);
            x += clip(deck, Axis.X, vx);
        }
    }

    private static double square(double n) { return n * n; }
    private static int bit(int keys, int mask) { return (keys & mask) == 0 ? 0 : 1; }
}
