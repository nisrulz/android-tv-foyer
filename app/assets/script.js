var files=document.getElementById('files'),send=document.getElementById('send'),
pickCount=document.getElementById('pickCount'),fill=document.getElementById('fill'),
bar=document.getElementById('bar'),status=document.getElementById('status'),
tv=document.getElementById('tv'),tvEmpty=document.getElementById('tvEmpty'),all=document.getElementById('all'),
count=document.getElementById('count'),drop=document.getElementById('drop'),
chips=document.getElementById('chips'),custom=document.getElementById('custom'),
saveCustom=document.getElementById('saveCustom'),timerStatus=document.getElementById('timerStatus'),
sheet=document.getElementById('sheet'),debugBtn=document.getElementById('debugBtn'),
debugState=document.getElementById('debugState'),folderChips=document.getElementById('folders');

var selected=[];
var tvPhotos=[];
var tiles={};
var idleMs=60000;
var debugOn=false;

/* The QR link carries the token. Send it with every call, even if the cookie is blocked. */
var TOKEN='';
try{TOKEN=new URLSearchParams(location.search).get('k')||'';}catch(e){}
if(TOKEN){try{history.replaceState(null,'',location.pathname);}catch(e){}}
function api(url){
  if(!TOKEN)return url;
  return url+(url.indexOf('?')<0?'?':'&')+'k='+encodeURIComponent(TOKEN);
}

function post(url){return fetch(api(url),{method:'POST'});}

/* ---------- theme ---------- */
var THEME_KEY='tvTheme';
var themeName=document.getElementById('themeName');
var themeBtn=document.getElementById('themeBtn');
var themeMeta=document.querySelector('meta[name=theme-color]');

function currentTheme(){
  return document.documentElement.getAttribute('data-theme')==='light'?'light':'dark';
}

function paintTheme(){
  var light=currentTheme()==='light';
  themeName.textContent=light?'Light':'Dark';
  themeBtn.setAttribute('aria-label',light?'Switch to dark theme':'Switch to light theme');
  themeMeta.setAttribute('content',light?'#f5f6f8':'#0a0b0d');
}

function applyTheme(theme,remember){
  document.documentElement.setAttribute('data-theme',theme);
  if(remember){
    try{localStorage.setItem(THEME_KEY,theme);}catch(e){}
  }
  paintTheme();
}

themeBtn.onclick=function(){
  applyTheme(currentTheme()==='light'?'dark':'light',true);
};

(function(){
  var saved=null;
  try{saved=localStorage.getItem(THEME_KEY);}catch(e){}
  if(saved!=='light'&&saved!=='dark'){
    saved=window.matchMedia&&window.matchMedia('(prefers-color-scheme: light)').matches?'light':'dark';
    applyTheme(saved,false);
  }else{
    applyTheme(saved,false);
  }
})();

function label(ms){
  if(ms===0)return 'Off';
  if(ms%60000===0){var m=ms/60000;return m+(m===1?' minute':' minutes');}
  return Math.round(ms/1000)+' seconds';
}

function setTimer(ms){
  idleMs=ms;
  post('/idle?ms='+ms).then(function(){
    paintTimer();
    timerStatus.className='muted ok';
    timerStatus.textContent=ms===0?'The slideshow will not start by itself.':'The slideshow starts after '+label(ms)+'.';
    setTimeout(function(){timerStatus.className='muted';paintTimer();},2200);
  }).catch(function(){
    timerStatus.className='muted bad';
    timerStatus.textContent='Could not save the timer.';
  });
}

function paintTimer(){
  var matched=false;
  [].forEach.call(chips.children,function(chip){
    var on=Number(chip.dataset.ms)===idleMs;
    chip.className='chip'+(on?' on':'');
    if(on)matched=true;
  });
  if(matched){custom.value='';}
  else if(idleMs>0){custom.value=Math.round(idleMs/1000);}
  timerStatus.className='muted';
  timerStatus.textContent='Now: '+label(idleMs);
}

function loadTimer(){
  fetch(api('/settings.json')).then(function(r){return r.json();}).then(function(s){
    idleMs=Number(s.idle_ms)||0;
    debugOn=!!s.debug;
    paintDebug();
    paintFolders(s.folders);
    paintTimer();
  }).catch(function(){timerStatus.textContent='Cannot read the timer.';});
}

