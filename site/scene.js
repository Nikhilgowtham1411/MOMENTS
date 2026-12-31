import * as THREE from 'three';
import {EffectComposer} from 'three/addons/postprocessing/EffectComposer.js';
import {RenderPass} from 'three/addons/postprocessing/RenderPass.js';
import {UnrealBloomPass} from 'three/addons/postprocessing/UnrealBloomPass.js';
import {ShaderPass} from 'three/addons/postprocessing/ShaderPass.js';
import {OutputPass} from 'three/addons/postprocessing/OutputPass.js';
import {Water} from 'three/addons/objects/Water.js';

const $=id=>document.getElementById(id);
const small=Math.min(innerWidth,innerHeight)<700;
const V=THREE.Vector3;
const clamp=(v,a=0,b=1)=>Math.min(b,Math.max(a,v));
const smooth=v=>{v=clamp(v);return v*v*(3-2*v)};
const mix=(a,b,t)=>a+(b-a)*t;
let seed=7;const rnd=(a=0,b=1)=>{seed=(seed*16807)%2147483647;return a+(b-a)*(seed/2147483647)};

const renderer=new THREE.WebGLRenderer({canvas:$('gl'),antialias:false,powerPreference:'high-performance'});
let dpr=Math.min(devicePixelRatio||1,small?1.5:1.75);
renderer.setPixelRatio(dpr);renderer.setSize(innerWidth,innerHeight);
renderer.toneMapping=THREE.ACESFilmicToneMapping;renderer.toneMappingExposure=.95;
renderer.shadowMap.enabled=true;renderer.shadowMap.type=THREE.PCFSoftShadowMap;
const scene=new THREE.Scene();
scene.fog=new THREE.Fog(new THREE.Color().setRGB(.34,.12,.21),70,330);
const camera=new THREE.PerspectiveCamera(40,innerWidth/innerHeight,.1,900);
const SEA=-6.4;
const DIST=24;camera.position.set(0,0,DIST);

/* ---------- HDRI dusk sky, computed in floating point, also used for image based light ---------- */
const sunDir=new V(-.45,.22,.55).normalize();
const glowDir=new V(.25,.03,-1).normalize(); // last light on the horizon, ahead of the camera
function makeSky(){
  const W=1024,H=512,data=new Uint16Array(W*H*4),half=THREE.DataUtils.toHalfFloat;
  const hash=(x,y)=>{const s=Math.sin(x*127.1+y*311.7)*43758.5453;return s-Math.floor(s)};
  const noise=(x,y)=>{const i=Math.floor(x),j=Math.floor(y),fx=smooth(x-i),fy=smooth(y-j);return mix(mix(hash(i,j),hash(i+1,j),fx),mix(hash(i,j+1),hash(i+1,j+1),fx),fy)};
  const fbm=(x,y)=>noise(x,y)*.55+noise(x*2.1,y*2.1)*.28+noise(x*4.3,y*4.3)*.17;
  const stops=[[-1,[.004,.005,.02]],[-.1,[.03,.02,.07]],[0,[.62,.2,.24]],[.035,[.3,.085,.22]],[.11,[.085,.045,.19]],[.28,[.022,.028,.11]],[.6,[.009,.015,.062]],[1,[.003,.005,.028]]];
  for(let j=0;j<H;j++){
    const lat=(j/(H-1)-.5)*Math.PI,y=Math.sin(lat),cl=Math.cos(lat);
    let k=0;while(k<stops.length-2&&y>stops[k+1][0])k++;
    const t=smooth((y-stops[k][0])/(stops[k+1][0]-stops[k][0])),a=stops[k][1],b=stops[k+1][1];
    for(let i=0;i<W;i++){
      const lon=(i/W-.5)*Math.PI*2,dx=Math.cos(lon)*cl,dz=Math.sin(lon)*cl;
      let r=mix(a[0],b[0],t),g=mix(a[1],b[1],t),bl=mix(a[2],b[2],t);
      const d=Math.max(0,dx*sunDir.x+y*sunDir.y+dz*sunDir.z);
      const glow=Math.pow(d,900)*14+Math.pow(d,14)*.25;
      r+=glow;g+=glow*.55;bl+=glow*.45;
      const h=Math.max(0,dx*glowDir.x+y*glowDir.y+dz*glowDir.z),low=Math.exp(-Math.pow(y/.07,2));
      r+=Math.pow(h,7)*low*.9;g+=Math.pow(h,7)*low*.42;bl+=Math.pow(h,7)*low*.18;
      // long thin wisps of cloud, lit from below
      const x=i<W/2?i:W-i,c=smooth((fbm(x/90+fbm(x/40,j/9)*1.4,j/7)-.5)*2.6)*Math.exp(-Math.pow((y-.09)/.075,2));
      r=mix(r,.2+h*h*.7,c*.55);g=mix(g,.07+h*h*.2,c*.55);bl=mix(bl,.2,c*.55);
      const o=(j*W+i)*4;data[o]=half(r);data[o+1]=half(g);data[o+2]=half(bl);data[o+3]=half(1);
    }
  }
  const tex=new THREE.DataTexture(data,W,H,THREE.RGBAFormat,THREE.HalfFloatType);
  tex.mapping=THREE.EquirectangularReflectionMapping;tex.magFilter=tex.minFilter=THREE.LinearFilter;tex.needsUpdate=true;
  return tex;
}
const sky=makeSky();scene.background=sky;
const pm=new THREE.PMREMGenerator(renderer);scene.environment=pm.fromEquirectangular(sky).texture;pm.dispose();

const sun=new THREE.DirectionalLight(0xffd2b8,2.4);sun.position.copy(sunDir).multiplyScalar(30);
sun.castShadow=true;sun.shadow.mapSize.set(small?1024:2048,small?1024:2048);
Object.assign(sun.shadow.camera,{left:-18,right:18,top:14,bottom:-14,near:1,far:80});
sun.shadow.bias=-.0004;sun.shadow.normalBias=.03;scene.add(sun);
scene.add(new THREE.HemisphereLight(0x9fb4ff,0x3a1540,1.1));
const rim=new THREE.DirectionalLight(0xff7a8c,1.6);rim.position.set(8,2,-10);scene.add(rim);

