/* Pagination is measured with DOM Range geometry after fonts/images settle. */
/* Flipping is page-sized: CSS disables the native horizontal pan (touch-action:pan-y),
   the drag follows the finger here, and every release re-snaps to a column boundary so a
   swipe can never stop between two pages. */
let page=0, pages=1, boundaries=[], initial=null, size=20, glideFrame=0;
let readingStyle={},layoutVersion=0,layoutPending=true;
const book=document.getElementById('book');
const sourceNodes=Array.from(book.querySelectorAll('.source[data-seg]')),segments=new Map();
sourceNodes.forEach(el=>{const nodes=segments.get(el.dataset.seg)||[];nodes.push(el);segments.set(el.dataset.seg,nodes);});
function width(){return document.documentElement.clientWidth;}
function offset(){return Math.round(book.scrollLeft||0);}
function place(x){book.scrollTo(Math.max(0,x),0);scheduleSpeechMarker();}
function maxOffset(){return Math.max(0,(pages-1)*width());}
function box(node,a,b){const r=document.createRange();r.setStart(node,a);r.setEnd(node,b);return r.getBoundingClientRect();}
function pageOf(node,i){const r=box(node,i,Math.min(i+1,node.length));return Math.max(0,Math.floor((r.left+offset()+0.5)/width()));}
function measure(){
 const saved=initial || (boundaries[page]&&boundaries[page].from); initial=null;
 place(0); boundaries=[];
 // Multicolumn overflow omits its trailing padding. Reserve it after measuring real content,
 // and use integer viewport pixels so fractional vw values cannot accumulate across a book.
 book.style.setProperty('--page-end','0px');book.style.width=width()+'px';
 sourceNodes.forEach(el=>{
  const n=el.firstChild,base=Number(el.dataset.start)||0; if(!n||!n.length)return;
  let a=0;
  while(a<n.length){
   const p=pageOf(n,a);let lo=a+1, hi=n.length;
   while(lo<hi){const mid=Math.floor((lo+hi)/2);if(pageOf(n,mid)>p)hi=mid;else lo=mid+1;}
   const end=lo===n.length?n.length:lo;
   const piece={id:el.dataset.seg,start:base+a,end:base+end,text:n.data.slice(a,end)};
   const target=boundaries[p]||(boundaries[p]={pieces:[],from:{segment:el.dataset.seg,offset:base+a},to:{segment:el.dataset.seg,offset:base+end}});
   const last=target.pieces[target.pieces.length-1];
   if(last&&last.id===piece.id&&last.end===piece.start){last.end=piece.end;last.text+=piece.text;}else target.pieces.push(piece);
   target.to={segment:el.dataset.seg,offset:base+end}; a=end;
  }
 });
 pages=Math.max(1,Math.ceil(book.scrollWidth/width()));
 book.style.setProperty('--page-end',(pages*width()-1)+'px');
 for(let i=0;i<pages;i++)if(!boundaries[i]){
  let near=boundaries.slice(0,i).reverse().find(Boolean)||boundaries.find(Boolean);
  boundaries[i]={pieces:[],from:near?near.to:{segment:'s0',offset:0},to:near?near.to:{segment:'s0',offset:0}};
 }
 layoutPending=false;
 if(saved)jump(saved.segment,saved.offset,false);else go(Math.min(page,pages-1));
 report();
}
/* A flip always lands on a whole page: eased, and clamped to the real last column. */
function glide(x){
 const from=offset(),to=Math.max(0,Math.min(maxOffset(),x));
 cancelAnimationFrame(glideFrame);
 if(Math.abs(to-from)<1){place(to);return;}
 const start=performance.now();
 const tick=now=>{
  const p=Math.min(1,(now-start)/200),e=1-Math.pow(1-p,3);
  place(from+(to-from)*e);
  if(p<1)glideFrame=requestAnimationFrame(tick);
 };
 glideFrame=requestAnimationFrame(tick);
}

