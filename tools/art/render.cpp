// Tumblelume art renderer: every sprite and landscape in the game is a signed-distance scene
// lit and raymarched here. Build and run with ./build.sh (macOS: uses simd.h and GCD).
#include <simd/simd.h>
#include <dispatch/dispatch.h>
#include <cstdio>
#include <cmath>
#include <string>
#include <vector>
#include <functional>
using namespace simd;
typedef float2 v2; typedef float3 v3;
static v3 V(float x,float y,float z){return make_float3(x,y,z);}
static v3 rgb(int h){v3 c=V((h>>16)&255,(h>>8)&255,h&255)/255.f;return V(powf(c.x,2.2f),powf(c.y,2.2f),powf(c.z,2.2f));}
static float cl(float x,float a=0,float b=1){return fminf(fmaxf(x,a),b);}
static float ss(float a,float b,float x){x=cl((x-a)/(b-a));return x*x*(3-2*x);}
static v3 mx(v3 a,v3 b,float t){return a+(b-a)*t;}
struct M{v3 c;float gloss=.5,emis=0,trans=0;};
struct H{float d;M m;};
static M mat(int c,float g=.5,float e=0,float t=0){M m;m.c=rgb(c);m.gloss=g;m.emis=e;m.trans=t;return m;}
static H U(H a,H b){return a.d<b.d?a:b;}
static float smin(float a,float b,float k){float h=fmaxf(k-fabsf(a-b),0)/k;return fminf(a,b)-h*h*k*.25f;}
static float smax(float a,float b,float k){return -smin(-a,-b,k);}
// primitives
static float sph(v3 p,float r){return length(p)-r;}
static float ell(v3 p,v3 r){float k0=length(p/r),k1=length(p/(r*r));return k1>0?k0*(k0-1)/k1:-fminf(r.x,fminf(r.y,r.z));}
static float box(v3 p,v3 b,float r){v3 q=abs(p)-b+r;return length(max(q,V(0,0,0)))+fminf(fmaxf(q.x,fmaxf(q.y,q.z)),0)-r;}
static float cyl(v3 p,float r,float h,float e=.03){v2 d={hypotf(p.x,p.z)-r+e,fabsf(p.y)-h+e};return fminf(fmaxf(d.x,d.y),0)+hypotf(fmaxf(d.x,0),fmaxf(d.y,0))-e;}
// cone: radius a at y=-h to b at y=+h
static float cone(v3 p,float a,float b,float h,float e=.03){float t=cl((p.y+h)/(2*h));float r=a+(b-a)*t;float k=1/sqrtf(1+((a-b)/(2*h))*((a-b)/(2*h)));v2 d={(hypotf(p.x,p.z)-r)*k+e,fabsf(p.y)-h+e};return fminf(fmaxf(d.x,d.y),0)+hypotf(fmaxf(d.x,0),fmaxf(d.y,0))-e;}
static float tor(v3 p,float R,float r){return hypotf(hypotf(p.x,p.z)-R,p.y)-r;} // around y
static float torz(v3 p,float R,float r){return hypotf(hypotf(p.x,p.y)-R,p.z)-r;}
static float cap(v3 p,v3 a,v3 b,float r){v3 pa=p-a,ba=b-a;float h=cl(dot(pa,ba)/dot(ba,ba));return length(pa-ba*h)-r;}
static v3 rx(v3 p,float a){float c=cosf(a),s=sinf(a);return V(p.x,c*p.y-s*p.z,s*p.y+c*p.z);}
static v3 ry(v3 p,float a){float c=cosf(a),s=sinf(a);return V(c*p.x+s*p.z,p.y,-s*p.x+c*p.z);}
static v3 rz(v3 p,float a){float c=cosf(a),s=sinf(a);return V(c*p.x-s*p.y,s*p.x+c*p.y,p.z);}
static float star2(v2 p,float r,float rf,int n=5){float an=M_PI/n,en=M_PI/rf;v2 acs={cosf(an),sinf(an)},ecs={cosf(en),sinf(en)};
 float bn=fmodf(atan2f(p.x,p.y)+20*M_PI,2*an)-an;float l=length(p);p=(v2){l*cosf(bn),l*fabsf(sinf(bn))};p-=r*acs;p+=ecs*cl(-dot(p,ecs),0,r*acs.y/ecs.y);return length(p)*(p.x>0?1:-1);}
static float hex2(v2 p,float r){p=abs(p);return fmaxf(p.x*.8660254f+p.y*.5f,p.y)-r;}
static float puff(float d2,float z,float r){float q=fmaxf(d2+r,0);return sqrtf(q*q+z*z)-r;}
static float ext(float d2,float z,float h,float r){v2 w={d2+r,fabsf(z)-h+r};return fminf(fmaxf(w.x,w.y),0)+hypotf(fmaxf(w.x,0),fmaxf(w.y,0))-r;}
static float ves(v2 p,float r,float d){p=abs(p);float b=sqrtf(r*r-d*d);return ((p.y-b)*d>p.x*b)?hypotf(p.x,p.y-b):hypotf(p.x+d,p.y)-r;}
static v3 rep(v3 p,int n){float a=atan2f(p.x,p.y),s=2*M_PI/n;a=a-s*roundf(a/s);float l=hypotf(p.x,p.y);return V(l*sinf(a),l*cosf(a),p.z);}
static float hash(float x,float y){float s=sinf(x*127.1f+y*311.7f)*43758.5453f;return s-floorf(s);}
typedef std::function<H(v3)> Scene;

static v3 tone(v3 c){c=c*1.08f;auto f=[](float x){x=fmaxf(x,0);x=x/(1+.18f*x*x/(1+x));return powf(cl(x),1/2.2f);};return V(f(c.x),f(c.y),f(c.z));}
static v3 shade(const Scene&s,v3 p,v3 rd,const M&m,float eps){
 auto d=[&](v3 q){return s(q).d;};
 v3 n=normalize(V(d(p+V(eps,0,0))-d(p-V(eps,0,0)),d(p+V(0,eps,0))-d(p-V(0,eps,0)),d(p+V(0,0,eps))-d(p-V(0,0,eps))));
 v3 l=normalize(V(-.45f,.8f,.75f)),v=-rd;
 float nl=dot(n,l),dif=cl(nl*.7f+.3f);
 float sh=1;{float t=.06f;for(int i=0;i<18&&t<1.6f;i++){float h=d(p+n*.02f+l*t);sh=fminf(sh,.5f+.5f*h/(.12f*t+.02f));t+=cl(h,.04f,.15f);if(sh<0)break;}sh=cl(sh);}
 float ao=1;{float o=0,w=1;for(int i=1;i<=4;i++){float h=.07f*i;o+=(h-d(p+n*h))*w;w*=.65f;}ao=cl(1-1.5f*o,.25f,1);}
 v3 sky=V(.75f,.85f,1.1f)*(.5f+.5f*n.y),gnd=V(.75f,.5f,.45f)*(.5f-.5f*n.y);
 v3 c=m.c*((sky*.62f+gnd*.5f)*ao+V(1.35f,1.2f,1.0f)*dif*(.35f+.65f*sh));
 float nv=cl(dot(n,v));
 c+=m.c*m.trans*(1.2f*cl(dot(n,normalize(V(.35f,-.8f,.45f))))+.35f*powf(nv,2));
 v3 r=reflect(rd,n);
 float sp=powf(cl(dot(r,l)),28)*.45f+ss(.90f,.955f,dot(r,normalize(V(-.4f,.75f,.75f))))*.85f;
 c+=V(1,.98f,.94f)*sp*m.gloss*(.4f+.6f*sh);
 float fr=powf(1-nv,3);c+=mx(m.c,V(.8f,.9f,1),.45f)*fr*(.25f+.55f*m.gloss)*ao;
 return mx(c,m.c*1.9f,m.emis);
}
static void save(const std::string&name,int W,int Hh,std::vector<v3>&c,std::vector<float>&a){
 FILE*f=fopen(("out/"+name+".pam").c_str(),"wb");fprintf(f,"P7\nWIDTH %d\nHEIGHT %d\nDEPTH 4\nMAXVAL 255\nTUPLTYPE RGB_ALPHA\nENDHDR\n",W,Hh);
 for(int i=0;i<W*Hh;i++){unsigned char b[4]={(unsigned char)(cl(c[i].x)*255+.5f),(unsigned char)(cl(c[i].y)*255+.5f),(unsigned char)(cl(c[i].z)*255+.5f),(unsigned char)(cl(a[i])*255+.5f)};fwrite(b,1,4,f);}fclose(f);}
