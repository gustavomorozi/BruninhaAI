/**
 * O palco: a cena 3D que toma a tela quando a assistente fala.
 *
 * Uma só câmera filma tudo: a bola (a malha de neuralSphere), a teia de fios, o
 * enxame que escreve as palavras e o holograma do aparelho. A imagem é somada em
 * HDR, e a "lente" vem no fim: foco raso, brilho em vários tamanhos, risco
 * anamórfico, feixes de luz, aberração cromática, curva ACES, vinheta e grão.
 *
 * create() devolve null sem WebGL2 com textura de ponto flutuante; quem chama
 * segue com a tela clássica.
 */
import { makeMesh, type Mesh } from './neuralSphere';
import { pecaDe } from './assunto';
import type { Figura } from './direcao';
import { ALTURA, segmentos, type Desenho } from './hologramas';

export type V3 = [number, number, number];
export type Quadro = {
  /** pontos desenhados por ponto da página (1 = resolução da página) */
  escala?: number;
  /** como a mão virou a bola (3x3) e quanto os anéis tombam junto */
  giro?: number[]; tomba?: [number, number];
  t: number; dt: number;
  /** 0 = bola no centro, 1 = bola no canto e teia aberta */
  abre: number;
  /** volume da voz, 0..1 */
  nivel: number;
  /** 0 = parada, 1 = pensando */
  atividade: number;
  /** -1..1 ao longo da teia */
  pan: number;
  /** 0..1: quanto do holograma já foi riscado, e se o aparelho está ligado */
  desenho: number; aceso: number;
  /** 0 = normal, 1 = algo deu errado (a cena inteira muda de cor) */
  erro: number;
  /** disparo de lente (troca de estado), 0..1 */
  impacto: number;
  /** bola esperando: centro na tela (0..1, y para baixo) e raio sobre a altura */
  /** abertura: 0..1 dos jatos de luz que tecem a bola, e quanto dela já existe */
  jato?: number; bola?: number;
  casa?: { x: number; y: number; raio: number };
};

type Cores = { gelo: V3; azul: V3; quente: V3; ouro: V3 };
/** Da cor escolhida saem quatro tons de luz da mesma família (em luz linear). */
export function tons(hex: string): Cores {
  const [r, g, b] = [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16) / 255), mx = Math.max(r, g, b), mn = Math.min(r, g, b), d = mx - mn;
  if (!Number.isFinite(d)) return tons('#3d95ff');
  const h = !d ? 0 : mx === r ? ((g - b) / d + 6) % 6 : mx === g ? (b - r) / d + 2 : (r - g) / d + 4, sat = mx ? d / mx : 0, sa = Math.min(1, sat * 1.4);
  const luz = (l: number): V3 => { const a = sa * Math.min(l, 1 - l); return [0, 8, 4].map((n) => { const k = (n + h * 2) % 12, v = l - a * Math.max(-1, Math.min(k - 3, 9 - k, 1)); return ((v + 0.055) / 1.055) ** 2.4; }) as V3; };
  return { gelo: luz(0.74), azul: luz(0.5), quente: luz(0.94), ouro: h > 0.2 && h < 1.4 && sa > 0.3 ? [0.75, 0.88, 1] : [1, 0.5, 0.12] };
}
const RUIM: Cores = { gelo: [1, 0.1, 0.045], azul: [1, 0.018, 0.008], quente: [1, 0.52, 0.36], ouro: [1, 0.3, 0.08] };

const SEG = 40, CEL = 3000, TAU = Math.PI * 2;
const PONTOS = { voz: [-0.66, 0.05, 0] as V3, acao: [-0.45, 0.37, 0.03] as V3, decisao: [-0.47, 0.0, 0.05] as V3, fala: [-0.63, -0.25, 0.03] as V3 };
const NOMES = { voz: 'VOZ', acao: 'AÇÃO', decisao: 'DECISÃO', fala: 'FALA' };
const REGUA = 0.98;

const CAM = `
float q2v(float x){ return x*x; }
uniform vec2 uRes; uniform vec3 uCam; uniform vec3 uGiro; uniform vec2 uFoco; uniform float uZoom;
vec3 olho(vec3 p){
  p=p*uZoom; p.xy-=uCam.xy;
  float c=cos(uGiro.x),s=sin(uGiro.x); p=vec3(p.x*c+p.z*s,p.y,-p.x*s+p.z*c);
  c=cos(uGiro.y);s=sin(uGiro.y); p=vec3(p.x,p.y*c-p.z*s,p.y*s+p.z*c);
  c=cos(uGiro.z);s=sin(uGiro.z); p.xy=vec2(p.x*c-p.y*s,p.x*s+p.y*c);
  return p; }
vec4 tela(vec3 o){ float w=max(0.1,1.0-o.z/uCam.z); return vec4(o.x*2.0*uRes.y/uRes.x,o.y*2.0,0.0,w); }
// círculo de confusão em pixels: quanto o ponto está fora do foco
float coc(float z){ return min(abs(z-uFoco.x)*uFoco.y,0.022)*uRes.y; }
float h1(float n){ return fract(sin(n*91.345)*47453.5); }`;
const COR = `float q2(float x){ return x*x; }
uniform vec3 uGelo,uAzul,uQuente,uOuro;
vec3 gelo(){ return uGelo; } vec3 azul(){ return uAzul; } vec3 quente(){ return uQuente; } vec3 ouro(){ return uOuro; }`;
// fita com espessura em pixels e borda macia; fora de foco fica larga e fraca
const FITA = `
vec4 fita(vec3 oa, vec3 ob, float lado, float px, out float forca, out float vl){
  vec4 p=tela(oa), q=tela(ob); vec2 d=(q.xy/q.w-p.xy/p.w)*uRes; d/=max(length(d),1e-4);
  float esc=uRes.y/820.0, nit=px*esc/p.w, c=coc(oa.z), larg=max(nit,1.1)+c;
  forca=min(nit,1.1*max(nit,1.0))/larg; vl=lado*(larg*0.5+0.8);
  p.xy+=vec2(-d.y,d.x)*lado*(larg*0.5+0.8)*2.0/uRes*p.w; return p; }`;

const FIO = `
layout(location=0) in vec4 a; layout(location=1) in vec4 b; layout(location=2) in vec4 c; layout(location=3) in vec4 d;
uniform float uT,uAbre,uNivel,uVeu;
vec3 bez(float t){ float u=1.0-t; vec3 p=u*u*u*a.xyz+3.0*u*u*t*b.xyz+3.0*u*t*t*c.xyz+t*t*t*d.xyz; float m=4.0*t*u;
  p.y+=m*(0.010+0.02*uNivel)*sin(uT*0.8+a.w*40.0+t*6.0); p.z+=m*0.05*sin(uT*0.5+a.w*23.0+t*3.0); return p; }
float ponta(){ return clamp(uAbre*1.9-a.w*0.9,0.0,1.0); }
float veu(vec4 p){ vec2 q=(p.xy/p.w-vec2(0.0,-0.04))/vec2(0.86,0.80); float e=dot(q,q); return 1.0-uVeu*exp(-e*e*1.1); }`;
const FIO_VS = `#version 300 es
precision highp float;${CAM}${FITA}${FIO}
out float vL,vLado,vMeio,vA,vC,vP;
void main(){ float t=float(gl_VertexID/2)/${SEG}.0,l=float(gl_VertexID%2)*2.0-1.0,f;
  vec3 o=olho(bez(t)); gl_Position=fita(o,olho(bez(t+0.012)),l,b.w,f,vLado); vMeio=abs(vLado); vL=t; vP=ponta(); vC=d.w;
  float junta=b.w>1.7?1.0:mix(0.1,1.0,smoothstep(0.0,0.4,t)); if(d.x<-0.6) junta=mix(1.0,0.12,smoothstep(0.45,1.0,t));
  vA=c.w*f*junta*veu(gl_Position)*smoothstep(0.1,0.5,gl_Position.w); if(b.w>1.7) vA*=smoothstep(0.5,0.85,uAbre); }`;
const FIO_FS = `#version 300 es
precision highp float; in float vL,vLado,vMeio,vA,vC,vP; uniform float uT; out vec4 o;${COR}
void main(){ if(vL>vP||(vC>=10.0&&fract(vL*26.0-uT*0.6)>0.55)) discard;
  float al=smoothstep(vMeio,vMeio-1.6,abs(vLado)); float ca=mod(vC,10.0);
  float cauda=vP<0.999?smoothstep(0.0,0.35,vP-vL):1.0, cab=vP<0.999?exp(-q2((vP-vL)*16.0)):0.0;
  vec3 c=mix(mix(azul(),gelo(),0.35+0.65*smoothstep(0.0,0.9,vL)),ouro()*2.2,ca);
  o=vec4((c*cauda+quente()*cab*3.0)*vA*al,0.0); }`;

// pacotes de luz correndo pelos fios: um risco curto, não uma bolinha
const PACOTE_VS = `#version 300 es
precision highp float;${CAM}${FITA}${FIO}
layout(location=4) in vec4 e; uniform float uCorre; out float vL,vLado,vMeio,vA,vO;
void main(){ float k=float(gl_VertexID/2)/5.0,l=float(gl_VertexID%2)*2.0-1.0,f,c0=fract(e.x+uCorre*e.y),t=c0-(1.0-k)*e.z;
  float tt=clamp(t,0.0,1.0); gl_Position=fita(olho(bez(tt)),olho(bez(tt+0.01)),l,1.3,f,vLado); vMeio=abs(vLado); vL=k; vO=e.w;
  vA=f*step(c0,ponta())*smoothstep(0.0,0.05,t)*smoothstep(1.0,0.93,c0)*veu(gl_Position); }`;
