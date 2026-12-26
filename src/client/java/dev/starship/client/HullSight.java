package dev.starship.client;

/**
 * Conservative sight lines through the glazing and bulkheads.
 * The end points of a projected interval are affine functions of depth. Testing
 * its two depth limits admits every vertex, including geometry that straddles a portal.
 * All inputs use local Minecraft coordinates, with the bow towards +Z.
 */
record HullSight(float x, float y, float z) {
    private static final float[] MESS_DOORS = {4.44f, -5, -13.56f, -19.36f};
    private static final float[] ENGINE_DOORS = {-1.37f, -13.1f, -19.17f, -23.68f};

    boolean visible(HullMesh.Batch b, int room) {
        int deck = b.deck();
        if (room == 0) {
            if (deck == 0 || b.exposed()) return true;
            // A spectator or a third-person camera can reach the inside of a
            // window recess. At a sill keep both the room and the outer skin.
            if (atBoundary(deck)) return true;
            return switch (deck) {
                case 1 -> bridge(b, false);
                case 2 -> sideWindows(b, false);
                case 4 -> y < -10.42f && well(b);
                default -> false;
            };
        }
        if (deck != 0 && deck != room) {
            // The exterior faces of glazed pressure sections are part of the skin.
            if (!b.exposed()) return false;
            deck = 0;
        }
        if (deck == 0) {
            return switch (room) {
                case 1 -> nearBridge(b) || bridge(b, true);
                case 2 -> sideWindows(b, true);
                case 4 -> well(b);
                default -> false;
            };
        }
        return switch (room) {
            case 2 -> doorway(b, MESS_DOORS, 1.5f);
            case 3 -> engineering(b);
            default -> true;
        };
    }

    /**
     * The four D3 frames have the same aperture. A straight line through the
     * nearest and furthest separating cross sections also intersects every
     * intermediate aperture. Keep a whole box if any slope might pass.
     * Tangencies are admitted. The box remains visible on crossing a jamb.
     */
    private boolean engineering(HullMesh.Batch b) {
        float z0 = b.minZ(), z1 = b.maxZ();
        if (z >= z0 && z <= z1) return true;
        float first = Float.POSITIVE_INFINITY, last = 0f;
        for (float gate : ENGINE_DOORS) {
            if (!separates(gate, z, z, z0, z1)) continue;
            float d = Math.abs(gate - z);
            // Use interior sections of the 0.46-block bulkhead. At the
            // portal itself fall back to its centre so no near face is lost.
            float pad = d > .36f && (z > gate ? z1 < gate - .36f : z0 > gate + .36f) ? .20f : 0f;
            first = Math.min(first, d - pad);
            last = Math.max(last, d + pad);
        }
        if (last == 0f) return true;
        float near = z > z1 ? z - z1 : z0 - z;
        float far = z > z1 ? z - z0 : z1 - z;
        // model dimensions: jamb inner edge 1.185, lower bevel 0.099,
        // lintel 2.56 above floor. Leave clearance for vertex quantization.
        float half = Math.min(y, b.minY()) < -3.38f ? 1.31f : 1.211f;
        if (!corridor(x, -half, half, b.minX(), b.maxX(), near, far, first, last)
                || !corridor(y, -3.54f, -.917f, b.minY(), b.maxY(), near, far, first, last)) return false;
        return !FIXED_TENDER || z <= 7.08f || z1 >= -1.8f
                || !shadow(b, near, far, first, last, half);
    }

    // GNR3 in this model has a permanently parked, opaque tender. Set false
    // before adopting a mesh that can lower or remove the craft in game.
    private static final boolean FIXED_TENDER = true;

    private boolean shadow(HullMesh.Batch b, float near, float far, float first, float last, float half) {
        float x0 = Math.max((-half - x) / (x < -half ? first : last),
                (b.minX() - x) / (x < b.minX() ? far : near));
        float x1 = Math.min((half - x) / (x > half ? first : last),
                (b.maxX() - x) / (x > b.maxX() ? far : near));
        float y0 = Math.max((-3.54f - y) / (y < -3.54f ? first : last),
                (b.minY() - y) / (y < b.minY() ? far : near));
        float y1 = Math.min((-.917f - y) / (y > -.917f ? first : last),
                (b.maxY() - y) / (y > b.maxY() ? far : near));
        // Cross sections entirely inside the body/white hoop at station
        // 53.35 and either nacelle at 55.35. Test every feasible direction.
        float d = z - 6.65f;
        if (x + d * x0 > -.71f && x + d * x1 < .71f
                && y + d * y0 > -2.45f && y + d * y1 < -1.06f) return true;
        d = z - 4.65f;
        float shift = x - Math.copySign(1.841f, x);
        return shift + d * x0 > -.275f && shift + d * x1 < .275f
                && y + d * y0 > -2.28f && y + d * y1 < -1.36f;
    }