static const char*only=nullptr;
/// Renders a sprite with transparent background. zoom: half-height of the view; tilt: camera pitch.
static void sprite(const std::string&name,int S,float zoom,float tilt,v3 ctr,bool shadow,Scene s,float yaw=0){
 if(only&&name.find(only)==std::string::npos)return;
 int K=3;std::vector<v3>c(S*S);std::vector<float>al(S*S);v3*cp=c.data();float*ap=al.data();
 dispatch_apply(S,dispatch_get_global_queue(0,0),^(size_t y){for(int x=0;x<S;x++){v3 sum=V(0,0,0);float a=0;
  for(int j=0;j<K;j++)for(int i=0;i<K;i++){
   float u=((x+(i+.5f)/K)/S*2-1)*zoom,w=-((y+(j+.5f)/K)/S*2-1)*zoom;
   v3 ro=V(0,0,6),rd=normalize(V(u,w,0)-ro);
   ro=ry(rx(ro,-tilt),yaw)+ctr;rd=ry(rx(rd,-tilt),yaw);
   float t=3;bool hit=false;H h;for(int k=0;k<110&&t<10;k++){h=s(ro+rd*t);if(h.d<.0015f){hit=true;break;}t+=h.d*.8f;}
   if(hit){sum+=tone(shade(s,ro+rd*t,rd,h.m,.003f));a+=1;}}
  cp[y*S+x]=a>0?sum/a:V(0,0,0);ap[y*S+x]=a/(K*K);}});
 if(shadow){int R=S/36,off=S/32;std::vector<float>t(S*S),b(S*S);
  for(int y=0;y<S;y++)for(int x=0;x<S;x++){float q=0;for(int k=-R;k<=R;k++){int X=x+k;if(X>=0&&X<S)q+=al[y*S+X];}t[y*S+x]=q/(2*R+1);}
  for(int y=0;y<S;y++)for(int x=0;x<S;x++){float q=0;for(int k=-R;k<=R;k++){int Y=y+k-off;if(Y>=0&&Y<S)q+=t[Y*S+x];}b[y*S+x]=q/(2*R+1);}
  for(int i=0;i<S*S;i++){float sa=b[i]*.42f*(1-al[i]);float A=al[i]+sa;if(A>0)c[i]=(c[i]*al[i]+V(.07f,.03f,.16f)*sa)/A;al[i]=A;}}
 save(name,S,S,c,al);printf("%s ",name.c_str());fflush(stdout);
}
// ---------- board pieces ----------
static H berry(v3 p){v3 q=p-V(0,-.1f,0);q.y*=1-.18f*cl(-q.y);float w=1+.32f*q.y;float d=ell(V(q.x/w,q.y,q.z/w),V(.72f,.74f,.6f))*.8f;
 v3 b=rep(V(q.x,q.y,0),1);(void)b;float a=q.x*5.2f,e=q.y*5.2f;float row=roundf(e);a+=((int)fabsf(row)%2)*.5f;v2 g={a-roundf(a),e-row};float dim=ss(.22f,.08f,length(g)*1.f)*(q.z>0);
 M m=mat(0xf0223c,.8,0,.45);m.c=mx(m.c,rgb(0xffcf57),dim*.85f);H h={d+dim*.03f,m};
 v3 c=rep(V(p.x,p.z,p.y-.5f),6);h=U(h,{ell(rx(V(c.x,c.z+.0f,c.y-.3f),-.25f),V(.16f,.07f,.34f))*.8f,mat(0x58c93a,.4)});
 return U(h,{cap(p,V(0,.5f,0),V(.1f,.85f,0),.075f),mat(0x3f9a2c,.3)});}
static H starp(v3 p){float d=puff(star2(p.xy-(v2){0,-.03f},.92f,3.1f)-.12f,p.z*.9f,.36f);return {d*.8f,mat(0xffc81e,.9,0,.4)};}
static H leafp(v3 p){v3 q=rz(p,.6f);float d2=ves(q.xy,1.0f,.42f)-.06f;float d=puff(d2,q.z,.34f);float v=ss(.06f,.015f,fabsf(q.x));float a=q.y-fabsf(q.x)*.9f;float k=a*4;v=fmaxf(v,ss(.16f,.05f,fabsf(k-roundf(k)))*ss(.5f,.3f,fabsf(q.x))*.8f);if(q.z<0)v=0;
 M m=mat(0x35c63a,.8,0,.4);m.c=mx(m.c,rgb(0xc4f36a),v*.75f);H h={(d+v*.025f)*.8f,m};return U(h,{cap(q,V(0,-.85f,0),V(.06f,-1.06f,0),.07f),mat(0x7cc23a)});}
static H dropp(v3 p){v3 q=p-V(0,-.2f,0);float d=sph(q,.68f);float c=cone(q-V(0,.62f,0),.55f,.02f,.46f,.02f);d=smin(d,c,.3f);return {d*.85f,mat(0x1e8dff,1.0,0,.6)};}
static H cryst(v3 p){v3 q=p;float d=hex2((v2){q.y,q.x},.78f);v3 a=abs(q);float bev=0;for(int i=0;i<6;i++){float t=i*M_PI/3+M_PI/6;v3 n=normalize(V(cosf(t)*.75f,sinf(t)*.75f,.75f));bev=fmaxf(bev,dot(V(q.x,q.y,a.z),n)-.72f);}
 d=smax(smax(d,bev,.03f),a.z-.42f,.03f);float tb=hex2((v2){q.y,q.x},.36f);M m=mat(0x9a35f0,1.0,0,.5);if(tb<0&&q.z>.3f)m.c=mx(m.c,rgb(0xd79bff),.45f);return {d*.9f,m};}
static H bloss(v3 p){v3 q=rep(p,5);float d=ell(q-V(0,.52f,0),V(.4f,.45f,.3f));d=smin(d,sph(p,.36f),.12f);M m=mat(0xff6fb7,.6,0,.45);m.c=mx(rgb(0xfff0f7),m.c,ss(.2f,.62f,length(p.xy)));H h={d*.85f,m};return U(h,{ell(p-V(0,0,.24f),V(.27f,.27f,.17f)),mat(0xffb515,.6,0,.3)});}
static H prism(v3 p){float d=sph(p,.78f);v3 n=normalize(p);float a=atan2f(n.y,n.x)/(2*M_PI)+.14f*sinf(length(p.xy)*5);auto f=[&](float o){float x=a+o;return .5f+.5f*cosf(2*M_PI*x);};
 M m;m.c=V(powf(f(0),1.3f),powf(f(.33f),1.3f),powf(f(.67f),1.3f))*.9f+.12f;m.gloss=1.1;m.trans=.5;v3 g=rep(p,6);float st=ss(.11f,.0f,sph(g-V(0,.44f,.6f),.0f));m.c=mx(m.c,V(1,1,1),st);
 H h={d,m};v3 q=rx(p,1.15f);return U(h,{tor(rz(q,.35f),.95f,.07f),mat(0xffe07a,1.0,.15)});}
// ---------- props: sit on y=-1, about 2 units tall; three palette colours ----------
static H lamp(v3 p,M a,M b,M g){H h={cyl(p-V(0,-.93f,0),.32f,.08f),a};h=U(h,{cone(p-V(0,-.35f,0),.09f,.06f,.55f),a});h=U(h,{sph(p-V(0,-.8f,0),.16f),a});h=U(h,{cyl(p-V(0,.22f,0),.26f,.05f),a});
 h=U(h,{box(p-V(0,.5f,0),V(.2f,.26f,.2f),.1f),g});for(int i=0;i<4;i++){v3 q=ry(p,i*M_PI/2);h=U(h,{cap(q,V(.2f,.24f,.2f),V(.24f,.76f,.24f),.035f),a});}
 h=U(h,{cone(p-V(0,.89f,0),.4f,.06f,.15f,.04f),b});return U(h,{sph(p-V(0,1.08f,0),.08f),b});}
static H cottage(v3 p,M wall,M roof,M trim){H h={box(p-V(0,-.45f,0),V(.6f,.55f,.5f),.1f),wall};v3 q=p-V(0,.42f,0);float d=fmaxf(fabsf(q.x)*.75f+q.y*.75f-.42f,-q.y-.45f);d=fmaxf(d,fabsf(q.z)-.64f);float s=sinf(q.y*22)*.012f;h=U(h,{(d-.06f+s)*.7f,roof});
 h=U(h,{box(p-V(.35f,.75f,-.1f),V(.12f,.3f,.12f),.04f),trim});h=U(h,{ext(fmaxf(hypotf(p.x,fmaxf(p.y+.55f,0))-.2f,-p.y-1),p.z-.5f,.06f,.03f),mat(0x8a5430,.2)});h=U(h,{sph(p-V(.1f,-.6f,.57f),.03f),mat(0xffd35a)});
 for(int s2=-1;s2<=1;s2+=2){h=U(h,{box(p-V(.4f*s2,-.4f,.5f),V(.13f,.16f,.03f),.03f),mat(0xffe28a,.6,.7)});}
 h=U(h,{box(p-V(0,.05f,.63f),V(.12f,.12f,.04f),.1f),mat(0xffe28a,.6,.7)});return h;}
