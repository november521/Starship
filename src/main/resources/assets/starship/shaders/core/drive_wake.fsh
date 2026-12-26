#version 150
uniform vec4 Centre;
uniform vec4 Direction;
in vec2 uv;
flat in float nozzle;
flat in float pulse;
in float fade;
out vec4 fragColor;

void main() {
    float power = sqrt(Centre.w);
    float phase = Direction.z * 15.707963 + pulse;
    float glow = .96 + .04*sin(phase*.6);
    vec3 colour;
    if (nozzle >= 4.0) {
        float r = length(uv);
        colour = vec3(.52,.94,1.0)*exp(-18.0*r*r) + vec3(.06,.43,1.0)*exp(-5.4*r*r)*.62;
    } else {
        float s = uv.x;
        float r = abs(uv.y);
        float shape = max(.007, 1.0-s);
        float shock = .5+.5*cos(39.0*sqrt(s+.008) - phase*.25);
        float core = exp(-pow(r*(3.8+3.0*s)/(.75+.25*shock),2.0)) * exp(-6.8*s);
        float trail = exp(-pow(r*(4.5+5.0*s),2.0)) * pow(shape,2.25);
        float halo = exp(-r*r*5.8) * pow(shape,3.0);
        float ion = exp(-abs(r-.224*(1.0-s)) * 58.0) * pow(shape,3.0);
        float ripple = .82+.13*sin(73.0*s-phase)+.05*sin(109.0*s-phase*.4);
        colour = vec3(.64,.99,1.0)*core + vec3(.037,.48,.92)*trail*ripple
               + vec3(.018,.133,.38)*halo + vec3(.12,.71,1.0)*ion*.41;
    }
    fragColor = vec4(colour, power * fade * glow);
}