/* ---------- textures: paint panels and rivets as height, turn into a normal map ---------- */
const canvas=(w,h)=>{const c=document.createElement('canvas');c.width=w;c.height=h;return[c,c.getContext('2d')]};
const texture=(c,srgb)=>{const t=new THREE.CanvasTexture(c);t.wrapS=t.wrapT=THREE.RepeatWrapping;t.anisotropy=8;if(srgb)t.colorSpace=THREE.SRGBColorSpace;return t};
function panelMaps(){
  const N=512,[c,x]=canvas(N,N);x.fillStyle='#888';x.fillRect(0,0,N,N);
  x.strokeStyle='#333';x.lineWidth=3;
  for(let i=0;i<=8;i++){x.beginPath();x.moveTo(i*64,0);x.lineTo(i*64,N);x.stroke()}
  for(let j=0;j<=4;j++){x.beginPath();x.moveTo(0,j*128);x.lineTo(N,j*128);x.stroke()}
  x.fillStyle='#ddd';for(let i=0;i<8;i++)for(let j=0;j<4;j++)for(let k=0;k<8;k++){x.beginPath();x.arc(i*64+7,j*128+8+k*16,2.6,0,7);x.fill()}
  const src=x.getImageData(0,0,N,N).data,[nc,nx]=canvas(N,N),out=nx.createImageData(N,N),h=(a,b)=>src[(((b+N)%N)*N+((a+N)%N))*4]/255;
  for(let b=0;b<N;b++)for(let a=0;a<N;a++){const n=new V((h(a-1,b)-h(a+1,b))*2.4,(h(a,b+1)-h(a,b-1))*2.4,1).normalize(),o=(b*N+a)*4;out.data.set([(n.x*.5+.5)*255,(n.y*.5+.5)*255,(n.z*.5+.5)*255,255],o)}
  nx.putImageData(out,0,0);
  const[rc,rx]=canvas(256,256);rx.fillStyle='#b0b0b0';rx.fillRect(0,0,256,256);
  for(let i=0;i<2600;i++){const g=130+rnd()*110|0;rx.fillStyle=`rgba(${g},${g},${g},.35)`;rx.fillRect(rnd()*256,rnd()*256,rnd(1,14),rnd(1,3))}
  return{normal:texture(nc),rough:texture(rc)};
}
const maps=panelMaps();
const paint=(color,extra={})=>new THREE.MeshPhysicalMaterial({color,metalness:.25,roughness:.5,clearcoat:1,clearcoatRoughness:.14,normalMap:maps.normal,normalScale:new THREE.Vector2(.5,.5),roughnessMap:maps.rough,...extra});
const pink=paint(0xff4f7e),cream=paint(0xfff0e2,{metalness:.1}),plum=paint(0x3a1246),
  chrome=new THREE.MeshStandardMaterial({color:0xd9d4e4,metalness:1,roughness:.18}),
  rubber=new THREE.MeshStandardMaterial({color:0x140b18,roughness:.85}),
  glass=new THREE.MeshPhysicalMaterial({color:0x9fd8ff,roughness:.04,metalness:.2,transparent:true,opacity:.5,clearcoat:1});
const solid=(geo,mat,parent,p=[0,0,0],r=[0,0,0],s=[1,1,1])=>{const m=new THREE.Mesh(geo,mat);m.position.set(...p);m.rotation.set(...r);m.scale.set(...s);m.castShadow=m.receiveShadow=true;parent.add(m);return m};
const lathe=(pts,seg=48)=>new THREE.LatheGeometry(pts.map(p=>new THREE.Vector2(p[0],p[1])),seg);
function slab(pts,depth,bevel){
  const s=new THREE.Shape();s.moveTo(...pts[0]);for(let i=1;i<pts.length;i++){const p=pts[i];p.length===4?s.quadraticCurveTo(...p):s.lineTo(...p)}
  const g=new THREE.ExtrudeGeometry(s,{depth,bevelEnabled:true,bevelThickness:bevel,bevelSize:bevel,bevelSegments:3,curveSegments:24});g.translate(0,0,-depth/2);
  const uv=g.attributes.uv;for(let i=0;i<uv.count;i++)uv.setXY(i,uv.getX(i)*.35,uv.getY(i)*.35);
  return g;
}
const rod=(a,b,r,mat,parent)=>{const d=new V().subVectors(b,a),m=solid(new THREE.CylinderGeometry(r,r,d.length(),10),mat,parent);m.position.copy(a).addScaledVector(d,.5);m.quaternion.setFromUnitVectors(new V(0,1,0),d.normalize());return m};

