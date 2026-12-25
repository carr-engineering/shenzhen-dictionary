import math,random
W,H=600,800
def svg(name,body,defs=''):
    open(name+'.svg','w').write(f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {W} {H}" width="{W}" height="{H}"><defs>{defs}</defs>{body}</svg>')
def grad(i,a,b,c=None,mid=.5):
    m=f'<stop offset="{mid}" stop-color="{c}"/>' if c else ''
    return f'<linearGradient id="{i}" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="{a}"/>{m}<stop offset="1" stop-color="{b}"/></linearGradient>'

# ---- 落花生: the plant above the ground, its nuts below
random.seed(4)
def leaf(x,y,ang,s,c1,c2):
    return (f'<g transform="translate({x:.1f} {y:.1f}) rotate({ang:.1f}) scale({s:.2f})"><path d="M0 0C-26 -18 -28 -62 0 -84C28 -62 26 -18 0 0Z" fill="{c1}"/>'
            f'<path d="M0 0C26 -18 28 -62 0 -84Z" fill="{c2}"/><path d="M0 0V-78" stroke="#f2dc9a" stroke-width="2" opacity=".5"/></g>')
def frond(x0,y0,x1,y1,s):
    # a stalk with two pairs of leaflets
    mx,my=(x0+x1)/2+(x1-x0)*.12,(y0+y1)/2-abs(x1-x0)*.22
    o=f'<path d="M{x0} {y0}Q{mx:.0f} {my:.0f} {x1} {y1}" stroke="#5f6b2c" stroke-width="7" fill="none" stroke-linecap="round"/>'
    a=math.degrees(math.atan2(y1-my,x1-mx))+90
    bx,by=x1*.72+mx*.28,y1*.72+my*.28
    for (px,py,k) in ((bx,by,.86),(x1,y1,1)):
        for d in (-1,1):
            o+=leaf(px,py,a+d*(62 if k<1 else 28),s*k,'#8b9a3e' if d<0 else '#7c8c36','#71802f' if d<0 else '#667528')
    return o
def nut(x,y,ang,s,k=0):
    p='M0 -58C30 -58 38 -34 31 -14C27 -3 27 5 32 16C42 42 26 66 0 66C-26 66 -42 42 -32 16C-27 5 -27 -3 -31 -14C-38 -34 -30 -58 0 -58Z'
    marks=''.join(f'<path d="M{u} -46C{u*1.5:.0f} -20 {u*.7:.0f} -2 {u*1.5:.0f} 26C{u*1.6:.0f} 40 {u} 52 {u} 56" stroke="#a9742f" stroke-width="2.6" fill="none" opacity=".75"/>' for u in (-15,0.5,15))
    dots=''.join(f'<path d="M{a} {b}h9" stroke="#a9742f" stroke-width="2.4" stroke-linecap="round" opacity=".6"/>' for a,b in ((-12,-34),(4,-24),(-14,-12),(3,14),(-13,28),(5,40)))
    return f'<g transform="translate({x} {y}) rotate({ang}) scale({s})"><path d="{p}" fill="#e0b467"/><path d="M0 -58C30 -58 38 -34 31 -14C27 -3 27 5 32 16C42 42 26 66 0 66C16 50 18 30 12 14C8 2 8 -6 12 -16C18 -34 12 -50 0 -58Z" fill="#c9974a"/>{marks}{dots}</g>'
gy=520
b=f'<rect width="{W}" height="{H}" fill="url(#s)"/><circle cx="470" cy="150" r="74" fill="#f6dc92" opacity=".9"/>'
b+=f'<path d="M0 470C120 430 230 462 330 446C440 428 520 440 600 420V560H0Z" fill="#a47a2c"/>'
b+=f'<path d="M0 {gy}C150 {gy-14} 420 {gy+12} 600 {gy-6}V800H0Z" fill="#5a3a1c"/><path d="M0 {gy+92}C160 {gy+70} 400 {gy+116} 600 {gy+84}V800H0Z" fill="#4a2e15"/><path d="M0 {gy+200}C200 {gy+180} 380 {gy+222} 600 {gy+196}V800H0Z" fill="#3b2410"/>'
for _ in range(46):
    x,y=random.uniform(8,592),random.uniform(gy+22,790); b+=f'<ellipse cx="{x:.0f}" cy="{y:.0f}" rx="{random.uniform(2,6):.1f}" ry="{random.uniform(1.5,3.5):.1f}" fill="#8a6236" opacity=".55"/>'
roots=[(300,gy,150,612),(300,gy,232,668),(300,gy,318,640),(300,gy,404,676),(300,gy,466,602)]
for x0,y0,x1,y1 in roots: b+=f'<path d="M{x0} {y0}C{x0} {y0+50} {x1} {y1-90} {x1} {y1-44}" stroke="#b98d4c" stroke-width="5" fill="none"/>'
for (x,y,a,s) in ((150,622,14,.92),(232,684,-8,.86),(318,650,5,1.0),(404,690,12,.84),(466,614,-16,.95)): b+=nut(x,y,a,s)
for q in ((300,gy+4,92,440,1.0),(300,gy+4,508,436,1.0),(300,gy+4,168,366,.92),(300,gy+4,436,372,.92),(300,gy+4,236,452,.8),(300,gy+4,372,456,.8)): b+=frond(*q)
for x,y in ((262,486),(352,492)): b+=''.join(f'<ellipse cx="{x}" cy="{y-11}" rx="8" ry="13" fill="#f4c33b" transform="rotate({r} {x} {y})"/>' for r in (-60,0,60))+f'<circle cx="{x}" cy="{y}" r="5" fill="#d98a1f"/>'
svg('luohuasheng',b,grad('s','#8a6a2f','#c99a3e'))

# ---- 一件小事: a rickshaw against the north wind
b=f'<rect width="{W}" height="{H}" fill="url(#s)"/><circle cx="132" cy="190" r="58" fill="#f3c9a2" opacity=".85"/>'
# gate tower far away
g='#6d2319'
b+=f'<g fill="{g}"><path d="M330 560V452H590V560Z"/><path d="M352 452V404H568V452Z"/><path d="M318 410C350 402 366 388 372 366H548C554 388 570 402 602 410Z"/><path d="M372 366V340H548V366Z"/><path d="M344 344C370 338 384 326 392 304H528C536 326 550 338 576 344Z"/><path d="M392 306H528L518 294H402Z"/></g>'
b+=f'<path d="M438 560V508C438 480 482 480 482 508V560Z" fill="#8f3428"/>'+''.join(f'<rect x="{x}" y="418" width="16" height="22" fill="#b4523c"/>' for x in range(374,552,29))
b+='<path d="M0 530C90 516 200 540 330 528V600H0Z" fill="#752a1e"/>'+''.join(f'<path d="M{x} {y}l34 -20l34 20v40h-68z" fill="#64201700"/>' for x,y in ())
b+=f'<path d="M0 560H600V800H0Z" fill="#4c1810"/><path d="M0 560C200 548 420 572 600 556V600H0Z" fill="#5c2015"/>'
# bare tree
b+='<g stroke="#4c1810" fill="none" stroke-linecap="round"><path d="M62 566C66 500 54 440 70 372" stroke-width="13"/><path d="M66 470C90 440 112 428 128 396M62 440C44 416 28 408 18 380M69 400C84 376 92 356 90 330M70 376C62 352 50 342 48 318" stroke-width="6"/><path d="M110 418C124 416 134 420 146 414M34 404C24 404 16 408 6 404M88 352C98 342 106 338 110 326" stroke-width="3.5"/></g>'
# wind
for (x,y,l,o) in ((14,268,150,.45),(70,316,130,.35),(392,236,170,.45),(452,284,120,.3),(24,628,120,.35),(30,740,180,.3),(390,760,180,.3)):
    b+=f'<path d="M{x+l} {y}C{x+l*.7:.0f} {y-14} {x+l*.35:.0f} {y+14} {x} {y}" stroke="#ffe3cd" stroke-width="4" fill="none" stroke-linecap="round" opacity="{o}"/>'
for x,y,r in ((146,344,20),(120,520,50),(300,540,-30),(560,226,30),(424,196,70),(66,600,15)):
    b+=f'<path d="M0 0C8 -10 20 -10 26 0C18 8 8 8 0 0Z" fill="#e9a05c" transform="translate({x} {y}) rotate({r})"/>'
# rickshaw (moves left, into the wind)
k='#1d0b08'; hi='#f0d2b0'
cx,cy,r=424,640,74
b+=f'<g><circle cx="{cx}" cy="{cy}" r="{r}" fill="none" stroke="{k}" stroke-width="11"/><circle cx="{cx}" cy="{cy}" r="12" fill="{k}"/>'
for i in range(12):
    a=i*math.pi/6; b+=f'<path d="M{cx} {cy}L{cx+r*math.cos(a):.1f} {cy+r*math.sin(a):.1f}" stroke="{k}" stroke-width="3"/>'
b+=f'<path d="M{cx-6} {cy-22}L170 612" stroke="{k}" stroke-width="9" stroke-linecap="round"/>'  # shaft
b+=f'<path d="M340 600C344 566 352 548 380 548H470C492 548 500 520 506 480L522 482C520 540 510 598 480 604Z" fill="{k}"/>' # body
b+=f'<path d="M512 500C520 430 470 386 398 392C388 393 384 402 390 410C402 426 410 440 412 456C444 452 484 468 498 504Z" fill="{k}"/><path d="M404 402C448 398 488 424 500 470M412 430C444 426 474 442 490 474" stroke="#6d2319" stroke-width="4" fill="none"/>' # hood
# passenger in a scarf
b+=f'<path d="M398 552C396 510 412 484 440 484C470 484 482 516 480 552Z" fill="#3a1a14"/><circle cx="430" cy="466" r="20" fill="{hi}"/><path d="M408 462C408 440 420 434 434 434C448 434 454 444 453 458C440 452 424 454 408 462Z" fill="{k}"/><path d="M412 484C424 492 440 492 452 482L456 496C440 504 422 504 410 496Z" fill="#d9573f"/><path d="M452 488C470 486 484 494 500 488L498 502C482 506 468 500 454 502Z" fill="#d9573f"/>'
# puller leaning forward
b+=f'<path d="M232 604C224 566 214 520 196 492C186 476 204 460 222 470C252 488 274 540 284 596Z" fill="#28455a"/><path d="M196 478C190 470 204 456 222 468L226 484C214 490 204 490 196 478Z" fill="{hi}"/>'
b+=f'<circle cx="188" cy="452" r="21" fill="{hi}"/><path d="M166 448C168 426 186 420 200 426C212 432 214 446 208 458C196 448 182 444 166 448Z" fill="{k}"/>'
b+=f'<path d="M218 500C214 540 206 572 188 606" stroke="#1f3646" stroke-width="19" stroke-linecap="round" fill="none"/><circle cx="184" cy="610" r="11" fill="{hi}"/>'
b+=f'<path d="M248 590C236 630 206 650 196 708" stroke="{k}" stroke-width="21" stroke-linecap="round" fill="none"/><path d="M196 708L172 716" stroke="{k}" stroke-width="13" stroke-linecap="round"/>'
b+=f'<path d="M266 590C284 630 302 652 330 676" stroke="#2c100b" stroke-width="21" stroke-linecap="round" fill="none"/><path d="M330 676L326 700" stroke="#2c100b" stroke-width="13" stroke-linecap="round"/></g>'
b+=f'<path d="M150 722H520" stroke="#37100a" stroke-width="8" stroke-linecap="round" opacity=".7"/>'
svg('yijianxiaoshi',b,grad('s','#8f3428','#d98a5e',"#b0533a",.55))

# ---- 呼兰河传: lanterns on the river
random.seed(11)
b=f'<rect width="{W}" height="{H}" fill="url(#s)"/>'
for _ in range(44):
    x,y=random.uniform(0,600),random.uniform(0,330)
    if 236<x<364: continue
    b+=f'<circle cx="{x:.0f}" cy="{y:.0f}" r="{random.uniform(1,2.6):.1f}" fill="#fff" opacity="{random.uniform(.3,.85):.2f}"/>'
b+='<circle cx="478" cy="128" r="96" fill="#fff4cf" opacity=".10"/><circle cx="478" cy="128" r="54" fill="#fbeebf"/>'
b+='<path d="M0 420C70 392 150 402 230 414C330 428 450 384 600 400V470H0Z" fill="#1e3b3a"/>'
def house(x,y,s,lit):
    o=f'<g transform="translate({x} {y}) scale({s})"><path d="M0 0H92V-38H0Z" fill="#142b2b"/><path d="M-10 -36C10 -44 22 -58 26 -66H66C70 -58 82 -44 102 -36Z" fill="#0e2222"/><path d="M72 -60V-80H82V-52Z" fill="#0e2222"/>'
    for w in lit: o+=f'<rect x="{w}" y="-28" width="16" height="16" fill="#f6b95a"/>'
    return o+'</g>'
b+=house(46,436,1,(14,58))+house(168,442,.8,(38,))+house(406,428,.92,(12,56))+house(516,432,.8,(20,))
b+='<path d="M88 356C80 338 96 330 88 312C82 296 94 288 90 276" stroke="#cfe0dc" stroke-width="5" fill="none" stroke-linecap="round" opacity=".35"/>'
b+='<path d="M0 440H600V800H0Z" fill="url(#w)"/><path d="M0 440C150 430 420 450 600 438V452H0Z" fill="#12302f"/>'
for i in range(12):
    y=462+i*17; w=34+i*5+random.uniform(-10,14); x=478+random.uniform(-10,10); b+=f'<path d="M{x-w:.0f} {y}H{x+w:.0f}" stroke="#fbeebf" stroke-width="4" stroke-linecap="round" opacity="{.42-.028*i:.2f}"/>'
for _ in range(34):
    y=random.uniform(470,790); x=random.uniform(-20,560); l=random.uniform(24,90)*(y/620); b+=f'<path d="M{x:.0f} {y:.0f}h{l:.0f}" stroke="#7fb3aa" stroke-width="3" stroke-linecap="round" opacity=".22"/>'
def lantern(x,y,s):
    o=f'<g transform="translate({x} {y}) scale({s})"><ellipse cx="0" cy="-8" rx="92" ry="66" fill="url(#g)"/>'
    for i in range(5): o+=f'<path d="M{-34+i*6} {26+i*13}H{34-i*6}" stroke="#ffb867" stroke-width="5" stroke-linecap="round" opacity="{.6-.1*i:.2f}"/>'
    o+='<path d="M0 -44C9 -32 9 -22 0 -16C-9 -22 -9 -32 0 -44Z" fill="#fff6d6"/>'
    for a,c in ((-62,'#d9544f'),(62,'#d9544f'),(-34,'#ea7168'),(34,'#ea7168'),(0,'#f79283')):
        o+=f'<path d="M0 14C-17 2 -17 -24 0 -40C17 -24 17 2 0 14Z" fill="{c}" transform="rotate({a} 0 14)" opacity=".95"/>'
    return o+'<path d="M-46 12C-30 26 30 26 46 12C34 18 -34 18 -46 12Z" fill="#8d2f38"/></g>'
for x,y,s in ((250,474,.34),(330,490,.4),(150,496,.42),(214,530,.58),(392,540,.62),(104,570,.74),(506,598,.86),(290,604,.98),(420,704,1.2),(140,700,1.26)): b+=lantern(x,y,s)
for x,h,l in ((18,250,-8),(40,310,6),(64,220,12),(556,230,-12),(580,300,-4),(596,250,8)):
    b+=f'<path d="M{x} 812C{x+l*.3:.0f} {812-h*.5:.0f} {x+l} {812-h*.8:.0f} {x+l*1.6:.0f} {812-h}" stroke="#0a1c1c" stroke-width="6" fill="none"/><path d="M{x+l*1.6:.0f} {812-h}c-9 -18 -5 -46 4 -58c9 14 10 40 -4 58z" fill="#0a1c1c"/>'
svg('hulanhezhuan',b,grad('s','#16302f','#4b7a70','#2f5550',.38)+grad('w','#28524d','#0d2424')+'<radialGradient id="g"><stop offset="0" stop-color="#ffc56e" stop-opacity=".75"/><stop offset="1" stop-color="#ffc56e" stop-opacity="0"/></radialGradient>')