    private static boolean corridor(float eye, float min, float max, float a, float b,
                                    float near, float far, float first, float last) {
        float lo = min - eye, hi = max - eye;
        float ld = lo > 0 ? first : last, hd = hi < 0 ? first : last;
        // Cross-multiply three slope interval tests. All distances positive.
        return lo * hd <= hi * ld
                && (b - eye) * ld >= lo * (b < eye ? far : near)
                && (a - eye) * hd <= hi * (a > eye ? far : near);
    }

    private boolean atBoundary(int deck) {
        float u = Math.abs(x);
        return switch (deck) {
            case 1 -> u < 3.93 && y > 8.38 && y < 11.65 && z > -17.1 && z < -9.78;
            case 2 -> y > 1.38 && y < 4.86 && ((u < 4.62 && z > -34.1 && z < 12.1)
                    || (u < 7.86 && (Math.abs(z) < 3.68 || Math.abs(z - 8) < 2.68)));
            case 3 -> u < 4.62 && y > -3.62 && y < .69 && z > -36.1 && z < 14.1;
            case 4 -> u < 3.12 && y > -10.62 && y < -7.15 && z > -27.1 && z < -14.9;
            default -> false;
        };
    }

    boolean decoration(int room, int cellX, float bottom, int cellZ) {
        int deck = bottom >= 8.5f ? 1 : bottom >= 1.5f ? 2 : bottom >= -3.5f ? 3 : 4;
        if (room != deck) {
            if (room != 0) return false;
            if (atBoundary(deck)) return true;
            // D2 storage lies abaft three offset fields of view from the last
            // side window. D3 has no exterior view port.
            if (deck == 1) return true;
            if (deck != 4 || y >= -10.42f) return false;
            return through(y, -10.5f, bottom, bottom + 1,
                    x, -2.53f, 2.53f, cellX - .5f, cellX + .5f,
                    z, -24.53f, -19.47f, cellZ, cellZ + 1);
        }
        if (room != 2 && room != 3) return true;
        return doorway(room == 2 ? MESS_DOORS : ENGINE_DOORS, room == 2 ? 1.5f : -3.5f,
                cellX - .5f, cellX + .5f, bottom, bottom + 1, cellZ, cellZ + 1);
    }

    private boolean doorway(HullMesh.Batch b, float[] doors, float floor) {
        return doorway(doors, floor, b.minX(), b.maxX(), b.minY(), b.maxY(), b.minZ(), b.maxZ());
    }

    private boolean doorway(float[] doors, float floor, float x0, float x1, float y0, float y1,
                            float z0, float z1) {
        for (float door : doors) {
            if (separates(door, z, z, z0, z1) && !throughDoor(door, floor, x0, x1, y0, y1, z0, z1)) return false;
        }
        return true;
    }

    private static boolean separates(float door, float a0, float a1, float b0, float b1) {
        return (a1 < door - .13f && b0 > door + .13f) || (a0 > door + .13f && b1 < door - .13f);
    }

    private boolean throughDoor(float door, float floor, float x0, float x1, float y0, float y1,
                                float z0, float z1) {
        return through(z, door, z0, z1, x, -1.39f, 1.39f, x0, x1,
                y, floor - .08f, floor + 2.61f, y0, y1);
    }

    private static boolean nearBridge(HullMesh.Batch b) {
        return b.minX() < 4.47f && b.maxX() > -4.47f && b.maxZ() > -17.86f
                && b.minZ() < -8.64f && b.minY() < 11.84f && b.maxY() > 8.21f;
    }

    private boolean bridge(HullMesh.Batch b, boolean inside) {
        if ((inside || z > -10.06f) && through(z, -9.88f, b.minZ(), b.maxZ(),
                x, -3.97f, 3.97f, b.minX(), b.maxX(), y, 9.04f, 11.52f, b.minY(), b.maxY())) return true;
        return ((inside || x > 3.51f) && alongX(b, 3.77f, 9.03f, 11.51f, -16.35f, -9.77f))
                || ((inside || x < -3.51f) && alongX(b, -3.77f, 9.03f, 11.51f, -16.35f, -9.77f));
    }

    private boolean sideWindows(HullMesh.Batch b, boolean inside) {
        if (!inside && Math.abs(x) < 7.45f) return false;
        return ((inside || x > 0) && panorama(b, inside, 1))
                || ((inside || x < 0) && panorama(b, inside, -1));
    }

    private boolean panorama(HullMesh.Batch b, boolean inside, int side) {
        return window(b, inside, side, 5.37f, 10.63f) || window(b, inside, side, -3.63f, 3.63f);
    }

    private boolean window(HullMesh.Batch b, boolean inside, int side, float lo, float hi) {
        // The long recess has two openings. A grazing ray must clear both.
        if (!alongX(b, side * 7.62f, 2.25f, 4.48f, lo, hi)
                || !alongX(b, side * 4.5f, 2.25f, 4.48f, lo, hi)) return false;
        // Only the segment between the window and the interior endpoint
        // can cross a bulkhead. Outside the hull its plane is open space.
        float innerLo = inside ? z : b.minZ();
        float innerHi = inside ? z : b.maxZ();
        for (float door : MESS_DOORS) {
            if (separates(door, lo, hi, innerLo, innerHi)
                    && !throughDoor(door, 1.5f, b.minX(), b.maxX(), b.minY(), b.maxY(),
                    b.minZ(), b.maxZ())) return false;
        }
        return true;
    }

