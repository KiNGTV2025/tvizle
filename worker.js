/**
 * ÜMİT TV - Sorun Bildirim Worker
 * Secrets (Cloudflare): BOT_TOKEN, CHAT_ID
 * Deploy: npx wrangler deploy worker.js --name umittv-sorun
 */

const MAX_BODY_BYTES = 96 * 1024;
const MAX_TEXT = 12000;

function corsHeaders(origin) {
  // Android WebView/native requests may not send Origin. For browser requests,
  // allow the app's web origin; tighten this to your exact domain if known.
  return {
    "Access-Control-Allow-Origin": origin || "*",
    "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type",
    "Access-Control-Max-Age": "86400",
    "Vary": "Origin",
  };
}

function json(data, status = 200, origin = "*") {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "Content-Type": "application/json; charset=utf-8", ...corsHeaders(origin) },
  });
}

function clean(value, max = 2000) {
  if (value === undefined || value === null) return "-";
  if (typeof value === "object") value = JSON.stringify(value);
  return String(value).replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F]/g, "").slice(0, max);
}


function memberValue(data, key) {
  const m = data && (data.member || data.user || data.memberInfo) || {};
  const aliases = { uid: ["uid", "userId", "memberUid"], username: ["username", "userName", "displayName", "name"], package: ["package", "packageName", "plan", "planName"], status: ["status", "membershipStatus", "state"] };
  for (const k of aliases[key] || [key]) {
    const v = m[k] ?? data?.[k] ?? data?.["member" + k[0].toUpperCase() + k.slice(1)];
    if (v !== undefined && v !== null && String(v).trim() && String(v).trim() !== "-") return clean(v, 160);
  }
  return key === "uid" ? "Kimlik rapora eklenmemiş" : "Bilgi alınamadı / rapora eklenmemiş";
}

function reportText(data, receivedAt) {
  const lines = [
    "ÜMİT TV - SORUN BİLDİRİMİ",
    "=".repeat(36),
    `Alınma zamanı: ${receivedAt}`,
    `Uygulama: ${clean(data.appName || "ÜMİT TV", 100)}`,
    `Uygulama sürümü: ${clean(data.appVersion, 100)}`,
    `Cihaz: ${clean(data.deviceModel, 160)}`,
    `Üretici: ${clean(data.manufacturer, 100)}`,
    `Android: ${clean(data.androidVersion, 80)}`,
    `WebView: ${clean(data.webViewVersion, 120)}`,
    `RAM: ${clean(data.ram, 160)}`,
    `Üye UID: ${memberValue(data, "uid")}`,
    `Kullanıcı adı: ${memberValue(data, "username")}`,
    `Üyelik paketi: ${memberValue(data, "package")}`,
    `Üyelik durumu: ${memberValue(data, "status")}`,
    `Hata türü: ${clean(data.failureType, 120)}`,
    `Hata zamanı: ${clean(data.detectedAt, 80)}`,
    `Oturum başlangıcı: ${clean(data.startedAt, 80)}`,
    `Sayfa aşaması: ${clean(data.stage, 160)}`,
    `Sayfa hazır: ${clean(data.pageReady, 40)}`,
    `Açılış süresi: ${clean(data.bootDurationMs, 80)} ms`,
    "",
    "JAVASCRIPT / UYGULAMA HATALARI",
    "-".repeat(36),
    clean(data.errors || data.error || "Kayıtlı hata yok", 5000),
    "",
    "SON İŞLEM KAYITLARI",
    "-".repeat(36),
    clean(data.logs || data.recentLogs || "Kayıt yok", 3000),
    "",
    "ZAMAN ÇİZELGESİ / SON OLAYLAR",
    "-".repeat(36),
    clean(data.events || "Olay kaydı yok", 6500),
  ];
  return lines.join("\n").slice(0, MAX_TEXT);
}

