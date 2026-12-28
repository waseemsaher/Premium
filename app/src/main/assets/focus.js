(function () {
  if (window.__ylInstalled) { if (window.__ylApply) window.__ylApply(); return; }
  window.__ylInstalled = true;
  var style = document.createElement('style');
  style.id = 'yl-focus-css';
  (document.head || document.documentElement).appendChild(style);
  var seen = new WeakMap(), hold, timer, sx, sy, badge;
  function activeVideo() {
    return window.__ylVideo ? window.__ylVideo() : document.querySelector('video');
  }
  function initialRate(v) {
    // A source can change while holding 2×. Keep its initial rate pending until release.
    if (hold || !v || !window.__ylSpeed || !v.readyState) return;
    var key = location.pathname + location.search + v.currentSrc;
    if (seen.get(v) === key) return;
    seen.set(v,key);
    if (window.__ylSpeed !== 1) v.playbackRate = window.__ylSpeed;
  }
  var zoom=1,pinch,zoomed,lastTap,down;
  function full(){return !!(document.fullscreenElement||window.__ylFullscreen);}
  function compact(){return document.documentElement.classList?.contains('yl-pip');}
  function resetZoom(){
    if(zoomed)zoomed.classList.remove('yl-zoom');
    zoom=1;zoomed=null;pinch=null;
  }
  function release() {
    clearTimeout(timer);timer=null;
    if (!hold) return;
    var old=hold;hold=null;
    if (old.v.playbackRate===old.target) old.v.playbackRate=old.rate;
    if (badge) badge.remove();
    document.documentElement.classList?.remove('yl-fast');
    initialRate(activeVideo());
  }
  function stop(e){
    if(e.cancelable)e.preventDefault();
    if(e.stopImmediatePropagation)e.stopImmediatePropagation();
  }
  function distance(t){return Math.hypot(t[1].clientX-t[0].clientX,t[1].clientY-t[0].clientY);}
  var touchOptions={capture:true,passive:false};
  document.addEventListener('touchstart',function(e){
    release();down=null;
    var v=activeVideo();
    if(!v||compact())return;
    var r=v.getBoundingClientRect(), t=e.touches[0];
    if(!t||t.clientX<r.left||t.clientX>r.right||t.clientY<r.top||t.clientY>r.bottom)return;
    if(e.touches.length!==1){
      lastTap=null;
      if(full()&&e.touches.length===2){
        pinch={v:v,d:Math.max(1,distance(e.touches)),base:zoom};
        stop(e);
      }
      return;
    }
    var button=e.target.closest('button,a,input,[role=button],[role=slider],select,textarea');
    // The full-surface tap target sometimes carries role=button.
    if(button && (!button.getBoundingClientRect || button.getBoundingClientRect().width<r.width*0.8 || button.getBoundingClientRect().height<r.height*0.6))return;
    sx=t.clientX;sy=t.clientY;
    if(sy>r.bottom-24)return;
    var now=Date.now();
    if(full()&&Number.isFinite(v.duration)){
      var side=sx<r.left+r.width*.38?-1:sx>r.right-r.width*.38?1:0;
      if(side&&lastTap&&lastTap.side===side&&now-lastTap.time<320&&Math.hypot(sx-lastTap.x,sy-lastTap.y)<55){
        stop(e);lastTap=null;
        var amount=Math.max(1,Math.min(120,Number((window.__ylOptions||{}).seekSeconds)||10));
        v.currentTime=Math.max(0,Math.min(v.duration,v.currentTime+side*amount));
        return;
      }
      down={side:side,time:now,x:sx,y:sy};
    }
    if(v.paused||v.ended)return;
    var rate=v.playbackRate;
    timer=setTimeout(function(){
      if (v.paused || v!==activeVideo() || compact()) return;
      var target=Math.max(.25,Math.min(8,Number((window.__ylOptions||{}).holdSpeed)||2));
      hold={v:v,rate:rate,target:target};
      v.playbackRate=target;
      document.documentElement.classList?.add('yl-fast');
      if(!badge)badge=document.createElement('div');
      badge.id='yl-speed-indicator';
      badge.textContent=target+'× ▶▶';
      badge.style.cssText='position:fixed;pointer-events:none;z-index:2147483647;left:50%;transform:translateX(-50%);color:white;background:#000b;border-radius:20px;padding:5px 14px;top:'+Math.max(8,r.top+12)+'px';
      var host=document.fullscreenElement;
      if(!host||host.tagName==='VIDEO')host=document.body||document.documentElement;
      host.appendChild(badge);
    },360);
  },touchOptions);
  document.addEventListener('touchmove',function(e){
    if(pinch&&full()&&e.touches.length===2){
      stop(e);zoomed=pinch.v;
      zoom=Math.max(1,Math.min(3,pinch.base*distance(e.touches)/pinch.d));
      zoomed.style.setProperty('--yl-scale',zoom.toFixed(3));
      zoomed.classList.toggle('yl-zoom',zoom>1.02);
      return;
    }
    var t=e.touches[0];
    if (!t||Math.hypot(t.clientX-sx,t.clientY-sy)>(hold?36:18)){down=null;release();}
  },touchOptions);
  document.addEventListener('touchend',function(e){
    if(hold||pinch){lastTap=null;if(e&&e.cancelable)e.preventDefault();}
    else if(down&&Date.now()-down.time<260)lastTap=down;
    down=pinch=null;release();
  },touchOptions);
  ['touchcancel','visibilitychange','yt-navigate-start','fullscreenchange'].forEach(function(name){
    document.addEventListener(name,function(){down=pinch=lastTap=null;release();if(name!=='touchcancel')resetZoom();},true);
  });
  document.addEventListener('contextmenu',function(e){if(hold||timer)e.preventDefault();},true);
  document.addEventListener('loadedmetadata',function(e){
    if(e.target!==activeVideo())return;
    refreshCompact(e.target);
    initialRate(e.target);
  },true);
  var lastPath = '';
  // Keep the existing video element and its decoder; expand its ancestor chain
  // in PiP so player wrappers cannot clip the video to a portrait page.
  var pipMarked=[],pipVideo=null,pipParent=null;
  function refreshCompact(v){
    if(document.documentElement.classList?.contains('yl-pip') &&
       (v!==pipVideo || (v && v.parentElement!==pipParent)))window.__ylPipLayout(true);
  }
  var pipStyle=document.createElement('style');
  pipStyle.textContent='html.yl-pip,html.yl-pip body{margin:0!important;padding:0!important;overflow:hidden!important;background:#000!important;width:100%!important;height:100%!important}'+
    'html.yl-pip .yl-pip-path{position:static!important;display:block!important;overflow:visible!important;clip:auto!important;clip-path:none!important;contain:none!important;transform:none!important;filter:none!important;perspective:none!important;width:auto!important;height:auto!important;max-width:none!important;max-height:none!important;margin:0!important;padding:0!important}'+
    'html.yl-pip .yl-pip-hidden{visibility:hidden!important;pointer-events:none!important}'+
    'html.yl-pip video.yl-pip-video{position:fixed!important;inset:0!important;width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;object-fit:contain!important;object-position:center!important;transform:none!important;visibility:visible!important;z-index:2147483647!important;background:black!important}';
  (document.head||document.documentElement).appendChild(pipStyle);
  function clearPip(){pipMarked.forEach(function(x){x.classList.remove('yl-pip-path','yl-pip-hidden','yl-pip-video');});pipMarked=[];}
  window.__ylPipLayout=function(active){
    var v=active?(window.__ylVideo?window.__ylVideo():document.querySelector('video')):null;
    if(active&&v&&pipVideo===v&&v.parentElement===pipParent&&document.documentElement.classList.contains('yl-pip'))return;
    if(active){release();resetZoom();}
    clearPip();pipVideo=v;pipParent=v&&v.parentElement;document.documentElement.classList.toggle('yl-pip',active);
    if(!active||!v)return;
    v.classList.add('yl-pip-video');pipMarked.push(v);
    var current=v;
    while(current&&current!==document.body){
      var parent=current.parentElement;if(!parent)break;
      Array.from(parent.children).forEach(function(sibling){if(sibling!==current&&sibling.tagName!=='STYLE'&&sibling.tagName!=='SCRIPT'){sibling.classList.add('yl-pip-hidden');pipMarked.push(sibling);}});
      if(parent!==document.body){parent.classList.add('yl-pip-path');pipMarked.push(parent);}
      current=parent;
    }
  };

  var cssKey = null, lastSkip=null, lastSkipAt=0, lastAd=null, lastAdSrc='', lastAdAt=0;
  function markShortsTabs(enabled){
    if(!document.querySelectorAll)return;
    var tabs=document.querySelectorAll('ytm-pivot-bar-item-renderer,ytm-pivot-bar-renderer [role="tab"],ytm-pivot-bar-renderer [role="link"],ytm-pivot-bar-renderer a,ytm-pivot-bar-renderer button,ytm-bottom-navigation-renderer [role="tab"]');
    Array.prototype.forEach.call(tabs,function(tab){
      var label=(tab.getAttribute('aria-label')||'')+' '+(tab.getAttribute('title')||'')+' '+(tab.getAttribute('tab-identifier')||'')+' '+(tab.textContent||'');
      var link=tab.getAttribute('href')||'';
      var child=tab.querySelector&&tab.querySelector('a[href*="/shorts"],[aria-label*="shorts" i],[tab-identifier*="shorts" i]');
      var shorts=/\bshorts\b/i.test(label)||/شورتس|فيديوهات قصيرة|الفيديوهات القصيرة/.test(label)||/\/shorts(?:[/?#]|$)/.test(link)||!!child;
      if(enabled&&shorts)tab.setAttribute('data-yl-shorts-tab','1');else tab.removeAttribute('data-yl-shorts-tab');
    });
  }
  var lastShorts=null,navObserver=null, observedNav=null;
  function watchShortsNav(){
    if(typeof MutationObserver==='undefined')return;
    var nav=document.querySelector('ytm-pivot-bar-renderer,ytm-bottom-navigation-renderer');
    if(nav===observedNav)return;
    if(navObserver)navObserver.disconnect();observedNav=nav;
    if(nav){navObserver=new MutationObserver(function(){markShortsTabs(!!(window.__ylOptions||{}).shorts);});navObserver.observe(nav,{childList:true,subtree:true,characterData:true,attributes:true,attributeFilter:['href','aria-label','tab-identifier']});}
  }
  var supportsHas=typeof CSS!=='undefined' && CSS.supports && CSS.supports('selector(:has(*))');
  var keepHome='ytm-search-bar-entry-point-view-model,ytm-feed-nudge-renderer';
  var homeGroups=['ytm-rich-section-renderer','ytm-browse[page-subtype="home"] ytm-item-section-renderer'];
  var carousel='yt-video-metadata-carousel-view-model';
  var commentItems='yt-comment-teaser-carousel-item-view-model,comments-entry-point-teaser-view-model';
  function markLegacyGroups(home,comments){
    if(supportsHas || !document.querySelectorAll)return;
    // Older Android WebViews cannot select containers by their descendants.
    if(home)document.querySelectorAll(homeGroups.join(',')).forEach(function(el){
      el.toggleAttribute('data-yl-home-feed',!el.querySelector(keepHome));
    });
    if(comments)document.querySelectorAll(carousel).forEach(function(el){
      el.toggleAttribute('data-yl-comments',!!el.querySelector(commentItems));
    });
  }
  var extraFilters={
    liveChat:['ytm-live-chat-frame','ytm-live-chat-entry-point-renderer','#chat'],
    endScreens:['.ytp-endscreen-content','.ytp-ce-element','.ytp-cards-teaser','.ytp-upnext'],
    shopping:['ytm-merchandise-shelf-renderer','ytm-product-list-renderer','ytm-product-shelf-renderer','yt-product-list-view-model'],
    notifications:['ytm-notification-topbar-button-renderer','button[aria-label="Notifications"]','button[aria-label="الإشعارات"]'],
    thumbnails:['ytm-thumbnail-overlay-time-status-renderer','yt-thumbnail-view-model img','ytm-thumbnail img','img.video-thumbnail-img'],
    views:['.slim-video-information-views','.ytm-badge-and-byline-renderer-view-count','ytm-video-metadata-renderer .view-count'],
    likes:['ytm-segmented-like-dislike-button-renderer','yt-segmented-like-dislike-button-view-model','ytm-like-button-renderer'],
    description:['ytm-expandable-video-description-body-renderer','ytm-video-description-renderer','yt-description-preview-view-model'],
    posts:['ytm-backstage-post-thread-renderer','ytm-post-renderer','yt-post-view-model'],
    subscriptions:['ytm-pivot-bar-item-renderer[tab-identifier*="subscription" i]','ytm-pivot-bar-renderer a[href^="/feed/subscriptions"]']
  };
  var chips=['ytm-feed-filter-chip-bar-renderer','ytm-chip-cloud-renderer','ytm-chip-cloud-chip-renderer','yt-chip-cloud-view-model','ytm-feed-filter-chip-bar-view-model','yt-chip-cloud-chip-view-model','.feed-filter-chip-bar-renderer'];
  var plainCss=[
    'html.yl-fast .ytp-speedmaster-overlay,html.yl-fast .ytp-speedmaster-overlay-container,html.yl-fast ytm-player-speed-overlay-renderer,html.yl-fast [class*="speedmaster" i],html.yl-fast [class*="speed-up-overlay"]{display:none!important}',
    'video.yl-zoom{transform:scale(var(--yl-scale))!important;transform-origin:center!important}',
    '[data-yl-progressing] .ytp-spinner,[data-yl-progressing] .player-spinner,[data-yl-progressing] .ytp-bezel-loading,[data-yl-progressing] .player-controls-spinner{visibility:hidden!important;pointer-events:none!important}',
    'ytm-comment-renderer img[src*=".gif" i],yt-comment-view-model img[src*=".gif" i],img[data-yl-gif]{max-width:100%!important;max-height:260px!important;object-fit:contain!important}'
  ].join('\n');
  function terms(list){
    return Array.isArray(list)?list.slice(0,100).map(function(x){return String(x).toLowerCase().trim();}).filter(Boolean):[];
  }
  var filtering=false;
  function filterCards(options){
    if(!document.querySelectorAll)return;
    var words=terms(options.keywords), channels=terms(options.channels);
    if(!words.length&&!channels.length){
      if(filtering)document.querySelectorAll('[data-yl-filtered]').forEach(function(x){x.removeAttribute('data-yl-filtered');});
      filtering=false;return;
    }
    filtering=true;
    document.querySelectorAll('ytm-rich-item-renderer,ytm-video-with-context-renderer,ytm-compact-video-renderer,ytm-video-renderer,yt-lockup-view-model').forEach(function(el){
      var title=(el.querySelector('h3,h4,.media-item-headline,.yt-lockup-metadata-view-model__title')||el).textContent.toLowerCase();
      var author=el.querySelector('a[href^="/@"],a[href^="/channel/"],.media-item-byline,.compact-media-item-byline,.yt-content-metadata-view-model__metadata-row');
      var name=author?(author.textContent+' '+(author.getAttribute('href')||'')).toLowerCase():'';
      el.toggleAttribute('data-yl-filtered',words.some(function(k){return title.includes(k);})||channels.some(function(k){return name.includes(k);}));
    });
  }
  function commentGifs(){
    if(!document.querySelectorAll||location.pathname!=='/watch')return;
    var sel='img[data-animated-src],img[data-src*=".gif" i],img[src*=".gif" i]';
    document.querySelectorAll(sel).forEach(function(img){
      if(!img.closest('ytm-comment-renderer,yt-comment-view-model,ytm-comment-thread-renderer,ytm-comment-view-model'))return;
      var url=img.getAttribute('data-animated-src')||img.getAttribute('data-src')||img.src;
      if(!url||!/^https:\/\//i.test(url)||img.dataset.ylGif===url)return;
      var target;
      try{target=new URL(url);}catch(e){return;}
      if(!/(^|\.)(ytimg\.com|googleusercontent\.com|giphy\.com|tenor\.com|ggpht\.com|youtube\.com)$/.test(target.hostname))return;
      img.dataset.ylGif=url;img.decoding='async';img.loading='lazy';
      if(img.src!==url){img.removeAttribute('srcset');img.src=url;}
    });
  }
  var progressing=null, lastFrame=0, lastTime=-1;
  function resetProgress(){
    if(progressing){progressing.removeAttribute('data-yl-progressing');progressing=null;}
    lastTime=-1;lastFrame=0;
  }
  // Only suppress a stale overlay while the media clock is actually advancing.
  document.addEventListener('timeupdate',function(e){
    var v=e.target,now=Date.now();
    if(!v||!v.closest||now-lastFrame<450)return;
    if(v.paused||v.ended||v.seeking||v.readyState<3||v.currentTime===lastTime){resetProgress();return;}
    lastFrame=now;lastTime=v.currentTime;
    var host=v.closest('.html5-video-player,#movie_player,ytm-player');
    if(host!==progressing){
      if(progressing)progressing.removeAttribute('data-yl-progressing');
      progressing=host;if(host)host.setAttribute('data-yl-progressing','');
    }
  },true);
  ['waiting','pause','ended','seeking','emptied','yt-navigate-start'].forEach(function(k){document.addEventListener(k,resetProgress,true);});
  var lastAdCard=null,lastShortAt=0;
  function skipSponsoredShort(){
    if(!document.querySelectorAll||location.pathname.indexOf('/shorts/')!==0||Date.now()-lastShortAt<1700)return;
    var ads=document.querySelectorAll('ytm-reel-player-overlay-renderer [is-ad],ytm-reel-ad-renderer,ytm-shorts-ad-renderer,ytm-reel-player-overlay-renderer ytm-ad-badge-renderer,ytm-reel-player-overlay-renderer .ad-badge');
    for(var i=0;i<ads.length;i++){
      var r=ads[i].getBoundingClientRect();
      if(!r.width||!r.height||r.bottom<=0||r.top>=innerHeight||r.right<=0||r.left>=innerWidth)continue;
      var card=ads[i].closest('ytm-shorts-lockup-view-model,ytm-reel-item-renderer,ytm-shorts-player-renderer,ytm-reel-video-renderer,.reel-video-in-sequence');
      if(lastAdCard===ads[i])continue;
      var next=document.querySelector('button[aria-label="Next video"],button[aria-label="الفيديو التالي"],button[aria-label="Next Short"]');
      if(next&&!next.disabled)next.click();
      else if(card&&card.nextElementSibling)card.nextElementSibling.scrollIntoView({block:'start'});
      else continue;
      lastAdCard=ads[i];lastShortAt=Date.now();return;
    }
    if(!ads.length)lastAdCard=null;
  }
  window.__ylApply = function () {
    var options = window.__ylOptions || {};
    var home = location.pathname === "/" || location.pathname === "/feed/explore";
    var key = JSON.stringify(options)+home+(location.pathname==='/watch');
    if (key !== cssKey) {
    cssKey = key;
    var rules = ['[data-yl-filtered]'];
    Object.keys(extraFilters).forEach(function(k){if(options[k])rules.push.apply(rules,extraFilters[k]);});
    if(home&&(options.categories||options.home))rules.push.apply(rules,chips);
    if(home&&options.home)rules.push('ytm-continuation-item-renderer','ytm-continuation-item-view-model','ytm-browse .loading-indicator','ytm-browse .loading-spinner','ytm-browse .continuation-item-renderer','ytm-browse yt-spinner','ytm-browse yt-progress-indicator-view-model','ytm-browse ytm-spinner','ytm-browse .spinner','ytm-browse [role="progressbar"]','ytm-rich-grid-renderer .loading-spinner','ytm-browse yt-loading-spinner','ytm-browse ytm-loading-spinner','ytm-browse ytm-load-more-button-renderer','ytm-browse ytm-feed-filter-chip-bar-renderer','ytm-browse ytm-skeleton-renderer');
    rules.push('ytm-app-banner', 'ytm-open-app-button', 'ytm-companion-ad-renderer', 'ytm-promoted-sparkles-web-renderer', 'ytm-display-ad-renderer', 'ytm-ad-slot-renderer', 'ytm-statement-banner-renderer', 'ytm-mealbar-promo-renderer', '.ytm-app-promo', '[class*="open-app-banner"]', '[class*="app-promo"]', 'a[href*="intent://"]');
    if (options.shorts) rules.push(
      'ytm-reel-shelf-renderer', 'ytm-shorts-lockup-view-model',
      'ytm-shorts-lockup-view-model-v2', 'ytm-pivot-bar-item-renderer[tab-identifier*="shorts" i]',
      'ytm-pivot-bar-item-renderer:has(a[href*="/shorts"])', 'ytm-pivot-bar-item-renderer:has([aria-label*="shorts" i])',
      'ytm-pivot-bar-item-renderer[aria-label*="shorts" i]', 'ytm-pivot-bar-item-renderer[id*="shorts" i]',
      'ytm-pivot-bar-item-renderer:has([tab-identifier*="shorts" i])',
      'ytm-pivot-bar-renderer [role="tab"][aria-label*="shorts" i]', 'ytm-pivot-bar-renderer [role="tab"]:has(a[href*="/shorts"])',
      'ytm-pivot-bar-renderer a[href="/shorts"]', 'ytm-pivot-bar-renderer a[href^="/shorts?"]', '[data-yl-shorts-tab]',
      'a[href^="/shorts/"]', 'a[href*="youtube.com/shorts/"]',
      'ytm-rich-item-renderer:has(a[href^="/shorts/"])'
    );
    if (options.home && home) {
      rules.push('ytm-rich-grid-renderer ytm-rich-item-renderer');
      if(supportsHas)homeGroups.forEach(function(group){
        rules.push(group+':not(:has('+keepHome+'))');
      });
      else rules.push('[data-yl-home-feed]');
    }
    if (options.recommendations && location.pathname==='/watch') rules.push(
      'ytm-item-section-renderer[section-identifier="related-items"]', 'ytm-compact-video-renderer',
      'ytm-watch-next-secondary-results-renderer'
    );
    if (options.comments) rules.push(
      'ytm-comment-section-renderer', 'ytm-comments-entry-point-header-renderer',
      'ytm-comments-entry-point-renderer', 'ytm-engagement-panel-section-list-renderer[target-id*="comments"]',
      carousel+'[aria-label="Comments" i]',carousel+'[aria-label="التعليقات"]',
      supportsHas ? carousel+':has('+commentItems+')' : '[data-yl-comments]'
    );
    var css = plainCss+rules.map(function(x){return x+'{display:none!important}';}).join('\n');
    if(style.textContent!==css)style.textContent=css;
    }
    markLegacyGroups(options.home && home,options.comments);
    if(!observedNav||!observedNav.isConnected||lastShorts!==!!options.shorts){
      lastShorts=!!options.shorts;markShortsTabs(lastShorts);watchShortsNav();
    }
    filterCards(options);
    if(!options.comments)commentGifs();
    if(!options.shorts)skipSponsoredShort();
    if(!full()&&zoomed)resetZoom();
    if(progressing&&Date.now()-lastFrame>1350)resetProgress();
    var v = window.__ylVideo?window.__ylVideo():document.querySelector('video');
    refreshCompact(v);
    initialRate(v);
    if (options.shorts && location.pathname.indexOf('/shorts/') === 0 && lastPath !== location.pathname) {
      lastPath = location.pathname;
      var id=location.pathname.split('/')[2];
      location.replace(/^[A-Za-z0-9_-]{11}$/.test(id)?'/watch?v='+id:'/');
    }
    if (!v) return false;
    // Best-effort ad UI skipping: YouTube can change its player implementation.
    var skip = document.querySelector('.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button, button[aria-label="Skip Ads"], button[aria-label="Skip ad"], button[aria-label="تخطي الإعلانات"], button[aria-label="تخطي الإعلان"]');
    if (skip && (skip!==lastSkip || Date.now()-lastSkipAt>2500)){lastSkip=skip;lastSkipAt=Date.now();skip.click();}
    if(!skip)lastSkip=null;
    var adPlayer = document.querySelector('.html5-video-player.ad-showing, .html5-video-player.ad-interrupting');
    if (!document.documentElement.classList?.contains('yl-pip') && adPlayer && adPlayer.querySelector('.ytp-ad-preview-container, .ytp-ad-text, .ytp-ad-player-overlay, .ytp-ad-skip-button-container')) {
      var adVideo = adPlayer.querySelector('video');
      if (adVideo && Number.isFinite(adVideo.duration) && adVideo.duration > 0 && adVideo.duration <= 120 && adVideo.currentTime < adVideo.duration - 0.2) {
        var src=adVideo.currentSrc||'';
        if(lastAd!==adVideo||lastAdSrc!==src||Date.now()-lastAdAt>5000){lastAd=adVideo;lastAdSrc=src;lastAdAt=Date.now();try{adVideo.currentTime=adVideo.duration;}catch(e){}}
      }
    } else {lastAd=null;lastAdSrc='';}
    if (options.autoplay && !document.documentElement.classList?.contains('yl-pip')) {
      var autoplay = document.querySelector('[aria-label="Autoplay is on"],[aria-label="التشغيل التلقائي مفعّل"]');
      if (autoplay) autoplay.click();
    }
    return true;
  };
  document.addEventListener('yt-navigate-finish', window.__ylApply);
  if(window.addEventListener)window.addEventListener('popstate',window.__ylApply);
  // Do not run ad skipping synchronously on play/ratechange events.
  function tick(){
    var active=false;
    try { active=window.__ylApply(); }
    finally {
      setTimeout(tick,document.hidden?6500:active?(location.pathname.indexOf('/shorts/')===0?900:1800):4500);
    }
  }
  tick();
})();
