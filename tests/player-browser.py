"""Use local synthetic videos and offline DOM cases. Run with CHROMIUM=/path/to/chromium python tests/player-browser.py."""
import os
from pathlib import Path
from playwright.sync_api import sync_playwright
here=Path(__file__).resolve().parent
assets=here.parent/'app/src/main/assets'
fixture="""<meta name=viewport content="width=device-width"><style>body{margin:0}video{width:360px;height:205px}</style>
<ytm-browse><ytm-chip-cloud-renderer>All</ytm-chip-cloud-renderer><div role="progressbar">Working</div>
<ytm-rich-section-renderer><ytm-search-bar-entry-point-view-model>Search</ytm-search-bar-entry-point-view-model></ytm-rich-section-renderer></ytm-browse>
<main id="movie_player"><video class="html5-main-video" playsinline muted src="/test.webm"></video>
<div class="ytp-speedmaster-overlay">2X</div><div class="ytp-spinner">loading</div></main>
<ytm-video-renderer><h3>Blocked topic</h3></ytm-video-renderer>
<ytm-comment-renderer><img data-animated-src="https://media.giphy.com/clip.gif"></ytm-comment-renderer>
<ytm-reel-ad-renderer>Ad</ytm-reel-ad-renderer><button aria-label="Next Short" onclick="window.skipped=true">Next</button>"""
with sync_playwright() as pw:
    b=pw.chromium.launch(executable_path=os.getenv('CHROMIUM'),args=['--autoplay-policy=no-user-gesture-required'])
    p=b.new_page(viewport={'width':360,'height':790},has_touch=True,is_mobile=True)
    p.set_default_timeout(5000)
    errors=[]
    p.on('pageerror',lambda e: errors.append(str(e)))
    def handle(r):
        if r.request.url.endswith('.webm'):
            return r.fulfill(path=here/'device/assets/320x180.webm',content_type='video/webm')
        if r.request.url.endswith('.gif'):return r.abort()
        r.fulfill(body=fixture,content_type='text/html')
    p.route('**/*',handle)
    p.goto('https://m.youtube.com/')
    ev=p.evaluate
    ev("async()=>{let v=document.querySelector('video');v.src=URL.createObjectURL(await (await fetch('/test.webm')).blob())}")
    ev("window.__ylOptions={home:true,keywords:['blocked']};window.__ylSpeed=1.5;window.events=[];window.YLMedia={postMessage:s=>events.push(s)};window.v=document.querySelector('video');v.play()")
    for name in ['playback','focus']:
        p.add_script_tag(content=(assets/(name+'.js')).read_text())
    p.wait_for_function('v.currentTime>.1')
    assert not p.locator('ytm-chip-cloud-renderer').is_visible()
    assert not p.locator('[role=progressbar]').is_visible()
    assert p.get_by_text('Search').is_visible()
    assert not p.locator('ytm-video-renderer').is_visible()
    ev("history.pushState({},'', '/watch?v=example');__ylOptions={};__ylApply()")
    assert p.locator('ytm-video-renderer').is_visible()
    assert p.locator('img').get_attribute('src')=='https://media.giphy.com/clip.gif'
    r=p.locator('video').bounding_box()
    c=p.context.new_cdp_session(p)
    def touch(kind,*xs):
        c.send('Input.dispatchTouchEvent',dict(type=kind,touchPoints=[dict(x=x,y=r['y']+76,id=i+1) for i,x in enumerate(xs)]))
    touch('touchStart',154)
    p.wait_for_timeout(460)
    assert ev('v.playbackRate===2 && document.querySelectorAll("#yl-speed-indicator").length===1')
    assert not p.locator('.ytp-speedmaster-overlay').is_visible()
    touch('touchEnd')
    assert ev('v.playbackRate===1.5')
    p.wait_for_function('!document.querySelector(".ytp-spinner").offsetWidth || getComputedStyle(document.querySelector(".ytp-spinner")).visibility==="hidden"')
    ev("v.dispatchEvent(new Event('waiting'))")
    assert p.locator('.ytp-spinner').is_visible()
    ev('window.__ylFullscreen=true;v.currentTime=1')
    for i in range(2):
        touch('touchStart',302)
        touch('touchEnd')
    assert ev('v.currentTime>10')
    touch('touchStart',130,230)
    touch('touchMove',70,290)
    touch('touchEnd')
    assert ev('v.getBoundingClientRect().width>600')
    ev("window.__ylFullscreen=false;history.pushState({},'', '/shorts/test');__ylApply()")
    assert ev('window.skipped && !v.classList.contains("yl-zoom")')
    ev('v.currentTime=v.duration-.2;v.play()')
    p.wait_for_function('events.includes("ended")')
    assert not errors, errors
    print('Mobile touch, overlay count, fullscreen seek/zoom, animated GIF URL, Focus, stale spinner, Shorts ad marker and queue event passed.')
    b.close()