static H treeo(v3 p,M leaf,M trunk,M fruit){H h={cone(p-V(0,-.65f,0),.22f,.13f,.4f),trunk};float d=sph(p-V(0,.35f,0),.52f);d=smin(d,sph(p-V(-.42f,.1f,.1f),.38f),.12f);d=smin(d,sph(p-V(.42f,.12f,.05f),.4f),.12f);d=smin(d,sph(p-V(.05f,.75f,-.05f),.36f),.15f);d+=.018f*sinf(13*p.x)*sinf(13*p.y)*sinf(13*p.z);h=U(h,{d*.85f,leaf});
 float k[5][3]={{-.35f,.35f,.42f},{.2f,.6f,.42f},{.5f,.15f,.4f},{.02f,.15f,.5f},{-.55f,0,.4f}};for(auto&f:k)h=U(h,{sph(p-V(f[0],f[1],f[2]),.09f),fruit});return h;}
static H pine(v3 p,M leaf,M trunk,M snow){H h={cyl(p-V(0,-.8f,0),.13f,.2f),trunk};for(int i=0;i<3;i++){float y=-.35f+.42f*i,r=.7f-.17f*i;h=U(h,{cone(p-V(0,y,0),r,.1f,.34f,.08f),leaf});h=U(h,{cone(p-V(0,y+.17f,0),r*.6f,.1f,.22f,.06f),snow});}return h;}
static H well(v3 p,M stone,M roof,M wood){float bump=.015f*sinf(atan2f(p.x,p.z)*12)*sinf(p.y*16);H h={fmaxf(cyl(p-V(0,-.65f,0),.55f,.35f,.06f),-cyl(p-V(0,-.4f,0),.4f,.35f))+bump,stone};h=U(h,{cyl(p-V(0,-.6f,0),.42f,.2f),mat(0x3bb9ee,1)});
 for(int s=-1;s<=1;s+=2)h=U(h,{cyl(p-V(.46f*s,.05f,0),.06f,.6f),wood});h=U(h,{cone(p-V(0,.75f,0),.78f,.05f,.25f,.05f),roof});h=U(h,{cap(p,V(-.45f,.25f,0),V(.45f,.25f,0),.04f),wood});return U(h,{cone(p-V(0,-.02f,.05f),.1f,.15f,.12f),wood});}
static H mill(v3 p,M wall,M roof,M sail){H h={cone(p-V(0,-.35f,0),.5f,.33f,.65f,.05f),wall};h=U(h,{cone(p-V(0,.48f,0),.44f,.04f,.22f,.05f),roof});h=U(h,{ext(fmaxf(hypotf(p.x,fmaxf(p.y+.72f,0))-.15f,-p.y-1),p.z-.45f,.08f,.03f),mat(0x7a4a2c)});h=U(h,{sph(p-V(0,-.2f,.42f),.1f),mat(0xffe28a,.5,.7)});
 v3 q=rz(p-V(0,.38f,.5f),.4f);h=U(h,{sph(q,.1f),roof});for(int i=0;i<4;i++){v3 r=rz(q,i*M_PI/2);h=U(h,{box(r-V(.05f,.45f,0),V(.12f,.32f,.025f),.02f),sail});h=U(h,{cap(r,V(0,0,0),V(0,.75f,0),.03f),mat(0x7a4a2c)});}return h;}
static H boat(v3 p,M hull,M sail,M trim){v3 q=p-V(0,-.55f,0);float w=.75f+.35f*q.y;float d=ell(V(q.x/w*.75f,q.y,q.z),V(.8f,.45f,.4f))*.6f;d=smax(d,q.y-.12f,.05f);H h={d,hull};h=U(h,{fmaxf(ell(V(q.x/w*.75f,q.y,q.z),V(.84f,.48f,.43f))*.6f,fabsf(q.y-.08f)-.06f),trim});h=U(h,{cyl(p-V(0,.1f,0),.05f,.75f),mat(0x7a4a2c)});
 float t=fmaxf(fmaxf(p.x-.05f-.65f*(1-(p.y+.35f)/1.2f),-p.x+.06f),-p.y-.33f);h=U(h,{fmaxf(t,fabsf(p.z-.12f*sinf(p.x*3))-.04f)*.7f-.01f,sail});float t2=fmaxf(fmaxf(-p.x-.07f-.45f*(1-(p.y+.35f)/.9f),p.x+.07f),-p.y-.33f);h=U(h,{fmaxf(t2,fabsf(p.z)-.04f)*.7f-.01f,trim});return U(h,{cone(rz(p-V(.16f,.88f,0),-1.57f),.1f,.01f,.14f),trim});}
static H hive(v3 p,M a,M b,M c){H h={cyl(p-V(0,-.92f,0),.55f,.08f),c};for(int i=0;i<5;i++){float y=-.68f+.3f*i,r=(i==0?.5f:i==1?.6f:i==2?.56f:i==3?.42f:.22f);h=U(h,{tor(p-V(0,y,0),r-.17f,.19f),i%2?b:a});h=U(h,{cyl(p-V(0,y,0),r-.15f,.15f),a});}h=U(h,{sph(p-V(0,-.35f,.58f),.15f),mat(0x5a3214,.2)});
 v3 q=p-V(.62f,.35f,.4f);h=U(h,{ell(q,V(.16f,.12f,.12f)),mat(fabsf(q.x)<.045f?0x40261a:0xffd028)});return U(h,{ell(q-V(0,.14f,0),V(.06f,.12f,.1f)),mat(0xe8f7ff,1)});}
static H tower(v3 p,M wall,M stripe,M roof){float y=p.y;M m=(fmodf(y+3,.5f)<.25f)?wall:stripe;H h={cone(p-V(0,-.3f,0),.45f,.28f,.7f,.04f),m};h=U(h,{cyl(p-V(0,.42f,0),.42f,.06f),roof});h=U(h,{cyl(p-V(0,.6f,0),.22f,.18f),mat(0xfff0a0,.6,.85)});h=U(h,{cone(p-V(0,.9f,0),.38f,.03f,.17f,.04f),roof});h=U(h,{sph(p-V(0,1.1f,0),.07f),mat(0xffd35a,1)});return U(h,{ext(fmaxf(hypotf(p.x,fmaxf(p.y+.75f,0))-.15f,-p.y-1),p.z-.42f,.06f,.03f),mat(0x7a4a2c)});}
static H stall(v3 p,M wood,M a,M b){H h={box(p-V(0,-.62f,.1f),V(.72f,.38f,.35f),.06f),wood};for(int s=-1;s<=1;s+=2)h=U(h,{cyl(p-V(.65f*s,0,.2f),.05f,.9f),wood});v3 q=rx(p-V(0,.62f,.15f),.45f);float k=roundf(q.x/.26f);M m=((int)fabsf(k)%2)?a:b;float sc=.05f*cosf(q.x/.26f*2*M_PI);h=U(h,{box(q,V(.85f,.07f,.5f+sc*.5f),.05f)*.8f,m});
 h=U(h,{sph(p-V(-.4f,-.16f,.2f),.15f),mat(0xff4d5a,.8)});h=U(h,{sph(p-V(-.1f,-.15f,.25f),.16f),mat(0xffc02a,.8)});h=U(h,{sph(p-V(.2f,-.16f,.2f),.15f),mat(0x5ad04a,.8)});return U(h,{sph(p-V(.48f,-.16f,.22f),.15f),mat(0x9a5af0,.8)});}
static H mush(v3 p,M capm,M stem,M spot){H h={cone(p-V(0,-.45f,0),.34f,.26f,.55f,.1f),stem};v3 q=p-V(0,.2f,0);float d=smax(ell(q,V(.85f,.75f,.8f)),-q.y,.12f);v3 n=normalize(q+V(0,.2f,0));float s=0;float k[6][3]={{0,.75f,.65f},{-.6f,.4f,.65f},{.6f,.45f,.6f},{-.15f,.2f,.95f},{.35f,.95f,.1f},{-.5f,.85f,.1f}};for(auto&f:k)s=fmaxf(s,ss(.962f,.975f,dot(n,normalize(V(f[0],f[1],f[2])))));M m=capm;m.c=mx(m.c,spot.c,s);h=U(h,{(d-s*.015f)*.85f,m});
 h=U(h,{ext(fmaxf(hypotf(p.x,fmaxf(p.y+.65f,0))-.14f,-p.y-1),p.z-.32f,.06f,.03f),mat(0x7a4a2c)});return U(h,{sph(p-V(.0f,-.12f,.28f),.09f),mat(0xffe28a,.5,.8)});}
