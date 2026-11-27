/* Preserve publisher typography inside each document; reader theme, font and viewport
   remain controlled by the app. Readium CSS uses the same publisher/user cascade split.
   Use WebView's CSS parser rather than approximating CSS syntax with text replacements. */
function applyPublisherStyles(){
 const properties=['font-size','font-weight','font-style','font-variant',
  'text-align','text-indent','text-decoration','text-transform','vertical-align','white-space',
  'letter-spacing','word-spacing','list-style-type','list-style-position',
  'margin-top','margin-bottom','margin-left','margin-right',
  'padding-top','padding-bottom','padding-left','padding-right',
  'border-collapse','border-spacing','border-top-style','border-bottom-style','border-left-style','border-right-style',
  'border-top-width','border-bottom-width','border-left-width','border-right-width'];
 function declarations(style){
  return properties.map(property=>{
   let value=style.getPropertyValue(property);
   if(!value || /url\s*\(|var\s*\(|expression\s*\(/i.test(value))return '';
   // Absolute publisher text sizes scale with the reader's selected base size.
   if(property==='font-size'){
    const absolute=/^([\d.]+)(px|pt|rem)$/.exec(value);
    if(absolute)value='calc(var(--reader-font-size) * '+(Number(absolute[1])*(absolute[2]==='pt'?4/3:1)/(absolute[2]==='rem'?1:16))+')';
   }
   return property+':'+value+';';
  }).join('');
 }
 function selectors(value){
  const result=[];let start=0,depth=0,quote='',escaped=false;
  for(let i=0;i<value.length;i++){
   const ch=value[i];
   if(escaped){escaped=false;continue;}
   if(ch==='\\'){escaped=true;continue;}
   if(quote){if(ch===quote)quote='';continue;}
   if(ch==='"'||ch==="'"){quote=ch;continue;}
   if(ch==='('||ch==='[')depth++;
   else if(ch===')'||ch===']')depth--;
   else if(ch===','&&depth===0){result.push(value.slice(start,i));start=i+1;}
  }
  result.push(value.slice(start));return result;
 }
 function rules(list,scope){
  return Array.from(list).map(rule=>{
   if(rule.type===1){
    const css=declarations(rule.style);if(!css)return '';
    const targets=selectors(rule.selectorText).map(selector=>{
     const s=selector.trim().replace(/:root\b/g,'.epub-html').replace(/(^|[\s>+~])(html|body)(?=$|[\s.#:[>+~])/gi,(_,prefix,tag)=>prefix+'.epub-'+tag.toLowerCase());
     return scope+' '+s;
    });
    return targets.join(',')+'{'+css+'}';
   }
   if((rule.type===4||rule.type===12)&&rule.cssRules)
    return (rule.type===4?'@media ':'@supports ')+rule.conditionText+'{'+rules(rule.cssRules,scope)+'}';
   return '';
  }).join('\n');
 }
 const output=document.createElement('style');let css='';
 document.querySelectorAll('style[data-publisher]').forEach(el=>{
  try{css+=rules(el.sheet.cssRules,'#'+el.dataset.publisher)+'\n';}catch(_){}
  el.remove();
 });
 document.querySelectorAll('[data-publisher-style]').forEach(el=>{
  const parser=document.createElement('span');parser.style.cssText=el.getAttribute('data-publisher-style');
  el.style.cssText=declarations(parser.style);el.removeAttribute('data-publisher-style');
 });
 output.textContent=css;document.head.appendChild(output);
}
applyPublisherStyles();
