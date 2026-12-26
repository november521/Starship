#version 150
in vec3 Position;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec4 Centre;    // ship origin relative to eye, filtered engine power
uniform vec4 Direction; // cos/sin of yaw, time, hull type

out vec2 uv;
flat out float nozzle;
flat out float pulse;
out float fade;

vec3 rotated(vec3 v) {
    return vec3(v.x * Direction.x - v.z * Direction.y, v.y, v.z * Direction.x + v.x * Direction.y);
}

void main() {
    float id = mod(Position.z,4.0);
    float side = id < 2.0 ? -1.0 : 1.0;
    float top = mod(id,2.0);
    bool g = Direction.w > .5;
    // Gungnir Station 119.796, local origin (-2.5,10.5,-.5).
    // Daylight has its stern on local -Z and 0.699 m nozzle radii.
    vec3 mount = g ? vec3(57.32, 10.68 + (top*2.0-1.0)*1.231,-.5+side*6.15)
                   : vec3(side*3.1875, .397 + top*2.21, -19.015);
    vec3 start = Centre.xyz + rotated(mount);
    vec3 direction = rotated(g ? vec3(1,0,0) : vec3(0,0,-1));
    vec3 view = normalize(start);
    vec3 width = cross(direction, view);
    float cosine = dot(direction, view);
    float sine = length(width);
    width /= max(.001,sine);
    float throttle = sqrt(Centre.w);
    float range = (g ? 44.0 : 18.5) * (.10+.90*throttle);
    float radius = g ? 2.1 : .61;
    float minor = g ? .94 : .61;
    float size = sqrt(mix(radius*radius, minor*minor, width.y*width.y));
    pulse = id * 1.731;
    nozzle = Position.z;
    if (Position.z < 4.0) {
        uv = Position.xy;
        float s = Position.x;
        float spread = size * (.72 + .28*throttle) * (2.65 + s*2.1);
        vec3 point = start + direction * (s*range) + width*spread*Position.y;
        fade = smoothstep(2.5,9.0,length(point)) * smoothstep(.01,.28,sine);
        gl_Position = ProjMat * ModelViewMat * vec4(point,1.0);
    } else {
        uv = vec2(Position.x*2.0-1.0,Position.y);
        vec4 centre = ModelViewMat * vec4(start + direction*.09, 1.0);
        centre.xy += uv * vec2(radius, minor*1.65) * 2.75;
        gl_Position = ProjMat * centre;
        fade = smoothstep(-.07,.60,-cosine)*smoothstep(3.0,8.0,length(start));
    }
}