const PACOTE_FS = `#version 300 es
precision highp float; in float vL,vLado,vMeio,vA,vO; out vec4 o;${COR}
void main(){ o=vec4(mix(mix(gelo(),quente(),vL*vL),ouro()*1.6,vO)*vA*vL*vL*2.6*smoothstep(vMeio,vMeio-1.6,abs(vLado)),0.0); }`;

// traços soltos: réguas, quadrados dos pontos, grade do fundo
const TRACO_VS = `#version 300 es
precision highp float;${CAM}
layout(location=0) in vec4 a; layout(location=1) in vec4 b; uniform float uT,uAbre,uVeu; out vec2 vUv; out float vA,vK,vB;
void main(){ vec2 q=vec2(gl_VertexID&1,(gl_VertexID>>1)&1)*2.0-1.0; float ab=clamp(uAbre*2.2-b.y*1.2,0.0,1.0);
  vec3 o=olho(a.xyz); vec4 p=tela(o); float c=coc(o.z)/uRes.y, k=b.w>1.5?1.0:0.0;
  vec2 t=vec2(a.w,b.x)*uZoom*0.5; vec2 cheio=t+c*(0.5+0.2*k)+0.8/uRes.y*p.w; vUv=q*cheio/t; vB=(c*0.5+1.2/uRes.y*p.w)/min(t.x,t.y);
  p.xy+=q*cheio*2.0*vec2(uRes.y/uRes.x,1.0); gl_Position=p;
  float som=1.0; if(b.w>1.5&&a.x>-0.6) som=smoothstep(0.5,0.85,uAbre)*(a.y<0.1&&a.y>-0.1?1.0-uVeu:1.0);
  vA=b.z*ab*som*min(1.0,t.x*t.y/max(1e-9,(t.x+c*0.4)*(t.y+c*0.4)))*(b.w<0.5?0.55+0.45*sin(uT*1.4+b.y*60.0):1.0); vK=b.w; }`;
const TRACO_FS = `#version 300 es
precision highp float; in vec2 vUv; in float vA,vK,vB; out vec4 o;${COR}
void main(){ vec2 q=abs(vUv); float m=max(q.x,q.y),k=smoothstep(1.0+vB,1.0-vB*0.5,m);
  if(vK>1.5){ float mi=smoothstep(0.34+vB,0.34-vB,m), bo=smoothstep(0.05+vB,0.02,abs(m-0.93)); k=mi*1.1+bo*0.6; }
  o=vec4(mix(gelo(),quente(),vK>1.5?0.9:0.1)*vA*k,0.0); }`;

// textos presos na cena: o foco da lente também os borra (nível do mipmap)
const TEXTO_VS = `#version 300 es
precision highp float;${CAM}
layout(location=0) in vec4 a; layout(location=1) in vec4 b; layout(location=2) in vec4 c; uniform float uAbre,uVeu,uT,uAceso;
out vec2 vUv; out float vA,vN,vO;
void main(){ vec2 q=vec2(gl_VertexID&1,(gl_VertexID>>1)&1); vec3 o=olho(vec3(a.x+q.x*a.w,a.y+(q.y-0.5)*b.x,a.z)); vec4 p=tela(o); gl_Position=p;
  vUv=vec2(b.y+q.x*b.w,b.z-q.y*c.x); float f=coc(o.z); vN=log2(1.0+f*0.9); vO=c.z;
  float s=c.y<0.0?1.0:smoothstep(c.y,c.y+0.25,uAbre); if(c.w>0.5) s*=1.0-uVeu; vA=s*(c.w>1.5?1.0:0.75)/(1.0+f*0.05); }`;
const TEXTO_FS = `#version 300 es
precision highp float; in vec2 vUv; in float vA,vN,vO; uniform sampler2D uTex; out vec4 o;${COR}
void main(){ o=vec4(mix(gelo(),ouro()*1.8,vO)*textureLod(uTex,vUv,vN).a*vA,0.0); }`;

// células das palavras: pastilhas que esticam na direção em que correm (obturador)
const CEL_VS = `#version 300 es
precision highp float;${CAM}
layout(location=0) in vec4 a; layout(location=1) in vec4 b; layout(location=2) in vec4 c; uniform float uT,uFirme; out vec2 vP; out vec2 vM; out float vA,vS,vB,vX;
void main(){ vec2 q=vec2(gl_VertexID&1,(gl_VertexID>>1)&1)*2.0-1.0; vec3 o=olho(a.xyz); vec4 p=tela(o);
  vec2 v=(olho(a.xyz+c.xyz*0.011).xy-o.xy); float vel=length(v), an=vel>0.0012?atan(v.y,v.x):b.z; float C=coc(o.z)/uRes.y;
  vec2 m=vec2(a.w*0.5+min(vel,0.05),a.w*(0.40+0.1*h1(b.y*9.0))*mix(1.0,0.55,smoothstep(0.0,0.02,vel)));
  float bo=C*0.5+0.9/uRes.y*p.w; vM=m; vB=bo; vP=q*(m+bo); float cs=cos(an),sn=sin(an);
  p.xy+=vec2(vP.x*cs-vP.y*sn,vP.x*sn+vP.y*cs)*2.0*vec2(uRes.y/uRes.x,1.0); gl_Position=p;
  vA=b.x*(1.0-uFirme*0.97)*(a.w*a.w)/((a.w+C)*(a.w+C)*(1.0+vel*26.0)); vS=b.y; vX=a.x;
  if(b.x<0.004||a.w<0.0004){ vA=0.0; gl_Position=vec4(2.0,2.0,2.0,1.0); } }`; // fora de uso: nem desenha (0/0 viraria um borrão preto)
const CEL_FS = `#version 300 es
precision highp float; in vec2 vP; in vec2 vM; in float vA,vS,vB,vX; uniform float uT,uNivel; out vec4 o;${COR}
void main(){ float r=min(vM.x,vM.y)*0.55; vec2 q=abs(vP)-vM+r; float d=length(max(q,0.0))+min(max(q.x,q.y),0.0)-r;
  float k=smoothstep(vB,-vB*0.6,d); float chanfro=smoothstep(0.0,-vM.y*0.7,d);
  float tom=fract(vS*7.31), onda=exp(-q2((vX-(fract(uT*0.28)*2.6-1.3))*6.0));
  vec3 c=mix(azul()*0.9+gelo()*0.3,quente()*1.15,tom*tom*(3.0-2.0*tom))*(0.24+0.52*tom*tom+0.22*chanfro+vP.y/vM.y*0.16);
  c=mix(c,azul()*1.7,step(0.86,fract(vS*3.7))); c+=quente()*(onda*1.0+step(0.965,fract(vS*13.1+uT*0.4))*1.5); c*=1.0+uNivel*0.3;
  o=vec4(c*k*vA,k*min(vA,1.0)*0.92); }`;

// malha da bola e traços do holograma usam o mesmo desenho de segmento
const SEGM_VS = `#version 300 es
precision highp float;${CAM}${FITA}
layout(location=0) in vec4 a; layout(location=1) in vec4 b; layout(location=2) in vec2 c;
uniform vec3 uPos; uniform float uRaio,uVira,uAlto,uDes,uAceso,uT,uSome; uniform highp int uTipo; out float vLado,vMeio,vA,vH,vK,vY;
vec3 poe(vec3 p){ if(uTipo==1){ float g=cos(uVira),s=sin(uVira); p=vec3(p.x*g+p.z*s,p.y,-p.x*s+p.z*g); g=cos(uAlto); s=sin(uAlto); p=vec3(p.x,p.y*g-p.z*s,p.y*s+p.z*g);
    float e=uSome*uSome; p+=e*vec3(h1(a.w+p.y)-0.5,h1(b.w*3.0+p.x)-0.2,h1(p.z+a.w)-0.5)*1.6; } return uPos+p*uRaio; }
void main(){ float k=float(gl_VertexID/2),l=float(gl_VertexID%2)*2.0-1.0,f; vec3 A=a.xyz,B=b.xyz; float larg=mod(c.y,10.0);
  vec3 p,q; if(uTipo==0){ k/=8.0; larg=0.5; vec3 m=(A+B)*0.5+cross(normalize(A-B+1e-5),normalize(A+1e-5))*length(A-B)*a.w*1.1; 
      float u=1.0-k,k2=k+0.05,u2=1.0-k2; p=u*u*A+2.0*u*k*m+k*k*B; q=u2*u2*A+2.0*u2*k2*m+k2*k2*B; }
  else { k=min(k,1.0); p=mix(A,B,k); q=p+(B-A)*0.5; if(k>0.5){ q=p; p=B; q=B+(B-A)*0.5; } }
  vec3 o=olho(poe(p)); gl_Position=fita(o,olho(poe(q)),l,larg,f,vLado); vMeio=abs(vLado); vK=step(9.5,c.y); vY=p.y;
  if(uTipo==0){ float z=(o.z-uPos.z)/uRaio; vA=c.x*f*(0.3+2.2*smoothstep(-0.7,0.8,z)); vK=smoothstep(0.05,0.75,z); float u=k; vH=b.w>0.0?exp(-q2v((b.w*1.3-0.1-u)*5.0))*3.0:0.0; }
  else { float t=mix(a.w,b.w,k); vH=exp(-q2v((uDes-t)*26.0))*step(uDes,0.999)*4.0; vA=c.x*f*step(t,uDes)*mix(1.0,uAceso,vK)*(1.0-uSome); } }`;
