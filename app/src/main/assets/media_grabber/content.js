(() => {
  if (window.__driftMediaGrabberLoaded) return;
  window.__driftMediaGrabberLoaded = true;

  const MEDIA_EXT_RE = /\.(mp4|webm|mkv|mov|m4v|mp3|m4a|ogg|wav|flac|aac|m3u8)(\?|#|$)/i;
  const sentUrls = new Set();
  let scanTimer = null;

  function toAbs(raw) {
    try {
      if (!raw || raw.startsWith("blob:") || raw.startsWith("data:")) return null;
      return new URL(raw, location.href).href;
    } catch (e) {
      return null;
    }
  }

  function scan() {
    const items = [];
    const pageTitle = document.title || "";

    const collectEl = (el, fallbackKind) => {
      const candidates = new Set();
      const cur = toAbs(el.currentSrc);
      if (cur) candidates.add(cur);
      const src = toAbs(el.getAttribute("src"));
      if (src) candidates.add(src);
      for (const s of el.querySelectorAll("source")) {
        const u = toAbs(s.getAttribute("src"));
        if (u) candidates.add(u);
      }

      const dur = Number.isFinite(el.duration) && el.duration > 0 ? Math.round(el.duration * 1000) : 0;
      const w = el.videoWidth || 0;
      const h = el.videoHeight || 0;
      const playing = !el.paused && !el.ended;

      for (const url of candidates) {
        if (!url.startsWith("http://") && !url.startsWith("https://")) continue;
        const key = `${url}|${playing}`;
        if (sentUrls.has(key)) continue;
        sentUrls.add(key);

        const isHls = url.toLowerCase().includes(".m3u8");
        const kind = isHls ? "HLS" : fallbackKind;
        items.push({
          url,
          mimeType: isHls ? "application/vnd.apple.mpegurl" : (fallbackKind === "AUDIO" ? "audio/mpeg" : "video/mp4"),
          kind,
          sizeBytes: -1,
          title: el.getAttribute("title") || el.getAttribute("aria-label") || pageTitle,
          width: w,
          height: h,
          durationMs: dur,
          playing
        });
      }
    };

    for (const v of document.querySelectorAll("video")) collectEl(v, "VIDEO");
    for (const a of document.querySelectorAll("audio")) collectEl(a, "AUDIO");

    // Also inspect loaded resource entries for progressive media streams
    try {
      const entries = performance.getEntriesByType("resource") || [];
      for (const e of entries) {
        const u = e.name || "";
        if (!u.startsWith("http://") && !u.startsWith("https://")) continue;
        if (!MEDIA_EXT_RE.test(u)) continue;
        if (sentUrls.has(u)) continue;
        sentUrls.add(u);
        const lower = u.toLowerCase();
        const isHls = lower.includes(".m3u8");
        const isAudio = /\.(mp3|m4a|ogg|wav|flac|aac)(\?|#|$)/i.test(lower);
        items.push({
          url: u,
          mimeType: isHls ? "application/vnd.apple.mpegurl" : (isAudio ? "audio/mpeg" : "video/mp4"),
          kind: isHls ? "HLS" : (isAudio ? "AUDIO" : "VIDEO"),
          sizeBytes: e.transferSize > 0 ? e.transferSize : -1,
          title: pageTitle,
          width: 0,
          height: 0,
          durationMs: 0,
          playing: false
        });
      }
    } catch (e) {}

    if (items.length > 0) {
      try {
        browser.runtime.sendMessage({
          type: "detected_media",
          tabUrl: location.href,
          items
        }).catch(() => {});
      } catch (e) {}
    }
  }

  function scheduleScan() {
    if (scanTimer) clearTimeout(scanTimer);
    scanTimer = setTimeout(scan, 400);
  }

  document.addEventListener("play", scheduleScan, true);
  document.addEventListener("loadedmetadata", scheduleScan, true);

  const obs = new MutationObserver(scheduleScan);
  if (document.documentElement) {
    obs.observe(document.documentElement, { childList: true, subtree: true });
  }

  // Initial + follow-up scan for JS-mounted players
  setTimeout(scan, 600);
  setTimeout(scan, 2500);
})();