/* ---------- the aeroplane (nose along +x) ---------- */
function makePlane(){
  const g=new THREE.Group(),z=[0,0,-Math.PI/2];
  solid(lathe([[.001,-2.45],[.1,-2.35],[.24,-1.7],[.43,-.8],[.56,.1],[.6,.8],[.57,1.35]]),pink,g,[0,0,0],z);
  solid(lathe([[.57,1.35],[.66,1.42],[.68,1.75],[.6,1.95],[.42,2.0]]),cream,g,[0,0,0],z);
  solid(new THREE.TorusGeometry(.5,.07,16,48),chrome,g,[1.99,0,0],[0,Math.PI/2,0]);
  for(const x of[-1.2,1.3])solid(new THREE.TorusGeometry(x<0?.345:.578,.028,10,48),cream,g,[x,0,0],[0,Math.PI/2,0]);
  for(let i=0;i<7;i++){const a=i/7*Math.PI*2;solid(new THREE.CylinderGeometry(.09,.09,.28,12),rubber,g,[1.95,Math.cos(a)*.27,Math.sin(a)*.27],[a,0,0])}
  // wings: rounded planform seen from above, with struts between them
  const wing=slab([[-.55,-3.1],[.35,-3.1],[.75,-3.1,.7,-2.4],[.62,0],[.7,2.4],[.75,3.1,.35,3.1],[-.55,3.1],[-.8,0],[-.55,-3.1]],.05,.055);
  solid(wing,cream,g,[.55,1.12,0],[Math.PI/2,0,0]);
  solid(wing,cream,g,[.35,-.42,0],[Math.PI/2,0,0],[.92,.86,1]);
  for(const s of[-1,1]){
    solid(slab([[-.5,-.14],[.55,-.14],[.55,.14],[-.5,.14]],.02,.02),pink,g,[.6,1.19,s*2.45],[Math.PI/2,0,0]);
    for(const x of[.15,.95])rod(new V(x-.1,-.4,s*1.9),new V(x+.1,1.1,s*1.9),.045,plum,g);
    rod(new V(.05,-.4,s*1.9),new V(1.05,1.1,s*1.9),.012,chrome,g);
    for(const x of[.3,.9])rod(new V(x,.45,s*.4),new V(x+.1,1.1,s*.55),.035,plum,g);
    // wheels
    rod(new V(1.1,-.4,s*.35),new V(1.25,-1.12,s*.62),.05,plum,g);rod(new V(.55,-.45,s*.35),new V(1.25,-1.12,s*.62),.04,plum,g);
    solid(new THREE.TorusGeometry(.24,.11,16,32),rubber,g,[1.25,-1.14,s*.68]);
    solid(new THREE.CylinderGeometry(.14,.14,.14,24),chrome,g,[1.25,-1.14,s*.68],[Math.PI/2,0,0]);
    solid(slab([[-.45,0],[.4,0],[.15,1.15,-.25,1.2],[-.55,.85,-.45,0]],.03,.035),pink,g,[-2.0,.05,0],[s*Math.PI/2,0,0]);
  }
  solid(slab([[-.6,0],[.55,0],[0,.85],[-.25,1.3,-.55,1.05],[-.7,.6,-.6,0]],.05,.04),cream,g,[-1.95,.15,0]);
  solid(new THREE.SphereGeometry(.14,24,16),pink,g,[-2.05,.95,.1],[0,0,0],[1,1,.35]);
  // cockpit and pilot
  solid(new THREE.TorusGeometry(.3,.06,12,32),plum,g,[-.35,.52,0],[Math.PI/2,0,0]);
  solid(new THREE.SphereGeometry(.24,24,20),cream,g,[-.38,.78,0]);
  solid(new THREE.SphereGeometry(.255,24,12,0,7,0,1.5),plum,g,[-.38,.8,0],[0,0,.2]);
  for(const s of[-1,1])solid(new THREE.SphereGeometry(.07,12,12),glass,g,[-.17,.8,s*.11]);
  solid(new THREE.CylinderGeometry(.34,.38,.34,32,1,true,.6,1.95),glass,g,[-.08,.68,0]).castShadow=false;
  const scarf=solid(new THREE.PlaneGeometry(1.2,.2,24,1),new THREE.MeshStandardMaterial({color:0xffc24a,side:THREE.DoubleSide,roughness:.7}),g,[-1.15,.72,.12]);
  // propeller with a blur disc
  const prop=new THREE.Group();prop.position.x=2.12;g.add(prop);
  solid(lathe([[.001,.34],[.11,.26],[.19,.06],[.2,-.06]],32),chrome,prop,[0,0,0],z);
  const blade=slab([[-.09,.12],[.09,.12],[.2,.8,.16,1.4],[.08,1.65,-.08,1.5],[-.16,.8,-.09,.12]],.02,.02);
  for(const a of[0,Math.PI])solid(blade,plum,prop,[0,0,0],[a,Math.PI/2+.25,0]);
  const[dc,dx]=canvas(256,256);for(let i=0;i<220;i++){dx.strokeStyle=`rgba(255,225,235,${rnd(.02,.16)})`;dx.lineWidth=rnd(1,4);const a=rnd(0,7);dx.beginPath();dx.arc(128,128,rnd(30,122),a,a+rnd(.3,2));dx.stroke()}
  const disc=new THREE.Mesh(new THREE.CircleGeometry(1.65,48),new THREE.MeshBasicMaterial({map:texture(dc,true),transparent:true,depthWrite:false,side:THREE.DoubleSide}));disc.rotation.y=Math.PI/2;prop.add(disc);
  g.userData={prop,scarf};return g;
}

