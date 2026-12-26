#version 150

uniform sampler2D Fields;
uniform sampler2D Silhouette;
uniform vec4 Origin;
uniform vec4 Weather; // wrapped eye XZ, seconds, precipitation
uniform vec4 Solar;   // X, elevation, ambient, shader pack present
uniform vec4 Horizon; // local sky, negative aboard or release coverage
uniform vec4 Hull;    // camera offset and deck rotation
uniform vec4 Flight;

in vec3 ray;
in vec3 gradient;
in vec4 biome;
in float elevation;
in float filled;
out vec4 fragColor;

float hermite(float t) {
    t = clamp(t,0.0,1.0);
    return t*t*(3.0-2.0*t);
}

float hullShadow(vec2 delta, float gap) {
    if (gap <= 0.0 || Solar.y <= .12 || Flight.w < .5 || abs(delta.y) > 86.0) return 0.0;
    delta.x += gap * Solar.x / max(.1,Solar.y);
    if (abs(delta.x) > 86.0) return 0.0;
    vec2 uv = vec2(dot(delta, Hull.zw), dot(delta, vec2(-Hull.w,Hull.z))) / 192.0 + .5;
    float radius = clamp(2.0 + gap * .018,3.0,12.0) / 192.0;
    float sum = 0.0;
    for (int i=-2;i<=2;i++) for (int j=-2;j<=2;j++)
        sum += float((3-abs(i))*(3-abs(j))) * texture(Silhouette, uv + vec2(i,j) * radius * .5).r;
    return .36 * sum / (81.0 * (1.0 + gap / 300.0)) * smoothstep(.12,.56,Solar.y) * (1.0-Weather.w);
}

// Low-altitude weather in the same moving frame as the sea. A ray through the
// cloud follows one continuous density profile. Reduce the high frequencies
// and the vertical interval at grazing angles to prevent repeating strata.
float humidity(vec2 p) {
    vec4 w = texture(Fields, p / 2048.0);
    return .43*w.r + .46*w.g + .11*w.b;
}

float vapour(vec2 p, float level, float detail) {
    vec4 weather = texture(Fields,p/2048.0);
    vec4 fluff = texture(Fields, (p.yx + vec2(-84.0,304.0) + level*vec2(23.0,-18.0)) / 1024.0);
    float cell = .43*weather.r + .42*weather.g + .15*fluff.g;
    float billows = (weather.b-.5)*.085 + (fluff.b-.5)*.052;
    return cell + billows*detail;
}

vec3 cloudBank(vec3 terrain, vec2 world, vec2 wind, vec3 base, vec3 sun, float haze) {
    float altitude = Origin.z;
    float threshold = .538 - Weather.w*.087;
    float pitch = max(0.0,-normalize(ray).y);
    vec2 towardSun = vec2(Solar.x,0);
    vec2 projection = world + wind + towardSun * (178.0-elevation) / max(.22, Solar.y);
    float cloudShadow = smoothstep(threshold-.045,threshold+.085,humidity(projection));
    terrain *= 1.0 - (1.0-haze)*.38*cloudShadow*max(0.0,Solar.y)*(1.0-smoothstep(142.0,208.0,elevation));
    if (altitude < 147.0 || pitch < .09 || haze >= .995) return terrain;

    float detail = smoothstep(.12,.58,pitch);
    float halfDepth = mix(10.0,37.0,detail);
    float stepY = halfDepth / 8.0;
    vec2 slope = ray.xz / -ray.y;
    vec2 centre = Weather.xy + wind + slope * (altitude-179.0);
    // Outside the bank, skip the expensive interval entirely.
    float centreField = humidity(centre);
    if (centreField < threshold - .31) return terrain;
    float transmittance = 1.0;
    vec3 cloud = vec3(0.0);
    for (int i=0; i<16; i++) {
        float h = 179.0 + halfDepth - (float(i)+.5)*stepY;
        if (h <= elevation || transmittance < .025) break;
        if (h >= altitude) continue;
        float layer = (h-179.0)/halfDepth;
        vec2 p = centre - slope*(h-179.0);
        // A flattened base, rounded top and larger sun-facing lobes.
        float taper = .132 * layer*layer + .026*layer;
        float d = vapour(p,layer,detail) - threshold - taper;
        if (d < -.036) continue;
        float mass = smoothstep(-.036,.098,d);
        float lightPath = humidity(p + towardSun*32.0 + vec2(0.0,3.0));
        float shadow = smoothstep(-.08,.11,lightPath-threshold-.084*layer);
        float scatter = .49 + .39*layer + .27*max(.0,Solar.y) - .33*shadow;
        float edge = clamp(.83-layer*.16-shadow,0.0,1.0)*(1.0-mass);
        float weight = transmittance * mass * (.55 + .21*(1.0-pitch));
        cloud += weight * mix(base,sun,clamp(scatter+.37*edge,.0,1.0));
        transmittance -= weight;
    }
    float atmosphere = (1.0-.36*haze) * smoothstep(.09,.205,pitch) * smoothstep(150.0,245.0,altitude);
    return mix(terrain,terrain*transmittance+cloud,atmosphere);
}