static H fount(v3 p,M stone,M water,M trim){H h={fmaxf(cyl(p-V(0,-.8f,0),.85f,.2f,.06f),-cyl(p-V(0,-.6f,0),.7f,.2f)),stone};h=U(h,{cyl(p-V(0,-.75f,0),.72f,.1f),water});h=U(h,{cone(p-V(0,-.4f,0),.16f,.1f,.4f),stone});h=U(h,{cone(p-V(0,0,0),.1f,.48f,.12f,.03f),stone});h=U(h,{cyl(p-V(0,.1f,0),.42f,.05f),water});h=U(h,{cone(p-V(0,.3f,0),.08f,.06f,.25f),stone});h=U(h,{sph(p-V(0,.68f,0),.18f),trim});
 for(int i=0;i<7;i++){v3 q=ry(p,i*2*M_PI/7+.2f);for(int k=0;k<5;k++){float t=k/4.f;h=U(h,{sph(q-V(.42f+.14f*t,.12f-.85f*t*t,0),.055f),water});}}return h;}
static H crys(v3 p,M a,M b,M base){H h={ell(p-V(0,-.95f,0),V(.75f,.2f,.55f)),base};auto sh=[&](v3 q,float r,float ht){v2 w={q.x,q.z};float d=hex2(w,r);float tp=(q.y-ht)*.6f+hex2(w,0)*.8f;return fmaxf(fmaxf(d,tp),-q.y)*.8f;};
 h=U(h,{sh(p-V(0,-1,0),.26f,1.5f),a});h=U(h,{sh(rz(p-V(-.3f,-1,.1f),-.35f),.18f,1.05f),b});h=U(h,{sh(rz(p-V(.32f,-1,.1f),.4f),.2f,.95f),b});return U(h,{sh(rz(p-V(.1f,-1,.35f),.12f),.14f,.6f),a});}
static H statue(v3 p,M a,M b,M c){H h={cyl(p-V(0,-.87f,0),.5f,.13f,.04f),b};float d=sph(p-V(0,-.4f,0),.42f);h=U(h,{d,a});h=U(h,{sph(p-V(0,.22f,0),.34f),a});h=U(h,{sph(p-V(-.12f,.3f,.32f),.05f),mat(0x2b2440)});h=U(h,{sph(p-V(.12f,.3f,.32f),.05f),mat(0x2b2440)});h=U(h,{cone(rx(p-V(0,.2f,.42f),-1.57f),.02f,.07f,.12f,.02f),mat(0xff8a2a)});h=U(h,{tor(p-V(0,-.04f,0),.28f,.09f),c});h=U(h,{cyl(p-V(0,.5f,0),.36f,.04f),b});h=U(h,{cyl(p-V(0,.7f,0),.24f,.2f),b});return U(h,{cyl(p-V(0,.58f,0),.255f,.05f),c});}
static H balloon(v3 p,M a,M b,M w){v3 q=p-V(0,.35f,0);float y=1+.25f*cl(-q.y);float an=atan2f(q.x,q.z);M m=((int)floorf(an/(M_PI/4)+16)%2)?a:b;H h={ell(V(q.x*y,q.y,q.z*y),V(.66f,.72f,.66f))*.8f,m};h=U(h,{box(p-V(0,-.83f,0),V(.2f,.15f,.2f),.05f),w});for(int s=-1;s<=1;s+=2)h=U(h,{cap(p,V(.17f*s,-.7f,.1f),V(.32f*s,-.15f,.2f),.02f),w});return h;}
static H arch(v3 p,M stone,M flower,M flower2){float d=hypotf(hypotf(p.x,fmaxf(p.y-.1f,0))-.6f,p.z)-.14f;d=fmaxf(d,-p.y-1);H h={d,stone};for(int i=0;i<9;i++){float t=M_PI*i/8.f;v3 c=V(cosf(t)*.6f,.1f+sinf(t)*.6f,.1f);h=U(h,{sph(p-c,.15f),i%2?flower:flower2});}for(int s=-1;s<=1;s+=2){h=U(h,{sph(p-V(.6f*s,-.4f,.1f),.12f),flower});h=U(h,{cyl(p-V(.6f*s,-.92f,0),.24f,.08f),stone});}return h;}
static H cactus(v3 p,M a,M f,M pot){float d=cap(p,V(0,-.6f,0),V(0,.6f,0),.28f);d=smin(d,cap(p,V(0,-.1f,0),V(.5f,-.05f,0),.15f),.06f);d=smin(d,cap(p,V(.5f,-.05f,0),V(.52f,.35f,0),.15f),.06f);d=smin(d,cap(p,V(0,.1f,0),V(-.48f,.15f,0),.14f),.06f);d=smin(d,cap(p,V(-.48f,.15f,0),V(-.5f,.55f,0),.14f),.06f);d+=.02f*cosf(atan2f(p.x,p.z)*12);H h={d*.8f,a};v3 q=rep(V(p.x,p.z,p.y-.92f),6);h=U(h,{ell(V(q.x,q.z,q.y)-V(0,0,.13f),V(.09f,.05f,.14f)),f});return U(h,{cone(p-V(0,-.8f,0),.36f,.46f,.2f,.04f),pot});}
static H tent(v3 p,M a,M b,M c){float an=atan2f(p.x,p.z);M m=((int)floorf(an/(M_PI/5)+20)%2)?a:b;float r=hypotf(p.x,p.z);float prof=.95f*powf(cl((.75f-p.y)/1.75f),1.25f)+.03f;H h={fmaxf((r-prof)*.6f,-p.y-1),m};if(p.z>0&&fabsf(p.x)<.22f*(cl(.1f-p.y)))h.m=mat(0x4a2338,.1);h=U(h,{cyl(p-V(0,.85f,0),.03f,.2f),c});h=U(h,{box(p-V(.17f,.95f,0),V(.15f,.09f,.02f),.02f),c});return h;}
static H scope(v3 p,M a,M b,M w){H h={sph(p-V(0,-.1f,0),.15f),b};for(int i=0;i<3;i++){v3 q=ry(p,i*2*M_PI/3+.5f);h=U(h,{cap(q,V(0,-.1f,0),V(0,-.97f,.5f),.06f),w});}v3 q=rz(p-V(.05f,.2f,.1f),-.75f);q=V(q.y,q.x,q.z);q=rz(p-V(0,.2f,.1f),.9f);h=U(h,{cyl(q-V(0,.2f,0),.24f,.45f),a});h=U(h,{cyl(q-V(0,.66f,0),.29f,.08f),b});h=U(h,{cyl(q-V(0,-.4f,0),.16f,.2f),b});return U(h,{sph(q-V(0,.62f,0),.2f),mat(0x9fe6ff,1,.4)});}
// ---------- characters ----------
static H eyes(H h,v3 p,v3 at,float gap,float r,int mood){for(int s=-1;s<=1;s+=2){v3 c=V(at.x+gap*s,at.y,at.z);if(mood==1){v3 q=p-c;float d=fmaxf(hypotf(hypotf(q.x,q.y)-r*.8f,q.z-.02f)-r*.28f,-q.y-.02f);h=U(h,{d,mat(0x2a1c3a,.6)});}else{float d=ell(p-c,V(r*.85f,r*1.1f,r*.6f));M m=mat(0x2a1c3a,1.2);v2 g=(p-c).xy-(v2){-r*.25f,r*.38f};v2 g2=(p-c).xy-(v2){r*.28f,-r*.4f};if(length(g)<r*.32f||length(g2)<r*.16f)m=mat(0xffffff,0,.9);h=U(h,{d,m});}}return h;}
static H pim(v3 p,int mood){ // 0 happy 1 cheer 2 gentle
 v3 q=p-V(0,-.12f,0);float f=.012f*sinf(19*p.x+2)*sinf(19*p.y)*sinf(19*p.z);M body=mat(0x37c8b4,.25,0,.25);body.c=mx(body.c,rgb(0xfff3c4),ss(.5f,.36f,hypotf(q.x,(q.y+.22f)*.9f))*(q.z>0));
 float d=ell(q,V(.72f,.68f,.62f))+f;float tilt=mood==2?.55f:(mood==1?-.15f:.12f);
 for(int s=-1;s<=1;s+=2){v3 e=rz(p-V(.4f*s,.42f,0),s*(.55f+tilt));float l=ell(e-V(0,.28f,0),V(.17f,.36f,.1f))*.8f;H hh={l,mat(0x7edb4a,.4,0,.3)};if(fabsf(e.x)<.022f&&e.z>0)hh.m=mat(0xc9f58a);(void)hh;}
 H h={d*.9f,body};
 for(int s=-1;s<=1;s+=2){v3 e=rz(p-V(.4f*s,.42f,0),s*(.55f+tilt));M lm=mat(0x7edb4a,.4,0,.3);if(fabsf(e.x)<.022f)lm=mat(0xd2f79a);h=U(h,{ell(e-V(0,.28f,0),V(.17f,.36f,.1f))*.8f,lm});
  h=U(h,{ell(p-V(.27f*s,-.82f,.12f),V(.2f,.13f,.25f)),mat(0xffa94d,.3)});
  v3 a=mood==1?V(.85f*s,.22f,.15f):V(.78f*s,-.34f,.2f);h=U(h,{cap(p,V(.6f*s,-.2f,.15f),a,.11f),mat(0x2fb5a4,.25)});
  h=U(h,{ell(p-V(.43f*s,-.14f,.42f),V(.12f,.08f,.05f)),mat(0xff8f8f,.1)});}
 h=U(h,{cap(p,V(0,.5f,0),V(.06f,.82f,.1f),.035f),mat(0x2fb5a4)});h=U(h,{sph(p-V(.07f,.92f,.12f),.14f),mat(0xffe36b,.8,.75)});
 h=eyes(h,p,V(0,.06f,.5f),.24f,.14f,mood==1?1:0);v3 m=p-V(0,-.16f,.55f);
 if(mood==1)h=U(h,{fmaxf(ell(m-V(0,.0f,0),V(.16f,.15f,.08f)),m.y-.02f),mat(0x8a2340,.4)});
 else{float y=mood==2?-m.y-.07f:m.y-.03f;h=U(h,{fmaxf(hypotf(hypotf(m.x,y)-.1f,m.z)-.026f,y+.03f),mat(0x2a1c3a)});}
 return h;}