function paintFolders(list){
  folderChips.innerHTML='';
  if(!list||!list.length){
    var empty=document.createElement('span');
    empty.className='muted';
    empty.textContent='No photo folders found.';
    folderChips.appendChild(empty);
    return;
  }
  list.forEach(function(f){
    var chip=document.createElement('button');
    chip.type='button';
    chip.className='chip'+(f.on?' on':'');
    chip.textContent=f.name;
    chip.onclick=function(){
      var next=!f.on;
      f.on=next;
      chip.className='chip'+(next?' on':'');
      post('/folder?name='+encodeURIComponent(f.name)+'&on='+(next?'1':'0'));
    };
    folderChips.appendChild(chip);
  });
}

function paintDebug(){
  debugBtn.textContent=debugOn?'On':'Off';
  debugBtn.className='mini'+(debugOn?' on':'');
  debugBtn.setAttribute('aria-pressed',debugOn?'true':'false');
  debugState.textContent=debugOn?'On':'Off';
}

debugBtn.onclick=function(){
  var next=!debugOn;
  debugOn=next;
  paintDebug();
  post('/debug?on='+(next?'1':'0')).then(function(r){
    if(!r.ok){debugOn=!next;paintDebug();}
  }).catch(function(){debugOn=!next;paintDebug();});
};

[].forEach.call(chips.children,function(chip){
  chip.onclick=function(){setTimer(Number(chip.dataset.ms));};
});

saveCustom.onclick=function(){
  var s=Number(custom.value);
  if(!s||s<5||s>3600){timerStatus.className='muted bad';timerStatus.textContent='Enter 5 to 3600 seconds.';return;}
  setTimer(Math.round(s*1000));
};

custom.addEventListener('keydown',function(e){
  if(e.key==='Enter'){e.preventDefault();saveCustom.click();}
});

function openSheet(){sheet.hidden=false;document.body.style.overflow='hidden';loadTimer();}
function closeSheet(){sheet.hidden=true;document.body.style.overflow='';}
document.getElementById('gear').onclick=openSheet;
document.getElementById('closeSheet').onclick=closeSheet;
document.getElementById('doneSheet').onclick=closeSheet;
sheet.addEventListener('click',function(e){if(e.target===sheet)closeSheet();});
document.addEventListener('keydown',function(e){if(e.key==='Escape'&&!sheet.hidden)closeSheet();});

function renderTv(){
  tv.innerHTML='';
  tiles={};
  count.textContent=tvPhotos.length;
  if(!tvPhotos.length){
    tvEmpty.style.display='block';
    tvEmpty.textContent='No photos on the TV yet.';
    return;
  }
  tvEmpty.style.display='none';
  tvPhotos.forEach(function(p){
    var d=document.createElement('div');
    d.className='ph'+(p.selected?' on':'');
    var img=document.createElement('img');
    var src=api('/thumb?name='+encodeURIComponent(p.name)+(p.v?'&v='+p.v:''));
    img.src=src;
    img.loading='lazy';
    img.alt=p.name;
    img.onerror=function(){
      if(!img.dataset.retried){
        img.dataset.retried='1';
        setTimeout(function(){img.src=src+'&retry=1';},600);
        return;
      }
      if(d.className.indexOf(' broken')<0)d.className+=' broken';
    };
    d.appendChild(img);
    var fallback=document.createElement('div');
    fallback.className='fallback';
    fallback.textContent='No preview';
    d.appendChild(fallback);
    var chk=document.createElement('div');
    chk.className='chk';chk.textContent='✓';
    d.appendChild(chk);
    if(p.del){
      var del=document.createElement('button');
      del.className='del';
      del.setAttribute('aria-label','Delete photo');
      del.innerHTML='<svg viewBox="0 0 24 24" fill="none" stroke="#fff" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M3 6h18"/><path d="M8 6V4h8v2"/><path d="M6 6l1 14h10l1-14"/><path d="M10 11v6M14 11v6"/></svg>';
      del.onclick=function(e){e.stopPropagation();removePhoto(p.name,d);};
      d.appendChild(del);
    }
    d.onclick=function(){togglePhoto(p);};
    tiles[p.name]=d;
    tv.appendChild(d);
  });
  updateAllLabel();
}