/* ---------- the welcome banner: cloth with alpha cut tail and real shadow ---------- */
function makeBanner(){
  const tall=innerWidth<innerHeight,W=tall?1100:2000,H=tall?620:420,[c,x]=canvas(W,H);
  const gr=x.createLinearGradient(0,0,0,H);gr.addColorStop(0,'#fff6ee');gr.addColorStop(1,'#ffd9c9');x.fillStyle=gr;
  x.beginPath();x.moveTo(0,0);x.lineTo(W,0);x.lineTo(W-H*.28,H/2);x.lineTo(W,H);x.lineTo(0,H);x.fill();
  x.fillStyle='#ff4f7e';x.fillRect(0,0,W,H*.055);x.fillRect(0,H*.945,W,H*.055);
  x.textAlign='center';x.textBaseline='middle';
  const mid=W/2-H*.1,line=(t,y,size,weight,col)=>{x.fillStyle=col;x.font=`${weight} ${size}px Outfit, sans-serif`;x.fillText(t,mid,y,W-H*.4)};
  // the four-pointed star of the Moments name
  const star=(cx,cy,r,col)=>{x.fillStyle=col;x.beginPath();x.moveTo(cx,cy-r);for(const[ax,ay]of[[1,0],[0,1],[-1,0],[0,-1]])x.quadraticCurveTo(cx+(ax+ay)*r*.16,cy+(ay-ax)*r*.16,cx+ax*r,cy+ay*r);x.fill()};
  const named=(before,y,size,col)=>{x.font=`800 ${size}px Outfit, sans-serif`;const a=before?x.measureText(before).width:0,b=x.measureText('Moments').width,r=size*.42,gap=size*.22,total=a+2*r+gap+b;let at=mid-total/2;
    x.textAlign='left';x.fillStyle='#2a1240';x.fillText(before,at,y);at+=a;star(at+r,y,r,col);at+=2*r+gap;x.fillStyle=col;x.fillText('Moments',at,y);x.textAlign='center'};
  if(tall){line('Welcome to',H*.2,112,700,'#2a1240');named('',H*.43,158,'#d92f66');line('the right place to',H*.66,76,500,'#2a1240');line('find your moment',H*.81,76,500,'#2a1240')}
  else{named('Welcome to ',H*.37,148,'#d92f66');line('the right place to find your moment',H*.72,82,500,'#2a1240')}
  const w=tall?7.6:11.5,h=w*H/W,geo=new THREE.PlaneGeometry(w,h,90,12);geo.translate(w/2,0,0);
  const tex=texture(c,true);tex.wrapS=tex.wrapT=THREE.ClampToEdgeWrapping;
  const m=new THREE.Mesh(geo,new THREE.MeshStandardMaterial({map:tex,emissive:0xffffff,emissiveMap:tex,emissiveIntensity:.28,roughness:.75,side:THREE.DoubleSide,alphaTest:.5,envMapIntensity:.5,normalMap:weave()}));
  m.castShadow=m.receiveShadow=true;
  return{mesh:m,w,h,base:geo.attributes.position.array.slice()};
}
function weave(){const[c,x]=canvas(64,64);x.fillStyle='rgb(128,128,255)';x.fillRect(0,0,64,64);for(let i=0;i<64;i+=4){x.fillStyle='rgb(150,128,250)';x.fillRect(i,0,2,64);x.fillStyle='rgba(128,150,250,.6)';x.fillRect(0,i,64,2)}const t=texture(c);t.repeat.set(24,8);return t}
function wave(b,t){
  const p=b.mesh.geometry.attributes.position,o=b.base;
  for(let i=0;i<p.count;i++){const x=o[i*3],y=o[i*3+1],k=x/b.w;
    p.setXYZ(i,x-Math.abs(Math.sin(t*5-x*.9))*.05*k,y+Math.sin(t*6-x*.85)*(.05+.22*k),Math.sin(t*7-x*1.15+y*.8)*(.08+.5*k))}
  p.needsUpdate=true;b.mesh.geometry.computeVertexNormals();
}

/* ---------- rocket (nose along +y) ---------- */
function makeRocket(){
  const g=new THREE.Group();
  solid(lathe([[.001,-1.5],[.42,-1.5],[.62,-.9],[.7,0],[.62,.8],[.48,1.3]]),cream,g);
  solid(lathe([[.48,1.3],[.34,1.72],[.16,2.05],[.001,2.2]]),pink,g);
  for(const[y,r]of[[1.3,.485],[-.9,.625]])solid(new THREE.TorusGeometry(r,.04,10,48),chrome,g,[0,y,0],[Math.PI/2,0,0]);
  solid(new THREE.TorusGeometry(.28,.07,16,40),chrome,g,[0,.45,.68]);
  solid(new THREE.SphereGeometry(.26,32,16),glass,g,[0,.45,.6],[0,0,0],[1,1,.45]);
  const fin=slab([[0,.3],[.55,-.1],[.95,-.5,.9,-1.4],[.55,-1.05],[0,-1.0]],.07,.04);
  for(let i=0;i<4;i++){const a=i*Math.PI/2+.5,h=new THREE.Group();h.rotation.y=a;g.add(h);solid(fin,pink,h,[.55,-.5,0])}
  solid(new THREE.CylinderGeometry(.3,.44,.34,32,1,true),chrome,g,[0,-1.66,0]);
  const flameMat=new THREE.ShaderMaterial({transparent:true,depthWrite:false,blending:THREE.AdditiveBlending,uniforms:{t:{value:0},power:{value:1}},
    vertexShader:`uniform float t,power;varying float k;void main(){vec3 p=position;k=clamp(-p.y/2.2,0.,1.);float n=sin(p.y*9.+t*30.)*.5+sin(p.x*13.-t*41.)*.5;p.xz*=1.+n*.18*k;p.y*=power*(1.+.12*sin(t*23.));gl_Position=projectionMatrix*modelViewMatrix*vec4(p,1.);}`,
    fragmentShader:`varying float k;void main(){vec3 c=mix(vec3(6.,4.5,2.),vec3(3.,.4,.8),smoothstep(0.,.7,k));gl_FragColor=vec4(c,1.-k);}`});
  const cone=new THREE.ConeGeometry(.34,2.2,32,16,true);cone.rotateX(Math.PI);cone.translate(0,-1.1,0);
  const flame=new THREE.Mesh(cone,flameMat);flame.position.y=-1.8;g.add(flame);
  const light=new THREE.PointLight(0xff8a50,18,14,2);light.position.y=-2.4;g.add(light);
  g.userData={flameMat};return g;
}

/* ---------- the sea (planar reflection), the sky's stars and moon ---------- */
const dummy=new THREE.Object3D();
function ripples(){const N=256,[c,x]=canvas(N,N),img=x.createImageData(N,N),k=Math.PI*2/N;
  const waves=Array.from({length:24},(_,i)=>({a:Math.round(rnd(-9,9))||1,b:Math.round(rnd(-9,9))||2,p:rnd(0,7),h:1/(3+i*.5)}));
  for(let j=0;j<N;j++)for(let i=0;i<N;i++){let dx=0,dy=0;for(const w of waves){const d=Math.cos((w.a*i+w.b*j)*k+w.p)*w.h;dx+=d*w.a*.085;dy+=d*w.b*.085}
    const n=new V(-dx,-dy,1).normalize();img.data.set([(n.x*.5+.5)*255,(n.y*.5+.5)*255,(n.z*.5+.5)*255,255],(j*N+i)*4)}
  x.putImageData(img,0,0);return texture(c)}