void main() {
    float radius = length(ray.xz);
    float opacity = Origin.w * (1.0 - smoothstep(1500.0,1830.0,radius));
    if (Horizon.w >= 0.0) {
        // The first real chunks cover a smaller footprint as the player falls.
        // Keep their edge in the blend instead of uncovering an 80 m disc.
        float reach = clamp(-ray.y * .45, 12.0, 80.0);
        opacity *= hermite(2.0 * Horizon.w - 1.0 + min(1.0, radius / reach));
    }
    if (filled < .999 || opacity < .002) discard;
    vec2 p = Weather.xy + ray.xz;
    vec2 wind = vec2(4.0,2.0) * Weather.z;
    vec3 sight = normalize(ray);
    vec3 normal = normalize(cross(dFdx(ray),dFdy(ray)));
    if (normal.y < 0.0) normal = -normal;
    normal = normalize(mix(normal,gradient,.89));
    float rain = Weather.w;
    float day = smoothstep(-.20,.34,Solar.y);
    float evening = (1.0-smoothstep(.025,.525,abs(Solar.y-.229))) * (1.0-rain) * day;
    vec3 lightDir = vec3(Solar.xy,0);
    float sunSide = max(0.0,dot(sight,lightDir));
    float glow = pow(sunSide,5.0);
    float light = mix(.158,1.0,day) * (1.0-rain*.38);
    float scatter = smoothstep(86.0,1580.0,radius);
    float haze = mix(scatter, sqrt(scatter), .42 + rain*.34);
    vec3 mist = mix(vec3(.09,.149,.247),mix(vec3(.65,.794,.94),Horizon.rgb,.35),day);
    mist += Solar.w * vec3(.063,.06,.048)*day;
    mist = mix(mist, mix(vec3(.817,.658,.67),vec3(1.0,.826,.562),pow(sunSide,2.0)), evening*.94);
    mist = mix(mist,vec3(.59,.66,.724)*(.17+.83*day),rain*.83);
    vec3 key = mix(vec3(.96,.997,1.0),vec3(1.09,.77,.49),evening);
    vec3 veil = mix(vec3(.33,.516,.693),vec3(.705,.477,.365),evening) * (.25+.75*day);
    vec3 base = mix(vec3(.062,.103,.166),vec3(.355,.479,.633),day);
    vec3 sun = mix(vec3(.273,.369,.479),vec3(1.075,1.08,1.085),day);
    base = mix(base,vec3(.438,.356,.441),evening*.86);
    sun = mix(sun,vec3(1.13,.849,.58),evening);
    base *= 1.0-.35*rain;
    sun *= 1.0-.22*rain;

    // Slope, hill shadows and treetop variation are attached to the land.
    // Fine detail rolls off over the horizon and when the viewing angle grazes it.
    vec4 grove = texture(Fields, p / 512.0);
    vec4 grain = texture(Fields, p.yx / 128.0);
    float detail = (1.0-smoothstep(280.0,1000.0,radius)) * smoothstep(.035,.34,-sight.y);
    float green = smoothstep(.025,.19,biome.g-biome.r) * smoothstep(.075,.20,biome.g-biome.b);
    float canopy = smoothstep(.38,.61,.62*grove.b+.38*grain.g);
    float ground = (grove.b-.5)*.36 + (grove.g-.5)*.17 + detail*((grain.b-.5)*.34+(grove.a-.5)*.165);
    vec3 land = mix(biome.rgb*vec3(.84,.886,.785), vec3(.134,.334,.226),green*(.2+canopy*.42));
    land *= 1.0 + ground*(.66+.68*green);
    float sunDot = clamp(dot(normal,normalize(vec3(lightDir.x,.61+max(.0,Solar.y)*.48,-.31))),0.0,1.0);
    float relief = .53 + .65*sunDot - .26*(1.0-normal.y);
    float crags = smoothstep(.08,.50,1.0-normal.y);
    relief += (.09+.15*crags) * (grove.b-.5);
    float snow = smoothstep(128.0,168.0,elevation + (grove.b-.5)*16.0) * smoothstep(.48,.84,normal.y);
    land = mix(land,vec3(.86,.90,.92),snow*.72);
    vec3 albedo = land * key * relief * light + vec3(.018,.035,.046)*(1.0-day);
    albedo = mix(albedo,veil,.055+(.13+.10*evening)*(1.0-sunDot));

    // A continuous coastline replaces the old per-quad biome colour blocks.
    float coast = biome.a + detail*.31*(grove.b-.5) + .21*(grove.g-.5);
    float sea = smoothstep(.37,.63,coast);
    if (coast > .18) {
        float shoals = 1.0-smoothstep(.49,.97,coast);
        float swell = texture(Fields, (p + wind) / vec2(256,128)).b;
        vec3 ocean = mix(vec3(.034,.219,.348),vec3(.095,.494,.562),shoals);
        ocean += (grove.r-.5) * vec3(.01,.12,.14) + (swell-.5)*detail*vec3(.033,.09,.115);
        ocean *= light * mix(key,vec3(.73,.79,.884),evening*.61);
        float reflected = max(0.0,dot(sight,vec3(Solar.x,-Solar.y,.0)));
        float sparkle = pow(reflected,64.0)*(.22+smoothstep(.38,.94,swell));
        ocean += key * min(.75,sparkle) * day * (1.0 - rain);
        float moon = max(0.0,dot(sight,vec3(-Solar.x,Solar.y,0.0)));
        ocean += vec3(.16,.27,.35)*pow(moon,38.0)*(.18+swell)*(1.0-day)*(1.0-rain);
        ocean = mix(ocean,mist,.12+.54*pow(1.0+min(0.0,sight.y),3.0));
        float sand = (1.0-smoothstep(.0,.22,abs(coast-.39)))*smoothstep(-2.0,.0,elevation-Flight.y);
        albedo = mix(albedo,vec3(.81,.741,.542)*key*light,.40*sand);
        albedo = mix(albedo,ocean,sea);
        albedo += .078 * (1.0-smoothstep(.01,.069,abs(coast-.535))) * detail * light;
    }
    if (Flight.w > .5) albedo *= 1.0 - hullShadow(ray.xz+Hull.xy,Flight.x-elevation);
    vec3 scene = cloudBank(albedo,p,wind,base,sun,haze);
    scene = mix(scene,veil,.047+.153*(1.0-exp(-radius/498.0)));
    scene = mix(scene,mist,haze);
    scene += glow * (.16+.07*evening) * key * (.26+.74*haze) * (1.0-rain) * day;
    fragColor = vec4(clamp(scene,.0,1.0),opacity);
}