function paintTile(p){
  var d=tiles[p.name];
  if(!d)return;
  var broken=d.className.indexOf('broken')>=0?' broken':'';
  d.className='ph'+(p.selected?' on':'')+broken;
}

function allSelected(){
  return tvPhotos.length > 0 && tvPhotos.every(function(p){return p.selected;});
}

function updateAllLabel(){
  all.textContent = allSelected() ? 'Deselect all' : 'Select all';
}

function togglePhoto(p){
  p.selected=!p.selected;
  paintTile(p);
  updateAllLabel();
  post('/select?name='+encodeURIComponent(p.name)+'&on='+(p.selected?'1':'0'));
}

function removePhoto(name,tile){
  if(!confirm('Delete this photo from the TV?'))return;
  tile.style.opacity='0.3';
  post('/delete?name='+encodeURIComponent(name)).then(function(r){
    if(!r.ok){
      tile.style.opacity='';
      status.className='bad';
      status.textContent='Only photos added from this page can be deleted.';
      return;
    }
    tvPhotos=tvPhotos.filter(function(x){return x.name!==name;});
    renderTv();
  }).catch(function(){tile.style.opacity='';});
}

function loadTv(){
  fetch(api('/photos.json')).then(function(r){return r.json();}).then(function(list){
    tvPhotos=list;renderTv();
  }).catch(function(){tvEmpty.textContent='Cannot load photos.';});
}

all.onclick=function(){
  var makeOn=!allSelected();
  tvPhotos.forEach(function(p){
    p.selected=makeOn;
    paintTile(p);
    post('/select?name='+encodeURIComponent(p.name)+'&on='+(makeOn?'1':'0'));
  });
  updateAllLabel();
};

function setPicked(list){
  selected=[].slice.call(list||[]);
  pickCount.textContent=selected.length
    ? (selected.length+(selected.length>1?' photos':' photo')+' ready')
    : 'Nothing selected';
  send.textContent=selected.length?'Send '+selected.length:'Send';
  send.disabled=!selected.length;
  status.textContent='';status.className='';
  bar.hidden=true;fill.style.width='0';
}

files.onchange=function(){setPicked(files.files);};

/* drag and drop on a desktop */
['dragenter','dragover'].forEach(function(name){
  drop.addEventListener(name,function(e){e.preventDefault();drop.classList.add('over');});
});
['dragleave','dragend'].forEach(function(name){
  drop.addEventListener(name,function(){drop.classList.remove('over');});
});
drop.addEventListener('drop',function(e){
  e.preventDefault();
  drop.classList.remove('over');
  var list=[];
  [].forEach.call(e.dataTransfer.files||[],function(f){
    if(f.type && f.type.indexOf('image/')===0){list.push(f);}
  });
  if(list.length){setPicked(list);}
});

send.onclick=function(){
  if(!selected.length)return;
  send.disabled=true;files.disabled=true;
  bar.hidden=false;
  var handled=0,done=0,failed=0,total=selected.length;
  status.textContent='Starting…';
  function next(){
    if(handled>=total){finish();return;}
    var f=selected[handled];handled++;
    var xhr=new XMLHttpRequest();
    xhr.open('POST',api('/upload?name='+encodeURIComponent(f.name)));
    xhr.setRequestHeader('Content-Type',f.type||'application/octet-stream');
    xhr.upload.onprogress=function(e){
      if(e.lengthComputable){
        var percent=Math.round(e.loaded/e.total*100);
        var overall=Math.round(((done+(e.loaded/e.total))/total)*100);
        fill.style.width=overall+'%';
        status.textContent='Sending '+handled+' of '+total+' · '+percent+'%';
        status.className='';
      }
    };
    xhr.onload=function(){if(xhr.status>=200&&xhr.status<300){done++;}else{failed++;}next();};
    xhr.onerror=function(){failed++;next();};
    xhr.send(f);
  }
  function finish(){
    fill.style.width='100%';
    if(failed===0){
      status.className='ok';
      status.textContent='Done. '+done+(done>1?' photos':' photo')+' added.';
      setPicked([]);
      files.value='';
      setTimeout(function(){bar.hidden=true;},1200);
      loadTv();
    }else{
      status.className='bad';
      status.textContent=done+' sent, '+failed+' failed. Try again.';
      send.disabled=false;
      send.textContent='Retry';
    }
    files.disabled=false;
  }
  next();
};

loadTv();
loadTimer();