export default {
  async fetch(request, env) {
    const origin = request.headers.get("Origin") || "*";
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: corsHeaders(origin) });
    }

    const url = new URL(request.url);
    if (request.method === "GET" && url.pathname === "/") {
      return json({ ok: true, service: "umittv-sorun", message: "Sorun bildirim servisi hazır." }, 200, origin);
    }

    if (request.method !== "POST" || !["/", "/report"].includes(url.pathname)) {
      return json({ ok: false, error: "Not found" }, 404, origin);
    }
    if (!env.BOT_TOKEN || !env.CHAT_ID) {
      return json({ ok: false, error: "Telegram yapılandırması eksik" }, 500, origin);
    }

    const contentLength = Number(request.headers.get("Content-Length") || 0);
    if (contentLength > MAX_BODY_BYTES) return json({ ok: false, error: "Rapor çok büyük" }, 413, origin);

    let raw;
    try { raw = await request.text(); } catch { return json({ ok: false, error: "İstek okunamadı" }, 400, origin); }
    if (new TextEncoder().encode(raw).length > MAX_BODY_BYTES) return json({ ok: false, error: "Rapor çok büyük" }, 413, origin);

    let data;
    try { data = JSON.parse(raw); } catch { return json({ ok: false, error: "Geçersiz JSON" }, 400, origin); }
    if (!data || typeof data !== "object" || Array.isArray(data)) return json({ ok: false, error: "Geçersiz rapor" }, 400, origin);

    const receivedAt = new Date().toISOString();
    const detail = reportText(data, receivedAt);
    const device = clean(data.deviceModel || "Bilinmeyen cihaz", 100);
    const issue = clean(data.error || data.errors || "Detay dosyasında", 700);
    const summary = [
      "🛠 ÜMİT TV - YENİ SORUN BİLDİRİMİ",
      `📺 Cihaz: ${device}`,
      `🤖 Android: ${clean(data.androidVersion, 50)}`,
      `🌐 WebView: ${clean(data.webViewVersion, 80)}`,
      `🧠 RAM: ${clean(data.ram, 100)}`,
      `👤 Üye UID: ${clean(data.member?.uid, 80)}`,
      `🙍 Kullanıcı: ${clean(data.member?.username, 80)}`,
      `🎫 Paket: ${clean(data.member?.package, 80)}`,
      `🔐 Üyelik: ${memberValue(data, "status")}`,
      `📍 Aşama: ${clean(data.stage, 100)}`,
      `🧩 Tür: ${clean(data.failureType, 80)}`,
      `⚠️ Hata: ${issue}`,
      `🕒 ${receivedAt}`,
      "📎 Ayrıntılı rapor TXT dosyası olarak eklendi.",
    ].join("\n").slice(0, 3900);

    const api = `https://api.telegram.org/bot${env.BOT_TOKEN}`;
    try {
      const msgForm = new FormData();
      msgForm.set("chat_id", env.CHAT_ID);
      msgForm.set("text", summary);
      msgForm.set("disable_web_page_preview", "true");
      const msgRes = await fetch(`${api}/sendMessage`, { method: "POST", body: msgForm });
      const msgResult = await msgRes.json();
      if (!msgRes.ok || !msgResult.ok) throw new Error(msgResult.description || "Telegram mesaj gönderilemedi");

      const fileForm = new FormData();
      fileForm.set("chat_id", env.CHAT_ID);
      fileForm.set("caption", "ÜMİT TV ayrıntılı tanılama raporu");
      fileForm.set("document", new Blob([detail], { type: "text/plain; charset=utf-8" }), `umittv-sorun-${Date.now()}.txt`);
      const fileRes = await fetch(`${api}/sendDocument`, { method: "POST", body: fileForm });
      const fileResult = await fileRes.json();
      if (!fileRes.ok || !fileResult.ok) throw new Error(fileResult.description || "Rapor dosyası gönderilemedi");

      return json({ ok: true, message: "Rapor Telegram'a iletildi", sentAt: receivedAt }, 200, origin);
    } catch (error) {
      return json({ ok: false, error: clean(error?.message || "Telegram gönderim hatası", 300) }, 502, origin);
    }
  },
};