function go(n,smooth){cancelAnimationFrame(glideFrame);page=Math.max(0,Math.min(pages-1,n));if(smooth&&readingStyle.readerPageTurn!=='instant')glide(page*width());else place(page*width());report();}
function move(d){if(layoutPending)return;touch=null;go(page+d,true);}
function jump(id,at,highlight=true){
 cancelAnimationFrame(glideFrame);
 if(layoutPending){initial={segment:id,offset:at||0};return;}
 const nodes=segments.get(id);if(!nodes||!nodes.length)return;
 const el=nodes.find(el=>el.firstChild&&at>=Number(el.dataset.start)&&at<Number(el.dataset.start)+el.firstChild.length)||nodes[nodes.length-1];
 const n=el.firstChild;
 if(n&&n.length)page=pageOf(n,Math.max(0,Math.min((at||0)-Number(el.dataset.start),n.length-1)));
 else page=Math.max(0,Math.min(pages-1,Math.floor((el.getBoundingClientRect().left+offset())/width())));
 place(page*width());
 if(highlight){nodes.forEach(el=>el.classList.add('highlight'));setTimeout(()=>nodes.forEach(el=>el.classList.remove('highlight')),2200);} report();
}
// The playback marker uses geometry only, preserving the original source nodes and selection.
let speechPosition=null,speechMarkerFrame=0;
const speechMarker=document.createElement('div');
speechMarker.id='speech-marker';
speechMarker.setAttribute('aria-hidden','true');
speechMarker.style.cssText='position:fixed;left:0;top:0;right:0;bottom:0;pointer-events:none;overflow:hidden;z-index:1';
document.body.appendChild(speechMarker);
function setSpeechPosition(id,at,length){
 speechPosition=id&&length>0?{segment:id,offset:Math.max(0,at||0),length:length}:null;
 scheduleSpeechMarker();
}
function scheduleSpeechMarker(){
 if(speechMarkerFrame)return;
 speechMarkerFrame=requestAnimationFrame(()=>{speechMarkerFrame=0;drawSpeechMarker();});
}
function drawSpeechMarker(){
 speechMarker.textContent='';
 if(layoutPending||!speechPosition)return;
 const target=speechPosition,night=readingStyle.readerTheme==='night';
 const nodes=segments.get(target.segment)||[];
 nodes.forEach(el=>{
  const node=el.firstChild,base=Number(el.dataset.start)||0;
  if(!node||!node.length)return;
  const start=Math.max(0,target.offset-base),end=Math.min(node.length,target.offset+target.length-base);
  if(end<=start)return;
  const range=document.createRange();range.setStart(node,start);range.setEnd(node,end);
  Array.from(range.getClientRects()).forEach(rect=>{
   const left=Math.max(0,rect.left),right=Math.min(innerWidth,rect.right);
   const top=Math.max(0,rect.top),bottom=Math.min(innerHeight,rect.bottom);
   if(right<=left||bottom<=top)return;
   const mark=document.createElement('span');
   mark.style.cssText='position:absolute;border-radius:2px;pointer-events:none';
   mark.style.left=left+'px';mark.style.top=top+'px';
   mark.style.width=(right-left)+'px';mark.style.height=(bottom-top)+'px';
   mark.style.background=night?'rgba(145,183,214,.2)':'rgba(35,110,169,.15)';
   mark.style.boxShadow='inset 0 -2px 0 '+(night?'rgba(145,183,214,.7)':'rgba(35,110,169,.55)');
   speechMarker.appendChild(mark);
  });
 });
}
book.addEventListener('scroll',scheduleSpeechMarker,{passive:true});
function isPositionVisible(id,at){
 if(layoutPending)return true;
 const nodes=segments.get(id)||[];
 const el=nodes.find(el=>el.firstChild&&at>=Number(el.dataset.start)&&at<Number(el.dataset.start)+el.firstChild.length);
 return !!el&&pageOf(el.firstChild,at-Number(el.dataset.start))===page;
}
function report(){if(window.Reader&&!layoutPending&&boundaries.length)Reader.page(JSON.stringify({page:page,pages:pages,position:(boundaries[page]||{}).from||{segment:'s0',offset:0}}));}
function capture(){
 const current=boundaries[page];if(layoutPending||!current)return null;
 return {page:page,pages:pages,pageWidth:width(),viewportWidth:document.documentElement.clientWidth,from:current.from,to:current.to,window:boundaries.slice(Math.max(0,page-2),Math.min(pages,page+3)).map((p,i)=>({number:Math.max(0,page-2)+i,pieces:p.pieces})),current:current.pieces};
}
/* Export the selected intersection of each mapped text node, in publication order.
 * Offsets remain UTF-16, matching Android and the immutable source index. */