static H mags(v3 p){M f=mat(0xa987e8,.2,0,.2);v3 q=p-V(0,-.2f,0);f.c=mx(f.c,rgb(0xffe9f2),ss(.48f,.36f,hypotf(q.x,q.y+.25f))*(q.z>0));float d=smin(ell(q,V(.62f,.72f,.55f)),ell(p-V(0,.32f,0),V(.58f,.46f,.5f)),.2f)+.01f*sinf(17*p.x)*sinf(17*p.y)*sinf(17*p.z);H h={d*.9f,f};
 for(int s=-1;s<=1;s+=2){h=U(h,{ell(rz(p-V(.66f*s,-.25f,-.02f),s*.3f),V(.16f,.5f,.35f))*.8f,mat(0x7d5cc4,.2)});h=U(h,{cone(rz(p-V(.38f*s,.78f,0),s*.35f),.17f,.03f,.2f,.04f),mat(0x8d68d6,.2)});
  h=U(h,{ell(p-V(.24f*s,.34f,.42f),V(.22f,.22f,.1f)),mat(0xfff6e8,.2)});h=U(h,{torz(p-V(.24f*s,.34f,.5f),.2f,.03f),mat(0xffc93d,1)});h=U(h,{ell(p-V(.22f*s,-.93f,.15f),V(.17f,.1f,.22f)),mat(0xffb04d)});}
 h=eyes(h,p,V(0,.34f,.5f),.23f,.11f,0);h=U(h,{cone(rx(p-V(0,.18f,.55f),-1.9f),.02f,.09f,.1f,.02f),mat(0xffa62e)});h=U(h,{tor(rx(p-V(0,-.12f,.02f),-.1f),.46f,.12f),mat(0xff6b6b,.3)});return U(h,{box(rz(p-V(.2f,-.38f,.5f),.15f),V(.1f,.22f,.06f),.05f),mat(0xff6b6b,.3)});}

// ---------- landscapes ----------
struct World{int top,bot,glow,g1,g2,path;int kind;float night;};
static void landscape(const std::string&name,World w){
 if(only&&name.find(only)==std::string::npos)return;
 const int W=720,Hh=1600,K=2;std::vector<v3>c(W*Hh);std::vector<float>a(W*Hh,1);v3*cp=c.data();
 v3 top=rgb(w.top),bot=rgb(w.bot),glow=rgb(w.glow),g1=rgb(w.g1),g2=rgb(w.g2),pa=rgb(w.path);int kind=w.kind;float night=w.night;
 auto pathx=[](float z){return .9f*sinf(z*.42f)+.3f*sinf(z*.9f);};
 auto hgt=[=](float x,float z){float far=ss(-6,-26,z);return .35f*sinf(x*.5f+z*.2f)+.22f*sinf(x*.9f-z*.5f)+far*(2.0f*sinf(x*.23f+1.f)+1.4f*sinf(x*.41f+z*.12f)+1.2f)+.06f*fabsf(x)*ss(1.5f,6,fabsf(x));};
 auto prop=[=](v3 q,float r)->H{switch(kind){
  case 0:return treeo(q,r<.5f?mat(0x4fbf3a,.15):mat(0x86d247,.15),mat(0x8a5a34,.1),r<.5f?mat(0xff6b6b):mat(0xffd35a));
  case 1:return r<.5f?hive(q,mat(0xffc04a,.3),mat(0xf0a030,.3),mat(0x9a6534)):treeo(q,mat(0x35b57a,.15),mat(0x8a5a34,.1),mat(0xffd35a));
  case 2:return mush(q,r<.35f?mat(0xff5f6d,.5):r<.7f?mat(0xb768ff,.5):mat(0xffa347,.5),mat(0xfff0dc,.2),mat(0xffffff));
  case 3:return r<.6f?pine(q,mat(0x3f9db0,.2),mat(0x6a4a3a),mat(0xf6fcff,.3)):crys(q,mat(0x8fe3ff,1,.1,.5),mat(0xff9ed8,1,.1,.5),mat(0xe8f6ff));
  case 4:return treeo(q,r<.5f?mat(0xff9ecb,.2):mat(0xc6a4ff,.2),mat(0xa87a8a,.1),mat(0xffffff));
  case 5:return r<.6f?cactus(q,mat(0x5fae5a,.2),mat(0xff5fa0),mat(0xd98a50)):crys(q,mat(0xff9a4a,.7,.1,.4),mat(0xff6f61,.7,.1,.4),mat(0xe0a060));
  default:return r<.5f?crys(q,mat(0x7f7bff,1,.25,.5),mat(0xff7fd8,1,.25,.5),mat(0x3a3a78)):lamp(q,mat(0x4a4690,.4),mat(0xffc94d,.6),mat(0xfff0a0,.6,.9));}};
 Scene s=[=](v3 p)->H{float g=hgt(p.x,p.z);float pd=fabsf(p.x-pathx(p.z));float tx=.5f+.5f*sinf(p.x*2.1f+sinf(p.z*1.7f))*sinf(p.z*1.9f);M gm;gm.gloss=.05f;gm.c=mx(g1,g2,tx);float far=ss(-8,-24,p.z);gm.c=mx(gm.c,mx(g2,g1,.5f+.5f*sinf(p.x*.5f)),far);float pk=ss(.62f,.5f,pd)*ss(-22,-14,p.z);gm.c=mx(gm.c,pa,pk);gm.c=mx(gm.c,g2*.7f,ss(.12f,.03f,fabsf(pd-.58f))*.5f*ss(-22,-14,p.z));
  H h={(p.y-g+pk*.05f)*.62f,gm};
  if(kind==1){float wy=-.05f+.02f*sinf(p.x*5+p.z*3);M wm=mat(0x27b5d8,1.1);float edge=ss(.0f,.25f,wy-g);wm.c=mx(rgb(0xc8fbff),wm.c,edge);h=U(h,{p.y-wy,wm});}
  if(p.y<g+3.2f){float cs=2.5f;float ix=floorf(p.x/cs),iz=floorf(p.z/cs);float best=1e9;(void)best;float jx=(ix+.5f)*cs+(hash(ix,iz)-.5f)*.8f,jz=(iz+.5f)*cs+(hash(iz,ix+7)-.5f)*.8f;bool on=hash(ix+3,iz+11)<.62f&&fabsf(jx-pathx(jz))>1.35f&&jz<2.4f;
   if(on){float sc=.62f+.4f*hash(ix+5,iz+2);v3 q=(p-V(jx,hgt(jx,jz)+sc*.95f,jz))/sc;q=ry(q,hash(ix,iz+31)*1.2f-.6f);float bb=length(q)-1.55f;if(bb>.3f)h=U(h,{bb*sc,gm});else{H t=prop(q,hash(ix+17,iz+5));t.d*=sc*.85f;h=U(h,t);}}
   // stay inside the current grid cell so neighbouring props are not stepped over
   float ex=fminf(p.x-ix*cs,(ix+1)*cs-p.x),ez=fminf(p.z-iz*cs,(iz+1)*cs-p.z);float e=fminf(ex,ez)+.3f;if(h.d>e)h.d=e;}
  return h;};
 dispatch_apply(Hh,dispatch_get_global_queue(0,0),^(size_t y){for(int x=0;x<W;x++){v3 sum=V(0,0,0);for(int j=0;j<K;j++)for(int i=0;i<K;i++){
  float u=((x+(i+.5f)/K)/W*2-1)*.45f,v=-((y+(j+.5f)/K)/Hh*2-1);
  v3 ro=V(0,3.1f,7.5f),rd=normalize(V(u,v*1.0f-.16f,-1.25f));
  float sy=cl(rd.y*1.3f+.05f);v3 sky=mx(bot,top,powf(sy,.7f));v3 sd=normalize(V(.22f,.34f,-1));float sun=cl(dot(rd,sd));sky+=glow*(powf(sun,20)*.22f+powf(sun,90)*.4f+ss(.9975f,.9985f,sun)*.8f);
  {float ang=atan2f(rd.x-sd.x,rd.y-sd.y);sky+=glow*.05f*(.5f+.5f*sinf(ang*14))*powf(sun,5);}
  if(night>0){float gx=floorf(rd.x*95),gy=floorf(rd.y*95);float hs=hash(gx,gy);if(hs>.975f){v2 f={rd.x*95-gx-.5f,rd.y*95-gy-.5f};sky+=V(1,.95f,.8f)*ss(.32f,.0f,length(f))*night*(hs-.965f)*40;}}
  if(rd.y>.02f){float cx=rd.x/(rd.y+.25f)*2.2f,cy=rd.y*7;float cv=0;static const float cb[7][3]={{-1.9f,2.0f,1.25f},{1.3f,3.1f,.8f},{-.6f,3.9f,.9f},{2.4f,1.5f,1.1f},{-2.6f,4.8f,1.0f},{.2f,1.25f,.6f},{1.0f,5.2f,1.3f}};for(int k=0;k<7;k++){for(int b=0;b<5;b++){float z=cb[k][2],ox=(b-2)*.27f*z,r=(.2f+.14f*(1-fabsf(b-2.f)/2.f)+.05f*hash(k,b))*z;float dy=cy-cb[k][1]-(b%2)*.06f*z;float dd=hypotf(cx-cb[k][0]-ox,dy<0?dy*2.2f:dy*1.1f);cv=fmaxf(cv,ss(r,r-.06f,dd)*(.72f+.28f*ss(-.1f,.25f,dy)));}}sky=mx(sky,night>0?mx(top,V(.75f,.7f,1),.45f):mx(V(1,1,1),bot,.2f),cv*(night>0?.6f:.88f));}
  float t=.5f;bool hit=false;H h;for(int k=0;k<420&&t<60;k++){h=s(ro+rd*t);if(h.d<.0012f*t){hit=true;break;}t+=h.d*.85f;}
  v3 col=sky;if(hit){v3 p=ro+rd*t;col=shade(s,p,rd,h.m,.004f*fmaxf(1,t*.3f));if(night>0)col=col*(1-.35f*night);float fog=1-expf(-powf(t*.031f,2.2f));col=mx(col,mx(bot,glow,.15f),fog);}
  sum+=tone(col);}
  cp[y*W+x]=sum/(K*K);}});
 save(name,W,Hh,c,a);printf("%s ",name.c_str());fflush(stdout);}

