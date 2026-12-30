const NATIVE_APP = "drift_media_grabber";

const MEDIA_EXT_RE = /\.(mp4|webm|mkv|mov|m4v|avi|mp3|m4a|ogg|wav|flac|aac|m3u8)(\?|#|$)/i;
const SKIP_EXT_RE = /\.(ts|m4s|vtt|srt|jpg|jpeg|png|webp|gif|svg|css|js|json|woff2?|ico)(\?|#|$)/i;

function guessKind(contentType, url) {
  const ct = (contentType || "").toLowerCase();
  const u = (url || "").toLowerCase();
  if (ct.includes("mpegurl") || u.includes(".m3u8")) return "HLS";
  if (ct.startsWith("video/") || /\.(mp4|webm|mkv|mov|m4v|avi)(\?|#|$)/i.test(u)) return "VIDEO";
  if (ct.startsWith("audio/") || /\.(mp3|m4a|ogg|wav|flac|aac)(\?|#|$)/i.test(u)) return "AUDIO";
  return null;
}

function sendNative(payload) {
  try {
    browser.runtime.sendNativeMessage(NATIVE_APP, payload).catch(() => {});
  } catch (e) {}
}

// Sniff real progressive/streaming video & audio responses from network headers
browser.webRequest.onHeadersReceived.addListener(
  (details) => {
    try {
      if (details.statusCode >= 400 || details.tabId < 0) return;
      const url = details.url || "";
      if (!url.startsWith("http://") && !url.startsWith("https://")) return;
      if (SKIP_EXT_RE.test(url)) return;

      let contentType = "";
      let contentLength = -1;
      for (const h of details.responseHeaders || []) {
        const n = (h.name || "").toLowerCase();
        if (n === "content-type") contentType = h.value || "";
        else if (n === "content-length") contentLength = parseInt(h.value || "-1", 10) || -1;
      }

      const kind = guessKind(contentType, url);
      if (!kind && !MEDIA_EXT_RE.test(url)) return;
      // Ignore tiny audio pings / tracking pixels (< 32 KB) when length is known
      if (contentLength > 0 && contentLength < 32 * 1024 && kind !== "HLS") return;

      sendNative({
        type: "detected_media",
        tabUrl: details.documentUrl || details.originUrl || "",
        items: [{
          url: url,
          mimeType: contentType.split(";")[0].trim() || (kind === "AUDIO" ? "audio/mpeg" : "video/mp4"),
          kind: kind || "VIDEO",
          sizeBytes: contentLength,
          title: "",
          width: 0,
          height: 0,
          durationMs: 0,
          playing: true
        }]
      });
    } catch (e) {}
  },
  { urls: ["<all_urls>"] },
  ["responseHeaders"]
);

// Forward DOM-detected media from content.js
browser.runtime.onMessage.addListener((msg) => {
  if (msg && msg.type === "detected_media" && Array.isArray(msg.items) && msg.items.length > 0) {
    sendNative(msg);
  }
});