function captureSelection(){
 const selection=getSelection();
 if(layoutPending||!selection||selection.isCollapsed||selection.rangeCount!==1)return null;
 const range=selection.getRangeAt(0),pieces=[];
 if(!book.contains(range.commonAncestorContainer))return null;
 sourceNodes.forEach(el=>{
  const n=el.firstChild;if(!n||!n.length||!range.intersectsNode(n))return;
  let lo=0,hi=n.length;
  while(lo<hi){const mid=Math.floor((lo+hi)/2);if(range.comparePoint(n,mid)<0)lo=mid+1;else hi=mid;}
  const start=lo;lo=0;hi=n.length;
  while(lo<hi){const mid=Math.ceil((lo+hi)/2);if(range.comparePoint(n,mid)>0)hi=mid-1;else lo=mid;}
  const end=lo,base=Number(el.dataset.start)||0;
  if(end>start)pieces.push({id:el.dataset.seg,start:base+start,end:base+end,text:n.data.slice(start,end)});
 });
 return pieces.length?{pieces}:null;
}
let selectionVersion=0;
function reportSelection(){
 const s=getSelection(),active=!layoutPending&&s&&s.rangeCount===1&&!s.isCollapsed&&book.contains(s.getRangeAt(0).commonAncestorContainer);
 let r=null;
 if(active)for(const box of s.getRangeAt(0).getClientRects()){
  if(box.right<=0||box.left>=innerWidth||box.bottom<=0||box.top>=innerHeight)continue;
  if(!r)r={left:box.left,top:box.top,right:box.right,bottom:box.bottom};
  else {r.left=Math.min(r.left,box.left);r.top=Math.min(r.top,box.top);r.right=Math.max(r.right,box.right);r.bottom=Math.max(r.bottom,box.bottom);}
 }
 if(window.Reader)Reader.selectionChanged(JSON.stringify({version:selectionVersion,active:!!(active&&r),width:innerWidth,rect:r?{left:Math.max(0,r.left),top:Math.max(0,r.top),right:Math.min(innerWidth,r.right),bottom:Math.min(innerHeight,r.bottom)}:null}));
}
document.addEventListener('selectionchange',()=>{selectionVersion++;reportSelection();});
function selectionAction(action,version){
 if(version!==selectionVersion)return null;
 const selected=captureSelection();if(!selected)return null;
 return {version:selectionVersion,selected,text:getSelection().toString()};
}
function fontsReady(){return readingStyle.readerFont==='serif'?document.fonts.load((readingStyle.fontSize||20)+'px ReaderSerif'):document.fonts.ready;}
function scheduleLayout(){
 layoutPending=true;
 if(!getSelection().isCollapsed)getSelection().removeAllRanges();
 reportSelection();
 const version=++layoutVersion;
 return fontsReady().catch(()=>{}).then(()=>new Promise(resolve=>requestAnimationFrame(resolve))).then(()=>{
  if(version===layoutVersion)measure();
 });
}
function applyReadingStyle(value,reflow=true){
 if(reflow){cancelAnimationFrame(glideFrame);touch=null;initial=initial||(boundaries[page]||{}).from;}
 readingStyle=value;
 const themes={paper:['#F6F2DE','#35352E'],white:['#F7F7F9','#080808'],green:['#CDEFCF','#2B382B'],night:['#222831','#BFC5BC']};
 const colors=themes[value.readerTheme]||themes.paper;
 document.body.style.background=colors[0];document.body.style.color=colors[1];
 const backgrounds={
  paper:'repeating-linear-gradient(0deg,rgba(120,120,120,.025) 0px,rgba(120,120,120,.025) 1px,transparent 1px,transparent 4px)',
  mist:'linear-gradient(135deg,rgba(230,234,242,.3),rgba(255,255,255,.1) 45%,rgba(225,230,240,.25))',
  beach:'linear-gradient(180deg,rgba(222,237,250,.5) 0%,rgba(237,245,251,.5) 47%,rgba(239,202,174,.45) 53%,rgba(249,234,214,.5) 100%)',
  blue:'radial-gradient(ellipse at 100% 0%,rgba(252,250,255,.9) 0%,rgba(239,236,247,.8) 40%,rgba(161,205,223,.65) 43%,rgba(161,205,223,.65) 100%)'
 };
 document.body.style.backgroundImage=backgrounds[value.readerBackground]||'none';
 scheduleSpeechMarker();
 if(!reflow)return;
 book.style.fontFamily=value.readerFont==='sans'?'sans-serif':'ReaderSerif,serif';
 book.style.setProperty('--reader-font-size',value.fontSize+'px');
 book.style.fontSize=value.fontSize+'px';book.style.lineHeight=value.readerLineHeight;
 book.style.paddingLeft=book.style.paddingRight=value.readerMargin+'px';
 book.style.columnWidth='calc(100vw - '+(value.readerMargin*2)+'px)';book.style.columnGap=(value.readerMargin*2)+'px';
 book.style.setProperty('--reader-paragraph',value.readerParagraph+'em');
 book.querySelectorAll('p').forEach(p=>{
  if(!p.hasAttribute('data-reader-indent')){
   const style=getComputedStyle(p);
   if(parseFloat(style.textIndent)!==0||['center','right','end'].includes(style.textAlign)||p.querySelector('img'))return;
   p.dataset.readerIndent=p.style.textIndent;
  }
  p.style.textIndent=value.readerFirstLineIndent?'2em':p.dataset.readerIndent;
 });
 scheduleLayout();
}
function font(v){applyReadingStyle(Object.assign({},readingStyle,{fontSize:v}));}
/* Horizontal drag: the page follows the finger, then snaps to the nearest column. */
let touch=null;
document.addEventListener('touchstart',e=>{
 // Finish the committed turn before a new gesture takes ownership of scrolling.
 if(layoutPending){touch=null;return;}
 cancelAnimationFrame(glideFrame);place(page*width());
 if(e.touches.length!==1){touch=null;return;}
 touch={x:e.touches[0].clientX,y:e.touches[0].clientY,base:offset(),axis:null,dragged:false,time:performance.now(),eventTime:e.timeStamp,link:!!e.target.closest('a'),selected:!getSelection().isCollapsed};
},{passive:true});
document.addEventListener('touchmove',e=>{
 if(!touch||e.touches.length!==1)return;
 if(touch.selected||!getSelection().isCollapsed||performance.now()-touch.time>450&&!touch.dragged)return;
 const dx=e.touches[0].clientX-touch.x, dy=e.touches[0].clientY-touch.y;
 if(!touch.axis){ if(Math.abs(dx)<8&&Math.abs(dy)<8)return; touch.axis=Math.abs(dx)>=Math.abs(dy)?'x':'y'; }
 if(touch.axis!=='x')return;
 e.preventDefault();cancelAnimationFrame(glideFrame);touch.dragged=true;
 const edge=maxOffset();let x=touch.base-dx;
 if(x<0)x*=0.4;else if(x>edge)x=edge+(x-edge)*0.4;
 place(x);
},{passive:false});
function release(event){
 const t=touch;touch=null;
 if(!t)return;
 const end=event&&event.changedTouches&&event.changedTouches[0];
 const dx=(end?end.clientX:t.x)-t.x;
 const dy=(end?end.clientY:t.y)-t.y;
 if(!t.dragged){
  if(event.type==='touchend'&&!t.link&&!t.selected&&getSelection().isCollapsed&&performance.now()-t.time<350&&Math.abs(dx)<8&&Math.abs(dy)<8)tap(t.x);
  return;
 }
 const from=Math.max(0,Math.min(pages-1,Math.round(t.base/width())));
 if(event.type==='touchcancel'){go(from,true);return;}
 // A short drag or a quick flick is enough; finger jitter still returns to the same page.
 // CSS px keep the distance independent of device pixel density and cap it on large screens.
 const distance=Math.abs(dx),threshold=Math.min(36,width()*0.08);
 const speed=distance/Math.max(1,event.timeStamp-t.eventTime);
 const advance=distance>=threshold || (distance>=16 && speed>=0.3);
 const target=advance?from+(dx<0?1:-1):from;
 page=Math.max(0,Math.min(pages-1,target));
 if(readingStyle.readerPageTurn==='instant')place(page*width());else glide(page*width());report();
}
function tap(x){if(x<width()*0.25)move(-1);else if(x>width()*0.75)move(1);else if(window.Reader)Reader.controls();}
document.addEventListener('touchend',release,{passive:true});
document.addEventListener('touchcancel',release,{passive:true});
let resizeTimer;window.onresize=()=>{layoutPending=true;if(!getSelection().isCollapsed)getSelection().removeAllRanges();reportSelection();clearTimeout(resizeTimer);resizeTimer=setTimeout(scheduleLayout,250);};
Promise.all(Array.from(document.images).map(im=>im.complete?Promise.resolve():new Promise(r=>{im.onload=r;im.onerror=r;}))).then(scheduleLayout);