const sea=new Water(new THREE.PlaneGeometry(1400,1400),{textureWidth:small?384:768,textureHeight:small?384:768,waterNormals:ripples(),sunDirection:sunDir.clone(),sunColor:0xff9a86,waterColor:0x060a24,distortionScale:4.2,fog:true});
sea.rotation.x=-Math.PI/2;sea.position.y=SEA;sea.receiveShadow=true;sea.material.uniforms.size.value=2.4;scene.add(sea);
function starField(n){const g=new THREE.BufferGeometry(),p=[],seedOf=[];for(let i=0;i<n;i++){const a=rnd(-Math.PI,0),e=Math.pow(rnd(),1.6)*1.2+.05,R=420;p.push(Math.cos(a)*Math.cos(e)*R,Math.sin(e)*R,Math.sin(a)*Math.cos(e)*R);seedOf.push(rnd(0,7))}
  g.setAttribute('position',new THREE.Float32BufferAttribute(p,3));g.setAttribute('s',new THREE.Float32BufferAttribute(seedOf,1));
  return new THREE.Points(g,new THREE.ShaderMaterial({transparent:true,depthWrite:false,blending:THREE.AdditiveBlending,uniforms:{t:{value:0},dpr:{value:dpr}},
    vertexShader:`attribute float s;uniform float t,dpr;varying float k;void main(){k=.55+.45*sin(t*(1.+s*.4)+s*9.);gl_PointSize=(1.2+mod(s,1.)*2.2)*dpr;gl_Position=projectionMatrix*modelViewMatrix*vec4(position,1.);}`,
    fragmentShader:`varying float k;void main(){float d=length(gl_PointCoord-.5);gl_FragColor=vec4(vec3(1.3,1.35,1.7)*k,smoothstep(.5,.05,d));}`}))}
const stars=starField(small?500:1100);scene.add(stars);
function moonSkin(){const[c,x]=canvas(512,256);x.fillStyle='#d9d4e8';x.fillRect(0,0,512,256);for(let i=0;i<260;i++){const r=Math.pow(rnd(),3)*34+2,cx=rnd(0,512),cy=rnd(0,256);const g=x.createRadialGradient(cx,cy,r*.2,cx,cy,r);g.addColorStop(0,'rgba(120,112,150,.35)');g.addColorStop(.8,'rgba(140,132,170,.25)');g.addColorStop(1,'rgba(255,255,255,0)');x.fillStyle=g;x.beginPath();x.arc(cx,cy,r,0,7);x.fill()}return texture(c,true)}
const moon=new THREE.Mesh(new THREE.SphereGeometry(1,48,32),new THREE.MeshBasicMaterial({map:moonSkin(),fog:false,color:new THREE.Color(1.25,1.2,1.35)}));scene.add(moon);

/* ---------- boids: a flock of paper planes that steer by their neighbours ---------- */
const dart=new THREE.BufferGeometry();dart.setAttribute('position',new THREE.Float32BufferAttribute([1,0,0,-.7,.05,.6,-.45,0,0, 1,0,0,-.45,0,0,-.7,.05,-.6, 1,0,0,-.45,0,0,-.65,-.3,0],3));dart.computeVertexNormals();
const flock=new THREE.InstancedMesh(dart,new THREE.MeshStandardMaterial({color:0xffffff,roughness:.45,side:THREE.DoubleSide,emissive:0x6a3a6a,emissiveIntensity:.5}),small?70:150);
flock.frustumCulled=false;scene.add(flock);
const boids=Array.from({length:flock.count},()=>({p:new V(rnd(-22,22),rnd(0,10),rnd(-34,-10)),v:new V(rnd(-4,4),rnd(-1,1),rnd(-2,2)),s:rnd(.28,.55)}));
const home=new V(),acc=new V(),centre=new V(),heading=new V(),away=new V(),d=new V();
function fly(t,dt){
  home.set(Math.sin(t*.23)*18,5+Math.sin(t*.31)*3.5,-22+Math.cos(t*.19)*9);
  for(let i=0;i<boids.length;i++){const b=boids[i];let n=0;centre.set(0,0,0);heading.set(0,0,0);away.set(0,0,0);
    for(let j=0;j<boids.length;j++){if(i===j)continue;const o=boids[j],q=b.p.distanceToSquared(o.p);
      if(q<22){n++;centre.add(o.p);heading.add(o.v);if(q<4)away.add(d.subVectors(b.p,o.p).divideScalar(q+.1))}}
    acc.subVectors(home,b.p).multiplyScalar(.09);
    if(n){acc.addScaledVector(centre.divideScalar(n).sub(b.p),.6).addScaledVector(heading.divideScalar(n).sub(b.v),.9).addScaledVector(away,3.2)}
    const q=b.p.distanceTo(plane.position);if(q<7)acc.addScaledVector(d.subVectors(b.p,plane.position),(7-q)*.9/(q+.1));
    if(b.p.y<SEA+2)acc.y+=8;
    b.v.addScaledVector(acc,dt);const v=b.v.length();b.v.multiplyScalar(Math.min(7,Math.max(3,v))/(v||1));b.p.addScaledVector(b.v,dt);
    dummy.position.copy(b.p);dummy.rotation.set(0,Math.atan2(-b.v.z,b.v.x),Math.atan2(b.v.y,Math.hypot(b.v.x,b.v.z)));dummy.scale.setScalar(b.s);dummy.updateMatrix();flock.setMatrixAt(i,dummy.matrix)}
  flock.instanceMatrix.needsUpdate=true;
}

