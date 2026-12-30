(() => {
  if (window.__driftGoogleImagesResolverLoaded) return;
  window.__driftGoogleImagesResolverLoaded = true;

  const GOOGLE_HOST_RE = /(^|\.)google\.(com|co\.in|co\.uk|ca|com\.au|de|fr|es|it|co\.jp|com\.br|nl|pl|se|no|ch|at|be|com\.mx|com\.sg|com\.hk|co\.kr|co\.nz|co\.za|com\.tr|ae)$/i;
  const THUMB_HOST_RE = /(^|\.)(encrypted-tbn\d*|tbn\d*)\.gstatic\.com$/i;
  const SKIP_METADATA_HOST_RE = /(^|\.)(gstatic\.com|googleapis\.com|googleusercontent\.com|google\.[a-z.]+|w3\.org|schema\.org|googletagmanager\.com|googlesyndication\.com|doubleclick\.net)$/i;
  const NON_IMAGE_EXT_RE = /\.(js|mjs|css|json|xml|html?|php|asp|aspx|jsp|woff2?|ttf|eot)(\?|#|$)/i;
  const IMAGE_EXT_RE = /\.(jpe?g|png|webp|gif|avif|bmp|heic|heif|jfif|tiff?)(\?|#|$)/i;

  let lastInteractedEl = null;
  let lastInteractedAt = 0;
  let lastSentKey = "";
  let lastSentAt = 0;
  let watchObserver = null;
  let watchTimer = null;

  function isGoogleImagesContext() {
    if (!GOOGLE_HOST_RE.test(location.hostname)) return false;
    const h = location.hostname.toLowerCase();
    const p = location.pathname.toLowerCase();
    const s = location.search.toLowerCase();
    if (h.startsWith("images.")) return true;
    if (p.startsWith("/imgres") || p.startsWith("/imghp")) return true;
    if (s.includes("tbm=isch") || s.includes("udm=2") || s.includes("imgurl=")) return true;
    if (document.querySelector('[data-tbnid], a[href*="/imgres"], img[jsname="kn3ccd"], img[jsname="JuXqh"]')) {
      return true;
    }
    return false;
  }

  function unescapeGoogleUrl(raw) {
    if (!raw || typeof raw !== "string") return "";
    let out = raw.trim();
    // Unescape common JSON / JS escapes found inside Google inline <script> blocks
    out = out
      .replace(/\\\\u003d/gi, "=")
      .replace(/\\\\u0026/gi, "&")
      .replace(/\\\\u002f/gi, "/")
      .replace(/\\\\x3d/gi, "=")
      .replace(/\\\\x26/gi, "&")
      .replace(/\\\\x2f/gi, "/")
      .replace(/\\u003d/gi, "=")
      .replace(/\\u0026/gi, "&")
      .replace(/\\u002f/gi, "/")
      .replace(/\\x3d/gi, "=")
      .replace(/\\x26/gi, "&")
      .replace(/\\x2f/gi, "/")
      .replace(/\\\//g, "/")
      .replace(/&amp;/gi, "&");
    return out;
  }

  function safeParseUrl(raw) {
    if (!raw || typeof raw !== "string") return null;
    const cleaned = unescapeGoogleUrl(raw);
    if (!cleaned || cleaned.startsWith("data:") || cleaned.startsWith("blob:") || cleaned.startsWith("javascript:")) {
      return null;
    }
    try {
      const u = new URL(cleaned, location.href);
      if (u.protocol !== "https:" && u.protocol !== "http:") return null;
      return u;
    } catch (e) {
      return null;
    }
  }

  function isRealOriginalUrl(raw) {
    const u = safeParseUrl(raw);
    if (!u) return false;
    const host = u.hostname.toLowerCase();
    if (THUMB_HOST_RE.test(host)) return false;
    if (host.endsWith(".gstatic.com") && u.pathname.startsWith("/images")) return false;
    if (GOOGLE_HOST_RE.test(host)) {
      if (u.pathname.startsWith("/images") || u.pathname.startsWith("/imgres") || u.pathname.startsWith("/url")) {
        return false;
      }
      if (u.pathname === "/search" || u.pathname === "/imghp") return false;
      if (u.searchParams.has("q") && u.searchParams.has("tbn")) return false;
    }
    return true;
  }

  function extractOrigin(raw) {
    const u = safeParseUrl(raw);
    return u ? u.origin : "";
  }

  function extractTbnIdFromThumbUrl(raw) {
    const u = safeParseUrl(raw);
    if (!u) return "";
    const q = u.searchParams.get("q") || "";
    const m = q.match(/^tbn:([A-Za-z0-9_-]+)/);
    return m ? m[1] : "";
  }

  function extractFromImgresUrl(rawHref) {
    const u = safeParseUrl(rawHref);
    if (!u) return null;
    const imgUrl = u.searchParams.get("imgurl");
    if (!imgUrl || !isRealOriginalUrl(imgUrl)) return null;
    const imgRefUrl = u.searchParams.get("imgrefurl") || "";
    return {
      originalUrl: safeParseUrl(imgUrl).href,
      pageOrigin: extractOrigin(imgRefUrl) || extractOrigin(imgUrl),
      linkUri: u.href,
      source: "imgres_link"
    };
  }

  function extractFromScriptByTbnId(tbnId) {
    if (!tbnId || tbnId.length < 6) return null;
    const scripts = document.scripts || [];
    for (let i = 0; i < scripts.length; i++) {
      const text = scripts[i].textContent || "";
      if (!text || text.indexOf(tbnId) === -1) continue;

      let searchFrom = 0;
      while (searchFrom < text.length) {
        const idx = text.indexOf(tbnId, searchFrom);
        if (idx === -1) break;
        searchFrom = idx + tbnId.length;

        // Inspect window around the thumbnail ID (Google embeds [tbnUrl, h, w], [origUrl, h, w], metadata)
        const slice = text.slice(Math.max(0, idx - 200), Math.min(text.length, idx + 2800));
        const unescaped = unescapeGoogleUrl(slice);

        // First preference: Google's ["https://...", height, width] tuple for the original image
        const tupleRe = /\[\s*"(https?:\/\/[^"\\]+)"\s*,\s*(\d{2,5})\s*,\s*(\d{2,5})\s*\]/gi;
        let bestTuple = null;
        let bestArea = 0;
        let m;
        while ((m = tupleRe.exec(unescaped)) !== null) {
          const candUrl = m[1];
          const h = parseInt(m[2], 10) || 0;
          const w = parseInt(m[3], 10) || 0;
          if (!isRealOriginalUrl(candUrl)) continue;
          const parsed = safeParseUrl(candUrl);
          if (!parsed) continue;
          if (SKIP_METADATA_HOST_RE.test(parsed.hostname.toLowerCase())) continue;
          if (NON_IMAGE_EXT_RE.test(parsed.pathname)) continue;
          const area = w * h;
          if (area > bestArea) {
            bestArea = area;
            bestTuple = parsed.href;
          }
        }

        if (bestTuple) {
          // Try to locate a companion page origin URL (non-image page URL inside the same block)
          let pageOrigin = extractOrigin(bestTuple);
          const urlRe = /"(https?:\/\/[^"\\]+)"/gi;
          let um;
          while ((um = urlRe.exec(unescaped)) !== null) {
            const p = safeParseUrl(um[1]);
            if (!p) continue;
            if (p.href === bestTuple) continue;
            if (SKIP_METADATA_HOST_RE.test(p.hostname.toLowerCase())) continue;
            if (THUMB_HOST_RE.test(p.hostname.toLowerCase())) continue;
            if (IMAGE_EXT_RE.test(p.pathname)) continue;
            pageOrigin = p.origin;
            break;
          }
          return {
            originalUrl: bestTuple,
            pageOrigin,
            tbnId,
            source: "script_metadata"
          };
        }

        // Second preference: any external URL with an explicit image extension near tbnId
        const fallbackRe = /"(https?:\/\/[^"\\]+)"/gi;
        while ((m = fallbackRe.exec(unescaped)) !== null) {
          const candUrl = m[1];
          if (!isRealOriginalUrl(candUrl)) continue;
          const parsed = safeParseUrl(candUrl);
          if (!parsed) continue;
          if (SKIP_METADATA_HOST_RE.test(parsed.hostname.toLowerCase())) continue;
          if (!IMAGE_EXT_RE.test(parsed.pathname)) continue;
          return {
            originalUrl: parsed.href,
            pageOrigin: parsed.origin,
            tbnId,
            source: "script_metadata_ext"
          };
        }
      }
    }
    return null;
  }

  function findTbnIdNear(el) {
    let cur = el;
    for (let depth = 0; depth < 12 && cur && cur !== document.documentElement; depth++) {
      if (cur.getAttribute) {
        const tbn = cur.getAttribute("data-tbnid");
        if (tbn) return tbn;
        const jsdata = cur.getAttribute("jsdata") || "";
        const jm = jsdata.match(/tbn:([A-Za-z0-9_-]+)/);
        if (jm) return jm[1];
        const dataId = cur.getAttribute("data-id") || "";
        if (/^[A-Za-z0-9_-]{10,}$/.test(dataId) && cur.tagName !== "BODY") {
          return dataId;
        }
      }
      cur = cur.parentElement;
    }
    return "";
  }

  function findEnclosingImgresLink(el) {
    let cur = el;
    for (let depth = 0; depth < 12 && cur && cur !== document.documentElement; depth++) {
      if (cur.tagName === "A" && cur.getAttribute) {
        const href = cur.getAttribute("href") || "";
        if (href.includes("imgurl=") || href.includes("/imgres")) {
          const res = extractFromImgresUrl(href);
          if (res) return res;
        }
      }
      // Also check direct child link inside a result tile
      if (depth <= 2 && cur.querySelector) {
        const a = cur.querySelector('a[href*="imgurl="], a[href*="/imgres"]');
        if (a) {
          const res = extractFromImgresUrl(a.getAttribute("href") || "");
          if (res) return res;
        }
      }
      cur = cur.parentElement;
    }
    return null;
  }

  function findEnclosingPageOrigin(el) {
    let cur = el;
    for (let depth = 0; depth < 10 && cur && cur !== document.documentElement; depth++) {
      if (cur.tagName === "A" && cur.getAttribute) {
        const href = cur.getAttribute("href") || "";
        const imgres = extractFromImgresUrl(href);
        if (imgres && imgres.pageOrigin) return imgres.pageOrigin;
        const u = safeParseUrl(href);
        if (u && !GOOGLE_HOST_RE.test(u.hostname.toLowerCase()) && !THUMB_HOST_RE.test(u.hostname.toLowerCase())) {
          return u.origin;
        }
      }
      cur = cur.parentElement;
    }
    return "";
  }

  function getImgCandidateUrl(img) {
    if (!img || img.tagName !== "IMG") return "";
    const candidates = [
      img.getAttribute("data-iurl"),
      img.getAttribute("data-ou"),
      img.getAttribute("data-src"),
      img.currentSrc,
      img.src
    ];
    for (const c of candidates) {
      if (c && isRealOriginalUrl(c)) {
        const p = safeParseUrl(c);
        if (p) return p.href;
      }
    }
    return "";
  }

  function getLightboxCandidates() {
    const selectors = [
      'img[jsname="kn3ccd"]',
      'img[jsname="JuXqh"]',
      'img.sFlh5c',
      'img.iPVvYb',
      'img.pT0Scc',
      'img.r48jcc',
      '[role="dialog"] img',
      '[data-ils] img'
    ];
    const found = [];
    const seen = new Set();
    for (const sel of selectors) {
      const nodes = document.querySelectorAll(sel);
      for (const n of nodes) {
        if (seen.has(n)) continue;
        seen.add(n);
        found.push(n);
      }
    }
    return found;
  }

  function findBestLightboxOriginal(hintAlt) {
    const imgs = getLightboxCandidates();
    let best = null;
    for (const img of imgs) {
      const rect = img.getBoundingClientRect ? img.getBoundingClientRect() : null;
      if (rect && (rect.width < 120 || rect.height < 80)) continue;
      const url = getImgCandidateUrl(img);
      if (!url) continue;
      const altMatch = hintAlt && img.alt && img.alt.trim().toLowerCase() === hintAlt.trim().toLowerCase();
      const area = (img.naturalWidth || (rect ? rect.width : 0)) * (img.naturalHeight || (rect ? rect.height : 0));
      const score = (altMatch ? 1_000_000_000 : 0) + area;
      if (!best || score > best.score) {
        best = {
          originalUrl: url,
          pageOrigin: findEnclosingPageOrigin(img) || extractOrigin(url),
          source: "lightbox_img",
          score
        };
      }
    }
    return best;
  }

  function extractFromElement(el, hintThumbUrl, hintLinkUrl) {
    let imgEl = null;
    if (el) {
      if (el.tagName === "IMG") {
        imgEl = el;
      } else if (el.querySelector) {
        imgEl = el.querySelector("img");
      }
    }
    const thumbUrl = hintThumbUrl || (imgEl && (imgEl.currentSrc || imgEl.src)) || "";

    // 1. Direct link / imgurl query param
    if (hintLinkUrl) {
      const fromHintLink = extractFromImgresUrl(hintLinkUrl);
      if (fromHintLink) {
        return { ...fromHintLink, thumbnailUrl: thumbUrl, tbnId: findTbnIdNear(el) || extractTbnIdFromThumbUrl(thumbUrl) };
      }
    }
    const fromLink = el ? findEnclosingImgresLink(el) : null;
    if (fromLink) {
      return { ...fromLink, thumbnailUrl: thumbUrl, tbnId: findTbnIdNear(el) || extractTbnIdFromThumbUrl(thumbUrl) };
    }

    // 2. Embedded script metadata keyed by data-tbnid or ?q=tbn:...
    const tbnId = (el ? findTbnIdNear(el) : "") || extractTbnIdFromThumbUrl(thumbUrl);
    if (tbnId) {
      const fromScript = extractFromScriptByTbnId(tbnId);
      if (fromScript) {
        return {
          ...fromScript,
          thumbnailUrl: thumbUrl,
          linkUri: hintLinkUrl || ""
        };
      }
    }

    // 3. Real https:// URL already loaded on the image element itself
    const directUrl = getImgCandidateUrl(imgEl);
    if (directUrl) {
      return {
        originalUrl: directUrl,
        pageOrigin: (el ? findEnclosingPageOrigin(el) : "") || extractOrigin(directUrl),
        thumbnailUrl: thumbUrl,
        linkUri: hintLinkUrl || "",
        tbnId,
        source: "direct_img"
      };
    }

    // 4. Current URL itself might be /imgres?imgurl=...
    if (location.pathname.startsWith("/imgres")) {
      const fromLoc = extractFromImgresUrl(location.href);
      if (fromLoc) {
        return { ...fromLoc, thumbnailUrl: thumbUrl, tbnId };
      }
    }

    return null;
  }

  function findElementBySrcUri(srcUri) {
    if (!srcUri) return null;
    const imgs = document.querySelectorAll("img");
    for (const img of imgs) {
      if (img.currentSrc === srcUri || img.src === srcUri || img.getAttribute("src") === srcUri) {
        return img;
      }
    }
    const tbnId = extractTbnIdFromThumbUrl(srcUri);
    if (tbnId) {
      const byAttr = document.querySelector(`[data-tbnid="${CSS.escape ? CSS.escape(tbnId) : tbnId}"]`);
      if (byAttr) return byAttr;
      for (const img of imgs) {
        const s = img.currentSrc || img.src || "";
        if (s.includes(tbnId)) return img;
      }
    }
    return null;
  }

  function waitForLightboxSwap(targetEl, hintThumbUrl, hintLinkUrl, hintAlt, timeoutMs) {
    return new Promise((resolve) => {
      let settled = false;
      const finish = (result) => {
        if (settled) return;
        settled = true;
        if (obs) obs.disconnect();
        clearTimeout(timer);
        clearInterval(poll);
        resolve(result);
      };

      const check = () => {
        const fromEl = extractFromElement(targetEl, hintThumbUrl, hintLinkUrl);
        if (fromEl && fromEl.originalUrl) {
          finish(fromEl);
          return;
        }
        const fromLightbox = findBestLightboxOriginal(hintAlt);
        if (fromLightbox && fromLightbox.originalUrl) {
          finish({
            originalUrl: fromLightbox.originalUrl,
            pageOrigin: fromLightbox.pageOrigin,
            thumbnailUrl: hintThumbUrl || "",
            linkUri: hintLinkUrl || "",
            tbnId: extractTbnIdFromThumbUrl(hintThumbUrl) || findTbnIdNear(targetEl),
            source: fromLightbox.source
          });
        }
      };

      const obs = new MutationObserver(check);
      if (document.documentElement) {
        obs.observe(document.documentElement, {
          childList: true,
          subtree: true,
          attributes: true,
          attributeFilter: ["src", "href", "data-iurl", "data-ou", "data-src"]
        });
      }
      const poll = setInterval(check, 200);
      const timer = setTimeout(() => finish(null), timeoutMs);
      check();
    });
  }

  function emitResolved(res) {
    if (!res || !res.originalUrl || !isRealOriginalUrl(res.originalUrl)) return;
    const key = `${res.originalUrl}|${res.thumbnailUrl || ""}|${res.tbnId || ""}`;
    const now = Date.now();
    if (key === lastSentKey && now - lastSentAt < 1200) return;
    lastSentKey = key;
    lastSentAt = now;
    try {
      browser.runtime.sendMessage({
        type: "resolved_image",
        tabUrl: location.href,
        thumbnailUrl: res.thumbnailUrl || "",
        linkUri: res.linkUri || "",
        tbnId: res.tbnId || "",
        originalUrl: res.originalUrl,
        pageOrigin: res.pageOrigin || extractOrigin(res.originalUrl),
        source: res.source || "content"
      }).catch(() => {});
    } catch (e) {}
  }

  function startLightboxWatch(el, thumbUrl, linkUrl, altText) {
    if (watchObserver) {
      watchObserver.disconnect();
      watchObserver = null;
    }
    if (watchTimer) {
      clearTimeout(watchTimer);
      watchTimer = null;
    }
    const check = () => {
      const res = extractFromElement(el, thumbUrl, linkUrl) || findBestLightboxOriginal(altText);
      if (res && res.originalUrl) {
        emitResolved({
          ...res,
          thumbnailUrl: res.thumbnailUrl || thumbUrl || "",
          linkUri: res.linkUri || linkUrl || ""
        });
        if (watchObserver) {
          watchObserver.disconnect();
          watchObserver = null;
        }
        if (watchTimer) {
          clearTimeout(watchTimer);
          watchTimer = null;
        }
      }
    };
    watchObserver = new MutationObserver(check);
    if (document.documentElement) {
      watchObserver.observe(document.documentElement, {
        childList: true,
        subtree: true,
        attributes: true,
        attributeFilter: ["src", "href", "data-iurl", "data-ou", "data-src"]
      });
    }
    watchTimer = setTimeout(() => {
      if (watchObserver) {
        watchObserver.disconnect();
        watchObserver = null;
      }
      watchTimer = null;
    }, 2500);
  }

  function onUserInteract(event) {
    if (!isGoogleImagesContext()) return;
    const target = event.target;
    if (!target || !(target instanceof Element)) return;
    lastInteractedEl = target;
    lastInteractedAt = Date.now();

    const img = target.tagName === "IMG" ? target : (target.closest && target.closest("a, [data-tbnid]")?.querySelector("img"));
    const thumbUrl = img ? (img.currentSrc || img.src || "") : "";
    const anchor = target.closest && target.closest("a");
    const linkUrl = anchor ? (anchor.getAttribute("href") || "") : "";
    const altText = img ? (img.alt || "") : "";

    const immediate = extractFromElement(target, thumbUrl, linkUrl);
    if (immediate) {
      emitResolved(immediate);
    }
    startLightboxWatch(target, thumbUrl, linkUrl, altText);
  }

  document.addEventListener("pointerdown", onUserInteract, true);
  document.addEventListener("touchstart", onUserInteract, true);
  document.addEventListener("click", onUserInteract, true);
  document.addEventListener("contextmenu", onUserInteract, true);

  // On-demand resolution requested from Kotlin via background.js
  browser.runtime.onMessage.addListener((msg) => {
    if (!msg || msg.type !== "resolve_image") return;
    if (!isGoogleImagesContext()) return Promise.resolve(null);

    const hintSrc = msg.srcUri || "";
    const hintLink = msg.linkUri || "";
    const hintAlt = msg.altText || "";

    const matchedEl = findElementBySrcUri(hintSrc) ||
      ((Date.now() - lastInteractedAt < 15000) ? lastInteractedEl : null);

    // Try instant resolution first
    const immediate = extractFromElement(matchedEl, hintSrc, hintLink);
    if (immediate && immediate.originalUrl) {
      emitResolved(immediate);
      return Promise.resolve(immediate);
    }

    // Fallback: check script metadata directly by tbnId extracted from srcUri
    const tbnFromSrc = extractTbnIdFromThumbUrl(hintSrc);
    if (tbnFromSrc) {
      const fromScript = extractFromScriptByTbnId(tbnFromSrc);
      if (fromScript && fromScript.originalUrl) {
        const res = { ...fromScript, thumbnailUrl: hintSrc, linkUri: hintLink };
        emitResolved(res);
        return Promise.resolve(res);
      }
    }

    // Final fallback: wait briefly for lightbox <img> to swap from data:/encrypted-tbn0 to real https://
    return waitForLightboxSwap(matchedEl, hintSrc, hintLink, hintAlt, 2200).then((res) => {
      if (res && res.originalUrl) {
        emitResolved(res);
        return res;
      }
      return null;
    });
  });
})();