const SEGM_FS = `#version 300 es
precision highp float; in float vLado,vMeio,vA,vH,vK,vY; uniform highp int uTipo; uniform float uT,uLuz; out vec4 o;${COR}
void main(){ float al=smoothstep(vMeio,vMeio-1.6,abs(vLado)); vec3 c=uTipo==0?mix(mix(azul()*1.3,gelo(),0.45),mix(gelo(),quente(),0.5),vK):gelo();
  if(uTipo==1){ float faixa=exp(-q2((fract(vY*0.4-uT*0.22)-0.5)*16.0)); c=mix(c,quente(),vK*0.3)*(1.0+faixa*1.6); }
  o=vec4((c*vA+quente()*vH*min(vA*2.0,1.0))*al*uLuz,0.0); }`;

// anéis da bola e da base do holograma: giroscópio com divisões
const ANEL_VS = `#version 300 es
precision highp float;${CAM}${FITA}
layout(location=0) in vec4 a; layout(location=1) in vec4 b; uniform vec3 uPos; uniform float uRaio,uT,uNivel,uBase,uMostra; uniform vec2 uTomba; out float vLado,vMeio,vA,vG,vD,vF,vH;
vec3 pt(float g){ vec3 p=vec3(cos(g),sin(g),0.0)*a.x*(1.0+0.05*uNivel*a.x); float i=b.x+uTomba.x*(0.7+0.3*a.x)+(uBase>0.5?0.0:0.16*sin(uT*0.4+a.x*9.0)),j=b.y+uTomba.y*(0.7+0.3*a.x)+(uBase>0.5?0.0:0.16*cos(uT*0.33+a.x*7.0));
  p=vec3(p.x,p.y*cos(i)-p.z*sin(i),p.y*sin(i)+p.z*cos(i)); return uPos+vec3(p.x*cos(j)+p.z*sin(j),p.y,-p.x*sin(j)+p.z*cos(j))*uRaio; }
void main(){ float g=float(gl_VertexID/2)/120.0*${TAU},l=float(gl_VertexID%2)*2.0-1.0,f; vec3 o=olho(pt(g));
  gl_Position=fita(o,olho(pt(g+0.03)),l,a.y*uRaio*820.0*uZoom,f,vLado); vMeio=abs(vLado); vG=g/${TAU}+uT*b.z; vD=a.z; vF=a.w; vH=b.w; float z=(o.z-uPos.z)/uRaio; vA=f*abs(b.w)*(0.45+0.55*smoothstep(-0.8,0.8,z))*uMostra; }`;
const ANEL_FS = `#version 300 es
precision highp float; in float vLado,vMeio,vA,vG,vD,vF,vH; uniform float uLuz; out vec4 o;${COR}
void main(){ float x=fract(vG*vD),w=fwidth(vG*vD); float k=vF>=1.0?1.0:smoothstep(0.0,w,x)*smoothstep(vF+w,vF,x);
  o=vec4((vH<0.0?ouro():mix(azul()*1.5,gelo(),0.55))*vA*k*smoothstep(vMeio,vMeio-1.6,abs(vLado))*uLuz,0.0); }`;

// poeira no ar, em ruído rotacional; perto da lente vira disco de bokeh
const PO_VS = `#version 300 es
precision highp float;${CAM}
layout(location=0) in vec4 a; uniform float uT,uAtiv; out float vA,vC;
void main(){ vec3 p=a.xyz; float t=uT*0.05; for(int i=0;i<3;i++){ float e=float(i+1)*2.1; p+=vec3(sin(e*p.y+t*3.0+a.w*6.0)-cos(e*p.z-t),sin(e*p.z+t*2.0)-cos(e*p.x+t*3.0),sin(e*p.x-t*2.0)-cos(e*p.y+t))*0.05/float(i+1); }
  vec3 o=olho(p); vec4 s=tela(o); gl_Position=s; float c=min(abs(o.z-uFoco.x)*0.035,0.05)*uRes.y, n=(0.9+a.w*1.3)*uRes.y/820.0; gl_PointSize=min(n+c,64.0); vC=c;
  vA=(0.5+0.5*sin(uT*(0.4+a.w)+a.w*50.0))*1.5*n*n/((n+c)*(n+c))*(1.0+uAtiv)+0.006*step(14.0,c)*a.w; }`;
const PO_FS = `#version 300 es
precision highp float; in float vA,vC; out vec4 o;${COR}
void main(){ float r=length(gl_PointCoord-0.5)*2.0, b=vC>9.0?smoothstep(1.0,0.82,r)*(0.6+0.35*smoothstep(0.5,0.9,r)):smoothstep(1.0,0.0,r)*1.6; o=vec4(gelo()*b*vA,0.0); }`;

// núcleo e casca de vidro da bola
const NUCLEO_VS = `#version 300 es
precision highp float;${CAM}
uniform vec3 uPos; uniform float uRaio; out vec2 vUv; void main(){ vec2 q=vec2(gl_VertexID&1,(gl_VertexID>>1)&1)*2.0-1.0; vUv=q*1.5; vec4 p=tela(olho(uPos)); p.xy+=q*1.5*uRaio*uZoom*2.0*vec2(uRes.y/uRes.x,1.0); gl_Position=p; }`;
const NUCLEO_FS = `#version 300 es
precision highp float; in vec2 vUv; uniform float uT,uNivel,uAtiv,uLuz; out vec4 o;${COR}
float n2(vec2 p){ vec2 i=floor(p),f=fract(p); f=f*f*(3.0-2.0*f); vec4 h=fract(sin(vec4(0,1,57,58)+dot(i,vec2(1,57)))*43758.5); return mix(mix(h.x,h.y,f.x),mix(h.z,h.w,f.x),f.y); }
void main(){ float r=length(vUv),g=atan(vUv.y,vUv.x); float pl=n2(vec2(g*2.6+2.0*sin(r*4.0-uT*0.8),r*5.0-uT*1.1))*n2(vec2(-g*3.3,r*8.0-uT*1.7));
  float nu=0.15+0.2*uNivel; vec3 c=quente()*(1.3*exp(-q2(r/(nu*0.4)))+0.25*exp(-q2(r/(nu*0.9)))); c+=gelo()*0.2*exp(-q2(r/(nu*2.1)));
  float some=smoothstep(1.45,0.2,r); c+=azul()*some*some*(0.018+0.2*pl)*(1.0+uNivel+0.5*uAtiv);
  o=vec4(c*uLuz,some*0.35*uLuz); }`;

// abertura: fios de energia entram pelos dois lados e se enrolam na bola
const JATO_VS = `#version 300 es
precision highp float;${CAM}${FITA}
layout(location=0) in vec4 a; layout(location=1) in vec4 b; uniform vec3 uPos; uniform float uRaio,uT,uJato; out float vLado,vMeio,vA,vU,vG;
vec3 volta(float g){ vec3 p=vec3(cos(g)*a.x,sin(g),0.0); p=vec3(p.x,p.y*cos(b.y)-p.z*sin(b.y),p.y*sin(b.y)+p.z*cos(b.y)); return vec3(p.x*cos(b.z)+p.z*sin(b.z),p.y,-p.x*sin(b.z)+p.z*cos(b.z))*uRaio*b.x; }
vec3 pt(float u){ vec3 s0=volta(0.0),tg=(volta(0.05)-s0)*20.0; if(u>0.6) return uPos+volta((u-0.6)*19.0);
  float k=u/0.6,v=1.0-k; vec3 A=vec3(a.x*1.25,a.y*0.62+0.06*sin(uT*1.3+a.z*9.0),b.w*0.5),B=vec3(a.x*0.72,a.y*0.34+0.06*sin(uT*1.7+a.z*14.0),b.w*0.3),C=s0-tg*0.45;
  float on=k*v*4.0; A.y+=on*0.07*sin(k*7.0-uT*3.1+a.z*19.0); C.y+=on*0.09*sin(k*9.0-uT*2.3+a.z*31.0);
  return uPos*k+v*v*v*A+3.0*v*v*k*B+3.0*v*k*k*C+k*k*k*s0; }
void main(){ float u=float(gl_VertexID/2)/72.0,l=float(gl_VertexID%2)*2.0-1.0,f; float cab=clamp(uJato*1.7-a.w*0.5,0.0,1.0),rabo=clamp((uJato-0.66)*4.2-a.w*0.4,0.0,1.01);
  float uu=mix(rabo,cab,u); vec3 o=olho(pt(uu)); gl_Position=fita(o,olho(pt(uu+0.006)),l,1.5,f,vLado); vMeio=abs(vLado); vU=uu; vG=a.x;
  vA=f*(0.16+2.4*pow(0.5+0.5*sin(uu*21.0-uT*10.0+a.z*40.0),7.0))*smoothstep(0.0,0.04,cab-rabo)*(0.5+a.z)*(0.35+0.65*smoothstep(0.0,0.3,u))+1.6*f*smoothstep(0.96,1.0,u)*step(cab,0.99); vA*=mix(1.0,0.2,smoothstep(0.48,0.66,uu)); }`;