/* ---------- particle system: exhaust, rocket fire, fireworks and fireflies ---------- */
const MAX=small?700:1400,pool=Array.from({length:MAX},()=>({life:0,max:1,p:new V(),v:new V(),c:new THREE.Color(),s:0,g:0}));
const pos=new Float32Array(MAX*3),colr=new Float32Array(MAX*4),size=new Float32Array(MAX);
const pgeo=new THREE.BufferGeometry();pgeo.setAttribute('position',new THREE.BufferAttribute(pos,3));pgeo.setAttribute('c',new THREE.BufferAttribute(colr,4));pgeo.setAttribute('s',new THREE.BufferAttribute(size,1));
const sparks=new THREE.Points(pgeo,new THREE.ShaderMaterial({transparent:true,depthWrite:false,blending:THREE.AdditiveBlending,uniforms:{k:{value:innerHeight*dpr}},
  vertexShader:`attribute vec4 c;attribute float s;uniform float k;varying vec4 vc;void main(){vc=c;vec4 m=modelViewMatrix*vec4(position,1.);gl_PointSize=s*k/-m.z;gl_Position=projectionMatrix*m;}`,
  fragmentShader:`varying vec4 vc;void main(){float d=length(gl_PointCoord-.5)*2.;float a=max(0.,1.-d);gl_FragColor=vec4(vc.rgb,vc.a*a*a);}`}));
sparks.frustumCulled=false;scene.add(sparks);
let next=0;
function emit(p,vx,vy,vz,hex,s,life,g=0){const q=pool[next=(next+1)%MAX];q.p.copy(p);q.v.set(vx,vy,vz);q.c.set(hex);q.s=s;q.life=q.max=life;q.g=g}
function particles(dt){for(let i=0;i<MAX;i++){const q=pool[i];if(q.life>0){q.life-=dt;q.v.y-=q.g*dt;q.v.multiplyScalar(1-dt*.6);q.p.addScaledVector(q.v,dt)}
    const a=Math.max(0,q.life/q.max);pos.set([q.p.x,q.p.y,q.p.z],i*3);colr.set([q.c.r*2,q.c.g*2,q.c.b*2,Math.min(1,a*1.6)],i*4);size[i]=a>0?q.s*(.4+a*.6):0}
  pgeo.attributes.position.needsUpdate=pgeo.attributes.c.needsUpdate=pgeo.attributes.s.needsUpdate=true}
const at=new V();

const streaks=(()=>{const n=small?26:54,m=new THREE.InstancedMesh(new THREE.BoxGeometry(1,.012,.012),new THREE.MeshBasicMaterial({color:new THREE.Color(1.6,1.6,2.4),transparent:true,opacity:.28,blending:THREE.AdditiveBlending,depthWrite:false}),n);
  m.frustumCulled=false;scene.add(m);return{mesh:m,list:Array.from({length:n},()=>({x:rnd(-30,30),y:rnd(-5,10),z:rnd(-12,8),l:rnd(.8,3.2),v:rnd(16,34)}))}})();
const wrap=(v,h)=>((v+h)%(2*h)+2*h)%(2*h)-h;

const plane=makePlane();scene.add(plane);
const rocket=makeRocket();rocket.visible=false;scene.add(rocket);
let banner=null;
const ropes=[0,1].map(()=>{const m=new THREE.Mesh(new THREE.BufferGeometry(),new THREE.MeshStandardMaterial({color:0xfff0e2,roughness:.6}));m.castShadow=true;m.frustumCulled=false;scene.add(m);return m});

/* ---------- post: bloom, motion blur, colour grade ---------- */
const target=new THREE.WebGLRenderTarget(innerWidth*dpr,innerHeight*dpr,{type:THREE.HalfFloatType,samples:4});
const composer=new EffectComposer(renderer,target);
composer.addPass(new RenderPass(scene,camera));
const bloom=new UnrealBloomPass(new THREE.Vector2(innerWidth/2,innerHeight/2),.55,.6,.92);composer.addPass(bloom);
const grade=new ShaderPass({uniforms:{tDiffuse:{value:null},vel:{value:new THREE.Vector2()},time:{value:0},night:{value:0}},
  vertexShader:`varying vec2 v;void main(){v=uv;gl_Position=projectionMatrix*modelViewMatrix*vec4(position,1.);}`,
  fragmentShader:`uniform sampler2D tDiffuse;uniform vec2 vel;uniform float time,night;varying vec2 v;
  void main(){vec2 d=v-.5;float r=dot(d,d);vec3 c=vec3(0.);
    for(int i=0;i<12;i++){float k=float(i)/11.-.5;c+=texture2D(tDiffuse,v+vel*k).rgb;}c/=12.;
    c.r=mix(c.r,texture2D(tDiffuse,v+d*r*.008).r,.6);c.b=mix(c.b,texture2D(tDiffuse,v-d*r*.008).b,.6);
    float l=dot(c,vec3(.2126,.7152,.0722));
    c=mix(vec3(l),c,1.12);
    c+=vec3(.018,.002,.03)*(1.-smoothstep(0.,.35,l));
    c*=mix(vec3(1.),vec3(1.07,1.,.94),smoothstep(.2,1.2,l));
    c*=mix(vec3(1.),vec3(.62,.62,.92),night);
    c*=1.-smoothstep(.12,.62,r)*.55;
    c+=(fract(sin(dot(v*(time+1.7),vec2(12.9898,78.233)))*43758.5453)-.5)*.018*(.3+l);
    gl_FragColor=vec4(max(c,0.),1.);}`});
composer.addPass(grade);composer.addPass(new OutputPass());