    private boolean alongX(HullMesh.Batch b, float edge, float bottom, float top, float left, float right) {
        return through(x, edge, b.minX(), b.maxX(), z, left, right, b.minZ(), b.maxZ(),
                y, bottom, top, b.minY(), b.maxY());
    }

    private boolean well(HullMesh.Batch b) {
        return through(y, -10.5f, b.minY(), b.maxY(),
                x, -2.53f, 2.53f, b.minX(), b.maxX(), z, -24.53f, -19.47f, b.minZ(), b.maxZ());
    }

    /** Fully opaque interior sections. Reject a whole batch only if its entire
     * perspective footprint lies behind a section, with a margin at each edge. */
    boolean hidden(HullMesh.Batch b) {
        if (b.deck() != 0) return false;
        // The rim of the forward aperture is exposed from below and from
        // the side. Leave its visibility to the baked angular masks.
        if (b.recess() == 2 && z > -56.97f) return true;
        // The armour and the engineering deck interrupt fore/aft sight lines.
        if (z < -7) {
            if (across(b,-7, 5.77f, -5.47f, 7.05f) || across(b,10,4.83f,-4.87f,2.18f)
                    || across(b,22,3.75f,1.31f,6.24f)
                    || across(b,39,3.37f,1.31f,6.11f)) return true;
        }
        if (z > 14 && (across(b,15,4.47f,-4.18f,5.85f)
                || across(b,-11,6.43f,-5.78f,6.8f) || across(b,-33,6.22f,-4.74f,5.18f))) return true;
        if (Math.abs(x) > 2 && (
                along(b,0,-5.14f,2.21f,-32,9)
                || along(b,0,1.6f,5.47f,12,56)
                || along(b,0,-4.67f,-1.68f,12,53))) return true;
        return horizontal(b,5.24f,4.45f,-34,19) || horizontal(b,.979f,5.61f,-39,17)
                || horizontal(b,3.51f,3.86f,12,53) || horizontal(b,-3.13f,3.32f,12,54)
                || horizontal(b,-4.76f,5.47f,-33,11);
    }

    private boolean across(HullMesh.Batch b, float station, float half, float low, float high) {
        return covered(z, station, b.minZ(), b.maxZ(), x, -half, half, b.minX(), b.maxX(),
                y, low, high, b.minY(), b.maxY());
    }

    private boolean along(HullMesh.Batch b, float edge, float low, float high, float fore, float aft) {
        return covered(x, edge, b.minX(), b.maxX(), z, fore, aft, b.minZ(), b.maxZ(),
                y, low, high, b.minY(), b.maxY());
    }

    private boolean horizontal(HullMesh.Batch b, float height, float half, float fore, float aft) {
        return covered(y, height, b.minY(), b.maxY(), x, -half, half, b.minX(), b.maxX(),
                z, fore, aft, b.minZ(), b.maxZ());
    }

    static boolean covered(float eye, float plane, float front, float back,
                           float x, float left, float right, float x0, float x1,
                           float y, float lower, float upper, float y0, float y1) {
        if (plane > eye ? front <= plane + .05f : back >= plane - .05f) return false;
        float span = Math.abs(plane - eye);
        if (span < .1f) return false;
        float near = plane > eye ? front - eye : eye - back;
        float far = plane > eye ? back - eye : eye - front;
        return inside(x, left, right, x0, x1, span, near, far)
                && inside(y, lower, upper, y0, y1, span, near, far);
    }

    private static boolean inside(float eye, float lo, float hi, float a, float b,
                                  float span, float near, float far) {
        return (a - eye) * span > (lo - eye) * (lo < eye ? near : far)
                && (b - eye) * span < (hi - eye) * (hi > eye ? near : far);
    }

    static boolean through(float eye, float pane, float front, float back,
                           float x, float left, float right, float x0, float x1,
                           float y, float lower, float upper, float y0, float y1) {
        float span = Math.abs(pane - eye);
        if (span < .165f) return true;
        float far = pane > eye ? back - eye : eye - front;
        if (far < span - .12f) return false;
        float near = Math.max(span, pane > eye ? front - eye : eye - back);
        return overlaps(x, left, right, x0, x1, span, near, far)
                && overlaps(y, lower, upper, y0, y1, span, near, far);
    }

    private static boolean overlaps(float eye, float lo, float hi, float a, float b,
                                    float span, float near, float far) {
        return (b - eye) * span >= (lo - eye) * (lo < eye ? far : near)
                && (a - eye) * span <= (hi - eye) * (hi > eye ? far : near);
    }
}
