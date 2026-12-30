const NATIVE_APP = "drift_google_images_resolver";

let nativePort = null;
let reconnectTimer = null;

function sendNative(payload) {
  try {
    browser.runtime.sendNativeMessage(NATIVE_APP, payload).catch(() => {});
  } catch (e) {}
}

function postPortResult(payload) {
  try {
    if (nativePort) {
      nativePort.postMessage(payload);
    } else {
      sendNative(payload);
    }
  } catch (e) {
    sendNative(payload);
  }
}

async function findTargetTab(tabUrl) {
  try {
    const activeTabs = await browser.tabs.query({ active: true });
    if (tabUrl) {
      const exact = activeTabs.find((t) => t.url === tabUrl);
      if (exact) return exact;
      const hostMatch = activeTabs.find((t) => {
        try {
          return new URL(t.url).hostname === new URL(tabUrl).hostname;
        } catch (e) {
          return false;
        }
      });
      if (hostMatch) return hostMatch;
    }
    if (activeTabs.length > 0) return activeTabs[0];

    const allTabs = await browser.tabs.query({});
    if (tabUrl) {
      const exactAll = allTabs.find((t) => t.url === tabUrl);
      if (exactAll) return exactAll;
    }
    return allTabs[0] || null;
  } catch (e) {
    return null;
  }
}

async function handleOnDemandResolve(msg) {
  const requestId = msg.requestId || "";
  const emptyReply = {
    type: "resolve_result",
    requestId,
    originalUrl: "",
    pageOrigin: "",
    thumbnailUrl: msg.srcUri || "",
    linkUri: msg.linkUri || "",
    tbnId: "",
    source: "none"
  };

  try {
    const tab = await findTargetTab(msg.tabUrl || "");
    if (!tab || typeof tab.id !== "number") {
      postPortResult(emptyReply);
      return;
    }
    const resp = await browser.tabs.sendMessage(tab.id, {
      type: "resolve_image",
      requestId,
      srcUri: msg.srcUri || "",
      linkUri: msg.linkUri || "",
      title: msg.title || "",
      altText: msg.altText || "",
      tabUrl: msg.tabUrl || ""
    });
    if (resp && resp.originalUrl) {
      postPortResult({
        type: "resolve_result",
        requestId,
        originalUrl: resp.originalUrl,
        pageOrigin: resp.pageOrigin || "",
        thumbnailUrl: resp.thumbnailUrl || msg.srcUri || "",
        linkUri: resp.linkUri || msg.linkUri || "",
        tbnId: resp.tbnId || "",
        source: resp.source || "on_demand"
      });
    } else {
      postPortResult(emptyReply);
    }
  } catch (e) {
    postPortResult(emptyReply);
  }
}

function scheduleReconnect() {
  if (reconnectTimer) return;
  reconnectTimer = setTimeout(() => {
    reconnectTimer = null;
    connectNativePort();
  }, 1500);
}

function connectNativePort() {
  if (nativePort) return;
  try {
    const port = browser.runtime.connectNative(NATIVE_APP);
    nativePort = port;
    port.onMessage.addListener((msg) => {
      if (msg && msg.type === "resolve_image") {
        handleOnDemandResolve(msg);
      }
    });
    port.onDisconnect.addListener(() => {
      if (nativePort === port) nativePort = null;
      scheduleReconnect();
    });
  } catch (e) {
    nativePort = null;
    scheduleReconnect();
  }
}

// Forward passive resolved image notifications from content.js to native Kotlin
browser.runtime.onMessage.addListener((msg, sender) => {
  if (!msg || msg.type !== "resolved_image") return;
  if (!msg.originalUrl) return;
  connectNativePort();
  sendNative({
    type: "resolved_image",
    tabUrl: msg.tabUrl || (sender && sender.tab && sender.tab.url) || "",
    thumbnailUrl: msg.thumbnailUrl || "",
    linkUri: msg.linkUri || "",
    tbnId: msg.tbnId || "",
    originalUrl: msg.originalUrl,
    pageOrigin: msg.pageOrigin || "",
    source: msg.source || "content"
  });
});

connectNativePort();