/* ---------- state ---------- */
let viewW=1,viewH=1,introStart=0,intro=true,heroAt=0,roll=0,boost=0,launch=-1,lastScroll=scrollY,scrollV=0,px=0,py=0,last=0,slow=0,frames=0;
function resize(){
  renderer.setSize(innerWidth,innerHeight);composer.setSize(innerWidth,innerHeight);
  camera.aspect=innerWidth/innerHeight;camera.updateProjectionMatrix();
  viewH=2*DIST*Math.tan(camera.fov*Math.PI/360);viewW=viewH*camera.aspect;
}
resize();let lastW=innerWidth;
addEventListener('resize',()=>{resize();if(banner&&innerWidth!==lastW){lastW=innerWidth;scene.remove(banner.mesh);if(intro){banner=makeBanner();scene.add(banner.mesh)}else banner=null}});
addEventListener('pointermove',e=>{px=e.clientX/innerWidth-.5;py=e.clientY/innerHeight-.5},{passive:true});
const ray=new THREE.Raycaster();
addEventListener('click',e=>{ray.setFromCamera(new THREE.Vector2(e.clientX/innerWidth*2-1,1-e.clientY/innerHeight*2),camera);if(!intro&&ray.intersectObject(plane,true).length){roll=1;boost=1}});
function firework(from){for(let i=0;i<(small?220:420);i++){const u=rnd(-1,1),a=rnd(0,7),r=Math.sqrt(1-u*u),v=rnd(4,13);emit(from,r*Math.cos(a)*v,u*v,r*Math.sin(a)*v*.4,[0xff6f91,0xffc9a8,0x9ab4ff,0xffe27a][i%4],rnd(.12,.3),rnd(.9,2),3)}}
addEventListener('moments:download',()=>{launch=0;boost=1;firework(rocket.visible?rocket.position:plane.position)});
function endIntro(){if(!intro)return;intro=false;heroAt=performance.now();document.body.classList.remove('intro');document.body.classList.add('ready')}
$('skip').onclick=e=>{e.stopPropagation();endIntro();if(banner){scene.remove(banner.mesh);banner=null}ropes.forEach(r=>r.visible=false)};

/* Plane pose along the page: [progress, x, y (fractions of the view), heading, pitch, roll] */
function path(p){
  const wide=camera.aspect>1;
  const k=wide?[[0,.21,-.02,-.55,.04,.08],[.22,-.33,.14,-.15,.16,-.25],[.45,.34,-.1,-2.75,-.08,.3],[.68,-.32,.02,-.4,.1,-.18],[.85,.3,.2,-2.5,.14,.25],[1,.62,.34,-.3,.3,0]]
             :[[0,.03,-.19,-.6,.04,.1],[.22,-.24,.3,-.25,.2,-.3],[.45,.25,.02,-2.7,-.06,.35],[.68,-.22,-.19,-.45,.12,-.2],[.85,.24,.34,-2.55,.16,.28],[1,.7,.42,-.3,.3,0]];
  let i=0;while(i<k.length-2&&p>k[i+1][0])i++;
  const a=k[i],b=k[i+1],t=smooth((p-a[0])/(b[0]-a[0]));
  return a.map((v,j)=>mix(v,b[j],t));
}