const JATO_FS = `#version 300 es
precision highp float; in float vLado,vMeio,vA,vU,vG; out vec4 o;${COR}
void main(){ vec3 c=mix(vG<0.0?ouro():gelo(),quente(),min(vA*0.11,0.45)); c=mix(c,gelo(),smoothstep(0.6,1.0,vU)*0.55); o=vec4(c*vA*smoothstep(vMeio,vMeio-1.6,abs(vLado)),0.0); }`;

const CHEIA = `#version 300 es
out vec2 vUv; void main(){ vec2 p=vec2((gl_VertexID<<1)&2,gl_VertexID&2); vUv=p; gl_Position=vec4(p*2.0-1.0,0,1); }`;
// névoa: fbm com deformação de domínio, iluminada pela bola e pela palavra
const NEVOA_FS = `#version 300 es
precision highp float; in vec2 vUv; uniform float uT,uNivel,uAspecto; uniform vec3 uBola; uniform float uAbre; out vec4 o;${COR}
float n2(vec2 p){ vec2 i=floor(p),f=fract(p); f=f*f*(3.0-2.0*f); vec4 h=fract(sin(vec4(0,1,57,58)+dot(i,vec2(1,57)))*43758.5); return mix(mix(h.x,h.y,f.x),mix(h.z,h.w,f.x),f.y); }
float fb(vec2 p){ float s=0.0,a=0.5; for(int i=0;i<4;i++){ s+=a*n2(p); p=mat2(1.6,1.2,-1.2,1.6)*p; a*=0.5; } return s; }
void main(){ vec2 p=(vUv-0.5)*vec2(uAspecto,1.0); vec2 w=vec2(fb(p*2.2+uT*0.03),fb(p*2.2+7.0-uT*0.025)); float n=fb(p*2.6+w*2.2); n=smoothstep(0.28,0.95,n);
  float db=length(p-uBola.xy); float l=0.085*exp(-db*db*(5.0+14.0*uAbre))+0.035*uAbre*exp(-dot(p*vec2(1.0,2.0),p*vec2(1.0,2.0))*3.5)+0.010;
  o=vec4(mix(azul(),gelo(),0.12)*n*l*(1.0+0.7*uNivel)*2.4+azul()*0.0035,1.0); }`;
const DESCE_FS = `#version 300 es
precision highp float; in vec2 vUv; uniform sampler2D uTex; uniform vec2 uPx; uniform float uCorte; out vec4 o;
vec3 s(vec2 d){ return clamp(texture(uTex,vUv+d*uPx).rgb,0.0,24.0); }
void main(){ vec3 c=(s(vec2(0))*4.0+s(vec2(1,1))+s(vec2(-1,1))+s(vec2(1,-1))+s(vec2(-1,-1)))/8.0; float l=max(c.r,max(c.g,c.b)); o=vec4(c*(uCorte>0.0?smoothstep(uCorte*0.4,uCorte*2.2,l):1.0),1.0); }`;
const SOBE_FS = `#version 300 es
precision highp float; in vec2 vUv; uniform sampler2D uTex; uniform vec2 uPx; uniform float uPeso; out vec4 o;
vec3 s(float x,float y){ return texture(uTex,vUv+vec2(x,y)*uPx).rgb; }
void main(){ o=vec4((s(-2.0,0.0)+s(2.0,0.0)+s(0.0,2.0)+s(0.0,-2.0)+2.0*(s(1.0,1.0)+s(-1.0,1.0)+s(1.0,-1.0)+s(-1.0,-1.0)))/12.0*uPeso,1.0); }`;
const RISCO_FS = `#version 300 es
precision highp float; in vec2 vUv; uniform sampler2D uTex; uniform vec2 uPx; uniform vec3 uBola; uniform float uModo; out vec4 o;
void main(){ vec3 c=vec3(0); float t=0.0; if(uModo<0.5){ for(int i=-9;i<=9;i++){ float w=exp(-abs(float(i))*0.26); c+=texture(uTex,vUv+vec2(float(i)*uPx.x,0)).rgb*w; t+=w; } }
  else { vec2 d=(uBola.xy-vUv)*0.032; vec2 p=vUv; float w=1.0; for(int i=0;i<24;i++){ c+=min(texture(uTex,p).rgb,vec3(0.6))*w; t+=1.0; p+=d; w*=0.96; } } o=vec4(c/t,1.0); }`;
const LENTE_FS = `#version 300 es
precision highp float; in vec2 vUv; uniform sampler2D uCena,uBrilho,uRisco,uNevoa,uFeixe; uniform vec2 uRes; uniform float uT,uImpacto,uNivel,uFirme; uniform vec3 uRiscoCor; out vec4 o;
float ra(vec2 p){ vec3 q=fract(vec3(p.xyx)*0.1031); q+=dot(q,q.yzx+33.33); return fract((q.x+q.y)*q.z); }
void main(){ vec2 d=vUv-0.5; float r2=dot(d,d); vec2 ab=d*r2*(0.005+0.05*uImpacto); 
  vec4 m=texture(uCena,vUv); vec3 c=vec3(texture(uCena,vUv+ab).r,m.g,texture(uCena,vUv-ab).b); vec3 b=texture(uBrilho,vUv).rgb;
  c+=texture(uNevoa,vUv).rgb*(1.0-m.a*0.85)+b*(0.20+0.10*uNivel+0.35*uImpacto); float livre=1.0-0.88*uFirme; c+=texture(uRisco,vUv).rgb*uRiscoCor*(0.55+0.9*uImpacto)*livre; c+=texture(uFeixe,vUv).rgb*mix(vec3(1.0),uRiscoCor,0.8)*0.16*livre;
  c*=mix(1.0,0.30,smoothstep(0.16,0.62,r2*1.15)); c*=1.18*(1.0+0.35*uImpacto);
  c=clamp((c*(2.51*c+0.03))/(c*(2.43*c+0.59)+0.14),0.0,1.0); c=pow(c,vec3(0.4545));
  float g=ra(gl_FragCoord.xy+fract(uT)*517.0)-0.5; c+=g*0.016*(1.0-0.6*c.g); o=vec4(c,1.0); }`;

// a palavra pronta: letra de verdade, com contorno nítido, que surge quando o enxame chega ao lugar
const LETRA_VS = `#version 300 es
precision highp float;${CAM}
uniform vec4 uCaixa; out vec2 vUv; out float vX;
void main(){ vec2 q=vec2(gl_VertexID&1,(gl_VertexID>>1)&1); vec3 p=vec3(uCaixa.x+q.x*uCaixa.z,uCaixa.y-q.y*uCaixa.w,0.1); vUv=q; vX=p.x; gl_Position=tela(olho(p)); }`;
const LETRA_FS = `#version 300 es
precision highp float; in vec2 vUv; in float vX; uniform sampler2D uTex; uniform float uT,uLuz,uNivel; out vec4 o;${COR}
void main(){ float a=texture(uTex,vUv,-0.6).a;
  float y=clamp((vUv.y-0.2)/0.6,0.0,1.0), onda=exp(-q2((vX-(fract(uT*0.28)*2.6-1.3))*6.0));
  vec3 c=mix(mix(quente(),gelo(),0.25)*0.72,mix(gelo(),azul(),0.55)*0.62,y*y*(3.0-2.0*y))+quente()*onda*0.5; c*=(1.0+uNivel*0.25);
  o=vec4(c*a*uLuz,a*uLuz); }`;

function sorteio(s: number) { return () => (s = (s * 16807) % 2147483647) / 2147483647; }

const FONTE_PALAVRA = '800 200px "Geist Variable","Bahnschrift","Segoe UI",sans-serif';
/** Células bem encaixadas dentro das letras (disco de Poisson): x, y e o lado. */
export function celulas(palavra: string, n: number, larg: number, alt: number, fonte = FONTE_PALAVRA) {
  const c = document.createElement('canvas'), g = c.getContext('2d', { willReadFrequently: true })!, esp = '10px';
  const arma = () => { g.font = fonte; (g as unknown as { letterSpacing: string }).letterSpacing = esp; };
  arma(); const w = Math.ceil(g.measureText(palavra).width) + 24, h = 260; c.width = w; c.height = h; arma();
  g.fillText(palavra, 12, 200);
  const px = g.getImageData(0, 0, w, h).data, dentro: number[] = [];
  for (let i = 0; i < w * h; i++) if (px[i * 4 + 3] > 140) dentro.push(i);
  const r = Math.sqrt((0.68 * dentro.length) / n), q = r / Math.SQRT2, gw = Math.ceil(w / q), gh = Math.ceil(h / q), grade = new Int32Array(gw * gh).fill(-1), rnd = sorteio(palavra.length * 7919 + 13), p: number[] = [];
  for (let k = 0; k < n * 26; k++) {
    const i = dentro[(rnd() * dentro.length) | 0], x = (i % w) + rnd(), y = ((i / w) | 0) + rnd(), gx = (x / q) | 0, gy = (y / q) | 0;
    let ok = true;
    for (let v = Math.max(0, gy - 2); ok && v <= Math.min(gh - 1, gy + 2); v++) for (let u = Math.max(0, gx - 2); u <= Math.min(gw - 1, gx + 2); u++) { const j = grade[v * gw + u]; if (j >= 0 && (p[j] - x) ** 2 + (p[j + 1] - y) ** 2 < r * r) { ok = false; break; } }
    if (ok) { grade[gy * gw + gx] = p.length; p.push(x, y); }
  }
  const k = Math.min(larg / w, alt / 146), o = new Float32Array(p.length);
  for (let i = 0; i < p.length; i += 2) { o[i] = (p[i] - w / 2) * k; o[i + 1] = (127 - p[i + 1]) * k; }
  return { pts: o, lado: r * k * 1.2 };
}

