#version 150
uniform sampler2D Sampler0;
uniform float FogStart;
uniform float FogEnd;
in vec4 tint;
in vec2 coord;
in float rangeEye;
out vec4 fragColor;
void main(){
 vec4 mask=texture(Sampler0,coord);
 float fog=1.0-smoothstep(FogStart,max(FogStart+0.01,FogEnd),rangeEye);
 fragColor=vec4(mask.rgb*tint.rgb, mask.a*tint.a*fog);
}