function frame(now){
  requestAnimationFrame(frame);
  const dt=Math.min(.05,(now-last)/1000||.016);last=now;const t=now/1000;
  const max=document.documentElement.scrollHeight-innerHeight,p=max>0?clamp(scrollY/max):0;
  scrollV=mix(scrollV,(scrollY-lastScroll)/innerHeight/dt,.15);lastScroll=scrollY;
  boost=Math.max(0,boost-dt*.7);roll=Math.max(0,roll-dt*.9);
  const speed=1+Math.min(3,Math.abs(scrollV)*1.6)+boost*3;
  let blurX=0,blurY=clamp(scrollV*.012,-.03,.03);

  if(intro){
    introStart=introStart||now;const s=(now-introStart)/1000,tall=camera.aspect<1;
    let x,y,k,bx,bk,length;
    if(tall){
      k=viewW*.64/5.2;bk=banner?viewW*.92/banner.w:1;
      const off=4.3*k,centre=off+(banner?banner.w*bk/2:0);
      if(s<2){const q=1-Math.pow(1-s/2,3);x=mix(viewW,0,q);blurX=(1-q)*.035}
      else if(s<2.7)x=-(s-2)*.3;
      else if(s<4.3){const q=smooth((s-2.7)/1.6);x=mix(-.21,-centre,q);blurX=Math.sin(q*Math.PI)*.022}
      else if(s<6.5)x=-centre-(s-4.3)*.07;
      else{const q=(s-6.5)/1.3;x=-centre-.15-q*q*viewW*2.2;blurX=q*q*.05}
      y=.6+Math.sin(s*1.7)*.22;bx=x+off;length=7.9;
    }else{
      const nose=2.6,tail=2.6,gap=1.5,total=nose+tail+gap+(banner?banner.w:0);k=Math.min(1.25,viewW*.92/total);bk=k;
      const rest=-total*k/2+nose*k;
      if(s<2.4){const q=1-Math.pow(1-s/2.4,3);x=mix(viewW*.5+nose*k+1,rest,q);blurX=(1-q)*.03}
      else if(s<5.4)x=rest-(s-2.4)*.1;
      else{const q=(s-5.4)/1.5;x=rest-.3-q*q*(viewW*.5+total*k);blurX=q*q*.05}
      y=.4+Math.sin(s*1.7)*.25;bx=x+(tail+gap)*k;length=6.9;
    }
    plane.position.set(x,y,0);plane.scale.setScalar(k);
    plane.rotation.set(.12+Math.sin(s*1.3)*.07,Math.PI+.3-smooth(s/6)*.2,Math.sin(s*1.7+1)*.06,'YXZ');
    if(banner){banner.mesh.position.set(bx,y,0);banner.mesh.scale.setScalar(bk);wave(banner,t)}
    camera.position.set(Math.sin(s*.45)*1.1,.9,DIST);camera.lookAt(0,-.4,0);
    if(s>length){endIntro();if(banner){scene.remove(banner.mesh);banner=null}ropes.forEach(r=>r.visible=false)}
  }else{
    const[,fx,fy,head,pitch,bank]=path(p),since=(now-heroAt)/1000,come=1-Math.pow(1-clamp(since/1.8),3);
    const k=camera.aspect>1?Math.min(1.3,viewW*.3/5.6):viewW*.62/5.2;
    const tx=fx*viewW+mix(viewW,0,come),ty=Math.max(SEA+2.6,fy*viewH+Math.sin(t*1.6)*.3);
    plane.position.x=mix(plane.position.x,tx,since<.05?1:.09);plane.position.y=mix(plane.position.y,ty,since<.05?1:.09);
    plane.scale.setScalar(k);
    const spin=roll>0?smooth(1-roll)*Math.PI*2:0;
    plane.rotation.set(.2+bank+Math.sin(t*1.2)*.08+spin,head,pitch+Math.sin(t*1.6+1)*.05-scrollV*.12,'YXZ');
    camera.position.set(px*2.2,.9-py*1.4+p*1.8,DIST);camera.lookAt(0,-.4+p*.3,0);
  }
  plane.userData.prop.rotation.x+=dt*28*speed;
  const sc=plane.userData.scarf.geometry.attributes.position;
  for(let i=0;i<sc.count;i++){const x=sc.getX(i),f=clamp((.6-x)/1.2);sc.setZ(i,Math.sin(t*14+x*7)*.18*f)}sc.needsUpdate=true;

  if(banner){
    plane.updateMatrixWorld();
    const from=plane.localToWorld(new V(-2.3,0,0)),bm=banner.mesh;bm.updateMatrixWorld();
    ropes.forEach((r,i)=>{const s=i?-1:1,to=bm.localToWorld(new V(0,s*banner.h*.46+Math.sin(t*6)*.05,Math.sin(t*7+s*banner.h*.37)*.08)),mid=from.clone().lerp(to,.5);mid.y-=.35+Math.sin(t*4+i)*.08;
      r.geometry.dispose();r.geometry=new THREE.TubeGeometry(new THREE.QuadraticBezierCurve3(from,mid,to),24,.028,6)});
  }

  // the world around the flight
  sea.material.uniforms.time.value+=dt*.55*speed;stars.material.uniforms.t.value=t;
  moon.position.set(camera.aspect>1?70:22,camera.aspect>1?48:62,-190);moon.scale.setScalar(camera.aspect>1?5:3.4);moon.rotation.y=t*.02;
  fly(t,dt);
  streaks.list.forEach((f,i)=>{f.x=wrap(f.x+f.v*dt*speed*.7,30);dummy.position.set(f.x,f.y,f.z);dummy.rotation.set(0,0,0);dummy.scale.set(f.l*Math.min(2,speed*.6),1,1);dummy.updateMatrix();streaks.mesh.setMatrixAt(i,dummy.matrix)});
  streaks.mesh.instanceMatrix.needsUpdate=true;
  // warm sparks behind the engine, and fireflies over the water
  plane.updateMatrixWorld();at.set(-2.5,-.05,0).applyMatrix4(plane.matrixWorld);
  d.set(-1,0,0).applyQuaternion(plane.quaternion).multiplyScalar(2.5*speed);
  emit(at,d.x+rnd(-.4,.4),d.y+rnd(-.4,.4),d.z+rnd(-.4,.4),rnd()<.5?0xffb06a:0xff6f91,rnd(.08,.2),rnd(.4,1.1));
  if(rnd()<.35){at.set(rnd(-16,16),SEA+rnd(.2,2),rnd(-14,8));emit(at,rnd(-.3,.3),rnd(.1,.5),0,0xffd98a,rnd(.07,.15),rnd(2,4))}

  // rocket waits at the end of the page, and lifts off on download
  const end=$('end').getBoundingClientRect(),q=smooth((innerHeight*1.05-end.top)/(innerHeight*.75));
  rocket.visible=!intro&&(q>0||launch>=0);
  if(rocket.visible){
    const k=camera.aspect>1?1.15:viewW*.2/2.2;
    if(launch>=0){launch+=dt;rocket.position.y+=dt*(2+launch*launch*34);blurY=Math.min(.05,launch*.035);if(launch>2.2)launch=-1}
    else{rocket.position.set((camera.aspect>1?.31:.3)*viewW,mix(-viewH*.75,viewH*(camera.aspect>1?0:.12),q)+Math.sin(t*2)*.25,0)}
    rocket.scale.setScalar(k);rocket.rotation.set(0,t*.9,Math.sin(t*1.3)*.07-.16);
    const u=rocket.userData.flameMat.uniforms;u.t.value=t;u.power.value=launch>=0?2.4:1;
    at.set(0,-2.1,0).applyMatrix4(rocket.matrixWorld);
    for(let i=0;i<(launch>=0?9:3);i++)emit(at,rnd(-1,1),rnd(-6,-2.5),rnd(-.5,.5),[0xffc070,0xff7a50,0xff5c9a][i%3],k*rnd(.25,.6),rnd(.5,1.2));
    if(at.y<SEA+2)for(let i=0;i<3;i++){d.set(at.x+rnd(-1,1),SEA+.1,at.z+rnd(-1,1));emit(d,rnd(-3,3),rnd(1,4),rnd(-1,1),0x9ab4ff,rnd(.15,.35),rnd(.6,1.2),6)}
  }
  particles(dt);

  const night=smooth((p-.25)/.6);
  grade.uniforms.night.value=night*.45;grade.uniforms.time.value=t%100;grade.uniforms.vel.value.set(blurX,blurY);
  scene.backgroundRotation&&(scene.backgroundRotation.y=p*1.2);
  composer.render();

  // lighter rendering on a slow phone
  if(!intro&&frames<150){frames++;if(frames>30&&dt>.03)slow++;if(frames===150&&slow>60){bloom.enabled=false;sea.material.uniforms.size.value=3;dpr=1;renderer.setPixelRatio(1);composer.setPixelRatio(1);resize()}}
}
const fonts=document.fonts?Promise.all([document.fonts.load('800 100px Outfit'),document.fonts.load('500 80px Outfit')]):Promise.resolve();
Promise.race([fonts,new Promise(r=>setTimeout(r,1500))]).catch(()=>{}).then(()=>{
  if(!document.body.classList.contains('intro')){intro=false;heroAt=performance.now();ropes.forEach(r=>r.visible=false)}
  else{banner=makeBanner();scene.add(banner.mesh)}
  document.body.classList.add('gl');
  requestAnimationFrame(frame);
});
