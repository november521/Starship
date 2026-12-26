#version 150

in vec3 Position;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform sampler2D Terrain;
uniform vec4 Origin;     // grid relative to the eye, eye Y, handoff opacity
uniform vec4 Survey;     // two texture origins, in metres
uniform vec4 Flight;     // deck Y, sea level, far clip safety, aboard (hull depth and shadow)

out vec3 ray;
out vec3 gradient;
out vec4 biome;
out float elevation;
out float filled;

// The four bytes are the packet's signed-height-offset + RGB777, unchanged.
// Missing data and the bottom of a void world are not a zero-height plane.
vec4 terrain(ivec2 p) {
    if (any(lessThan(p, ivec2(0))) || p.x >= 384 || p.y >= 192) return vec4(0.0,0.0,0.0,-600.0);
    uvec4 v = uvec4(texelFetch(Terrain, p, 0) * 255.0 + 0.5);
    uint bits = v.r | (v.g << 8u) | (v.b << 16u) | (v.a << 24u);
    uvec3 rgb = uvec3(bits >> 14u, bits >> 7u, bits) & uvec3(127u);
    return vec4(vec3(rgb) / 127.5, float(bits >> 21u) - 513.0);
}

float water(vec4 s) {
    return smoothstep(0.055, 0.17, s.b - s.r) * smoothstep(-0.08, 0.055, s.b - s.g)
            * (1.0 - smoothstep(0.3, 2.2, abs(s.a - Flight.y)));
}

vec2 neighbour(vec2 offset, vec2 fallback, float detailWeight) {
    ivec2 fine = ivec2((Position.xz + Survey.xy) * .125);
    ivec2 coarse = ivec2(floor((Position.xz + Survey.zw) * (1.0/32.0) + vec2(.5))) + ivec2(192,0);
    vec4 a = detailWeight > 0.0 ? terrain(fine + ivec2(offset)) : vec4(-513.0);
    vec4 b = detailWeight < 1.0 ? terrain(coarse + ivec2(offset)) : vec4(-513.0);
    return mix(b.a < -450.0 ? fallback : vec2(b.a,water(b)),
               a.a < -450.0 ? fallback : vec2(a.a,water(a)),detailWeight);
}

void main() {
    vec2 point = Position.xz + Origin.xy;
    float r = length(point);
    vec2 loc = (Position.xz + Survey.zw) * (1.0/32.0);
    ivec2 cell = ivec2(floor(loc)) + ivec2(192, 0);
    vec2 f = fract(loc);
    vec4 a = terrain(cell);
    vec4 b = terrain(cell + ivec2(1, 0));
    vec4 c = terrain(cell + ivec2(0, 1));
    vec4 d = terrain(cell + ivec2(1, 1));
    // Same diagonal as the 32 m triangle strip, also for intermediate vertices.
    vec4 farSample = f.x+f.y <= 1.0 ? a + (b-a)*f.x + (c-a)*f.y
                                  : d + (c-d)*(1.0-f.x) + (b-d)*(1.0-f.y);
    float sea = mix(mix(water(a),water(b),f.x),mix(water(c),water(d),f.x),f.y);
    vec4 land = farSample;
    float detailWeight = 0.0;
    if (r < 520.0) {
        ivec2 cell8 = ivec2((Position.xz + Survey.xy) * .125);
        vec4 detail = terrain(cell8);
        float nearSea = water(detail);
        // Morph disappearing 8 m vertices onto their 16 m edge BEFORE
        // recentering, even on the 32 m leading strip of a negative axis.
        float edge = smoothstep(208.0,284.0,max(abs(point.x),abs(point.y)));
        ivec2 odd = (cell8 & ivec2(1)) * ivec2(1,-1);
        if (edge > 0.0 && any(notEqual(odd, ivec2(0))) && detail.a > -450.0) {
            vec4 lo = terrain(cell8-odd);
            vec4 hi = terrain(cell8+odd);
            if (min(lo.a,hi.a) > -450.0) {
                detail = mix(detail,.5*(lo+hi),edge);
                nearSea = mix(nearSea,.5*(water(lo)+water(hi)),edge);
            }
        }
        detailWeight = (1.0 - smoothstep(344.0, 520.0, r)) * step(-450.0, detail.a);
        if (farSample.a < -450.0 && detail.a > -450.0) detailWeight = 1.0;
        land = mix(farSample, detail, detailWeight);
        sea = mix(sea, nearSea, detailWeight);
    }
    vec2 local = vec2(land.a,sea);
    vec2 west = neighbour(vec2(-1,0),local,detailWeight);
    vec2 east = neighbour(vec2(1,0),local,detailWeight);
    vec2 north = neighbour(vec2(0,-1),local,detailWeight);
    vec2 south = neighbour(vec2(0,1),local,detailWeight);
    gradient = normalize(vec3(west.x-east.x, mix(64.0,16.0,detailWeight), north.x-south.x));
    sea = mix(sea, .25*(west.y+east.y+north.y+south.y), .42);
    filled = step(-450.0, land.a);
    biome = vec4(land.rgb, sea);
    elevation = land.a;
    float dy = (land.a - Origin.z) * (1.0 - smoothstep(1260.0, 1840.0, r));
    ray = vec3(point.x, dy, point.y);
    vec4 clip = ProjMat * ModelViewMat * vec4(ray, 1.0);
    // Only remap Z. XY, W, derivatives and texture coordinates use real metres.
    // Put the survey behind the 120 m model and ahead of the distant origin,
    // even on the short vanilla far plane. Never modify the game's projection.
    if (clip.w > 0.0) {
        // Once the player has left the hull there is no ship below the eye.
        // Let the radial opacity blend reveal the landing column. Otherwise a
        // square patch of newly meshed treetops cuts through the survey first.
        float depth = Flight.w < .5
                ? 14.0 + 10.0 * smoothstep(14.0, 550.0, clip.w)
                : min(Flight.z, 144.0 + 39.0 * smoothstep(130.0, 1600.0, clip.w));
        clip.z = min(clip.z, (-ProjMat[2][2] + ProjMat[3][2] / depth) * clip.w);
    }
    gl_Position = clip;
}