int main(int n,char**v){if(n>1)only=v[1];
 const v3 O=V(0,0,0);
 // pieces
 sprite("p_berry",256,1.06f,0,O,1,berry);sprite("p_star",256,1.06f,0,O,1,starp);sprite("p_leaf",256,1.08f,0,O,1,leafp);sprite("p_drop",256,1.06f,0,V(0,.06f,0),1,dropp);sprite("p_crystal",256,1.06f,0,O,1,cryst,.0f);sprite("p_blossom",256,1.08f,0,O,1,bloss);sprite("p_prism",256,1.1f,0,O,1,prism);
 // special overlays
 sprite("ov_line",256,1.16f,0,O,1,[](v3 p){p.x=fabsf(p.x);v3 q=p-V(.72f,0,.45f);float d2=fmaxf(fabsf(q.y)*.8f+q.x*.75f-.24f,-q.x-.12f);H h={ext(d2,q.z,.12f,.06f)*.8f,mat(0xffffff,1,.35)};v3 k=p-V(.5f,0,.45f);return U(h,{ext(fmaxf(fabsf(k.y)*.8f+k.x*.75f-.2f,-k.x-.06f),k.z,.1f,.05f)*.8f,mat(0xfff0a0,1,.35)});});
 sprite("ov_burst",256,1.14f,0,O,0,[](v3 p){H h={torz(p,.9f,.075f),mat(0xffd34d,1,.3)};v3 q=rep(p,8);return U(h,{sph(q-V(0,.9f,.02f),.14f),mat(0xfff4b8,1,.4)});});
 sprite("ov_wings",256,1.22f,0,O,0,[](v3 p){p.x=fabsf(p.x);v3 q=rz(p-V(.62f,.28f,0),.85f);float d=ell(q-V(0,.1f,0),V(.2f,.5f,.06f))*.8f;v3 k=rz(p-V(.62f,-.12f,0),1.7f);d=fminf(d,ell(k-V(0,.05f,0),V(.15f,.36f,.06f))*.8f);return H{d,mat(0xd8f6ff,1,.35)};});
 // blockers
 auto crate=[](bool strong){return [strong](v3 p){M wd=mat(0xc98748,.25),lt=mat(0xe3a864,.25);v3 q=rx(ry(p,.0f),.0f);float pl=fabsf(q.y/.34f-roundf(q.y/.34f));H h={box(q,V(.8f,.8f,.5f),.1f)+ss(.07f,.0f,.5f-pl)*.02f,wd};h=U(h,{box(q-V(0,.72f,.12f),V(.88f,.15f,.5f),.07f),lt});h=U(h,{box(q-V(0,-.72f,.12f),V(.88f,.15f,.5f),.07f),lt});
  for(int s=-1;s<=1;s+=2)h=U(h,{box(q-V(.72f*s,0,.12f),V(.15f,.85f,.5f),.07f),lt});
  if(strong){M ir=mat(0x7c88a8,1);h=U(h,{box(rz(q,.785f)-V(0,0,.14f),V(1.0f,.13f,.5f),.05f),ir});h=U(h,{box(rz(q,-.785f)-V(0,0,.14f),V(1.0f,.13f,.5f),.05f),ir});h=U(h,{ell(q-V(0,0,.62f),V(.26f,.26f,.16f)),mat(0xffc93d,1)});}
  else h=U(h,{box(rz(q,.785f)-V(0,0,.05f),V(.9f,.13f,.5f),.05f),lt});return h;};};
 sprite("b_crate",256,1.02f,0,O,1,crate(false));sprite("b_crate2",256,1.02f,0,O,1,crate(true));
 sprite("b_pot",256,1.06f,.1f,O,1,[](v3 p){v3 q=p-V(0,-.15f,0);M m=mat(0xd8d2ec,.8);H h={ell(q,V(.8f,.68f,.6f)),m};h=U(h,{tor(p-V(0,.5f,0),.46f,.14f),mat(0xffc93d,1)});h=U(h,{cone(p-V(0,.66f,0),.5f,.1f,.13f,.05f),mat(0xb9aee0,.8)});return U(h,{sph(p-V(0,.86f,0),.12f),mat(0xffc93d,1)});});
 sprite("b_gloom",256,1.04f,0,O,1,[](v3 p){float d=sph(p-V(0,-.1f,0),.62f);float k[5][3]={{-.5f,-.35f,.36f},{.52f,-.38f,.36f},{-.42f,.35f,.34f},{.42f,.32f,.36f},{0,.5f,.3f}};for(auto&f:k)d=smin(d,sph(p-V(f[0],f[1],0),f[2]),.2f);H h={d,mat(0x57407e,.5,0,.4)};for(int s=-1;s<=1;s+=2){v3 q=p-V(.24f*s,.05f,.6f);h=U(h,{ell(q,V(.15f,.17f,.1f)),mat(q.y>.04f?0x57407e:(hypotf(q.x,q.y+.05f)<.07f?0x1c1233:0xfff6c8),.6)});}v3 m=p-V(0,-.3f,.6f);return U(h,{ell(m,V(.1f,.06f,.08f)),mat(0x1c1233)});});
 sprite("b_bramble",256,1.02f,0,O,1,[](v3 p){M g=mat(0x3f8a3f,.35),t=mat(0xffd9a0,.6);float d=1e9;float fr=fabsf(box(V(p.x,p.y,0),V(.84f,.84f,1),.3f));d=fminf(d,hypotf(fr,p.z-.2f)-.11f-.02f*sinf(p.x*9+p.y*9));H h={d*.75f,g};for(int i=0;i<8;i++){float a=i*M_PI/4+.2f;float R=.86f+.08f*(i%2);h=U(h,{cone(rx(p-V(cosf(a)*R,sinf(a)*R*.97f,.3f),-1.0f),.09f,.005f,.11f,.01f),t});}for(int i=0;i<4;i++){v3 q=rz(p,i*1.571f+.785f);h=U(h,{ell(rz(q-V(.1f,.98f,.36f),.9f),V(.09f,.2f,.06f))*.8f,mat(0x7fd650,.4)});}return h;});
 sprite("b_lantern",256,1.08f,.05f,O,1,[](v3 p){M gold=mat(0xe8a52c,1);H h={ell(p-V(0,-.1f,0),V(.52f,.55f,.5f)),mat(0xffe476,.8,.75)};h=U(h,{cyl(p-V(0,-.7f,0),.42f,.1f),gold});h=U(h,{cone(p-V(0,.5f,0),.5f,.16f,.16f,.05f),gold});for(int i=0;i<6;i++){v3 q=ry(p,i*M_PI/3+.26f);h=U(h,{fmaxf(hypotf(hypotf(q.x/.54f,(q.y+.1f)/.58f)*.55f-.56f,q.z)-.04f,-q.x)*.8f,gold});}return U(h,{torz(p-V(0,.82f,0),.17f,.055f),gold});});
 // icons
 sprite("i_coin",192,1.05f,0,O,1,[](v3 p){float r=hypotf(p.x,p.y);float d=ext(r-.82f,p.z,.16f,.08f);M m=mat(0xffb71c,1,0,.3);if(r>.66f)m=mat(0xffd75a,1,0,.3);float st=star2(p.xy,.4f,3.f)-.04f;H h={fmaxf(d,-(ext(r-.64f,p.z-.2f,.08f,.02f))),m};return U(h,{ext(st,p.z-.1f,.1f,.04f),mat(0xfff2b0,1,.2)});},.15f);
 sprite("i_star",192,1.06f,0,O,1,starp);
 sprite("i_star_off",192,1.06f,0,O,1,[](v3 p){H h=starp(p);h.m=mat(0x6b6796,.2);return h;});
 sprite("i_mallet",192,1.06f,0,O,1,[](v3 p){v3 q=rz(p,.6f);H h={cyl(q-V(0,-.35f,0),.11f,.62f),mat(0x9a6238,.3)};v3 k=q-V(0,.42f,0);h=U(h,{cyl(rz(k,1.571f),.36f,.5f,.1f),mat(0xff5d73,.9,0,.3)});for(int s=-1;s<=1;s+=2)h=U(h,{cyl(rz(k-V(.42f*s,0,0),1.571f),.4f,.1f,.04f),mat(0xffd34d,1)});return h;});
 sprite("i_shuffle",192,1.06f,0,O,1,[](v3 p){H h={1e9,M()};for(int s=0;s<2;s++){v3 q=s?V(-p.x,-p.y,p.z):p;float a=atan2f(q.y,q.x);float d=fmaxf(torz(q,.58f,.16f),a<.35f||a>2.9f?.04f:-1.f);if(a<.35f||a>2.9f){d=fminf(sph(q-V(cosf(.35f)*.58f,sinf(.35f)*.58f,0),.16f),sph(q-V(cosf(2.9f)*.58f,sinf(2.9f)*.58f,0),.16f));}h=U(h,{d*.9f,s?mat(0x35c6ff,1,0,.4):mat(0x5fe05a,1,0,.4)});v3 k=rz(q-V(cosf(.3f)*.58f,sinf(.3f)*.58f-.05f,0),M_PI-.2f);h=U(h,{ext(fmaxf(fabsf(k.x)*.75f+k.y*.65f-.22f,-k.y-.1f),k.z,.16f,.06f)*.85f,s?mat(0x35c6ff,1,0,.4):mat(0x5fe05a,1,0,.4)});}return h;});
 sprite("i_burst",192,1.06f,0,O,1,[](v3 p){int c[6]={0xff3b50,0xffc81e,0x35c63a,0x1e8dff,0x9a35f0,0xff6fb7};H h={sph(p-V(0,0,.2f),.36f),mat(0xffffff,1,.4)};for(int i=0;i<6;i++){v3 q=rz(p,i*M_PI/3);float d=ell(q-V(0,.55f,0),V(.22f,.38f,.2f));h=U(h,{d,mat(c[i],.9,0,.4)});}return h;});
 sprite("i_moves",192,1.06f,0,O,1,[](v3 p){M g=mat(0xffc93d,1);H h={cyl(p-V(0,.8f,0),.55f,.1f,.06f),g};h=U(h,{cyl(p-V(0,-.8f,0),.55f,.1f,.06f),g});float r=.12f+.34f*sqrtf(cl(fabsf(p.y)/.7f));float d=fmaxf(hypotf(p.x,p.z)-r,fabsf(p.y)-.72f)*.6f;M gl=mat(0xbfeaff,1,.1,.4);if(p.y<-.35f)gl=mat(0xff9d3b,.6,.1,.4);if(p.y>0.f&&p.y<.4f)gl=mat(0xffb85c,.6,.1,.4);return U(h,{d,gl});});
 sprite("i_gear",192,1.06f,0,O,1,[](v3 p){v3 q=rep(p,8);float d=fminf(hypotf(p.x,p.y)-.6f,fmaxf(fabsf(q.x)-.15f,fabsf(q.y-.6f)-.28f));d=fmaxf(d,.26f-hypotf(p.x,p.y));return H{ext(d,p.z,.22f,.09f)*.9f,mat(0xe4e9ff,.9)};});
 sprite("i_trophy",192,1.06f,0,O,1,[](v3 p){M g=mat(0xffbf2a,1,0,.3);H h={cyl(p-V(0,-.82f,0),.45f,.12f,.04f),mat(0x8a5a34,.4)};h=U(h,{cyl(p-V(0,-.5f,0),.1f,.3f),g});float d=smax(ell(p-V(0,.45f,0),V(.56f,.75f,.56f)),p.y-.62f,.05f);h=U(h,{d,g});for(int s=-1;s<=1;s+=2)h=U(h,{torz(p-V(.56f*s,.28f,0),.22f,.075f),g});return U(h,{ext(star2(p.xy-(v2){0,.22f},.24f,3.f)-.02f,p.z-.52f,.08f,.04f),mat(0xfff4c0,1,.3)});});
 sprite("i_shop",192,1.06f,0,O,1,[](v3 p){H h={box(p-V(0,-.25f,0),V(.66f-.08f*p.y,.58f,.34f),.14f)*.9f,mat(0xff6b81,.6,0,.3)};h=U(h,{torz(p-V(0,.38f,0),.3f,.07f),mat(0xffd34d,1)});return U(h,{ext(star2(p.xy-(v2){0,-.25f},.3f,3.f)-.03f,p.z-.34f,.08f,.04f),mat(0xfff4c0,1,.2)});});
 sprite("i_map",192,1.06f,0,O,1,[](v3 p){float z=p.z-.08f*sinf(p.x*5);M m=mat(0xfff0cf,.2);v2 q=p.xy;float pd=fabsf(q.y-.28f*sinf(q.x*4))-.05f;if(pd<0&&fmodf(q.x+5,.22f)<.14f)m=mat(0xff6b4a,.2);if(hypotf(q.x-.4f,q.y-.25f)<.16f)m=mat(0x4fbf3a,.2);if(hypotf(q.x+.38f,q.y+.3f)<.15f)m=mat(0x35b5ee,.2);H h={box(V(p.x,p.y,z),V(.75f,.58f,.06f),.05f)*.8f,m};for(int s=-1;s<=1;s+=2)h=U(h,{cyl(p-V(.78f*s,0,.06f),.14f,.7f,.05f),mat(0xd9a05a,.3)});return h;});
 sprite("i_lock",192,1.06f,0,O,1,[](v3 p){H h={box(p-V(0,-.25f,0),V(.58f,.48f,.28f),.16f),mat(0xb9b6d8,.8)};h=U(h,{fminf(fmaxf(torz(p-V(0,.28f,0),.34f,.11f),-(p.y-.28f)),fminf(cyl(p-V(.34f,.2f,0),.11f,.14f),cyl(p-V(-.34f,.2f,0),.11f,.14f))),mat(0x8d8ab5,.9)});return U(h,{cap(p-V(0,0,.29f),V(0,-.18f,0),V(0,-.4f,0),.09f),mat(0x3c3860)});});
 sprite("i_gift",192,1.06f,.15f,O,1,[](v3 p){H h={box(p-V(0,-.35f,0),V(.6f,.5f,.5f),.08f),mat(0x49c6b4,.5,0,.2)};h=U(h,{box(p-V(0,.2f,0),V(.7f,.14f,.6f),.07f),mat(0x62dcc9,.5)});h=U(h,{box(p-V(0,-.25f,0),V(.13f,.6f,.63f),.04f),mat(0xff6b81,.7)});for(int s=-1;s<=1;s+=2){v3 q=rz(p-V(.26f*s,.55f,0),s*-.7f);h=U(h,{torz(V(q.x,q.y*1.4f,q.z),.2f,.085f)*.7f,mat(0xff6b81,.7)});}return U(h,{sph(p-V(0,.45f,.05f),.13f),mat(0xff8c9d,.7)});},.4f);
 // characters
 for(int m=0;m<3;m++){const char*nm[]={"c_pim_happy","c_pim_cheer","c_pim_gentle"};sprite(nm[m],512,1.14f,.04f,V(0,.06f,0),1,[m](v3 p){return pim(p,m);});}
 sprite("c_mags",512,1.14f,.04f,O,1,mags);
 // restoration props: five per chapter
 M wood=mat(0x9a6238,.2),gl=mat(0xfff0a0,.6,.85),stone=mat(0xcfc6b8,.2),water=mat(0x3bc0f5,1),cream=mat(0xfff0d6,.2),gold=mat(0xffc93d,1);
 struct P{const char*n;std::function<H(v3)>f;};
 std::vector<P> ps={
 {"o_1_1",[=](v3 p){return lamp(p,mat(0x3f7a4a,.4),mat(0xff7a4a,.5),gl);}},{"o_1_2",[=](v3 p){return well(p,stone,mat(0xe0574a,.4),wood);}},{"o_1_3",[=](v3 p){return cottage(p,cream,mat(0xe8604c,.3),stone);}},{"o_1_4",[=](v3 p){return treeo(p,mat(0x5cc63f,.2),wood,mat(0xff4d5a,.8));}},{"o_1_5",[=](v3 p){return mill(p,cream,mat(0xe8604c,.3),mat(0xffffff,.2));}},
 {"o_2_1",[=](v3 p){return hive(p,mat(0xffc04a,.4),mat(0xf0a030,.4),wood);}},{"o_2_2",[=](v3 p){return stall(p,wood,mat(0x27b5d8,.4),mat(0xffffff,.4));}},{"o_2_3",[=](v3 p){return boat(p,mat(0xd9503f,.5),mat(0xfff7e6,.2),gold);}},{"o_2_4",[=](v3 p){return fount(p,mat(0xe8d5b0,.3),water,gold);}},{"o_2_5",[=](v3 p){return tower(p,mat(0xffffff,.3),mat(0x2f9fd0,.3),mat(0xe8604c,.4));}},
 {"o_3_1",[=](v3 p){return mush(p,mat(0xff5f6d,.6),cream,mat(0xffffff));}},{"o_3_2",[=](v3 p){return stall(p,wood,mat(0xa04fe0,.4),mat(0xffd9a0,.4));}},{"o_3_3",[=](v3 p){return lamp(p,mat(0x6a4a9a,.4),mat(0xff7ab0,.5),gl);}},{"o_3_4",[=](v3 p){return cottage(p,mat(0xf7dcc0,.2),mat(0x9a4fd8,.4),mat(0xff9a5a));}},{"o_3_5",[=](v3 p){return mush(p,mat(0x9a5af0,.6),cream,mat(0xffe28a));}},
 {"o_4_1",[=](v3 p){return pine(p,mat(0x2f94a8,.2),wood,mat(0xf6fcff,.3));}},{"o_4_2",[=](v3 p){return statue(p,mat(0xf6fcff,.3),mat(0x41508a,.3),mat(0xff5d73,.3));}},{"o_4_3",[=](v3 p){return crys(p,mat(0x7fdcff,1,.1,.5),mat(0xff9ed8,1,.1,.5),mat(0xe8f6ff));}},{"o_4_4",[=](v3 p){return cottage(p,mat(0xd9e8ff,.2),mat(0x4f7fd8,.4),mat(0xffffff));}},{"o_4_5",[=](v3 p){return fount(p,mat(0xdbe9ff,.6),mat(0x9fe9ff,1,.1),mat(0xff9ed8,1,.1,.4));}},
 {"o_5_1",[=](v3 p){return treeo(p,mat(0xff9ecb,.2),mat(0xa87a8a),mat(0xffffff));}},{"o_5_2",[=](v3 p){return balloon(p,mat(0xff7ab0,.5),mat(0xffffff,.5),wood);}},{"o_5_3",[=](v3 p){return arch(p,mat(0xf4efff,.4),mat(0xffd34d,.5),mat(0xff8fc7,.5));}},{"o_5_4",[=](v3 p){return mill(p,mat(0xe6dcff,.2),mat(0x8a6ae8,.4),mat(0xffffff,.2));}},{"o_5_5",[=](v3 p){return tower(p,mat(0xffffff,.3),mat(0xb79cff,.3),mat(0xff8fc7,.5));}},
 {"o_6_1",[=](v3 p){return cactus(p,mat(0x4fae5a,.3),mat(0xff5fa0),mat(0xd9703f,.3));}},{"o_6_2",[=](v3 p){return tent(p,mat(0xe8483f,.3),mat(0xffe3b0,.3),gold);}},{"o_6_3",[=](v3 p){return well(p,mat(0xe0b080,.2),mat(0x9a3f6a,.4),wood);}},{"o_6_4",[=](v3 p){return lamp(p,mat(0x8a3f3a,.5),gold,mat(0xffa94d,.6,.8));}},{"o_6_5",[=](v3 p){return crys(p,mat(0xff9a4a,.8,.1,.5),mat(0xff5f61,.8,.1,.5),mat(0xe0a060));}},
 {"o_7_1",[=](v3 p){return lamp(p,mat(0x4a4690,.5),gold,gl);}},{"o_7_2",[=](v3 p){return crys(p,mat(0x7f7bff,1,.2,.5),mat(0xff7fd8,1,.2,.5),mat(0x3a3a78));}},{"o_7_3",[=](v3 p){return arch(p,mat(0x6a68c8,.5),mat(0xffd34d,.7,.4),mat(0x7fe6ff,.7,.4));}},{"o_7_4",[=](v3 p){return tower(p,mat(0x8f8cf0,.4),mat(0x5a56b8,.4),gold);}},{"o_7_5",[=](v3 p){return scope(p,mat(0x4a60d8,.8),gold,wood);}},
 };
 for(auto&q:ps){auto f=q.f;sprite(q.n,320,1.28f,.26f,V(0,.02f,0),1,[f](v3 p){H h=f(p);return h;},-.35f);}
 // landscapes
 landscape("bg_1",{0x3fa9f5,0xc9f2ff,0xfff3c0,0x8fd94f,0x5fbf45,0xf6dfa4,0,0});
 landscape("bg_2",{0x2f9fe8,0xffe9b8,0xffd27a,0xf2d58a,0xe0b860,0xfff0cc,1,0});
 landscape("bg_3",{0x7a4fd0,0xffc2d8,0xffd9a0,0x6fc06a,0x4aa07a,0xf3c9a0,2,0});
 landscape("bg_4",{0x4f8fe8,0xcfe6ff,0xffd9f0,0xcfe6fb,0x9cc8f2,0x7fb4e6,3,0});
 landscape("bg_5",{0x7f8cff,0xffe0f5,0xfff0d0,0xe9d2ff,0xc9a8f5,0xffe0ae,4,0});
 landscape("bg_6",{0xe0567a,0xffd08a,0xffe08a,0xf2b366,0xe09650,0xffe0a8,5,0});
 landscape("bg_7",{0x141a5a,0x6a55c8,0xcfd4ff,0x4a50a8,0x353a8a,0x9a90e8,6,1});
 puts("");}