type Prog = { p: WebGLProgram; u: Record<string, WebGLUniformLocation | null> };
type Alvo = { fb: WebGLFramebuffer; tx: WebGLTexture; w: number; h: number };
type Malha = { v: WebGLVertexArrayObject; b: WebGLBuffer; n: number };

export class Palco {
  private pr: Record<string, Prog> = {};
  private al: Record<string, Alvo> = {};
  private me: Record<string, Malha> = {};
  private malha: Mesh; private no: Float32Array; private ar: Float32Array; private pulso: Float32Array;
  private cel = new Float32Array(CEL * 12); private vel = new Float32Array(CEL * 3); private alvo = new Float32Array(CEL * 5);
  private palavra = ''; private usadas = 0; private idade = 9; private veu = 0; private corre = 0; private cam = 0; private foco = 0;
  private holo: Figura | null = null; private some = 1; private holoPronto = new Map<Figura, Malha>(); private luzGeral = 0;
  private tex!: WebGLTexture; private vazio!: WebGLVertexArrayObject;
  /** onde a bola está na tela, 0..1 (para quem põe rótulo ao lado) */
  bola = { x: 0.5, y: 0.5, raio: 0.25 };

  static create(canvas: HTMLCanvasElement, rotulos: string[] = []): Palco | null {
    const gl = canvas.getContext('webgl2', { alpha: false, antialias: false, powerPreference: 'low-power' });
    if (!gl || !gl.getExtension('EXT_color_buffer_float') && !gl.getExtension('EXT_color_buffer_half_float')) return null;
    try { return new Palco(gl, rotulos); } catch (e) { console.warn('[palco] indisponível:', (e as Error).message); return null; }
  }

  private constructor(private gl: WebGL2RenderingContext, rotulos: string[]) {
    gl.getExtension('OES_texture_float_linear');
    const P: [string, string, string][] = [['fio', FIO_VS, FIO_FS], ['pacote', PACOTE_VS, PACOTE_FS], ['traco', TRACO_VS, TRACO_FS], ['texto', TEXTO_VS, TEXTO_FS], ['cel', CEL_VS, CEL_FS], ['letra', LETRA_VS, LETRA_FS], ['segm', SEGM_VS, SEGM_FS], ['anel', ANEL_VS, ANEL_FS], ['jato', JATO_VS, JATO_FS], ['po', PO_VS, PO_FS], ['nucleo', NUCLEO_VS, NUCLEO_FS], ['nevoa', CHEIA, NEVOA_FS], ['desce', CHEIA, DESCE_FS], ['sobe', CHEIA, SOBE_FS], ['risco', CHEIA, RISCO_FS], ['lente', CHEIA, LENTE_FS]];
    for (const [n, v, f] of P) this.pr[n] = this.programa(n, v, f);
    this.vazio = gl.createVertexArray()!;
    this.malha = makeMesh(400, 130, 3, 0);
    const e = this.malha.edges.length / 2; this.no = new Float32Array(this.malha.seed.length * 3); this.ar = new Float32Array(e * 10); this.pulso = new Float32Array(e).fill(-1);
    this.viz = Array.from({ length: this.malha.seed.length }, () => []); this.malha.edges.forEach((n, i) => this.viz[n].push(i >> 1));
    this.me.bola = this.vao(this.ar, [4, 4, 2], 1, true);
    this.fios(); this.tracos(); this.textos(rotulos); this.aneis(); this.poeira(); this.jatos();
    const r = sorteio(31); for (let i = 0; i < CEL; i++) { const a = r() * TAU, R = 0.35 + r() * 0.4; this.cel.set([R * Math.cos(a), R * Math.sin(a) * 0.5, r() * 0.3 - 0.1, 0.004, 0, r(), (r() - 0.5) * 0.7, r()], i * 12); }
    this.me.cel = this.vao(this.cel, [4, 4, 4], 1, true);
  }

  private programa(nome: string, vs: string, fs: string): Prog {
    const gl = this.gl, p = gl.createProgram()!;
    for (const [t, s] of [[gl.VERTEX_SHADER, vs], [gl.FRAGMENT_SHADER, fs]] as const) { const h = gl.createShader(t)!; gl.shaderSource(h, s); gl.compileShader(h); if (!gl.getShaderParameter(h, gl.COMPILE_STATUS)) throw new Error(`${nome}: ${gl.getShaderInfoLog(h)}`); gl.attachShader(p, h); }
    gl.linkProgram(p); if (!gl.getProgramParameter(p, gl.LINK_STATUS)) throw new Error(`${nome}: ${gl.getProgramInfoLog(p)}`);
    const u: Prog['u'] = {}; for (let i = 0; i < (gl.getProgramParameter(p, gl.ACTIVE_UNIFORMS) as number); i++) { const a = gl.getActiveUniform(p, i)!; u[a.name] = gl.getUniformLocation(p, a.name); }
    return { p, u };
  }
  private vao(d: Float32Array, partes: number[], div = 1, dinamico = false): Malha {
    const gl = this.gl, v = gl.createVertexArray()!, b = gl.createBuffer()!, n = partes.reduce((s, x) => s + x, 0); let o = 0;
    gl.bindVertexArray(v); gl.bindBuffer(gl.ARRAY_BUFFER, b); gl.bufferData(gl.ARRAY_BUFFER, d, dinamico ? gl.DYNAMIC_DRAW : gl.STATIC_DRAW);
    partes.forEach((x, i) => { gl.enableVertexAttribArray(i); gl.vertexAttribPointer(i, x, gl.FLOAT, false, n * 4, o); gl.vertexAttribDivisor(i, div); o += x * 4; }); gl.bindVertexArray(null);
    return { v, b, n: d.length / n };
  }

  private fios() {
    const r = sorteio(77), F: number[] = [], K: number[] = [], { voz, acao, decisao, fala } = PONTOS;
    const fio = (a: V3, b: V3, c: V3, d: V3, at: number, lg: number, luz: number, cor = 0) => { const f = [...a, at, ...b, lg, ...c, luz, ...d, cor]; F.push(...f); return f; };
    const corre = (f: number[], ouro = 0) => K.push(...f, r(), 0.05 + r() * 0.09, 0.03 + r() * 0.06, ouro);
    const fim = (k: number): V3 => [REGUA + 0.06 * (1 - k * k), k * 0.56, 0.06 * Math.cos(k * 1.5)];
    for (let i = 0; i < 120; i++) {
      const k = -1 + (2 * i) / 119, fx = Math.round(k * 6) / 6, z = (r() - 0.5) * 0.5;
      const f = fio(decisao, [-0.16 + r() * 0.1, fx * 0.24 + (r() - 0.5) * 0.03, z], [0.2 + r() * 0.3, fx * 0.5 + k * 0.1, z * 0.7], fim(k), 0.1 + r() * 0.35, 1, 0.10 + 0.34 * r() ** 3); if (r() < 0.16) corre(f);
    }
    for (const [p, n, l] of [[acao, 26, 1], [fala, 30, -1]] as const) for (let i = 0; i < n; i++) { const k = l * (0.8 - (i / n) * 1.6), z = (r() - 0.5) * 0.4; const f = fio(p, [p[0] + 0.1 + r() * 0.14, p[1] - l * (0.02 + r() * 0.12), z], [0.35 + r() * 0.3, k * 0.42, z], fim(k), 0.3 + r() * 0.35, 1, 0.07 + 0.22 * r() ** 2); if (r() < 0.2) corre(f); }
    for (let i = 0; i < 84; i++) { const k = -1 + (2 * i) / 83, a = k * 1.4, d: V3 = [voz[0] - 0.03 - 0.19 * Math.cos(a), voz[1] + 0.5 * Math.sin(a), -0.05 * Math.cos(a)]; const f = fio(d, [d[0] + 0.07, d[1], 0.05], [voz[0] - 0.03, voz[1] + k * 0.32, 0.07], voz, r() * 0.25, 1, 0.14 + 0.3 * r() ** 2); if (r() < 0.16) corre(f); }
    for (const x of [0, -0.014, -0.05]) fio([voz[0] - 0.06 + x, voz[1] + 0.5, 0], [voz[0] - 0.31 + x, voz[1] + 0.33, 0], [voz[0] - 0.31 + x, voz[1] - 0.33, 0], [voz[0] - 0.06 + x, voz[1] - 0.5, 0], 0.05, x < -0.02 ? 1 : 1.6, x < -0.02 ? 0.2 : 0.7);
    // o caminho do pedido: dourado, único
    for (const [o, m] of [[voz, decisao], [decisao, [REGUA + 0.055, 0.11, 0.055] as V3]] as const) { const f = fio(o, [o[0] + (m[0] - o[0]) * 0.4, o[1] - 0.02, 0.1], [o[0] + (m[0] - o[0]) * 0.6, m[1] * 1.15, 0.1], m, 0.55, 1.6, 0.75, 1); for (let i = 0; i < 4; i++) corre(f, 1); }
    this.me.fio = this.vao(new Float32Array(F), [4, 4, 4, 4]); this.me.pacote = this.vao(new Float32Array(K), [4, 4, 4, 4, 4]);
  }
  private tracos() {
    const r = sorteio(5), t: number[] = [], p = (...v: number[]) => t.push(...v);
    for (let i = 0; i < 200; i++) { const k = -1 + (2 * i) / 199, m = i % 10 === 0, x = REGUA + 0.06 * (1 - k * k), z = 0.06 * Math.cos(k * 1.5); p(x + 0.01, k * 0.56, z, m ? 0.028 : 0.012, 0.0016, 0.5 + Math.abs(k) * 0.3, m ? 1.1 : 0.45, 1); p(REGUA + 0.48 + 0.04 * (1 - k * k), k * 0.56, 0.02, m ? 0.02 : 0.009, 0.0016, 0.6, 0.5, 1); }
    for (const q of Object.values(PONTOS)) p(q[0], q[1], q[2] + 0.01, 0.03, 0.03, q[0] < -0.6 ? -1 : 0.05, 1.5, 2);
    this.me.traco = this.vao(new Float32Array(t), [4, 4]);
  }
  private textos(rotulos: string[]) {
    const gl = this.gl, c = document.createElement('canvas'), g = c.getContext('2d')!, W = (c.width = 4096), H = (c.height = 1024), d: number[] = [], r = sorteio(3); let x = 12, y = 64; // letras no tamanho em que aparecem numa tela 4K: esticadas, borravam
    g.fillStyle = '#fff'; g.textBaseline = 'middle';
    const poe = (s: string, px: number, py: number, pz: number, alt: number, ini: number, ouro = 0, some = 0, forte = false) => { g.font = `${forte ? 700 : 600} 64px "Bahnschrift","Geist Variable","Segoe UI",sans-serif`; const w = Math.ceil(g.measureText(s).width) + 16; if (x + w > W - 12) { x = 12; y += 104; } if (y > H - 52) return; g.fillText(s, x + 8, y); d.push(px, py, pz, (w * alt) / 92, alt, x / W, (y + 46) / H, w / W, 92 / H, ini, ouro, some); x += w + 28; };
    for (const k of Object.keys(PONTOS) as (keyof typeof PONTOS)[]) { const q = PONTOS[k]; poe(NOMES[k], q[0] + 0.026, q[1] - 0.001, q[2] + 0.02, 0.036, k === 'voz' ? -1 : 0.55, 0, k === 'decisao' ? 1 : 0, true); }
    rotulos = rotulos.filter((x) => x.length <= 20); const n = rotulos.length ? 25 : 0; for (let i = 7; i < n; i++) { const k = 1 - (2 * (i + 0.5)) / n, alvo = i === 11; poe(rotulos[i % Math.max(1, rotulos.length)] ?? '', REGUA + 0.06 * (1 - k * k) + 0.032, k * 0.56, 0.06 * Math.cos(k * 1.5), alvo ? 0.034 : 0.022, 0.55 + r() * 0.2, alvo ? 1 : 0, alvo ? 2 : 0, alvo); }
    this.tex = gl.createTexture()!; gl.bindTexture(gl.TEXTURE_2D, this.tex); gl.texImage2D(gl.TEXTURE_2D, 0, gl.ALPHA, gl.ALPHA, gl.UNSIGNED_BYTE, c); gl.generateMipmap(gl.TEXTURE_2D); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR_MIPMAP_LINEAR);
    this.me.texto = this.vao(new Float32Array(d), [4, 4, 4]);
  }
  private aneis() {
    // raio, espessura, divisões, cheio | inclinação x, y, giro, luz
    const A = [[1.551, 0.073, 180, 0.21, 0, 0, 0.0083, 0.17], [1.551, 0.129, 12, 0.025, 0, 0, 0.0083, 0.34], [1.389, 0.02, 3, 0.805, 0, 0, -0.025, 0.3], [1.26, 0.057, 19, 0.745, 0, 0, 0.0143, 0.07], [1.131, 0.012, 2, 0.477, 0, 0, -0.045, 0.34], [1.002, 0.024, 4, 0.333, 0, 0, 0.033, 0.22], [0.905, 0.008, 1, 1, 0, 0, 0, 0.12]].flat(); // os mesmos anéis da tela clássica
    const B = [[1.18, 0.006, 1, 1, 1.38, 0, 0, 0.7], [1.36, 0.01, 4, 0.72, 1.38, 0, -0.04, 0.9]].flat();
    this.me.anelA = this.vao(new Float32Array(A), [4, 4]); this.me.anelB = this.vao(new Float32Array(B), [4, 4]);
  }
  private jatos() { const r = sorteio(17), p: number[] = []; for (let i = 0; i < 300; i++) p.push(i % 2 ? 1 : -1, (r() - 0.5) * (0.5 + r()), r(), r(), 0.72 + r() * 0.36, r() * TAU, r() * TAU, r() - 0.5); this.me.jato = this.vao(new Float32Array(p), [4, 4]); }
  private poeira() { const r = sorteio(99), p: number[] = []; for (let i = 0; i < 260; i++) p.push((r() - 0.5) * 2.6, (r() - 0.5) * 1.5, i < 7 ? 0.65 + r() * 0.45 : (r() - 0.6) * 1.3, r()); this.me.po = this.vao(new Float32Array(p), [4], 0); }

  /** Acende sinapses na bola, como a esfera clássica. */
  dispara(n: number) { for (let i = 0; i < n; i++) this.pulso[(Math.random() * this.pulso.length) | 0] = 0; }
  escreve(p: string) {
    if (p === this.palavra) return; const antes = this.usadas, r = sorteio(p.length * 31 + 7); this.palavra = p; this.idade = 0; this.usadas = 0;
    const livre = (i: number) => { const a = r() * TAU, R = 0.3 + 0.35 * r(); this.alvo.set([R * Math.cos(a) * 1.25, 0.04 + R * Math.sin(a) * 0.72, r() * 0.5 - 0.3, 0.0035 + 0.002 * r(), r() * 0.3], i * 5); };
    if (!p) { for (let i = 0; i < CEL; i++) livre(i); return; }
    const { pts, lado } = celulas(p, CEL * 0.9, 0.84, 0.14), n = Math.min(CEL, pts.length / 2), o = Array.from({ length: n }, (_, i) => i);
    for (let i = n - 1; i > 0; i--) { const j = (r() * (i + 1)) | 0; [o[i], o[j]] = [o[j], o[i]]; }
    this.usadas = n; this.molda(p);
    for (let i = 0; i < CEL; i++) {
      if (i >= n) { livre(i); continue; }
      const x = pts[o[i] * 2]; this.alvo.set([x, pts[o[i] * 2 + 1] - 0.245, 0.1 + (r() < 0.12 ? r() * 0.02 : 0), lado * (0.86 + 0.24 * r()), 0.02 + (x + 0.55) * 0.16 + r() * 0.06], i * 5);
      if (i >= antes && this.cel[i * 12 + 4] < 0.05) { this.cel[i * 12] = (r() - 0.5) * 0.5; this.cel[i * 12 + 1] = 0.1 + (r() - 0.5) * 0.4; this.cel[i * 12 + 2] = -0.2 + r() * 0.4; }
      for (let e = 0; e < 3; e++) this.vel[i * 3 + e] += (r() - 0.5) * 1.1;
    }
  }
  private letra: WebGLTexture | null = null; private caixa: [number, number, number, number] = [0, 0, 0, 0];
  /** A mesma palavra do enxame, no mesmo lugar, desenhada na resolução da tela. */
  private molda(p: string) {
    const gl = this.gl, c = document.createElement('canvas'), g = c.getContext('2d')!, arma = (px: number) => { g.font = FONTE_PALAVRA.replace('200px', `${px}px`); (g as unknown as { letterSpacing: string }).letterSpacing = `${px / 20}px`; };
    arma(200); const w = Math.ceil(g.measureText(p).width) + 24, f = Math.min(2.6, 4000 / w), k = Math.min(0.84 / w, 0.14 / 146); c.width = Math.ceil(w * f); c.height = Math.ceil(260 * f); arma(200 * f); g.fillStyle = '#fff'; g.fillText(p, 12 * f, 200 * f);
    this.letra ??= gl.createTexture()!; gl.bindTexture(gl.TEXTURE_2D, this.letra); gl.texImage2D(gl.TEXTURE_2D, 0, gl.ALPHA, gl.ALPHA, gl.UNSIGNED_BYTE, c); gl.generateMipmap(gl.TEXTURE_2D);
    for (const [a, b] of [[gl.TEXTURE_MIN_FILTER, gl.LINEAR_MIPMAP_LINEAR], [gl.TEXTURE_MAG_FILTER, gl.LINEAR], [gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE], [gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE]] as const) gl.texParameteri(gl.TEXTURE_2D, a, b);
    this.caixa = [(-w / 2) * k, 127 * k - 0.245, w * k, 260 * k];
  }
  /** Escolhe o aparelho que o holograma desenha; null o desfaz em pó. */
  mostra(d: Figura | null) {
    if (d && !this.holoPronto.has(d)) { const p = d.startsWith('ic:') ? pecaDe(d.slice(3)) : segmentos(d as Desenho); if (p) this.holoPronto.set(d, this.vao(p, [4, 4, 2])); else d = null; }
    if (d && d !== this.holo) { this.holo = d; this.some = 0; } this.sair = !d;
  }
  private sair = true;
  /** fios que saem de cada neurônio */
  private viz: number[][] = [];
  private cores = tons('#3d95ff'); private cor = '';
  pinta(hex: string) { if (hex !== this.cor) { this.cor = hex; this.cores = tons(hex); } }

  private move(q: Quadro) {
    const { cel, vel, alvo } = this; let s = Math.min(q.dt, 0.1);
    while (s > 1e-4) {
      const h = Math.min(s, 1 / 90), at = Math.exp(-13 * h); s -= h; this.idade += h;
      for (let i = 0; i < CEL; i++) {
        const c = i * 12, v = i * 3, a = i * 5, na = i < this.usadas, lig = this.idade > alvo[a + 4], x = cel[c], y = cel[c + 1], z = cel[c + 2];
        const k = na ? (lig ? 190 : 0) : 7, tu = na ? (lig ? 0 : 1) : 0.55, f = 5.5, T = q.t * 0.9, w = tu * 2.6; // ruído rotacional enquanto viaja
        vel[v] = vel[v] * at + ((alvo[a] - x) * k + w * (Math.sin(f * y + T) - Math.cos(f * z - T))) * h;
        vel[v + 1] = vel[v + 1] * at + ((alvo[a + 1] - y) * k + w * (Math.sin(f * z + T * 1.3) - Math.cos(f * x + T))) * h;
        vel[v + 2] = vel[v + 2] * at + ((alvo[a + 2] - z) * k + w * 0.6 * (Math.sin(f * x - T) - Math.cos(f * y + T))) * h;
        for (let e = 0; e < 3; e++) { cel[c + e] += vel[v + e] * h * 4; cel[c + 8 + e] = vel[v + e] * 4; }
        cel[c + 3] += (alvo[a + 3] - cel[c + 3]) * (1 - Math.exp(-8 * h)); cel[c + 4] += ((na ? 1 : 0) - cel[c + 4]) * (1 - Math.exp(-(na ? 14 : 5) * h));
      }
    }
  }
  private esfera(q: Quadro) { // a mesma deformação de drawSphere, em 3D
    const { pts, seed, edges } = this.malha, T = q.t * 1000, L = q.nivel, ay = T * 0.00016 + L * 0.4, ax = 0.35 + Math.sin(T * 0.00007) * 0.25, cx = Math.cos(ax), sx = Math.sin(ax), no = this.no, ar = this.ar, G = q.giro ?? [1, 0, 0, 0, 1, 0, 0, 0, 1];
    for (let i = 0; i < seed.length; i++) {
      const x = pts[i * 3], y = pts[i * 3 + 1], z = pts[i * 3 + 2], k = 1 + 0.2 * Math.sin(x * 5.2 + T * 0.0007) * Math.cos(y * 4.1 - T * 0.00055) + 0.13 * Math.sin(z * 6.3 + y * 2 + T * 0.0009) + 0.04 * Math.sin(T * 0.0013 + seed[i]) + L * (0.1 + 0.16 * Math.sin(T * 0.011 + seed[i] * 3));
      const s = ay + 0.7 * Math.sin(T * 0.00031 + y * 2.4), c = Math.cos(s), n = Math.sin(s), X = k * (x * c + z * n), Z = k * (-x * n + z * c), Y = y * k, V = -(Y * cx - Z * sx), W = Y * sx + Z * cx;
      no[i * 3] = G[0] * X + G[1] * V + G[2] * W; no[i * 3 + 1] = G[3] * X + G[4] * V + G[5] * W; no[i * 3 + 2] = G[6] * X + G[7] * V + G[8] * W;
    }
    for (let e = 0, o = 0; e < edges.length; e += 2, o += 10) {
      const a = edges[e], b = edges[e + 1], j = e / 2; ar[o] = no[a * 3]; ar[o + 1] = no[a * 3 + 1]; ar[o + 2] = no[a * 3 + 2]; ar[o + 3] = 0.32 * Math.sin(seed[a] * 5 + seed[b] + T * 0.0006);
      ar[o + 4] = no[b * 3]; ar[o + 5] = no[b * 3 + 1]; ar[o + 6] = no[b * 3 + 2];
      if (this.pulso[j] >= 0) { this.pulso[j] += q.dt * 3; if (this.pulso[j] > 1) { this.pulso[j] = -1; const v = this.viz[b]; if (Math.random() < 0.86) this.pulso[v[(Math.random() * v.length) | 0]] = 0; } }
      ar[o + 7] = this.pulso[j]; ar[o + 8] = 0.5 + 0.35 * L; ar[o + 9] = 1;
    }
  }

  private alvoDe(nome: string, w: number, h: number) {
    const gl = this.gl, v = this.al[nome]; w = Math.max(2, Math.round(w)); h = Math.max(2, Math.round(h)); if (v && v.w === w && v.h === h) return v;
    if (v) { gl.deleteFramebuffer(v.fb); gl.deleteTexture(v.tx); }
    const tx = gl.createTexture()!, fb = gl.createFramebuffer()!; gl.bindTexture(gl.TEXTURE_2D, tx); gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA16F, w, h, 0, gl.RGBA, gl.HALF_FLOAT, null);
    for (const [k, x] of [[gl.TEXTURE_MIN_FILTER, gl.LINEAR], [gl.TEXTURE_MAG_FILTER, gl.LINEAR], [gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE], [gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE]] as const) gl.texParameteri(gl.TEXTURE_2D, k, x);
    gl.bindFramebuffer(gl.FRAMEBUFFER, fb); gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, tx, 0); return (this.al[nome] = { fb, tx, w, h });
  }

  /** `seco`: só anda a simulação, sem desenhar (gravação fora do tempo real) */
  render(q: Quadro, seco = false) {
    const gl = this.gl, W = gl.drawingBufferWidth, H = gl.drawingBufferHeight, asp = W / H, ec = q.escala ?? 1, LW = W / ec, LH = H / ec, E = (k: number, v: number) => (v) * (1 - Math.exp(-k * q.dt));
    this.corre += q.dt * (0.5 + 1.8 * q.atividade + 1.3 * q.nivel); this.cam += E(2, q.pan * 0.1 - this.cam); this.veu += E(5, (this.palavra || this.holo && this.some < 0.5 ? 1 : q.abre < 0.5 ? 0.9 : 0.1) - this.veu);
    this.some = Math.min(1, Math.max(0, this.some + (this.sair ? q.dt / 0.9 : 0))); this.luzGeral += E(3, 1 - this.luzGeral);
    this.move(q); this.esfera(q);
    const sub = (m: Malha, d: Float32Array) => { gl.bindBuffer(gl.ARRAY_BUFFER, m.b); gl.bufferSubData(gl.ARRAY_BUFFER, 0, d); }; sub(this.me.cel, this.cel); sub(this.me.bola, this.ar);
    // a bola sobe em arco, do centro para o canto
    const k = q.abre, r0c = q.casa?.raio ?? 0.222, x0 = q.casa ? (q.casa.x - 0.5) * asp : 0, y0 = q.casa ? 0.5 - q.casa.y : 0.075, R = r0c + (0.088 - r0c) * k, canto = asp / 2 - 0.15, B: V3 = [x0 + (canto - x0) * k, y0 + (0.33 - y0) * k + 0.07 * Math.sin(k * Math.PI), 0.28 * Math.sin(k * Math.PI)];
    const mao: V3 = [0.02 * Math.sin(q.t * 0.37) + 0.006 * Math.sin(q.t * 1.3), 0.016 * Math.sin(q.t * 0.29 + 1) + 0.004 * Math.sin(q.t * 1.7), 0.005 * Math.sin(q.t * 0.23)];
    this.foco += E(4, 0.1 * k - this.foco);
    if (seco) return;
    const usa = (n: string, perto: boolean, desfoca = 1) => {
      const { p, u } = this.pr[n], f = (x: string, v: number) => u[x] && gl.uniform1f(u[x], v); gl.useProgram(p);
      if (u.uRes) gl.uniform2f(u.uRes, W, H); if (u.uCam) gl.uniform3f(u.uCam, perto ? 0 : this.cam, perto ? 0 : 0.004 * Math.sin(q.t * 0.5), 1.5); if (u.uGiro) gl.uniform3f(u.uGiro, perto ? mao[0] * 2 - 0.05 * k : 0.3 + mao[0] * 2.5, mao[1] * 2, mao[2]); if (u.uFoco) gl.uniform2f(u.uFoco, this.foco, 0.019 * desfoca);
      f('uZoom', perto ? 1 : 0.84); f('uT', q.t); f('uAbre', 0.5 + 0.5 * k); f('uNivel', q.nivel); f('uVeu', this.veu); f('uAtiv', q.atividade); f('uCorre', this.corre); for (const [n, c] of [['uGelo', 'gelo'], ['uAzul', 'azul'], ['uQuente', 'quente'], ['uOuro', 'ouro'], ['uRiscoCor', 'azul']] as const) if (u[n]) gl.uniform3fv(u[n], this.cores[c].map((v, e) => v + (RUIM[c][e] - v) * q.erro)); f('uAceso', q.aceso); f('uImpacto', q.impacto); f('uLuz', 1); return u;
    };
    const cheia = (a: Alvo | null) => { gl.bindFramebuffer(gl.FRAMEBUFFER, a?.fb ?? null); gl.viewport(0, 0, a?.w ?? W, a?.h ?? H); gl.bindVertexArray(this.vazio); gl.drawArrays(gl.TRIANGLES, 0, 3); };
    const textura = (n: number, t: WebGLTexture, u?: WebGLUniformLocation | null) => { gl.activeTexture(gl.TEXTURE0 + n); gl.bindTexture(gl.TEXTURE_2D, t); if (u) gl.uniform1i(u, n); };
    const fita = (m: Malha, v: number) => { gl.bindVertexArray(m.v); gl.drawArraysInstanced(gl.TRIANGLE_STRIP, 0, v, m.n); };
    const uvB: V3 = [B[0] / asp + 0.5, B[1] + 0.5, R]; this.bola = { x: uvB[0], y: 1 - uvB[1], raio: R };

    gl.disable(gl.BLEND);
    const nev = this.alvoDe('nevoa', LW / 5, LH / 5); let u = usa('nevoa', true); gl.uniform1f(u.uAspecto, asp); gl.uniform3f(u.uBola, B[0], B[1], R); cheia(nev);

    const cena = this.alvoDe('cena', W, H); gl.bindFramebuffer(gl.FRAMEBUFFER, cena.fb); gl.viewport(0, 0, W, H); gl.clearColor(0, 0, 0, 0); gl.clear(gl.COLOR_BUFFER_BIT); gl.enable(gl.BLEND); gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
    const tenue = k, desf = 1 + 1.3 * (1 - k); // esperando: a teia fica ao fundo, fora de foco
    gl.blendColor(tenue, tenue, tenue, 1); gl.blendFunc(gl.CONSTANT_COLOR, gl.ONE);
    usa('traco', false, desf); fita(this.me.traco, 4); usa('fio', false, desf); fita(this.me.fio, (SEG + 1) * 2); gl.blendColor(k * k, k * k, k * k, 1); usa('pacote', false, 0.25 * desf); fita(this.me.pacote, 12);
    u = usa('texto', false, desf); textura(0, this.tex, u.uTex); fita(this.me.texto, 4);
    gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
    // holograma
    if (this.holo && this.some < 1 && q.desenho > 0) {
      const m = this.holoPronto.get(this.holo)!, pos: V3 = [0, 0.115, 0.06], raio = 0.205, mostra = Math.min(1, q.desenho * 3) * (1 - this.some);
      u = usa('anel', true, 0); gl.uniform3fv(u.uPos, [0, pos[1] - raio * 1.16, pos[2]]); gl.uniform1f(u.uRaio, raio); gl.uniform1f(u.uBase, 1); gl.uniform2f(u.uTomba, 0, 0); gl.uniform1f(u.uMostra, mostra); fita(this.me.anelB, 242);
      u = usa('segm', true, 0); gl.uniform1i(u.uTipo, 1); gl.uniform3fv(u.uPos, pos); gl.uniform1f(u.uRaio, raio); gl.uniform1f(u.uVira, (q.tomba?.[1] ?? 0) * 2 + (this.holo === 'luz' || this.holo === 'robo' ? q.t * 0.35 : this.holo.startsWith('ic:') ? 0.5 * Math.sin(q.t * 0.55) : 0.42 * Math.sin(q.t * 0.5) + 0.4)); gl.uniform1f(u.uAlto, (ALTURA[this.holo as Desenho] ?? 0.1) + (q.tomba?.[0] ?? 0)); gl.uniform1f(u.uDes, q.desenho); gl.uniform1f(u.uSome, this.some); gl.uniform1f(u.uLuz, 0.85); fita(m, 4);
    }
    // bola
    const bola = q.bola ?? 1, fb = bola * Math.min(1, 0.3 + this.luzGeral);
    u = usa('nucleo', true); gl.uniform3fv(u.uPos, B); gl.uniform1f(u.uRaio, R); gl.uniform1f(u.uLuz, fb); gl.bindVertexArray(this.vazio); gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
    u = usa('segm', true, 0); // bola sempre em foco: desfocada, parecia baixa resolução
    gl.uniform1i(u.uTipo, 0); gl.uniform3fv(u.uPos, B); gl.uniform1f(u.uRaio, R * 0.84 * (1 + 0.1 * Math.sin(q.t * 0.33) + 0.04 * Math.sin(q.t * 0.11 + 1))); gl.uniform1f(u.uLuz, fb * (0.5 + 0.25 * q.atividade) * (1 - 0.35 * k)); fita(this.me.bola, 18);
    u = usa('anel', true, 0); gl.uniform3fv(u.uPos, B); gl.uniform1f(u.uRaio, R); gl.uniform1f(u.uBase, 1); gl.uniform2f(u.uTomba, ...(q.tomba ?? [0, 0])); gl.uniform1f(u.uMostra, bola * bola * (0.42 + 0.9 * q.nivel + 1.1 * q.atividade)); fita(this.me.anelA, 242);
    if (q.jato && q.jato < 1) { gl.blendFunc(gl.ONE, gl.ONE); u = usa('jato', true, 0.5); gl.uniform3fv(u.uPos, B); gl.uniform1f(u.uRaio, R); gl.uniform1f(u.uJato, q.jato); fita(this.me.jato, 146); gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA); }
    const firme = this.usadas ? Math.min(1, Math.max(0, (this.idade - 0.42) / 0.4)) : 0;
    u = usa('cel', true); gl.uniform1f(u.uFirme, firme * firme * (3 - 2 * firme)); fita(this.me.cel, 4);
    if (firme && this.letra) { u = usa('letra', true); textura(0, this.letra, u.uTex); gl.uniform4f(u.uCaixa, ...this.caixa); gl.uniform1f(u.uLuz, firme); gl.bindVertexArray(this.vazio); gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4); }
    usa('po', false); gl.bindVertexArray(this.me.po.v); gl.drawArrays(gl.POINTS, 0, this.me.po.n);

    // brilho: desce a pirâmide e volta somando cada tamanho
    gl.disable(gl.BLEND); const nv = 6, pir = Array.from({ length: nv }, (_, i) => this.alvoDe('b' + i, LW / 2 ** (i + 1), LH / 2 ** (i + 1))); let de = cena;
    for (let i = 0; i < nv; i++) { u = usa('desce', true); textura(0, de.tx, u.uTex); gl.uniform2f(u.uPx, 0.5 / pir[i].w, 0.5 / pir[i].h); gl.uniform1f(u.uCorte, i ? 0 : 0.5); cheia(pir[i]); de = pir[i]; }
    const r0 = this.alvoDe('r0', LW / 8, LH / 8), r1 = this.alvoDe('r1', LW / 8, LH / 8), fx = this.alvoDe('fx', LW / 8, LH / 8);
    u = usa('risco', true); gl.uniform1f(u.uModo, 0); textura(0, pir[2].tx, u.uTex); gl.uniform2f(u.uPx, 1.6 / r0.w, 0); cheia(r0); textura(0, r0.tx); gl.uniform2f(u.uPx, 5.5 / r0.w, 0); cheia(r1);
    gl.uniform1f(u.uModo, 1); gl.uniform3fv(u.uBola, uvB); textura(0, pir[2].tx); cheia(fx);
    gl.enable(gl.BLEND); gl.blendFunc(gl.ONE, gl.ONE);
    for (let i = nv - 1; i > 0; i--) { u = usa('sobe', true); textura(0, pir[i].tx, u.uTex); gl.uniform2f(u.uPx, 0.5 / pir[i].w, 0.5 / pir[i].h); gl.uniform1f(u.uPeso, 0.85); cheia(pir[i - 1]); }
    gl.disable(gl.BLEND); u = usa('lente', true); gl.uniform1f(u.uFirme, firme); textura(0, cena.tx, u.uCena); textura(1, pir[0].tx, u.uBrilho); textura(2, r1.tx, u.uRisco); textura(3, nev.tx, u.uNevoa); textura(4, fx.tx, u.uFeixe); cheia(null); gl.activeTexture(gl.TEXTURE0);
  }
  /** Solta a memória da placa. O contexto fica: o mesmo canvas pode ser usado de novo. */
  dispose() {
    const gl = this.gl;
    for (const { p } of Object.values(this.pr)) gl.deleteProgram(p);
    for (const a of Object.values(this.al)) { gl.deleteFramebuffer(a.fb); gl.deleteTexture(a.tx); }
    for (const m of [...Object.values(this.me), ...this.holoPronto.values()]) { gl.deleteVertexArray(m.v); gl.deleteBuffer(m.b); }
    gl.deleteTexture(this.tex); gl.deleteTexture(this.letra); gl.deleteVertexArray(this.vazio);
  }
}
